import type {
  GradeDecision,
  GradeFlag,
  GradeGame,
  GradeInfo,
  GradeJob,
  GradeStaleReason,
  GradeUngraded,
  Replay,
} from "../types";

/**
 * Replay grading's wording and formatting. The grades are the engine's estimates from
 * its own search, not truths: say "the engine's win probability" and "outside the
 * engine's mix", never "your win chance" or "wrong".
 */

/** Under this much lost, a choice outside the mix was as good as the engine's. */
export const AS_GOOD = 0.01;

/** The engine needs both sides' team sheets, which Bo3 games and open team sheet formats show. */
export function hasOpenTeamSheets(replay: Pick<Replay, "battleLog" | "openTeamSheets">): boolean {
  return replay.openTeamSheets ?? replay.battleLog?.includes("|showteam|") ?? false;
}

export const NO_SHEETS_REASON = "Only games with open team sheets can be graded.";

/** The replay's stored Showdown JSON, or null if it isn't readable. */
function showdownJson(replay: Pick<Replay, "battleLog">): Record<string, unknown> | null {
  if (!replay.battleLog) return null;
  try {
    const parsed = JSON.parse(replay.battleLog);
    return parsed && typeof parsed === "object" ? (parsed as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}

/** The battle's log text, what Showdown's viewer plays. */
export function battleLogText(replay: Pick<Replay, "battleLog">): string | null {
  const log = showdownJson(replay)?.log;
  return typeof log === "string" ? log : null;
}

/** Both players' Showdown names, for a mirror where the engine can't tell which was the user. */
export function playersOf(replay: Pick<Replay, "battleLog">): string[] {
  const players = showdownJson(replay)?.players;
  if (Array.isArray(players)) {
    return players.filter((p): p is string => typeof p === "string" && p.trim() !== "");
  }
  // Older replay JSON: p1 and p2.
  const json = showdownJson(replay);
  return [json?.p1, json?.p2].filter((p): p is string => typeof p === "string" && p.trim() !== "");
}

/** The engine couldn't tell which side was the user's: ask. */
export function needsPlayer(job: Pick<GradeJob, "status" | "errorCode"> | null | undefined): boolean {
  return job?.status === "FAILED" && (job.errorCode === "player_needed" || job.errorCode === "player_not_found");
}

/** A share of the engine's mix: "92%", "<1%", "0%". */
export function share(weight: number | null | undefined): string {
  if (weight == null) return "—";
  if (weight > 0 && weight < 0.01) return "<1%";
  return `${Math.round(weight * 100)}%`;
}

/** A win probability: "71%". */
export function probability(value: number | null | undefined): string {
  if (value == null) return "—";
  return `${Math.round(value * 100)}%`;
}

/** Win probability lost, in percentage points: "16.2", "0". */
export function points(lost: number | null | undefined): string {
  if (lost == null) return "—";
  const value = Math.round(lost * 1000) / 10;
  return value === 0 ? "0" : value.toFixed(1);
}

/** "Lost 16.2 points of the engine's win probability" / "Lost nothing against the engine's mix". */
export function lostLabel(lost: number | null | undefined): string {
  if (lost == null) return "";
  if (lost < 0.0005) return "Lost nothing against the engine's mix";
  return `Lost ${points(lost)} points of the engine's win probability`;
}

export type Badge = "costly" | "outside" | "asGood" | "hidden";

/**
 * The badges a decision (or a team preview) gets. "Outside the mix" with almost nothing
 * lost is "not what the engine picked, but as good": only costly deserves a warning.
 */
export function badges(flags: GradeFlag[], lost: number | null | undefined): Badge[] {
  const out: Badge[] = [];
  if (flags.includes("costly")) out.push("costly");
  // With lost unknown (a set's leads), it's only "outside".
  else if (flags.includes("outside")) out.push(lost != null && lost < AS_GOOD ? "asGood" : "outside");
  if (flags.includes("hidden")) out.push("hidden");
  return out;
}

export const BADGE_LABEL: Record<Badge, string> = {
  costly: "Costly",
  outside: "Outside the engine's mix",
  asGood: "Not the engine's pick, but as good",
  hidden: "Didn't act",
};

export const BADGE_TITLE: Record<Badge, string> = {
  costly: "Lost 5 points or more of the engine's win probability against its own mix.",
  outside: "Under 2% of the engine's mix.",
  asGood: "Under 2% of the engine's mix, yet it cost (almost) nothing.",
  hidden:
    "A Pokémon of yours didn't act (it fainted or flinched first), so the log can't show what it chose. The grade assumes the best it could have been.",
};

export const BADGE_CLASS: Record<Badge, string> = {
  costly: "bg-amber-100 text-amber-800 dark:bg-amber-500/15 dark:text-amber-400",
  outside: "bg-gray-100 text-gray-700 dark:bg-gray-800 dark:text-gray-300",
  asGood: "bg-emerald-50 text-emerald-700 dark:bg-emerald-500/10 dark:text-emerald-400",
  hidden: "bg-blue-50 text-blue-700 dark:bg-blue-500/10 dark:text-blue-300",
};

/** What the turn panel shows for a turn: a decision, a turn the engine couldn't follow, or nothing. */
export type TurnGrade =
  | { kind: "decision"; decision: GradeDecision }
  | { kind: "ungraded"; ungraded: GradeUngraded }
  | { kind: "none" };

export function gradeForTurn(game: GradeGame, turn: number): TurnGrade {
  const decision = game.decisions.find((d) => d.turn === turn);
  if (decision) return { kind: "decision", decision };
  const ungraded = game.ungraded.find((u) => u.turn === turn);
  if (ungraded) return { kind: "ungraded", ungraded };
  return { kind: "none" };
}

/** Every turn the user chose for, graded or not, in order. */
export function gradedTurns(game: GradeGame): number[] {
  return Array.from(new Set([...game.decisions.map((d) => d.turn), ...game.ungraded.map((u) => u.turn)])).sort(
    (a, b) => a - b,
  );
}

/** "You chose Protect 1 time where the engine would 3.1 times." */
export function protectsLabel(protects: number, engineProtects: number): string {
  const times = (n: number) => (n === 1 ? "time" : "times");
  const engine = Math.round(engineProtects * 10) / 10;
  return `You chose Protect ${protects} ${times(protects)} where the engine would ${engine} ${times(engine)}.`;
}

const STALE_LABEL: Record<GradeStaleReason, string> = {
  TEAM: "Your team's paste changed since this grade. Re-grade if its spreads changed.",
  REPLAYS: "This set's replays changed since it was graded.",
  MODEL: "The engine has a newer model since this grade.",
};

export function gradeStaleLabel(info: Pick<GradeInfo, "stale" | "staleReason"> | null | undefined): string | null {
  if (!info?.stale) return null;
  return info.staleReason ? STALE_LABEL[info.staleReason] : "This grade may be out of date.";
}

/** "games 1/3" → "1 of 3 games graded". */
export function describeGradeProgress(progress: string | null | undefined): string | null {
  if (!progress) return null;
  const match = /^games\s+(\d+)\/(\d+)$/.exec(progress.trim());
  if (!match) return progress;
  return `${match[1]} of ${match[2]} games graded`;
}

/** What to show for a grade error code, when the backend sent no message. */
const ERROR_MESSAGES: Record<string, string> = {
  no_team_sheet: NO_SHEETS_REASON,
  team_mismatch: "This replay isn't of this team.",
  player_needed: "Both players used this team. Choose which one was you.",
  player_not_found: "That player didn't play this team in this replay. Choose which one was you.",
  wrong_regulation: "This replay is of another regulation.",
  invalid_replay: "This replay can't be graded.",
  rebuild_failed: "This replay can't be graded.",
};

export function gradeErrorMessage(errorCode: string | null | undefined, message: string | null | undefined): string {
  if (message) return message;
  return (errorCode && ERROR_MESSAGES[errorCode]) || "The grade failed on our side. Please try again later.";
}

/** A card's one-line state for a grade. */
export type GradeState = "running" | "graded" | "stale" | "failed" | "none";

export function gradeState(job: GradeJob | null | undefined, info: GradeInfo | null | undefined): GradeState {
  if (job?.unfinished) return "running";
  if (job?.status === "FAILED" && job.id !== info?.jobId) return "failed";
  if (!info) return "none";
  if (info.stale) return "stale";
  return info.status === "complete" ? "graded" : "none";
}

/** "2 costly", "No costly choices", for a card. */
export function gradeChip(info: GradeInfo): string {
  if (info.costly > 0) return `${info.costly} costly`;
  return "No costly choices";
}
