package com.yeskatronics.vs_recorder_backend.services;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yeskatronics.vs_recorder_backend.dto.GradeDTO;
import com.yeskatronics.vs_recorder_backend.dto.GradeResult;
import com.yeskatronics.vs_recorder_backend.dto.PokepasteDTO;
import com.yeskatronics.vs_recorder_backend.engine.EngineProperties;
import com.yeskatronics.vs_recorder_backend.engine.WorkerStarter;
import com.yeskatronics.vs_recorder_backend.entities.Match;
import com.yeskatronics.vs_recorder_backend.entities.Replay;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob.Kind;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob.Status;
import com.yeskatronics.vs_recorder_backend.entities.Team;
import com.yeskatronics.vs_recorder_backend.exceptions.RateLimitExceededException;
import com.yeskatronics.vs_recorder_backend.exceptions.SimulationConflictException;
import com.yeskatronics.vs_recorder_backend.exceptions.SimulationUnavailableException;
import com.yeskatronics.vs_recorder_backend.exceptions.TeamAccessDeniedException;
import com.yeskatronics.vs_recorder_backend.repositories.MatchRepository;
import com.yeskatronics.vs_recorder_backend.repositories.ReplayRepository;
import com.yeskatronics.vs_recorder_backend.repositories.ReplayRepository.ReplayPlace;
import com.yeskatronics.vs_recorder_backend.repositories.SimulationJobRepository;
import com.yeskatronics.vs_recorder_backend.repositories.UserRepository;
import com.yeskatronics.vs_recorder_backend.services.TeamAccessService.TeamAccess;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Replay grading: the engine scores each of the user's decisions in a replay, or in each
 * replay of a Bo3 set, against its own mix of choices.
 *
 * A grade is a GRADE {@link SimulationJob} of one replay ({@code replay}) or one match
 * ({@code match}), so each has its own series of jobs. Polling, clean-up and
 * reconciliation are {@link SimulationService}'s, shared with every kind of job.
 *
 * Only replays with open team sheets ({@code |showteam|} in the log) can be graded: the
 * engine needs the opponent's sheet.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class GradeService {

    static final String NO_TEAM_PASTE = "Your team needs a paste to grade replays.";
    static final String UNSUPPORTED_REPLAY_REGULATION =
            "Grading only supports VGC 2026 Regulation M-C and M-D replays for now.";
    static final String MIXED_REGULATIONS = "This set's replays are of different regulations.";
    static final String TARGET_CHANGED = "grade_target_changed";

    private final SimulationJobRepository jobRepository;
    private final UserRepository userRepository;
    private final TeamAccessService teamAccessService;
    private final ReplayRepository replayRepository;
    private final MatchRepository matchRepository;
    private final PokepasteService pokepasteService;
    private final PasteNormalizer pasteNormalizer;
    private final SimulationService simulationService;
    private final EngineQueueEstimator queueEstimator;
    private final EngineProperties properties;
    private final ObjectProvider<WorkerStarter> workerStarterProvider;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactions;

    /** What's graded: one replay, or one match's replays. Exactly one id is set. */
    public record Target(Long replayId, Long matchId) {
        public Target {
            if ((replayId == null) == (matchId == null)) {
                throw new IllegalArgumentException("Choose a replay or a match to grade.");
            }
        }

        public static Target replay(Long id) {
            return new Target(id, null);
        }

        public static Target match(Long id) {
            return new Target(null, id);
        }

        boolean isMatch() {
            return matchId != null;
        }
    }

    // ==================== Submit ====================

    /**
     * Grade the target's replays with the team's current paste.
     *
     * As for simulations, network calls stay outside transactions: the paste is fetched
     * first, the job committed, and only then pushed. Callers must not wrap this in a
     * transaction.
     *
     * @param player the user's Showdown name, only needed for a mirror
     * @param force  re-grade even if the latest grade still holds
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    public GradeDTO.GradeView submit(Long teamId, Long userId, String username, Target target,
                                     String player, boolean force) {
        simulationService.requireEnabled();
        String playerName = player == null || player.isBlank() ? null : player.trim();

        // Fail fast, before fetching the paste.
        Submission submission = transactions.execute(tx -> {
            Team team = teamAccessService.requireOwner(teamId, userId).getTeam();
            if (!properties.isAllowed(username)) {
                throw new TeamAccessDeniedException("Simulations aren't available for this account yet");
            }
            if (team.getPokepaste() == null || team.getPokepaste().isBlank()) {
                throw new IllegalArgumentException(NO_TEAM_PASTE);
            }
            List<Replay> replays = replaysOf(teamId, target);
            List<JsonNode> logs = new ArrayList<>();
            for (Replay replay : replays) {
                JsonNode log = readLog(replay);
                if (!hasOpenTeamSheets(log)) {
                    throw new IllegalArgumentException(replays.size() > 1
                            ? "Every game of the set needs open team sheets to be graded."
                            : SimulationService.NO_TEAM_SHEET);
                }
                logs.add(log);
            }
            String regulation = regulationOf(logs, team);
            return new Submission(team.getPokepaste(), regulation, ids(replays), logs);
        });

        PokepasteDTO.PasteData paste = pokepasteService.fetchPasteData(submission.pasteUrl());
        if (paste.getRawText() == null || paste.getRawText().isBlank()) {
            throw new IllegalArgumentException("Couldn't read the team's paste.");
        }
        PasteNormalizer.Result cleaned = pasteNormalizer.normalize(paste.getRawText());
        String pasteText = cleaned.text();
        String pasteSha256 = SimulationService.sha256(pasteText);
        String pasteNotes = cleaned.notes().isEmpty() ? null : String.join("\n", cleaned.notes());

        UUID jobId = transactions.execute(tx -> {
            // One submit at a time per user, so the checks below can't race.
            userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new TeamAccessDeniedException("User not found"));
            Team team = teamAccessService.requireOwner(teamId, userId).getTeam();
            if (!Objects.equals(team.getPokepaste(), submission.pasteUrl())) {
                throw new SimulationConflictException(PlanSimulationService.TEAM_CHANGED,
                        "Your team's paste changed while submitting. Please try again.");
            }
            List<Replay> replays = replaysOf(teamId, target);
            if (!ids(replays).equals(submission.replayIds())) {
                throw new SimulationConflictException(TARGET_CHANGED,
                        "This set's replays changed while submitting. Please try again.");
            }
            if (target.isMatch()
                    ? jobRepository.existsByMatchIdAndStatusIn(target.matchId(), SimulationJob.UNFINISHED)
                    : jobRepository.existsByReplayIdAndStatusIn(target.replayId(), SimulationJob.UNFINISHED)) {
                throw new SimulationConflictException(SimulationConflictException.UNFINISHED,
                        target.isMatch() ? "This set is already being graded." : "This replay is already being graded.");
            }
            if (!force && isUpToDate(jobsOf(target), submission, pasteSha256)) {
                throw new SimulationConflictException(SimulationConflictException.UNCHANGED,
                        "Nothing has changed since the last grade.");
            }
            SimulationService.RunsLeft runs = simulationService.runsLeft(userId, Kind.GRADE);
            if (runs.left() == 0) {
                throw new RateLimitExceededException(runs.reason());
            }

            SimulationJob job = new SimulationJob();
            job.setId(UUID.randomUUID());
            job.setKind(Kind.GRADE);
            job.setTeam(team);
            if (target.isMatch()) {
                job.setMatch(matchRepository.getReferenceById(target.matchId()));
            } else {
                job.setReplay(replays.get(0));
            }
            job.setRequestedBy(userId);
            job.setPasteUrl(submission.pasteUrl());
            job.setPasteSha256(pasteSha256);
            job.setPasteNotes(pasteNotes);
            job.setRegulation(submission.regulation());
            job.setGradedReplayIds(joinIds(submission.replayIds()));
            job.setGradeGames(submission.replayIds().size());
            job.setPlayer(playerName);
            job.setStatus(Status.QUEUED);
            job.setLastChangedAt(Instant.now());
            return jobRepository.saveAndFlush(job).getId();
        });

        try {
            simulationService.queue().submit(jobJson(jobId, submission, pasteText, playerName));
        } catch (RuntimeException e) {
            simulationService.recordQueueFailure(jobId, e);
            throw new SimulationUnavailableException(SimulationService.QUEUE_UNAVAILABLE, e);
        }
        log.info("Submitted grade job {} of {} replay(s) for team {}", jobId, submission.replayIds().size(), teamId);
        workerStarterProvider.ifAvailable(WorkerStarter::start);

        return transactions.execute(tx -> getGrade(teamId, userId, target));
    }

    private record Submission(String pasteUrl, String regulation, List<Long> replayIds, List<JsonNode> logs) {}

    /** The target's latest complete grade used this paste, these replays and regulation, and the current model. */
    private boolean isUpToDate(List<SimulationJob> jobs, Submission submission, String pasteSha256) {
        String currentModel = simulationService.currentModel(submission.regulation());
        return jobs.stream()
                .filter(job -> job.getStatus() == Status.COMPLETE)
                .findFirst()
                .filter(latest -> submission.regulation().equals(SimulationService.regulationOf(latest)))
                .filter(latest -> pasteSha256.equals(latest.getPasteSha256()))
                .filter(latest -> joinIds(submission.replayIds()).equals(latest.getGradedReplayIds()))
                .filter(latest -> !isNewerModel(currentModel, latest))
                .isPresent();
    }

    private String jobJson(UUID jobId, Submission submission, String teamPaste, String player) {
        ObjectNode job = objectMapper.createObjectNode();
        job.put("schema_version", 1);
        job.put("job_id", jobId.toString());
        job.put("kind", "grade");
        job.put("regulation", submission.regulation());
        job.put("team_paste", teamPaste);
        // Each replay's stored Showdown JSON, as an object, in game order.
        job.putArray("replays").addAll(submission.logs());
        if (player != null) {
            job.put("player", player);
        }
        try {
            return objectMapper.writeValueAsString(job);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Couldn't serialize grade job", e);
        }
    }

    private JsonNode readLog(Replay replay) {
        try {
            JsonNode log = objectMapper.readTree(replay.getBattleLog());
            if (log == null || !log.isObject()) {
                throw new IllegalArgumentException(SimulationService.CANT_BE_GRADED);
            }
            return log;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(SimulationService.CANT_BE_GRADED);
        }
    }

    /** The engine needs both sides' sheets, which Bo3 games and open team sheet formats show. */
    static boolean hasOpenTeamSheets(JsonNode log) {
        return log.path("log").asText("").contains("|showteam|");
    }

    /**
     * The regulation the replays were played in, from their format ({@code formatid} starts
     * with the engine's regulation ID, e.g. {@code gen9championsvgc2026regmcbo3}), so a
     * team's older replays can still be graded after it moves on. A replay with no format
     * is taken to be of the team's regulation.
     */
    static String regulationOf(List<JsonNode> logs, Team team) {
        Set<String> regulations = new HashSet<>();
        for (JsonNode log : logs) {
            String format = log.path("formatid").asText("");
            if (format.isBlank()) {
                regulations.add(SimulationService.engineRegulation(team)
                        .orElseThrow(() -> new IllegalArgumentException(UNSUPPORTED_REPLAY_REGULATION)));
                continue;
            }
            regulations.add(SimulationService.ENGINE_REGULATIONS.values().stream()
                    .filter(format::startsWith)
                    .max(Comparator.comparingInt(String::length))
                    .orElseThrow(() -> new IllegalArgumentException(UNSUPPORTED_REPLAY_REGULATION)));
        }
        if (regulations.size() != 1) {
            throw new IllegalArgumentException(MIXED_REGULATIONS);
        }
        return regulations.iterator().next();
    }

    // ==================== Status, grades and cancel ====================

    /** Every replay's and match's grade in brief, for the cards. */
    public GradeDTO.StatusResponse getStatus(Long teamId, Long userId, String username) {
        TeamAccess access = teamAccessService.resolve(teamId, userId);
        if (!properties.enabled()) {
            return GradeDTO.StatusResponse.builder().enabled(false).replays(List.of()).matches(List.of()).build();
        }
        Team team = access.getTeam();
        List<SimulationJob> jobs = jobRepository.findByTeamIdAndKindOrderByCreatedAtDesc(team.getId(), Kind.GRADE);
        Map<Long, List<SimulationJob>> byReplay = new LinkedHashMap<>();
        Map<Long, List<SimulationJob>> byMatch = new LinkedHashMap<>();
        for (SimulationJob job : jobs) {
            if (job.getReplay() != null) {
                byReplay.computeIfAbsent(job.getReplay().getId(), k -> new ArrayList<>()).add(job);
            } else if (job.getMatch() != null) {
                byMatch.computeIfAbsent(job.getMatch().getId(), k -> new ArrayList<>()).add(job);
            }
        }
        Places places = places(team.getId());
        Function<String, String> currentModel = memoizedModels();
        EngineQueueEstimator.Snapshot queue = queueEstimator.snapshot(Instant.now());

        boolean canRun = false;
        String blockedReason = null;
        Integer runsLeftToday = null;
        if (access.isOwner() && properties.isAllowed(username)) {
            SimulationService.RunsLeft runs = simulationService.runsLeft(userId, Kind.GRADE);
            runsLeftToday = (int) runs.left();
            if (team.getPokepaste() == null || team.getPokepaste().isBlank()) {
                blockedReason = NO_TEAM_PASTE;
            } else if (runsLeftToday == 0) {
                blockedReason = runs.reason();
            } else {
                canRun = true;
            }
        }

        List<GradeDTO.TargetStatus> replays = byReplay.entrySet().stream()
                .map(e -> targetStatus(team, Target.replay(e.getKey()), e.getValue(), places, currentModel, queue))
                .toList();
        List<GradeDTO.TargetStatus> matches = byMatch.entrySet().stream()
                .map(e -> targetStatus(team, Target.match(e.getKey()), e.getValue(), places, currentModel, queue))
                .toList();

        return GradeDTO.StatusResponse.builder()
                .enabled(true)
                .canRun(canRun)
                .runBlockedReason(blockedReason)
                .runsLeftToday(runsLeftToday)
                .openToAll(properties.openToAll())
                .replays(replays)
                .matches(matches)
                .queue(queue.forNewJob())
                .build();
    }

    private GradeDTO.TargetStatus targetStatus(Team team, Target target, List<SimulationJob> jobs, Places places,
                                               Function<String, String> currentModel,
                                               EngineQueueEstimator.Snapshot queue) {
        Optional<SimulationJob> shown = shownJob(jobs, job -> staleReason(team, job, places, currentModel));
        return GradeDTO.TargetStatus.builder()
                .replayId(target.replayId())
                .matchId(target.matchId())
                .job(SimulationService.toJobInfo(jobs.get(0), queue))
                .result(shown.map(job -> toInfo(job, parse(job), staleReason(team, job, places, currentModel)))
                        .orElse(null))
                .build();
    }

    /** One replay's or match's grade in full, for the popup. */
    public GradeDTO.GradeView getGrade(Long teamId, Long userId, Target target) {
        TeamAccess access = teamAccessService.resolve(teamId, userId);
        Team team = access.getTeam();
        // Checks the target is the team's.
        List<Replay> current = replaysOf(teamId, target);
        if (!properties.enabled()) {
            return GradeDTO.GradeView.builder().replayId(target.replayId()).matchId(target.matchId())
                    .replayIds(ids(current)).games(List.of()).build();
        }
        List<SimulationJob> jobs = jobsOf(target);
        Places places = places(teamId);
        Function<String, String> currentModel = memoizedModels();
        EngineQueueEstimator.Snapshot queue = queueEstimator.snapshot(Instant.now());
        Optional<SimulationJob> shown = shownJob(jobs, job -> staleReason(team, job, places, currentModel));

        GradeDTO.GradeView.GradeViewBuilder view = GradeDTO.GradeView.builder()
                .replayId(target.replayId())
                .matchId(target.matchId())
                .job(jobs.isEmpty() ? null : SimulationService.toJobInfo(jobs.get(0), queue))
                .replayIds(ids(current))
                .games(List.of());
        shown.ifPresent(job -> {
            GradeResult result = parse(job);
            List<Long> sent = splitIds(job.getGradedReplayIds());
            List<GradeDTO.GameView> games = new ArrayList<>();
            for (int i = 0; i < result.getGames().size(); i++) {
                GradeResult.Game game = result.getGames().get(i);
                // Games come in the order the replays were sent.
                Long replayId = i < sent.size() && places.exists(sent.get(i)) ? sent.get(i) : null;
                String error = GradeResult.GAME_FAILED.equals(game.getStatus())
                        ? SimulationService.gradeErrorMessage(game.getError() != null ? game.getError().getCode() : null)
                                .orElse(SimulationService.CANT_BE_GRADED)
                        : null;
                games.add(GradeDTO.GameView.builder().replayId(replayId).errorMessage(error).grade(game).build());
            }
            view.info(toInfo(job, result, staleReason(team, job, places, currentModel)))
                    .replayIds(sent)
                    .games(games)
                    .set(result.getSet())
                    .model(job.getModel() != null ? job.getModel()
                            : result.getProvenance() != null ? result.getProvenance().getModel() : null);
        });
        return view.build();
    }

    /**
     * Ask the engine to stop the target's unfinished grade. It stays unfinished until the
     * engine confirms. Takes the job's row lock, like polling.
     */
    @Transactional
    public GradeDTO.GradeView cancel(Long teamId, Long userId, Target target) {
        simulationService.requireEnabled();
        teamAccessService.requireOwner(teamId, userId);
        replaysOf(teamId, target);
        (target.isMatch()
                ? jobRepository.findIdsByMatchNewestFirst(target.matchId(), PageRequest.of(0, 1))
                : jobRepository.findIdsByReplayNewestFirst(target.replayId(), PageRequest.of(0, 1)))
                .stream().findFirst()
                .flatMap(jobRepository::findByIdForUpdate)
                .filter(SimulationJob::isUnfinished)
                .filter(job -> !job.isCancelRequested())
                .ifPresent(job -> {
                    simulationService.queue().cancel(job.getId().toString());
                    job.setCancelRequested(true);
                    log.info("Requested cancellation of grade job {}", job.getId());
                });
        return getGrade(teamId, userId, target);
    }

    /**
     * The grade shown: the latest complete one while it still holds, otherwise the latest
     * with any result (a set's games so far, or a complete one now stale). A re-grade
     * that hasn't finished, or stopped early, never hides a complete grade that holds.
     *
     * @param jobs the target's jobs, newest first
     */
    static Optional<SimulationJob> shownJob(List<SimulationJob> jobs,
                                            Function<SimulationJob, GradeDTO.StaleReason> staleReason) {
        return jobs.stream()
                .filter(job -> job.getStatus() == Status.COMPLETE && job.getResult() != null)
                .findFirst()
                .filter(job -> staleReason.apply(job) == null)
                .or(() -> jobs.stream().filter(job -> job.getResult() != null).findFirst());
    }

    /**
     * A grade may no longer hold when the team's paste changed (its spreads may have), a
     * set's replays are now others, or the engine runs a newer model. A replay itself never
     * changes, and the regulation is the replay's own.
     */
    private GradeDTO.StaleReason staleReason(Team team, SimulationJob job, Places places,
                                             Function<String, String> currentModel) {
        if (!Objects.equals(team.getPokepaste(), job.getPasteUrl())) {
            return GradeDTO.StaleReason.TEAM;
        }
        if (job.getMatch() != null
                && !joinIds(places.ofMatch(job.getMatch().getId())).equals(job.getGradedReplayIds())) {
            return GradeDTO.StaleReason.REPLAYS;
        }
        if (job.getStatus() == Status.COMPLETE
                && isNewerModel(currentModel.apply(SimulationService.regulationOf(job)), job)) {
            return GradeDTO.StaleReason.MODEL;
        }
        return null;
    }

    private static boolean isNewerModel(String currentModel, SimulationJob job) {
        return currentModel != null && job.getModel() != null && !currentModel.equals(job.getModel());
    }

    private GradeDTO.GradeInfo toInfo(SimulationJob job, GradeResult result, GradeDTO.StaleReason staleReason) {
        int decisions = 0;
        int outside = 0;
        int costly = 0;
        double lost = 0;
        for (GradeResult.Game game : result.getGames()) {
            GradeResult.Summary summary = game.getSummary();
            if (summary == null) {
                continue;
            }
            decisions += orZero(summary.getDecisions());
            outside += orZero(summary.getOutside());
            costly += orZero(summary.getCostly());
            lost += summary.getLost() == null ? 0 : summary.getLost();
        }
        int games = job.getGradeGames() != null ? job.getGradeGames() : result.getGames().size();
        return GradeDTO.GradeInfo.builder()
                .jobId(job.getId())
                .status(result.getStatus())
                .stale(staleReason != null)
                .staleReason(staleReason)
                .games(games)
                .gamesDone(result.getGames().size())
                .decisions(decisions)
                .outside(outside)
                .costly(costly)
                .lost(lost)
                .createdAt(job.getUpdatedAt())
                .build();
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    private GradeResult parse(SimulationJob job) {
        try {
            return objectMapper.readValue(job.getResult(), GradeResult.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored result of grade job " + job.getId() + " is unreadable", e);
        }
    }

    // ==================== Helpers ====================

    private List<SimulationJob> jobsOf(Target target) {
        return target.isMatch()
                ? jobRepository.findByMatchIdOrderByCreatedAtDesc(target.matchId())
                : jobRepository.findByReplayIdOrderByCreatedAtDesc(target.replayId());
    }

    /** The target's replays in game order; it must be the team's. */
    private List<Replay> replaysOf(Long teamId, Target target) {
        if (target.isMatch()) {
            Match match = matchRepository.findByIdAndTeamId(target.matchId(), teamId)
                    .orElseThrow(() -> new IllegalArgumentException("Match not found in this team"));
            List<Replay> replays = replayRepository.findByMatchId(match.getId()).stream()
                    .sorted(GAME_ORDER)
                    .toList();
            if (replays.isEmpty()) {
                throw new IllegalArgumentException("This match has no replays to grade.");
            }
            return replays;
        }
        Replay replay = replayRepository.findById(target.replayId())
                .filter(r -> r.getTeam() != null && teamId.equals(r.getTeam().getId()))
                .orElseThrow(() -> new IllegalArgumentException("Replay not found in this team"));
        return List.of(replay);
    }

    /** A set's games in order: by game number (unnumbered last), then as added. */
    private static final Comparator<Replay> GAME_ORDER = Comparator
            .comparing(Replay::getGameNumber, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Replay::getId);

    private static List<Long> ids(List<Replay> replays) {
        return replays.stream().map(Replay::getId).toList();
    }

    static String joinIds(List<Long> ids) {
        return ids.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    static List<Long> splitIds(String ids) {
        if (ids == null || ids.isBlank()) {
            return List.of();
        }
        return Arrays.stream(ids.split(",")).map(String::trim).map(Long::valueOf).toList();
    }

    /** Which replays the team has, and each match's in game order, without loading battle logs. */
    private record Places(Set<Long> replayIds, Map<Long, List<Long>> byMatch) {
        boolean exists(Long replayId) {
            return replayIds.contains(replayId);
        }

        List<Long> ofMatch(Long matchId) {
            return byMatch.getOrDefault(matchId, List.of());
        }
    }

    private Places places(Long teamId) {
        List<ReplayPlace> places = replayRepository.findPlacesByTeamId(teamId);
        Comparator<ReplayPlace> order = Comparator
                .comparing(ReplayPlace::getGameNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(ReplayPlace::getId);
        Map<Long, List<Long>> byMatch = places.stream()
                .filter(place -> place.getMatchId() != null)
                .sorted(order)
                .collect(Collectors.groupingBy(ReplayPlace::getMatchId,
                        Collectors.mapping(ReplayPlace::getId, Collectors.toList())));
        Set<Long> ids = places.stream().map(ReplayPlace::getId).collect(Collectors.toSet());
        return new Places(ids, byMatch);
    }

    private Function<String, String> memoizedModels() {
        Map<String, String> models = new HashMap<>();
        return regulation -> models.computeIfAbsent(regulation, simulationService::currentModel);
    }
}
