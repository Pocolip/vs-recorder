package com.yeskatronics.vs_recorder_backend.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yeskatronics.vs_recorder_backend.dto.GradeDTO;
import com.yeskatronics.vs_recorder_backend.dto.PokepasteDTO;
import com.yeskatronics.vs_recorder_backend.entities.Match;
import com.yeskatronics.vs_recorder_backend.entities.Replay;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob;
import com.yeskatronics.vs_recorder_backend.entities.SimulationJob.Kind;
import com.yeskatronics.vs_recorder_backend.entities.Team;
import com.yeskatronics.vs_recorder_backend.entities.TeamCollaborator;
import com.yeskatronics.vs_recorder_backend.entities.User;
import com.yeskatronics.vs_recorder_backend.exceptions.RateLimitExceededException;
import com.yeskatronics.vs_recorder_backend.exceptions.SimulationConflictException;
import com.yeskatronics.vs_recorder_backend.exceptions.TeamAccessDeniedException;
import com.yeskatronics.vs_recorder_backend.repositories.MatchRepository;
import com.yeskatronics.vs_recorder_backend.repositories.ReplayRepository;
import com.yeskatronics.vs_recorder_backend.repositories.SimulationJobRepository;
import com.yeskatronics.vs_recorder_backend.repositories.TeamCollaboratorRepository;
import com.yeskatronics.vs_recorder_backend.repositories.TeamRepository;
import com.yeskatronics.vs_recorder_backend.repositories.UserRepository;
import com.yeskatronics.vs_recorder_backend.services.GradeService;
import com.yeskatronics.vs_recorder_backend.services.GradeService.Target;
import com.yeskatronics.vs_recorder_backend.services.PokepasteService;
import com.yeskatronics.vs_recorder_backend.services.ReplayService;
import com.yeskatronics.vs_recorder_backend.services.SimulationService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Replay grading end to end, with the queue, the worker and the paste fetch mocked: a
 * replay's or a set's submit, then the poller through each game's partial and the
 * complete result.
 */
@SpringBootTest(properties = {
        "engine.enabled=true",
        "engine.allowed-users=grade-owner, grade-collab",
        "engine.grade-daily-cap=4",
        "engine.poll-initial-delay=PT24H"
})
@Transactional
class GradeFlowTest {

    private static final String TEAM_URL = "https://pokepast.es/grade1";
    private static final String TEAM_PASTE = "Whimsicott @ Focus Sash\nAbility: Prankster\n- Moonblast\n";
    private static final String FORMAT = "gen9championsvgc2026regmcbo3";

    private static String completeJson;
    private static ObjectMapper mapper = new ObjectMapper();

    @MockitoBean private EngineQueue queue;
    @MockitoBean private WorkerStarter workerStarter;
    @MockitoBean private PokepasteService pokepasteService;

    @Autowired private GradeService gradeService;
    @Autowired private SimulationService simulationService;
    @Autowired private ReplayService replayService;
    @Autowired private SimulationPoller poller;
    @Autowired private SimulationJobRepository jobRepository;
    @Autowired private TeamRepository teamRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private TeamCollaboratorRepository collaboratorRepository;
    @Autowired private MatchRepository matchRepository;
    @Autowired private ReplayRepository replayRepository;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager entityManager;

    private User owner;
    private User collaborator;
    private Team team;
    private Match match;
    private Replay game1;
    private Replay game2;
    private Replay game3;
    private Replay single;
    private Replay ladder;

    @BeforeAll
    static void loadFixture() throws Exception {
        try (InputStream in = GradeFlowTest.class.getResourceAsStream(GradeResultContractTest.FIXTURE)) {
            completeJson = new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @BeforeEach
    void setUp() {
        owner = saveUser("grade-owner");
        collaborator = saveUser("grade-collab");

        team = new Team();
        team.setUser(owner);
        team.setName("Sun");
        team.setPokepaste(TEAM_URL);
        team.setRegulation("VGC 2026 Regulation M-C");
        team = teamRepository.save(team);

        TeamCollaborator membership = new TeamCollaborator();
        membership.setTeam(team);
        membership.setUser(collaborator);
        membership.setInviteEmail(collaborator.getEmail());
        membership.setStatus(TeamCollaborator.Status.ACCEPTED);
        membership.setInviteExpiresAt(LocalDateTime.now().plusDays(7));
        collaboratorRepository.save(membership);

        match = new Match();
        match.setTeam(team);
        match.setOpponent("opponent");
        match = matchRepository.save(match);
        // Saved out of order: the set is sent by game number.
        game3 = saveReplay("g3", FORMAT, true, match, 3);
        game1 = saveReplay("g1", FORMAT, true, match, 1);
        game2 = saveReplay("g2", FORMAT, true, match, 2);
        single = saveReplay("single", FORMAT, true, null, null);
        ladder = saveReplay("ladder", "gen9championsvgc2026regmc", false, null, null);

        PokepasteDTO.PasteData paste = new PokepasteDTO.PasteData();
        paste.setRawText(TEAM_PASTE);
        when(pokepasteService.fetchPasteData(TEAM_URL)).thenReturn(paste);
    }

    // ==================== Submit ====================

    @Test
    void aSetIsSentAsItsReplaysLogsInGameOrder() throws Exception {
        GradeDTO.GradeView view = grade(Target.match(match.getId()));

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(queue).submit(json.capture());
        verify(workerStarter).start();
        JsonNode job = objectMapper.readTree(json.getValue());
        assertEquals(Set.of("schema_version", "job_id", "kind", "regulation", "team_paste", "replays"), fieldNames(job));
        assertEquals(1, job.get("schema_version").asInt());
        assertEquals("grade", job.get("kind").asText());
        assertEquals("gen9championsvgc2026regmc", job.get("regulation").asText());
        assertEquals(TEAM_PASTE, job.get("team_paste").asText());
        ArrayNode replays = (ArrayNode) job.get("replays");
        assertEquals(3, replays.size());
        assertTrue(replays.get(0).isObject(), "a replay is its log's JSON, not a string");
        assertEquals(List.of("g1", "g2", "g3"),
                List.of(replays.get(0).get("id").asText(), replays.get(1).get("id").asText(), replays.get(2).get("id").asText()));
        assertTrue(replays.get(0).get("log").asText().contains("|showteam|"));

        assertEquals("QUEUED", view.getJob().getStatus());
        assertNull(view.getInfo());
        assertEquals(List.of(game1.getId(), game2.getId(), game3.getId()), view.getReplayIds());

        SimulationJob saved = jobRepository.findById(view.getJob().getId()).orElseThrow();
        assertEquals(Kind.GRADE, saved.getKind());
        assertEquals(match.getId(), saved.getMatch().getId());
        assertNull(saved.getReplay());
        assertEquals(3, saved.getGradeGames());
        assertEquals(game1.getId() + "," + game2.getId() + "," + game3.getId(), saved.getGradedReplayIds());
        assertNull(saved.getDepth());
    }

    @Test
    void aMirrorSendsTheNamedPlayer() throws Exception {
        gradeService.submit(team.getId(), owner.getId(), "grade-owner", Target.replay(single.getId()), " me ", false);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(queue).submit(json.capture());
        assertEquals("me", objectMapper.readTree(json.getValue()).get("player").asText());
    }

    @Test
    void onlyGamesWithOpenTeamSheetsCanBeGraded() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> grade(Target.replay(ladder.getId())));
        assertEquals("Only games with open team sheets can be graded.", e.getMessage());
        verify(queue, never()).submit(anyString());
    }

    @Test
    void theRegulationIsTheReplaysOwn() throws Exception {
        team.setRegulation("VGC 2026 Regulation M-D");
        teamRepository.save(team);
        grade(Target.replay(single.getId()));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(queue).submit(json.capture());
        assertEquals("gen9championsvgc2026regmc", objectMapper.readTree(json.getValue()).get("regulation").asText());

        Replay old = saveReplay("old", "gen9vgc2025regibo3", true, null, null);
        assertThrows(IllegalArgumentException.class, () -> grade(Target.replay(old.getId())));
    }

    @Test
    void replaysMustBeTheTeams() {
        Team other = new Team();
        other.setUser(owner);
        other.setName("Other");
        other.setPokepaste(TEAM_URL);
        other.setRegulation("VGC 2026 Regulation M-C");
        Team saved = teamRepository.save(other);
        assertThrows(IllegalArgumentException.class, () ->
                gradeService.submit(saved.getId(), owner.getId(), "grade-owner", Target.replay(single.getId()), null, false));
    }

    @Test
    void submitIsOwnerAndAllowlistOnlyAndCollaboratorsCanView() {
        assertThrows(TeamAccessDeniedException.class, () ->
                gradeService.submit(team.getId(), collaborator.getId(), "grade-collab", Target.replay(single.getId()), null, false));
        UUID id = grade(Target.replay(single.getId())).getJob().getId();

        GradeDTO.StatusResponse status = gradeService.getStatus(team.getId(), collaborator.getId(), "grade-collab");
        assertFalse(status.isCanRun());
        assertEquals(id, status.getReplays().get(0).getJob().getId());
        assertEquals(id, gradeService.getGrade(team.getId(), collaborator.getId(), Target.replay(single.getId())).getJob().getId());
    }

    @Test
    void oneUnfinishedGradePerTargetAndAnUpToDateOneOnlyWhenForced() {
        UUID id = grade(Target.replay(single.getId())).getJob().getId();
        SimulationConflictException running = assertThrows(SimulationConflictException.class,
                () -> grade(Target.replay(single.getId())));
        assertEquals(SimulationConflictException.UNFINISHED, running.getCode());
        // Another target isn't held up.
        grade(Target.match(match.getId()));

        finishWith(id, singleGame());
        SimulationConflictException unchanged = assertThrows(SimulationConflictException.class,
                () -> grade(Target.replay(single.getId())));
        assertEquals(SimulationConflictException.UNCHANGED, unchanged.getCode());
        assertNotNull(gradeService.submit(team.getId(), owner.getId(), "grade-owner",
                Target.replay(single.getId()), null, true).getJob());
    }

    @Test
    void theDailyCapCountsEachJobOnceASetIncluded() {
        grade(Target.match(match.getId()));
        grade(Target.replay(single.getId()));
        grade(Target.replay(game1.getId()));
        GradeDTO.StatusResponse status = gradeService.getStatus(team.getId(), owner.getId(), "grade-owner");
        assertEquals(1, status.getRunsLeftToday());
        grade(Target.replay(game2.getId()));

        RateLimitExceededException e = assertThrows(RateLimitExceededException.class,
                () -> grade(Target.replay(game3.getId())));
        assertEquals("You've reached today's limit of 4 replay grades.", e.getMessage());
        assertFalse(gradeService.getStatus(team.getId(), owner.getId(), "grade-owner").isCanRun());
        // Simulations and plans have their own caps.
        assertTrue(simulationService.getStatus(team.getId(), owner.getId(), "grade-owner").isCanRun());
    }

    // ==================== Polling ====================

    @Test
    void aSetShowsItsGamesAsTheyArriveThenItsSummary() {
        UUID id = grade(Target.match(match.getId())).getJob().getId();
        String key = id.toString();

        when(queue.jobState(key)).thenReturn(Map.of("status", "running", "progress", "games 1/3", "partial", "1"));
        when(queue.partial(key)).thenReturn(Optional.of(partial(1)));
        poller.poll();
        GradeDTO.GradeView view = matchGrade();
        assertEquals("PARTIAL", view.getJob().getStatus());
        assertEquals("partial", view.getInfo().getStatus());
        assertEquals(3, view.getInfo().getGames());
        assertEquals(1, view.getInfo().getGamesDone());
        assertEquals(1, view.getGames().size());
        assertEquals(game1.getId(), view.getGames().get(0).getReplayId());
        assertNull(view.getSet());

        // The next game's partial arrives just after its progress: read on every poll.
        when(queue.jobState(key)).thenReturn(Map.of("status", "running", "progress", "games 2/3", "partial", "1"));
        poller.poll();
        when(queue.partial(key)).thenReturn(Optional.of(partial(2)));
        poller.poll();
        view = matchGrade();
        assertEquals(2, view.getGames().size());
        assertEquals(game2.getId(), view.getGames().get(1).getReplayId());

        finishWith(id, completeJson);
        view = matchGrade();
        assertEquals("COMPLETE", view.getJob().getStatus());
        assertEquals("complete", view.getInfo().getStatus());
        assertFalse(view.getInfo().isStale());
        assertEquals(3, view.getGames().size());
        assertEquals(game3.getId(), view.getGames().get(2).getReplayId());
        assertEquals(5, view.getSet().getCostliest().size());
        assertEquals("run26-latest-7b58dee0-v2-63eb48b2c8a8", view.getModel());
        assertEquals(23, view.getInfo().getDecisions());
        assertEquals(7, view.getInfo().getOutside());
        assertEquals(5, view.getInfo().getCostly());

        GradeDTO.TargetStatus brief = gradeService.getStatus(team.getId(), owner.getId(), "grade-owner").getMatches().get(0);
        assertEquals(match.getId(), brief.getMatchId());
        assertEquals(5, brief.getResult().getCostly());
        verify(queue).cleanup(key);
    }

    @Test
    void aSetKeepsAGamePublishedJustBeforeItFails() {
        UUID id = grade(Target.match(match.getId())).getJob().getId();
        String key = id.toString();
        when(queue.jobState(key)).thenReturn(Map.of("status", "running", "progress", "games 1/3", "partial", "1"));
        when(queue.partial(key)).thenReturn(Optional.of(partial(1)));
        poller.poll();

        // Game 2's partial lands, then the job fails before the next poll sees it.
        when(queue.partial(key)).thenReturn(Optional.of(partial(2)));
        finishWith(id, failedJson(id, "internal", "worker crashed"));

        GradeDTO.GradeView view = matchGrade();
        assertEquals("FAILED", view.getJob().getStatus());
        assertEquals(2, view.getGames().size());
        assertEquals(game2.getId(), view.getGames().get(1).getReplayId());
    }

    @Test
    void failuresShowOurWording() {
        UUID id = grade(Target.replay(single.getId())).getJob().getId();
        finishWith(id, failedJson(id, "no_team_sheet", "replay single has no |showteam| for p1"));
        GradeDTO.GradeView view = gradeService.getGrade(team.getId(), owner.getId(), Target.replay(single.getId()));
        assertEquals("FAILED", view.getJob().getStatus());
        assertEquals("no_team_sheet", view.getJob().getErrorCode());
        assertEquals("Only games with open team sheets can be graded.", view.getJob().getErrorMessage());

        UUID mirror = gradeService.submit(team.getId(), owner.getId(), "grade-owner",
                Target.replay(game1.getId()), null, false).getJob().getId();
        finishWith(mirror, failedJson(mirror, "player_needed", "both sides played this team"));
        assertEquals("player_needed", jobRepository.findById(mirror).orElseThrow().getErrorCode());
        assertTrue(jobRepository.findById(mirror).orElseThrow().getErrorMessage().contains("Choose which one was you"));
    }

    @Test
    void aSetsGameCanFailAlone() throws Exception {
        UUID id = grade(Target.match(match.getId())).getJob().getId();
        ObjectNode result = (ObjectNode) mapper.readTree(completeJson);
        ObjectNode failed = mapper.createObjectNode();
        failed.put("replayId", "g2");
        failed.put("status", "failed");
        failed.putObject("error").put("code", "rebuild_failed").put("message", "segment 4 unmatched");
        ((ArrayNode) result.get("games")).set(1, failed);
        finishWith(id, result.toString());

        GradeDTO.GradeView view = matchGrade();
        assertEquals("COMPLETE", view.getJob().getStatus());
        assertEquals("This replay can't be graded.", view.getGames().get(1).getErrorMessage());
        assertNull(view.getGames().get(0).getErrorMessage());
    }

    // ==================== Staleness ====================

    @Test
    void aGradeGoesStaleWhenTheTeamsPasteChanges() {
        finishWith(grade(Target.replay(single.getId())).getJob().getId(), singleGame());
        team.setPokepaste("https://pokepast.es/grade2");
        teamRepository.save(team);

        GradeDTO.GradeInfo info = gradeService.getGrade(team.getId(), owner.getId(), Target.replay(single.getId())).getInfo();
        assertTrue(info.isStale());
        assertEquals(GradeDTO.StaleReason.TEAM, info.getStaleReason());
    }

    @Test
    void aSetGoesStaleWhenItsReplaysChange() {
        finishWith(grade(Target.match(match.getId())).getJob().getId(), completeJson);
        assertFalse(matchGrade().getInfo().isStale());

        replayService.dissociateReplayFromMatch(game3.getId());
        entityManager.flush();
        entityManager.clear();

        GradeDTO.GradeView view = matchGrade();
        assertEquals(GradeDTO.StaleReason.REPLAYS, view.getInfo().getStaleReason());
        // Still shown, with the game that's left the set.
        assertEquals(3, view.getGames().size());
        assertEquals(game3.getId(), view.getGames().get(2).getReplayId());
        // And worth grading again without force.
        grade(Target.match(match.getId()));
    }

    @Test
    void aGradeGoesStaleWhenTheEngineRunsANewerModel() {
        finishWith(grade(Target.replay(single.getId())).getJob().getId(), singleGame());
        finishWith(grade(Target.replay(game1.getId())).getJob().getId(),
                singleGame().replace("run26-latest-7b58dee0-v2-63eb48b2c8a8", "run27-latest-00000000"));

        GradeDTO.GradeInfo old = gradeService.getGrade(team.getId(), owner.getId(), Target.replay(single.getId())).getInfo();
        assertEquals(GradeDTO.StaleReason.MODEL, old.getStaleReason());
        // ...and is no longer up to date, so it re-runs without force.
        grade(Target.replay(single.getId()));
    }

    // ==================== Cancel and clean-up ====================

    @Test
    void cancelIsPerTargetAndWaitsForTheEngine() {
        UUID id = grade(Target.replay(single.getId())).getJob().getId();
        grade(Target.match(match.getId()));

        GradeDTO.GradeView view = gradeService.cancel(team.getId(), owner.getId(), Target.replay(single.getId()));
        verify(queue).cancel(id.toString());
        verify(queue, times(1)).cancel(anyString());
        assertTrue(view.getJob().isCancelRequested());
        assertThrows(TeamAccessDeniedException.class,
                () -> gradeService.cancel(team.getId(), collaborator.getId(), Target.match(match.getId())));

        finishWith(id, failedJson(id, "cancelled", "cancelled"));
        assertEquals("CANCELLED",
                gradeService.getGrade(team.getId(), owner.getId(), Target.replay(single.getId())).getJob().getStatus());
    }

    @Test
    void aDeletedReplaysJobIsCancelledCleanedAndLaterPurged() {
        UUID id = grade(Target.replay(single.getId())).getJob().getId();

        entityManager.flush();
        entityManager.clear();
        replayService.deleteReplay(single.getId());
        entityManager.flush();
        entityManager.clear();
        SimulationJob orphan = jobRepository.findById(id).orElseThrow();
        assertNull(orphan.getReplay(), "the job outlives its replay (ON DELETE SET NULL)");
        assertNotNull(orphan.getTeam());

        poller.poll();
        verify(queue).cancel(id.toString());
        finishWith(id, failedJson(id, "cancelled", "cancelled"));
        verify(queue).cleanup(id.toString());
        assertTrue(jobRepository.findById(id).isPresent(), "kept for now: today's cap counts it");

        simulationService.purgeOrphanedJobs(Instant.now().plus(Duration.ofDays(3)));
        assertTrue(jobRepository.findById(id).isEmpty());
        assertTrue(gradeService.getStatus(team.getId(), owner.getId(), "grade-owner").getReplays().isEmpty());
    }

    // ==================== Helpers ====================

    private GradeDTO.GradeView grade(Target target) {
        return gradeService.submit(team.getId(), owner.getId(), "grade-owner", target, null, false);
    }

    private GradeDTO.GradeView matchGrade() {
        return gradeService.getGrade(team.getId(), owner.getId(), Target.match(match.getId()));
    }

    private void finishWith(UUID id, String resultJson) {
        when(queue.result(id.toString())).thenReturn(Optional.of(resultJson));
        poller.poll();
    }

    /** What the worker publishes after each game of a set but the last. */
    private static String partial(int games) {
        try {
            ObjectNode partial = (ObjectNode) mapper.readTree(completeJson);
            partial.put("status", "partial");
            partial.remove("set");
            ArrayNode all = (ArrayNode) partial.get("games");
            while (all.size() > games) {
                all.remove(all.size() - 1);
            }
            return partial.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A complete grade of one replay: the sample's first game, with no set. */
    private static String singleGame() {
        try {
            ObjectNode one = (ObjectNode) mapper.readTree(partial(1));
            one.put("status", "complete");
            return one.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String failedJson(UUID id, String code, String message) {
        return """
                {"schema_version":1,"kind":"grade","job_id":"%s","regulation":"gen9championsvgc2026regmc",
                 "status":"failed","error":{"code":"%s","message":"%s"}}
                """.formatted(id, code, message);
    }

    private Replay saveReplay(String id, String format, boolean openSheets, Match match, Integer gameNumber) {
        ObjectNode log = mapper.createObjectNode();
        log.put("id", id);
        log.put("formatid", format);
        log.putArray("players").add("user").add("opponent");
        log.put("log", "|player|p1|user|\n|player|p2|opponent|\n"
                + (openSheets ? "|showteam|p1|Whimsicott||FocusSash|Prankster|Moonblast|||||||\n" : "")
                + "|start\n|turn|1\n|win|user\n");
        Replay replay = new Replay();
        replay.setTeam(team);
        replay.setUrl("https://replay.pokemonshowdown.com/" + id);
        replay.setBattleLog(log.toString());
        replay.setOpponent("opponent");
        replay.setMatch(match);
        replay.setGameNumber(gameNumber);
        return replayRepository.save(replay);
    }

    private static Set<String> fieldNames(JsonNode node) {
        Set<String> names = new HashSet<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private User saveUser(String username) {
        User u = new User();
        u.setUsername(username);
        u.setEmail(username + "@example.com");
        u.setPasswordHash("hashed_password");
        return userRepository.save(u);
    }
}
