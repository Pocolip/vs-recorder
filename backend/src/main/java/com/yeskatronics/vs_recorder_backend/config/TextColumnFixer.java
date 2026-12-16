package com.yeskatronics.vs_recorder_backend.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.util.List;

/**
 * A string column Hibernate created without a type is varchar(255), and schema update
 * never changes a column's type afterwards. So a column later marked TEXT in its entity
 * stays varchar(255) in a database where it already exists, and longer values are refused.
 *
 * On PostgreSQL (prod and beta), this changes such a column to text, which Postgres does
 * without rewriting the table. It does nothing when the column is missing or already
 * text, so it's safe on every start. H2 tables are created fresh each time and need nothing.
 *
 * Prod turns the pool's auto-commit off, so the change runs in its own transaction.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TextColumnFixer {

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactionManager;

    private record TextColumn(String table, String column) {
    }

    /** Add a column here when its entity field becomes {@code columnDefinition = "TEXT"}. */
    private static final List<TextColumn> COLUMNS = List.of(
            new TextColumn("team_member_calcs", "calc")
    );

    @EventListener(ApplicationReadyEvent.class)
    public void widenTextColumns() {
        try {
            if (!isPostgres()) {
                return;
            }
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            COLUMNS.forEach(column -> transaction.executeWithoutResult(status -> widen(column)));
        } catch (RuntimeException e) {
            log.error("Couldn't check text columns: {}", rootCause(e).toString());
        }
    }

    private boolean isPostgres() {
        Boolean postgres = jdbc.execute((Connection connection) ->
                connection.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres"));
        return Boolean.TRUE.equals(postgres);
    }

    private void widen(TextColumn column) {
        List<String> types = jdbc.queryForList(
                "select data_type from information_schema.columns"
                        + " where table_schema = current_schema() and table_name = ? and column_name = ?",
                String.class, column.table(), column.column());
        if (types.isEmpty() || "text".equals(types.get(0))) {
            return;
        }
        // Names come from the code above, never from input.
        jdbc.execute("alter table " + column.table() + " alter column " + column.column() + " type text");
        log.info("Changed {}.{} from {} to text", column.table(), column.column(), types.get(0));
    }

    private static Throwable rootCause(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause;
    }
}
