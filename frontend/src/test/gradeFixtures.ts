// The engine's sample lives with the backend's contract test, outside the frontend's Docker
// build context, so it's loaded by glob: tsc never resolves it, and vitest reads it at run time.
const samples = import.meta.glob<{ games: unknown; set: unknown }>(
  "../../../backend/src/test/resources/engine/grade-result.sample.json",
  { eager: true, import: "default" },
);
const sample = Object.values(samples)[0];
if (!sample) {
  throw new Error("Engine grade sample not found: backend/src/test/resources/engine/grade-result.sample.json");
}
import type { GradeGame, GradeJob, GradeSet, GradeStatus, GradeView, Replay } from "../types";
import { replayFixture } from "./replayFixtures";

/** The engine's sample grade: a Bo3 set of its own bot, names stripped. */
export const sampleGames = sample.games as unknown as GradeGame[];
export const sampleSet = sample.set as unknown as GradeSet;

export const gradeJob = (status: GradeJob["status"], over: Partial<GradeJob> = {}): GradeJob => ({
  id: "grade-job-1",
  status,
  pasteNotes: [],
  progress: null,
  unfinished: ["QUEUED", "RUNNING", "PARTIAL"].includes(status),
  cancelRequested: false,
  errorCode: null,
  errorMessage: null,
  createdAt: "2026-12-14T00:00:00Z",
  updatedAt: null,
  ...over,
});

/** A set's grade: the sample's first `games` games, complete with the set summary when all three are in. */
export function setGradeView(games = 3, over: Partial<GradeView> = {}): GradeView {
  const complete = games === 3;
  return {
    replayId: null,
    matchId: 5,
    job: gradeJob(complete ? "COMPLETE" : "PARTIAL", complete ? {} : { progress: `games ${games}/3` }),
    info: {
      jobId: "grade-job-1",
      status: complete ? "complete" : "partial",
      stale: false,
      staleReason: null,
      games: 3,
      gamesDone: games,
      decisions: 23,
      outside: 7,
      costly: 5,
      lost: 1,
      createdAt: null,
    },
    replayIds: [11, 12, 13],
    games: sampleGames.slice(0, games).map((grade, i) => ({ replayId: 11 + i, errorMessage: null, grade })),
    set: complete ? sampleSet : null,
    model: "run26-latest",
    ...over,
  };
}

/** A replay of the set, with a log the viewer can play and open team sheets. */
export function gradedReplay(id: number, gameNumber: number | null = null): Replay {
  return {
    ...replayFixture(id),
    matchId: gameNumber == null ? null : 5,
    gameNumber,
    openTeamSheets: true,
    battleLog: JSON.stringify({
      id: `sample-${id}`,
      formatid: "gen9championsvgc2026regmcbo3",
      players: ["user", "opponent"],
      log: "|player|p1|user|\n|showteam|p1|Whimsicott|||||\n|turn|1\n|win|user\n",
    }),
  };
}

export const gradeStatus = (over: Partial<GradeStatus> = {}): GradeStatus => ({
  enabled: true,
  canRun: true,
  runBlockedReason: null,
  runsLeftToday: 9,
  openToAll: false,
  replays: [],
  matches: [],
  queue: { state: "asleep", jobsAhead: 0, waitMinutes: 3 },
  ...over,
});
