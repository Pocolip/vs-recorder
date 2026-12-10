package com.yeskatronics.vs_recorder_backend.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * API shapes for a team's matchup engine simulation.
 */
public class SimulationDTO {

    /**
     * Why a simulation is out of date: the team's paste changed, or the engine now plays
     * other meta teams (POOL) or with another model (MODEL).
     */
    public enum StaleReason { TEAM, REGULATION, POOL, MODEL }

    /**
     * {@code GET /api/teams/{id}/simulation}: everything the pages need to decide
     * what to show.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StatusResponse {
        /** Engine jobs are switched on for this deployment. Everything else is empty when false. */
        private boolean enabled;
        /** The caller may submit a job for this team now (owner, allowlisted, supported regulation, under the cap). */
        private boolean canRun;
        /** Why {@code canRun} is false, when it's something the user can act on. */
        private String runBlockedReason;
        /** Runs the caller has left today; null unless they may run simulations on this team. */
        private Integer runsLeftToday;
        /** Simulations are open to every signed-in user (the allowlist is {@code *}). */
        private boolean openToAll;
        /** The team's latest job, or null if it has none. */
        private JobInfo job;
        /** The result the pages show (the latest job with one), or null. */
        private ResultInfo result;
        /** The engine's queue as a job submitted now would find it; null when disabled. */
        private QueueInfo queue;
    }

    /**
     * The engine's queue, shared by everyone's jobs: one worker runs one job at a time,
     * oldest first. Counts and estimates only, nothing about other users' jobs.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class QueueInfo {
        /**
         * "asleep" (nothing to do and powered off), "awake" (nothing to do, still up after
         * its last job), "starting" (jobs waiting while it powers on) or "busy" (running one).
         */
        private String state;
        /** Jobs a job submitted now would wait behind. */
        private int jobsAhead;
        /** Estimated minutes before a job submitted now starts, start-up included. */
        private int waitMinutes;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class JobInfo {
        private UUID id;
        /** QUEUED, RUNNING, PARTIAL, COMPLETE, FAILED or CANCELLED. */
        private String status;
        /** "quick" or "full". */
        private String depth;
        /** What was changed in the paste before sending it, e.g. a Mega forme listed as its base species. */
        private List<String> pasteNotes;
        /** e.g. "preview 12/40", "games 8/40", "search 3/10". */
        private String progress;
        private boolean unfinished;
        private boolean cancelRequested;
        private String errorCode;
        /** Safe to show. */
        private String errorMessage;
        private Instant createdAt;
        private Instant updatedAt;
        /** While it waits its turn: the jobs ahead of it in the engine's queue. Null otherwise. */
        private Integer jobsAhead;
        /** While it waits its turn: estimated minutes before it starts. Null otherwise. */
        private Integer startsInMinutes;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResultInfo {
        private UUID jobId;
        /** "partial" (top opponents still being refined) or "complete". */
        private String status;
        /** "quick" or "full": the depth of the job that produced it. */
        private String depth;
        /** Something changed since this result: see {@code staleReason}. */
        private boolean stale;
        /** What changed, when {@code stale}. */
        private StaleReason staleReason;
        private int opponentsCount;
        private int totalGames;
        /**
         * Each opposing Pokémon in the result with the games and wins against it,
         * sorted by name. Feeds the custom team analysis, like replays' matchups do.
         */
        private List<OpponentPokemon> opponentPokemon;
        private Instant createdAt;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OpponentPokemon {
        private String pokemon;
        private int gamesAgainst;
        private int winsAgainst;
    }

    /**
     * {@code GET /api/teams/{id}/simulation/diagnostics}. Rates are 0-1.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DiagnosticsResponse {
        private String resultStatus;
        private boolean stale;
        private int opponentsCount;
        private int games;
        private Double winRate;
        private List<SimulationResult.Member> members;
        private List<SimulationResult.Threat> threatSpecies;
        private List<SimulationResult.Threat> threatPairs;
    }
}
