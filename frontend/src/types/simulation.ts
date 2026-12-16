// A team's matchup engine simulation (backend SimulationDTO).

export type SimulationJobStatus = "QUEUED" | "RUNNING" | "PARTIAL" | "COMPLETE" | "FAILED" | "CANCELLED";

/** quick: every opponent from fast games. full: the best-placed opponents also played carefully. */
export type SimulationDepth = "quick" | "full";

export interface SimulationJob {
  id: string;
  status: SimulationJobStatus;
  depth: SimulationDepth;
  /** What was changed in the team's paste before sending it (e.g. a Mega forme listed as its base species). */
  pasteNotes?: string[];
  /** e.g. "preview 12/40", "games 8/40", "search 3/10" */
  progress: string | null;
  unfinished: boolean;
  cancelRequested: boolean;
  errorCode: string | null;
  /** Safe to show. */
  errorMessage: string | null;
  createdAt: string;
  updatedAt: string | null;
  /** While it waits its turn: the jobs ahead of it in the engine's queue (everyone's). */
  jobsAhead?: number | null;
  /** While it waits its turn: estimated minutes before it starts. */
  startsInMinutes?: number | null;
}

/**
 * The engine's one worker, shared by everyone. asleep: nothing to do, powered off.
 * awake: nothing to do, still up after its last job. starting: jobs are waiting while
 * it powers on. busy: running a job.
 */
export type EngineQueueState = "asleep" | "awake" | "starting" | "busy";

/** The engine's queue as a job submitted now would find it (backend SimulationDTO.QueueInfo). */
export interface EngineQueue {
  state: EngineQueueState;
  jobsAhead: number;
  /** Estimated minutes before a job submitted now starts, start-up included. */
  waitMinutes: number;
}

export interface SimulationOpponentPokemon {
  pokemon: string;
  gamesAgainst: number;
  winsAgainst: number;
}

/** Why a simulation is out of date: the team's paste, the engine's meta teams (POOL) or its model. */
export type SimulationStaleReason = "TEAM" | "REGULATION" | "POOL" | "MODEL";

export interface SimulationResultInfo {
  jobId: string;
  /** "partial": the top opponents are still being refined. */
  status: "partial" | "complete";
  depth: SimulationDepth;
  /** Something changed since this result: see staleReason. */
  stale: boolean;
  staleReason?: SimulationStaleReason | null;
  opponentsCount: number;
  totalGames: number;
  opponentPokemon: SimulationOpponentPokemon[];
  createdAt: string | null;
}

export interface SimulationStatus {
  /** Engine jobs are on for this deployment. Everything else is empty when false. */
  enabled: boolean;
  canRun: boolean;
  runBlockedReason: string | null;
  /** Runs the viewer has left today; null unless they may run simulations on this team. */
  runsLeftToday: number | null;
  /** Simulations are open to every signed-in user (for a limited time). */
  openToAll?: boolean;
  job: SimulationJob | null;
  result: SimulationResultInfo | null;
  queue?: EngineQueue | null;
}

/** Rates here are 0-1, unlike the analytics pages' whole percentages. */
export interface SimulationMember {
  species: string;
  broughtRate: number | null;
  leadRate: number | null;
  gamesBrought: number | null;
  gamesBenched: number | null;
  winRateBrought: number | null;
  winRateBenched: number | null;
  delta: number | null;
  /** The 95% interval of `delta`, when the engine sends one. */
  ci95?: [number, number] | null;
}

export interface SimulationThreat {
  species: string[];
  games: number;
  winRate: number | null;
  delta: number | null;
}

export interface SimulationDiagnostics {
  resultStatus: "partial" | "complete";
  stale: boolean;
  opponentsCount: number;
  games: number;
  winRate: number | null;
  members: SimulationMember[];
  threatSpecies: SimulationThreat[];
  threatPairs: SimulationThreat[];
}

// ==================== Simulated Matchup Planner plans (backend PlanDTO) ====================

/** A plan job: a SimulationJob with no depth. */
export type PlanJob = Omit<SimulationJob, "depth"> & { depth?: null };

/** A composition (lead1, lead2, back1, back2, notes) plus its share of the engine's mix, 0-1. */
export interface PlanComposition {
  lead1: string;
  lead2: string;
  back1: string;
  back2: string;
  notes: string;
  weight: number | null;
}

export type PlanCategory = "favorable" | "even" | "unfavorable";

/** What changed since a plan: the user's team, the entry's team, or the engine's model. */
export type PlanStaleReason = "TEAM" | "REGULATION" | "OPPONENT" | "MODEL";

export interface PlanResultInfo {
  jobId: string;
  /** "partial": the compositions are ready, the win rate is pending. */
  status: "partial" | "complete";
  stale: boolean;
  staleReason: PlanStaleReason | null;
  compositions: PlanComposition[];
  opponentCompositions: PlanComposition[];
  opponentSummary: string | null;
  /** Null until complete. Rates are 0-1. */
  games: number | null;
  wins: number | null;
  losses: number | null;
  ties: number | null;
  winRate: number | null;
  ci95: [number, number] | null;
  category: PlanCategory | null;
  previewValue: number | null;
  /** What always bringing the top composition costs against an opponent who expects it. */
  simplifyCost: number | null;
  opponentSpreads: "sheet" | "paste" | null;
  createdAt: string | null;
}

export interface PlanEntryStatus {
  gamePlanTeamId: number;
  job: PlanJob | null;
  result: PlanResultInfo | null;
}

export interface PlanStatus {
  enabled: boolean;
  canRun: boolean;
  runBlockedReason: string | null;
  /** Plans the viewer may still submit today; null unless they may run them on this team. */
  runsLeftToday: number | null;
  entries: PlanEntryStatus[];
  queue?: EngineQueue | null;
}

export interface PlanSubmitOutcome {
  gamePlanTeamId: number;
  queued: boolean;
  errorCode: string | null;
  message: string | null;
}

export interface PlanSubmitResponse {
  outcomes: PlanSubmitOutcome[];
  status: PlanStatus;
}

// ==================== Replay grading (backend GradeDTO, engine grade.schema.json) ====================

/** A grade job: no depth. */
export type GradeJob = Omit<SimulationJob, "depth"> & { depth?: null };

/** outside: under 2% of the engine's mix. costly: lost 0.05 or more. hidden: a Pokémon didn't act. */
export type GradeFlag = "outside" | "costly" | "hidden";

/** TEAM: the team's paste changed. REPLAYS: a set's replays changed. MODEL: a newer engine model. */
export type GradeStaleReason = "TEAM" | "REPLAYS" | "MODEL";

export interface GradeOption {
  choice: string;
  weight: number;
  winProbability: number;
}

/** One turn the user chose for. Probabilities, weights and lost are 0-1. */
export interface GradeDecision {
  turn: number;
  /** The index of the turn's |turn| line in log.split("\n"). */
  line: number;
  choice: string;
  /** Its share of the engine's mix. */
  weight: number;
  winProbability: number;
  mixWinProbability: number;
  /** Win probability lost against the engine's mix. */
  lost: number;
  flags: GradeFlag[];
  top: GradeOption[];
  protects: number | null;
  engineProtects: number | null;
}

export interface GradeUngraded {
  turn: number;
  line: number;
  reason: string;
}

export interface GradePreviewOption {
  lead: string[];
  back: string[];
  weight: number;
}

export interface GradePreview {
  leads: string[];
  back: string[];
  /** The engine's guess for backs that never came in. */
  backsGuessed: string[];
  /** The whole bring's share of the mix; null when a back never came in. */
  weight: number | null;
  leadWeight: number | null;
  winProbability: number | null;
  mixWinProbability: number | null;
  lost: number | null;
  flags: GradeFlag[];
  top: GradePreviewOption[];
  opponentTop: GradePreviewOption[];
}

export interface GradeGameSummary {
  decisions: number;
  ungraded: number;
  outside: number;
  costly: number;
  lost: number;
  protects: number;
  engineProtects: number;
}

export type GradeGameStatus = "graded" | "partial" | "failed";

export interface GradeGame {
  /** The replay's Showdown id. */
  replayId: string;
  status: GradeGameStatus;
  error: { code: string; message: string } | null;
  player: string | null;
  side: string | null;
  opponent: { name: string; species: string[] } | null;
  result: string | null;
  preview: GradePreview | null;
  decisions: GradeDecision[];
  ungraded: GradeUngraded[];
  summary: GradeGameSummary | null;
}

export interface GradeSetLead {
  game: number;
  leads: string[];
  leadWeight: number | null;
  flags: GradeFlag[];
}

export interface GradeCostly {
  game: number;
  turn: number;
  line: number;
  choice: string;
  lost: number;
}

export interface GradeSet {
  leads: GradeSetLead[];
  costliest: GradeCostly[];
}

/** A grade in brief. */
export interface GradeInfo {
  jobId: string;
  /** "partial" (a set's games so far) or "complete". */
  status: string;
  stale: boolean;
  staleReason: GradeStaleReason | null;
  games: number;
  gamesDone: number;
  decisions: number;
  outside: number;
  costly: number;
  lost: number;
  createdAt: string | null;
}

export interface GradeGameView {
  /** The VS Recorder replay graded; null if it's no longer on the team. */
  replayId: number | null;
  /** For a failed game. */
  errorMessage: string | null;
  grade: GradeGame;
}

/** One replay's or match's grade in full. */
export interface GradeView {
  replayId: number | null;
  matchId: number | null;
  job: GradeJob | null;
  info: GradeInfo | null;
  /** The replays graded (or the target's, with no grade yet), in game order. */
  replayIds: number[];
  games: GradeGameView[];
  set: GradeSet | null;
  model: string | null;
}

export interface GradeTargetStatus {
  replayId: number | null;
  matchId: number | null;
  job: GradeJob | null;
  result: GradeInfo | null;
}

export interface GradeStatus {
  enabled: boolean;
  canRun: boolean;
  runBlockedReason: string | null;
  runsLeftToday: number | null;
  openToAll?: boolean;
  replays: GradeTargetStatus[];
  matches: GradeTargetStatus[];
  queue?: EngineQueue | null;
}

/** Grade one replay, or a match's replays as a set. */
export type GradeTarget = { replayId: number; matchId?: undefined } | { matchId: number; replayId?: undefined };
