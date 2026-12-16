package com.yeskatronics.vs_recorder_backend.config;

import com.yeskatronics.vs_recorder_backend.entities.SimulationJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Hibernate gives an enum column a CHECK constraint listing the enum's values when it
 * creates the column, and schema update never changes it afterwards. So a value added
 * to the enum later is refused by a database whose column already exists.
 *
 * On PostgreSQL (prod and beta), this widens such a constraint to the enum's current
 * values. It does nothing when the constraint is missing or already lists every value,
 * so it's safe on every start. H2 tables are created fresh each time and need nothing.
 *
 * Prod turns the pool's auto-commit off, so the change runs in its own transaction:
 * outside one, nothing commits and the pool rolls it back.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class EnumCheckConstraintFixer {

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;

    private record EnumColumn(String table, String column, Enum<?>[] values) {
        String constraint() {
            return table + "_" + column + "_check";
        }
    }

    private static final List<EnumColumn> COLUMNS = List.of(
            new EnumColumn("simulation_jobs", "kind", SimulationJob.Kind.values())
    );

    @EventListener(ApplicationReadyEvent.class)
    public void widenEnumChecks() {
        try {
            if (!isPostgres()) {
                return;
            }
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            COLUMNS.forEach(column -> transaction.executeWithoutResult(status -> widen(column)));
        } catch (RuntimeException e) {
            log.error("Couldn't check enum constraints: {}", rootCause(e).toString());
        }
    }

    private boolean isPostgres() {
        Boolean postgres = jdbc.execute((Connection connection) ->
                connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres"));
        return Boolean.TRUE.equals(postgres);
    }

    private void widen(EnumColumn column) {
        List<String> definitions = jdbc.queryForList(
                "select pg_get_constraintdef(c.oid) from pg_constraint c join pg_class t on t.oid = c.conrelid"
                        + " where t.relname = ? and c.conname = ?",
                String.class, column.table(), column.constraint());
        if (definitions.isEmpty()) {
            return;
        }
        String definition = definitions.get(0);
        boolean listsAll = Arrays.stream(column.values()).allMatch(value -> definition.contains("'" + value.name() + "'"));
        if (listsAll) {
            return;
        }
        String values = Arrays.stream(column.values())
                .map(value -> "'" + value.name() + "'")
                .collect(Collectors.joining(", "));
        // Names come from the code above, never from input. One statement, so it's atomic.
        jdbc.execute("alter table " + column.table()
                + " drop constraint " + column.constraint()
                + ", add constraint " + column.constraint()
                + " check (" + column.column() + " in (" + values + "))");
        log.info("Widened {} to {}", column.constraint(), values);
    }

    private static Throwable rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
