package com.yeskatronics.vs_recorder_backend.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeskatronics.vs_recorder_backend.dto.GradeResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The engine's sample grade result ({@code grade.schema.json}: a Bo3 set, names
 * stripped) deserializes into {@link GradeResult} with every field the popup shows.
 * If {@code GradeResult} changes, tell the engine's side.
 */
class GradeResultContractTest {

    static final String FIXTURE = "/engine/grade-result.sample.json";

    private static GradeResult result;

    @BeforeAll
    static void load() throws Exception {
        try (InputStream in = GradeResultContractTest.class.getResourceAsStream(FIXTURE)) {
            String json = new String(Objects.requireNonNull(in, "fixture missing").readAllBytes(), StandardCharsets.UTF_8);
            result = new ObjectMapper().readValue(json, GradeResult.class);
        }
    }

    @Test
    void outcome() {
        assertEquals("complete", result.getStatus());
        assertNull(result.getError());
        assertEquals("gen9championsvgc2026regmc", result.getRegulation());
        assertEquals(6, result.getTeam().size());
        assertEquals(3, result.getGames().size());
        assertEquals("run26-latest-7b58dee0-v2-63eb48b2c8a8", result.getProvenance().getModel());
    }

    @Test
    void aGame() {
        GradeResult.Game game = result.getGames().get(0);
        assertEquals("gen9championsvgc2026regmcbo3-sample-1", game.getReplayId());
        assertEquals(GradeResult.GAME_GRADED, game.getStatus());
        assertEquals("user", game.getPlayer());
        assertEquals("p2", game.getSide());
        assertEquals("win", game.getResult());
        assertEquals("opponent", game.getOpponent().getName());
        assertEquals(6, game.getOpponent().getSpecies().size());
        assertTrue(game.getUngraded().isEmpty());

        GradeResult.Summary summary = game.getSummary();
        assertEquals(6, summary.getDecisions());
        assertEquals(0, summary.getUngraded());
        assertEquals(1, summary.getOutside());
        assertEquals(1, summary.getCostly());
        assertEquals(0.1748, summary.getLost(), 1e-9);
        assertEquals(0, summary.getProtects());
        assertEquals(1.1037, summary.getEngineProtects(), 1e-9);
    }

    @Test
    void aDecision() {
        GradeResult.Decision decision = result.getGames().get(0).getDecisions().get(0);
        assertEquals(1, decision.getTurn());
        assertEquals(46, decision.getLine());
        assertEquals("Whimsicott: Moonblast → their Staraptor + Kingambit: switch to Basculegion", decision.getChoice());
        assertEquals(0, decision.getWeight(), 1e-9);
        assertEquals(0.5492, decision.getWinProbability(), 1e-9);
        assertEquals(0.7114, decision.getMixWinProbability(), 1e-9);
        assertEquals(0.1622, decision.getLost(), 1e-9);
        assertEquals(List.of("outside", "costly"), decision.getFlags());
        assertEquals(3, decision.getTop().size());
        GradeResult.Option best = decision.getTop().get(0);
        assertEquals("Whimsicott: Protect + Kingambit: Sucker Punch → their Milotic", best.getChoice());
        assertEquals(0.9151, best.getWeight(), 1e-9);
        assertEquals(0.7117, best.getWinProbability(), 1e-9);
        assertEquals(0, decision.getProtects());
        assertEquals(0.9985, decision.getEngineProtects(), 1e-9);
    }

    @Test
    void thePreview() {
        GradeResult.Preview preview = result.getGames().get(0).getPreview();
        assertEquals(List.of("Whimsicott", "Kingambit"), preview.getLeads());
        assertEquals(List.of("Basculegion", "Charizard"), preview.getBack());
        assertTrue(preview.getBacksGuessed().isEmpty());
        assertEquals(0, preview.getWeight(), 1e-9);
        assertEquals(0.1165, preview.getLeadWeight(), 1e-9);
        assertEquals(0.12, preview.getLost(), 1e-9);
        assertEquals(List.of("outside", "costly"), preview.getFlags());
        assertEquals(3, preview.getTop().size());
        assertEquals(List.of("Sneasler", "Kingambit"), preview.getTop().get(0).getLead());
        assertEquals(List.of("Basculegion", "Whimsicott"), preview.getTop().get(0).getBack());
        assertEquals(0.3847, preview.getTop().get(0).getWeight(), 1e-9);
        assertEquals(3, preview.getOpponentTop().size());
        assertEquals(List.of("Tyranitar", "Excadrill"), preview.getOpponentTop().get(0).getLead());
    }

    @Test
    void theSet() {
        GradeResult.SetSummary set = result.getSet();
        assertEquals(3, set.getLeads().size());
        GradeResult.SetLead first = set.getLeads().get(0);
        assertEquals(1, first.getGame());
        assertEquals(List.of("Whimsicott", "Kingambit"), first.getLeads());
        assertEquals(0.1165, first.getLeadWeight(), 1e-9);
        assertEquals(List.of("outside", "costly"), first.getFlags());

        assertEquals(5, set.getCostliest().size());
        GradeResult.Costly worst = set.getCostliest().get(0);
        assertEquals(3, worst.getGame());
        assertEquals(4, worst.getTurn());
        assertEquals(96, worst.getLine());
        assertEquals(0.4628, worst.getLost(), 1e-9);
        assertNotNull(worst.getChoice());
    }
}
