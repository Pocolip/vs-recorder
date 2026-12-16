package com.yeskatronics.vs_recorder_backend.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * A matchup engine "grade" result, as published on the job queue (the engine's
 * {@code grade.schema.json}): the user's decisions in one replay, or each replay of a
 * Bo3 set, scored against the engine's own mix of choices.
 *
 * Probabilities, weights and {@code lost} are 0-1. These are the engine's estimates
 * from its own search, not truths. Unknown fields are ignored, and only
 * {@code provenance.model} and {@code provenance.created} are kept.
 *
 * The engine checks the same shape: tell its side about any change here.
 */
@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class GradeResult {

    public static final String GAME_GRADED = "graded";
    public static final String GAME_PARTIAL = "partial";
    public static final String GAME_FAILED = "failed";

    /** "partial" (some games of a set so far), "complete" or "failed". */
    private String status;
    private String regulation;
    private SimulationResult.Error error;
    /** The user's team as the engine read it. */
    private List<String> team = new ArrayList<>();
    /** One per replay sent, in the order sent; a partial result has the games graded so far. */
    private List<Game> games = new ArrayList<>();
    /** A complete set's summary; null for one replay and for partials. */
    private SetSummary set;
    private SimulationResult.Provenance provenance;

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Game {
        /** The replay's Showdown id ({@code battleLog.id}). */
        private String replayId;
        /** "graded", "partial" (some turns in {@code ungraded}) or "failed" (see {@code error}). */
        private String status;
        private SimulationResult.Error error;
        /** The user's Showdown name and side ("p1" or "p2"). */
        private String player;
        private String side;
        private Opponent opponent;
        /** "win", "loss" or "tie" for the user, or null when the log doesn't say. */
        private String result;
        private Preview preview;
        private List<Decision> decisions = new ArrayList<>();
        private List<Ungraded> ungraded = new ArrayList<>();
        private Summary summary;
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Opponent {
        private String name;
        private List<String> species = new ArrayList<>();
    }

    /** One turn the user chose for. */
    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Decision {
        private Integer turn;
        /** The index of the turn's {@code |turn|} line in {@code log.split("\n")}. */
        private Integer line;
        /** The user's choice, in words. */
        private String choice;
        /** Its share of the engine's mix. */
        private Double weight;
        private Double winProbability;
        /** The engine's win probability with its own mix. */
        private Double mixWinProbability;
        /** Win probability lost against the mix (0 or more). */
        private Double lost;
        /** "outside" (under 2% of the mix), "costly" (lost 0.05 or more), "hidden" (a Pokémon didn't act). */
        private List<String> flags = new ArrayList<>();
        /** The engine's top choices. */
        private List<Option> top = new ArrayList<>();
        private Integer protects;
        private Double engineProtects;
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Option {
        private String choice;
        private Double weight;
        private Double winProbability;
    }

    /** A turn the engine couldn't follow, so didn't grade. */
    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Ungraded {
        private Integer turn;
        private Integer line;
        private String reason;
    }

    /** The user's team preview: leads and back against the engine's mix for the matchup. */
    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Preview {
        private List<String> leads = new ArrayList<>();
        private List<String> back = new ArrayList<>();
        /** The engine's guess for backs that never came in. */
        private List<String> backsGuessed = new ArrayList<>();
        /** The whole bring's share of the mix; null when a back never came in. */
        private Double weight;
        private Double leadWeight;
        private Double winProbability;
        private Double mixWinProbability;
        private Double lost;
        private List<String> flags = new ArrayList<>();
        private List<PreviewOption> top = new ArrayList<>();
        private List<PreviewOption> opponentTop = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PreviewOption {
        private List<String> lead = new ArrayList<>();
        private List<String> back = new ArrayList<>();
        private Double weight;
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Summary {
        private Integer decisions;
        private Integer ungraded;
        private Integer outside;
        private Integer costly;
        /** Win probability lost, summed over the game's decisions. */
        private Double lost;
        private Integer protects;
        private Double engineProtects;
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SetSummary {
        private List<SetLead> leads = new ArrayList<>();
        /** The set's costliest decisions, costliest first. */
        private List<Costly> costliest = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SetLead {
        /** 1-based. */
        private Integer game;
        private List<String> leads = new ArrayList<>();
        private Double leadWeight;
        private List<String> flags = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Costly {
        /** 1-based. */
        private Integer game;
        private Integer turn;
        private Integer line;
        private String choice;
        private Double lost;
    }
}
