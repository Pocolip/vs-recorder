package com.yeskatronics.vs_recorder_backend.repositories;

import com.yeskatronics.vs_recorder_backend.entities.SimulationJob;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob.Depth;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob.Kind;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob.Status;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Team-level queries take a {@link Kind}: a team has SIMULATE jobs (the analytics), PLAN
 * jobs (one series per Matchup Planner entry) and GRADE jobs (one series per replay or
 * Bo3 match), followed separately. The poller's queries cover every kind.
 */
@Repository
public interface SimulationJobRepository extends JpaRepository<SimulationJob, UUID> {

    /**
     * Load a job with a row lock held until the transaction ends. Polling and
     * cancelling both take it, so a cancel can't land after the job's clean-up.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from SimulationJob j where j.id = :id")
    Optional<SimulationJob> findByIdForUpdate(@Param("id") UUID id);

    /** The team's job ids of a kind, newest first (page with {@code PageRequest.of(0, 1)} for the latest). */
    @Query("select j.id from SimulationJob j where j.team.id = :teamId and j.kind = :kind order by j.createdAt desc")
    List<UUID> findIdsByTeamNewestFirst(@Param("teamId") Long teamId, @Param("kind") Kind kind, Pageable pageable);

    boolean existsByReconcilePendingTrueAndLastChangedAtAfter(Instant since);

    /** The team's latest job of a kind, whatever its state. */
    Optional<SimulationJob> findFirstByTeamIdAndKindOrderByCreatedAtDesc(Long teamId, Kind kind);

    /** The team's latest job of a kind with a result (partial or complete): what the pages show. */
    Optional<SimulationJob> findFirstByTeamIdAndKindAndResultIsNotNullOrderByCreatedAtDesc(Long teamId, Kind kind);

    Optional<SimulationJob> findFirstByTeamIdAndKindAndStatusOrderByCreatedAtDesc(Long teamId, Kind kind, Status status);

    boolean existsByTeamIdAndKindAndStatusIn(Long teamId, Kind kind, Collection<Status> statuses);

    // ==================== Grades (one series of jobs per replay or match) ====================

    /** Every grade job of the team, newest first, for the replays and matches pages. */
    List<SimulationJob> findByTeamIdAndKindOrderByCreatedAtDesc(Long teamId, Kind kind);

    /** The replay's grade jobs (of that replay alone, not of its match), newest first. */
    List<SimulationJob> findByReplayIdOrderByCreatedAtDesc(Long replayId);

    /** The match's grade jobs, newest first. */
    List<SimulationJob> findByMatchIdOrderByCreatedAtDesc(Long matchId);

    @Query("select j.id from SimulationJob j where j.replay.id = :replayId order by j.createdAt desc")
    List<UUID> findIdsByReplayNewestFirst(@Param("replayId") Long replayId, Pageable pageable);

    @Query("select j.id from SimulationJob j where j.match.id = :matchId order by j.createdAt desc")
    List<UUID> findIdsByMatchNewestFirst(@Param("matchId") Long matchId, Pageable pageable);

    boolean existsByReplayIdAndStatusIn(Long replayId, Collection<Status> statuses);

    boolean existsByMatchIdAndStatusIn(Long matchId, Collection<Status> statuses);

    // ==================== Plans (one series of jobs per Matchup Planner entry) ====================

    /** Every plan job of these entries, newest first. Plan results are small. */
    List<SimulationJob> findByGamePlanTeamIdInOrderByCreatedAtDesc(Collection<Long> gamePlanTeamIds);

    /** The entry's job ids, newest first (page with {@code PageRequest.of(0, 1)} for the latest). */
    @Query("select j.id from SimulationJob j where j.gamePlanTeam.id = :entryId order by j.createdAt desc")
    List<UUID> findIdsByGamePlanTeamNewestFirst(@Param("entryId") Long gamePlanTeamId, Pageable pageable);

    boolean existsByGamePlanTeamIdAndStatusIn(Long gamePlanTeamId, Collection<Status> statuses);

    Optional<SimulationJob> findFirstByGamePlanTeamIdAndStatusOrderByCreatedAtDesc(Long gamePlanTeamId, Status status);

    /**
     * Models of a regulation's complete jobs, latest first (page with {@code PageRequest.of(0, 1)}):
     * the model the engine runs for it now, as far as we know. Jobs that don't record their
     * regulation count as {@code legacy}.
     */
    @Query("""
            select j.model from SimulationJob j
            where j.status = :status and j.model is not null and coalesce(j.regulation, :legacy) = :regulation
            order by j.lastChangedAt desc""")
    List<String> findLatestModels(@Param("status") Status status, @Param("regulation") String regulation,
                                  @Param("legacy") String legacy, Pageable pageable);

    /** As {@link #findLatestModels}, for pools: the meta teams the engine plays for the regulation now. */
    @Query("""
            select j.poolSnapshot from SimulationJob j
            where j.status = :status and j.poolSnapshot is not null and coalesce(j.regulation, :legacy) = :regulation
            order by j.lastChangedAt desc""")
    List<String> findLatestPools(@Param("status") Status status, @Param("regulation") String regulation,
                                 @Param("legacy") String legacy, Pageable pageable);

    // ==================== The queue (wait estimates) ====================

    /** An unfinished job's place in the queue, without its result. */
    interface QueuedJob {
        UUID getId();
        Kind getKind();
        Depth getDepth();
        /** GRADE only: the replays sent. */
        Integer getGradeGames();
        Instant getCreatedAt();
        Instant getStartedAt();
        boolean isCancelRequested();
    }

    /** Every unfinished job, oldest first: the order the worker takes them in. */
    List<QueuedJob> findByStatusInOrderByCreatedAtAsc(Collection<Status> statuses);

    /** When a finished job ran, without its result. */
    interface RunTime {
        Instant getStartedAt();
        Instant getFinishedAt();
        /** GRADE only: the replays it graded. */
        Integer getGradeGames();
    }

    /** Recent complete runs of a simulation depth that were seen start (page for how many). */
    List<RunTime> findByKindAndDepthAndStatusAndStartedAtNotNullAndFinishedAtNotNullOrderByFinishedAtDesc(
            Kind kind, Depth depth, Status status, Pageable pageable);

    /** Recent complete runs of a kind that were seen start (page for how many). */
    List<RunTime> findByKindAndStatusAndStartedAtNotNullAndFinishedAtNotNullOrderByFinishedAtDesc(
            Kind kind, Status status, Pageable pageable);

    /** A job a worker ran finished since then, so the worker may still be up. */
    boolean existsByStartedAtNotNullAndFinishedAtAfter(Instant since);

    // ==================== The poller ====================

    boolean existsByStatusIn(Collection<Status> statuses);

    @Query("select j.id from SimulationJob j where j.status in :statuses")
    List<UUID> findIdsByStatusIn(@Param("statuses") Collection<Status> statuses);

    @Query("select j.id from SimulationJob j where j.cleanupPending = true")
    List<UUID> findIdsByCleanupPendingTrue();

    @Query("select j.id from SimulationJob j where j.reconcilePending = true")
    List<UUID> findIdsByReconcilePendingTrue();

    /**
     * For a user's own daily cap, which is per kind: their jobs since then, except those
     * that failed for a reason other than their input (the engine's fault, a timeout, an
     * unreachable queue). A FAILED job with no error code counts, to be safe.
     */
    @Query("select count(j) from SimulationJob j where j.requestedBy = :requestedBy and j.kind = :kind"
            + " and j.createdAt > :since"
            + " and (j.status <> :failed or j.errorCode is null or j.errorCode in :inputErrors)")
    long countChargedToUser(@Param("requestedBy") Long requestedBy, @Param("kind") Kind kind,
                            @Param("since") Instant since, @Param("failed") Status failed,
                            @Param("inputErrors") Collection<String> inputErrors);

    /** Jobs of a kind submitted by anyone since then: the global daily caps. */
    long countByKindAndCreatedAtAfter(Kind kind, Instant since);

    /**
     * Finished jobs of deleted teams (or, for plans, deleted entries; for grades, deleted
     * replays or matches) created before {@code before}, once Redis is clean. Recent ones
     * stay: the daily caps count them.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from SimulationJob j where (j.team is null or (j.kind = :plan and j.gamePlanTeam is null)"
            + " or (j.kind = :grade and j.replay is null and j.match is null))"
            + " and j.cleanupPending = false and j.reconcilePending = false"
            + " and j.status not in :unfinished and j.createdAt < :before")
    int deleteOrphaned(@Param("unfinished") Collection<Status> unfinished, @Param("plan") Kind plan,
                       @Param("grade") Kind grade, @Param("before") Instant before);
}
