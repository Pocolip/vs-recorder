package com.yeskatronics.vs_recorder_backend.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * API shapes for replay grading: the engine scores the user's decisions in one replay or
 * a Bo3 set's replays. One series of jobs per replay, and one per match.
 */
public class GradeDTO {

    /** Why a grade may no longer hold. */
    public enum StaleReason {
        /** The team's paste changed (its spreads may have). */
        TEAM,
        /** The match's replays are not the ones graded. */
        REPLAYS,
        /** The engine runs a newer model. */
        MODEL
    }

    /** {@code GET /api/teams/{id}/simulation/grades}: every grade of the team, in brief. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StatusResponse {
        /** Engine jobs are switched on for this deployment. Everything else is empty when false. */
        private boolean enabled;
        /** The caller may grade this team's replays now (owner, allowlisted, has a paste, under the cap). */
        private boolean canRun;
        /** Why {@code canRun} is false, when it's something the user can act on. */
        private String runBlockedReason;
        /** Grades the caller may still submit today; null unless they may grade this team's replays. */
        private Integer runsLeftToday;
        /** Every signed-in user may run jobs: the UI says it's open for a limited time. */
        private boolean openToAll;
        /** Replays with a grade job, graded alone. */
        private List<TargetStatus> replays;
        /** Matches with a grade job, graded as a set. */
        private List<TargetStatus> matches;
        /** The engine's queue as a grade submitted now would find it; null when disabled. */
        private SimulationDTO.QueueInfo queue;
    }

    /** A replay's or a match's grades: one of {@code replayId} and {@code matchId} is set. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TargetStatus {
        private Long replayId;
        private Long matchId;
        /** The latest job, whatever its state. */
        private SimulationDTO.JobInfo job;
        /** The grade shown, or null if no job has a result yet. */
        private GradeInfo result;
    }

    /** A grade in brief, for the cards. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GradeInfo {
        private UUID jobId;
        /** "partial" (a set's games so far) or "complete". */
        private String status;
        private boolean stale;
        /** What changed, when {@code stale}; the first that applies. */
        private StaleReason staleReason;
        /** Replays sent. */
        private int games;
        /** Games graded so far (failed ones included). */
        private int gamesDone;
        /** Over every graded game. */
        private int decisions;
        private int outside;
        private int costly;
        /** Win probability lost, summed (0-1 per decision). */
        private double lost;
        private Instant createdAt;
    }

    /** {@code GET .../grades/replays/{id}} or {@code .../matches/{id}}: one grade in full. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GradeView {
        private Long replayId;
        private Long matchId;
        /** The latest job, whatever its state; null if none. */
        private SimulationDTO.JobInfo job;
        /** The grade shown, or null if no job has a result yet. */
        private GradeInfo info;
        /** The VS Recorder replays the shown grade was of (or the target's, with no grade), in game order. */
        private List<Long> replayIds;
        /** The games graded so far, in game order. */
        private List<GameView> games;
        /** A complete set's summary; null otherwise. */
        private GradeResult.SetSummary set;
        /** The model that graded it. */
        private String model;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GameView {
        /** The VS Recorder replay graded, or null if it's no longer on the team. */
        private Long replayId;
        /** For a failed game: what to show. */
        private String errorMessage;
        private GradeResult.Game grade;
    }

    /** {@code POST /api/teams/{id}/simulation/grades}: grade a replay or a match. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubmitRequest {
        private Long replayId;
        private Long matchId;
        /** The user's Showdown name; only for a mirror, where both sides played the team. */
        @Size(max = 100)
        private String player;
        /** Re-grade even if the latest grade still holds. */
        private boolean force;

        @AssertTrue(message = "Choose a replay or a match to grade.")
        public boolean isOneTarget() {
            return (replayId == null) != (matchId == null);
        }
    }
}
