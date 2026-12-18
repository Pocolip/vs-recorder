package com.yeskatronics.vs_recorder_backend.engine;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * Settings for matchup engine jobs (the "Simulated" analytics, plans and replay grades).
 *
 * Values come from the environment in production (see docker-compose.prod.yml);
 * the defaults in application.properties keep the feature off.
 *
 * @param enabled           master switch (ENGINE_JOBS_ENABLED). Off: no Redis, no EC2, no poller.
 * @param redisUrl          redis:// or rediss:// URL of the job queue (REDIS_URL)
 * @param queuePrefix       key prefix shared with the engine's worker
 * @param workerInstanceIds EC2 instance IDs of the engine's workers; the first is started
 * @param awsRegion         region of the workers
 * @param allowedUsers      usernames allowed to run jobs (exact match, as usernames are); empty means
 *                          nobody, and {@code *} means every signed-in user (who owns the team)
 * @param dailyCap          simulations (Simulated analytics) a user may submit per UTC day
 * @param planDailyCap      Matchup Planner plans a user may submit per UTC day, one per entry.
 *                          Separate because plans are cheap and come in batches.
 * @param globalDailyCap    simulations everyone together may submit per UTC day; 0 for no limit.
 *                          Bounds what a day can cost once the feature is open to everyone.
 * @param globalPlanDailyCap the same for Matchup Planner plans; 0 for no limit
 * @param gradeDailyCap     replay grades a user may submit per UTC day; a Bo3 set counts as one
 * @param globalGradeDailyCap the same for everyone together; 0 for no limit
 * @param staleTimeout      a job the worker has claimed that shows no change in status or progress
 *                          for this long is failed
 * @param queuedTimeout     a job still waiting for the worker is failed after this long without
 *                          change. Longer than {@code staleTimeout}: one worker runs jobs one at a
 *                          time, and its Spot instance can be unavailable for hours, so a long wait
 *                          isn't a sign the job is stuck. It still ends, so a lost queue message
 *                          can't keep the worker starting forever.
 */
@ConfigurationProperties(prefix = "engine")
public record EngineProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("redis://localhost:6379/0") String redisUrl,
        @DefaultValue("vsr") String queuePrefix,
        @DefaultValue List<String> workerInstanceIds,
        @DefaultValue("us-east-1") String awsRegion,
        @DefaultValue List<String> allowedUsers,
        @DefaultValue("3") int dailyCap,
        @DefaultValue("20") int planDailyCap,
        @DefaultValue("0") int globalDailyCap,
        @DefaultValue("0") int globalPlanDailyCap,
        @DefaultValue("10") int gradeDailyCap,
        @DefaultValue("0") int globalGradeDailyCap,
        @DefaultValue("PT3H") Duration staleTimeout,
        @DefaultValue("PT24H") Duration queuedTimeout
) {

    /** The allowlist is {@code *}: every signed-in user may run jobs on teams they own. */
    public static final String EVERYONE = "*";

    public boolean openToAll() {
        return allowedUsers != null && allowedUsers.stream().map(String::trim).anyMatch(EVERYONE::equals);
    }

    public boolean isAllowed(String username) {
        if (username == null || username.isBlank() || allowedUsers == null) {
            return false;
        }
        if (openToAll()) {
            return true;
        }
        return allowedUsers.stream()
                .map(String::trim)
                .anyMatch(u -> !u.isEmpty() && u.equals(username));
    }
}
