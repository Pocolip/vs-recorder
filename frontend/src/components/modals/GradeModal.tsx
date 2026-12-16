import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { AlertTriangle, Loader2 } from "lucide-react";
import { Modal } from "../ui/modal";
import ShowdownReplayViewer from "../grade/ShowdownReplayViewer";
import { DecisionCard, GameSummary, PreviewCard, SetSummary, TurnList } from "../grade/GradePanels";
import { simulationApi } from "../../services/api/simulationApi";
import * as replayService from "../../services/replayService";
import type { ApiError } from "../../services/api/client";
import type { GradeStatus, GradeTarget, GradeView, Replay } from "../../types";
import {
  battleLogText,
  describeGradeProgress,
  gradeErrorMessage,
  gradeForTurn,
  gradeStaleLabel,
  hasOpenTeamSheets,
  needsPlayer,
  NO_SHEETS_REASON,
  playersOf,
} from "../../utils/gradeUtils";
import { accessNote, describeQueue, describeQueuedJob } from "../../utils/simulationUtils";

const POLL_MS = 30_000;

const buttonBase =
  "rounded-lg px-4 py-2 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50";
const primaryButton = `${buttonBase} bg-brand-500 text-white hover:bg-brand-600`;
const secondaryButton = `${buttonBase} border border-gray-300 text-gray-700 hover:bg-gray-100 dark:border-gray-600 dark:text-gray-300 dark:hover:bg-gray-800`;

export const GRADE_CAVEAT =
  "These are the engine's estimates from its own search, not truths. A costly choice can still have been the right read against this opponent: the engine models opponents in general, not this one.";

interface GradeModalProps {
  isOpen: boolean;
  onClose: () => void;
  teamId: number;
  target: GradeTarget;
  /** The replays graded, in game order: one, or the set's. */
  replays: Replay[];
  /** The team's grade status: who may grade, the queue. */
  status: GradeStatus | null;
  /** Called after a submit or cancel, so the cards update. */
  onChanged: () => void;
  title: string;
}

/**
 * A replay's (or a Bo3 set's) grade: Showdown's replay viewer, with each turn's grade
 * beside it following the viewer, plus the team preview and a summary.
 */
export default function GradeModal({
  isOpen,
  onClose,
  teamId,
  target,
  replays,
  status,
  onChanged,
  title,
}: GradeModalProps) {
  const [view, setView] = useState<GradeView | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  /** The game shown (0-based), or "set" for the set's summary. */
  const [tab, setTab] = useState<number | "set">(0);
  const [turn, setTurn] = useState(-1);
  const [seek, setSeek] = useState<{ turn: number; nonce: number } | null>(null);
  const sequence = useRef(0);
  /** The replays with their logs, which list views don't carry: by id. */
  const [fullReplays, setFullReplays] = useState<Map<number, Replay> | null>(null);
  const targetKey = target.matchId != null ? `m${target.matchId}` : `r${target.replayId}`;

  const load = useCallback(async () => {
    const seq = ++sequence.current;
    try {
      const next = await simulationApi.getGrade(teamId, target);
      if (sequence.current === seq) {
        setView(next);
        setLoadError(null);
      }
    } catch (err) {
      if (sequence.current === seq) setLoadError((err as ApiError).message || "Couldn't load the grade.");
    }
    // The target's key stands for it.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [teamId, targetKey]);

  const replayIdsKey = replays.map((r) => r.id).join(",");
  useEffect(() => {
    if (!isOpen) return;
    let cancelled = false;
    setFullReplays(null);
    Promise.all(replays.map((r) => (r.battleLog ? Promise.resolve(r) : replayService.getById(r.id).catch(() => null))))
      .then((loaded) => {
        if (cancelled) return;
        setFullReplays(new Map(loaded.filter((r): r is Replay => r != null).map((r) => [r.id, r])));
      });
    return () => {
      cancelled = true;
    };
    // The ids stand for the replays.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen, replayIdsKey]);

  useEffect(() => {
    if (!isOpen) return;
    setView(null);
    setTab(0);
    setTurn(-1);
    setActionError(null);
    load();
  }, [isOpen, load]);

  const unfinished = view?.job?.unfinished ?? false;
  useEffect(() => {
    if (!isOpen || !unfinished) return;
    const timer = setInterval(load, POLL_MS);
    return () => clearInterval(timer);
  }, [isOpen, unfinished, load]);

  const run = async (options: { player?: string; force?: boolean } = {}) => {
    setBusy(true);
    setActionError(null);
    try {
      sequence.current += 1;
      setView(await simulationApi.submitGrade(teamId, target, options));
      onChanged();
    } catch (err) {
      const apiError = err as ApiError;
      if (apiError.errorCode === "simulation_unchanged") {
        // Nothing changed: the user asked to grade again anyway.
        try {
          setView(await simulationApi.submitGrade(teamId, target, { ...options, force: true }));
          onChanged();
        } catch (retry) {
          setActionError((retry as ApiError).message || "Something went wrong. Please try again.");
        }
      } else {
        setActionError(apiError.message || "Something went wrong. Please try again.");
      }
    } finally {
      setBusy(false);
    }
  };

  const cancel = async () => {
    setBusy(true);
    try {
      sequence.current += 1;
      setView(await simulationApi.cancelGrade(teamId, target));
      onChanged();
    } catch (err) {
      setActionError((err as ApiError).message || "Couldn't cancel.");
    } finally {
      setBusy(false);
    }
  };

  // The games: the replays graded, with each one's grade once it has arrived.
  const replayById = useMemo(
    () => new Map(replays.map((r) => [r.id, fullReplays?.get(r.id) ?? r])),
    [replays, fullReplays],
  );
  const gameReplays: (Replay | null)[] = useMemo(() => {
    const ids = view?.replayIds?.length ? view.replayIds : replays.map((r) => r.id);
    return ids.map((id) => replayById.get(id) ?? null);
  }, [view, replays, replayById]);
  const gameIndex = tab === "set" ? -1 : tab;
  const gameView = gameIndex >= 0 ? view?.games[gameIndex] ?? null : null;
  const gameReplay = gameIndex >= 0 ? gameReplays[gameIndex] ?? null : null;
  const log = useMemo(() => (gameReplay ? battleLogText(gameReplay) : null), [gameReplay]);

  const goTo = (nextTurn: number) => {
    setTurn(nextTurn);
    setSeek({ turn: nextTurn, nonce: Date.now() });
  };
  const selectGame = (index: number | "set", nextTurn?: number) => {
    setTab(index);
    if (nextTurn != null) {
      // The new game's viewer seeks once it's up.
      goTo(nextTurn);
    } else {
      setTurn(-1);
      setSeek(null);
    }
  };

  const job = view?.job ?? null;
  const info = view?.info ?? null;
  const canRun = status?.canRun ?? false;
  const owner = status?.runsLeftToday != null;
  const sheetsMissing = replays.some((r) => !hasOpenTeamSheets(r));
  const staleLabel = gradeStaleLabel(info);
  const firstReplay = replays[0] ? replayById.get(replays[0].id) : undefined;
  const players = firstReplay ? playersOf(firstReplay) : [];

  const header = (() => {
    if (!job) return null;
    if (job.unfinished) {
      if (job.cancelRequested) return "Cancelling…";
      if (job.status === "QUEUED") return describeQueuedJob(job) ?? "Queued: waiting for the engine.";
      return describeGradeProgress(job.progress) ?? "Grading…";
    }
    if (job.status === "FAILED" && !needsPlayer(job)) return gradeErrorMessage(job.errorCode, job.errorMessage);
    if (job.status === "CANCELLED") return "The last grade was cancelled.";
    return null;
  })();

  return (
    <Modal isOpen={isOpen} onClose={onClose} className="m-4 max-w-6xl p-5 sm:p-8">
      <div className="max-h-[85vh] overflow-y-auto pr-1">
        <div className="mb-4 pr-12">
          <h4 className="text-xl font-semibold text-gray-800 dark:text-white/90">{title}</h4>
          <p className="mt-1 text-sm text-gray-500 dark:text-gray-400">
            The engine scores each of your decisions against its own mix of choices.
          </p>
        </div>

        {loadError && !view && <p className="text-sm text-red-600 dark:text-red-400">{loadError}</p>}
        {!view && !loadError && (
          <div className="flex items-center gap-2 py-10 text-sm text-gray-500">
            <Loader2 className="h-4 w-4 animate-spin" /> Loading…
          </div>
        )}

        {view && (
          <>
            {/* State and actions */}
            <div className="mb-4 flex flex-wrap items-center justify-between gap-3 rounded-xl bg-gray-50 p-4 dark:bg-white/[0.03]">
              <div className="min-w-0 space-y-1 text-sm">
                {header && (
                  <p className="flex items-center gap-2 text-gray-700 dark:text-gray-300">
                    {job?.unfinished && <Loader2 className="h-4 w-4 shrink-0 animate-spin text-brand-500" />}
                    {header}
                  </p>
                )}
                {staleLabel && (
                  <p className="flex items-center gap-2 text-amber-700 dark:text-amber-400">
                    <AlertTriangle className="h-4 w-4 shrink-0" /> {staleLabel}
                  </p>
                )}
                {!job && !info && (
                  <p className="text-gray-600 dark:text-gray-300">
                    {sheetsMissing
                      ? NO_SHEETS_REASON
                      : `Not graded yet. ${target.matchId != null ? "A set" : "A game"} takes a few minutes once the engine is running.`}
                  </p>
                )}
                {canRun && !job?.unfinished && !sheetsMissing && (
                  <p className="text-gray-500 dark:text-gray-400">
                    {describeQueue(status?.queue)} {status?.runsLeftToday} grades left today.
                  </p>
                )}
                {owner && !canRun && status?.runBlockedReason && !job?.unfinished && (
                  <p className="text-gray-500 dark:text-gray-400">{status.runBlockedReason}</p>
                )}
                {actionError && <p className="text-red-600 dark:text-red-400">{actionError}</p>}
              </div>
              <div className="flex shrink-0 gap-2">
                {owner && job?.unfinished && !job.cancelRequested && (
                  <button type="button" className={secondaryButton} disabled={busy} onClick={cancel}>
                    Cancel
                  </button>
                )}
                {canRun && !job?.unfinished && !sheetsMissing && !needsPlayer(job) && (
                  <button type="button" className={primaryButton} disabled={busy} onClick={() => run()}>
                    {info ? "Re-grade" : target.matchId != null ? "Grade set" : "Grade"}
                  </button>
                )}
              </div>
            </div>

            {/* A mirror: the engine can't tell which side was the user's */}
            {needsPlayer(job) && (
              <div className="mb-4 rounded-xl border border-gray-200 p-4 dark:border-gray-700">
                <p className="text-sm text-gray-700 dark:text-gray-300">
                  {gradeErrorMessage(job?.errorCode, job?.errorMessage)}
                </p>
                {canRun && players.length > 0 && (
                  <div className="mt-3 flex flex-wrap items-center gap-2">
                    <span className="text-sm text-gray-500 dark:text-gray-400">Which player were you?</span>
                    {players.map((player) => (
                      <button
                        key={player}
                        type="button"
                        className={secondaryButton}
                        disabled={busy}
                        onClick={() => run({ player, force: true })}
                      >
                        {player}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            )}

            {/* Games */}
            {(view.games.length > 0 || gameReplays.length > 1) && (
              <>
                {gameReplays.length > 1 && (
                  <div className="mb-4 flex flex-wrap gap-2">
                    {gameReplays.map((_, i) => {
                      const game = view.games[i];
                      const marker = !game
                        ? job?.unfinished
                          ? " · grading…"
                          : ""
                        : game.grade.status === "failed"
                          ? " · failed"
                          : game.grade.summary && game.grade.summary.costly > 0
                            ? ` · ${game.grade.summary.costly} costly`
                            : "";
                      return (
                        <button
                          key={i}
                          type="button"
                          onClick={() => selectGame(i)}
                          className={tab === i ? primaryButton : secondaryButton}
                        >
                          Game {i + 1}
                          {marker}
                        </button>
                      );
                    })}
                    {view.set && (
                      <button
                        type="button"
                        onClick={() => selectGame("set")}
                        className={tab === "set" ? primaryButton : secondaryButton}
                      >
                        Set summary
                      </button>
                    )}
                  </div>
                )}

                {tab === "set" && view.set && (
                  <SetSummary set={view.set} onSelect={(game, nextTurn) => selectGame(game - 1, nextTurn)} />
                )}

                {tab !== "set" && (
                  <GamePane
                    key={`${targetKey}-${gameIndex}`}
                    log={log}
                    logLoading={fullReplays == null}
                    gameView={gameView}
                    grading={!gameView && (job?.unfinished ?? false)}
                    turn={turn}
                    onTurn={setTurn}
                    onSelectTurn={goTo}
                    seek={seek}
                  />
                )}
              </>
            )}

            {view.games.length > 0 && (
              <p className="mt-4 text-xs text-gray-500 dark:text-gray-400">
                {GRADE_CAVEAT} {accessNote(status?.openToAll)}
              </p>
            )}
          </>
        )}
      </div>
    </Modal>
  );
}

function GamePane({
  log,
  logLoading,
  gameView,
  grading,
  turn,
  onTurn,
  onSelectTurn,
  seek,
}: {
  log: string | null;
  logLoading: boolean;
  gameView: GradeView["games"][number] | null;
  grading: boolean;
  turn: number;
  onTurn: (turn: number) => void;
  onSelectTurn: (turn: number) => void;
  seek: { turn: number; nonce: number } | null;
}) {
  const game = gameView?.grade ?? null;
  const current = game && turn > 0 ? gradeForTurn(game, turn) : null;

  return (
    <div className="grid gap-4 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
      <div>
        {log ? (
          <ShowdownReplayViewer log={log} onTurn={onTurn} seek={seek} />
        ) : logLoading ? (
          <div className="flex h-[560px] items-center justify-center gap-2 rounded-xl border border-gray-200 text-sm text-gray-500 dark:border-gray-700">
            <Loader2 className="h-4 w-4 animate-spin" /> Loading the replay…
          </div>
        ) : (
          <p className="rounded-xl border border-dashed border-gray-300 p-6 text-sm text-gray-500 dark:border-gray-700">
            This replay is no longer on the team, so it can't be played here.
          </p>
        )}
      </div>
      <div className="space-y-4">
        {grading && (
          <p className="flex items-center gap-2 text-sm text-gray-500 dark:text-gray-400">
            <Loader2 className="h-4 w-4 animate-spin" /> This game is still being graded.
          </p>
        )}
        {gameView?.errorMessage && (
          <p className="text-sm text-gray-700 dark:text-gray-300">{gameView.errorMessage}</p>
        )}
        {game && game.status !== "failed" && (
          <>
            {game.status === "partial" && (
              <p className="text-xs text-gray-500 dark:text-gray-400">
                Some turns couldn't be followed, so they aren't graded.
              </p>
            )}
            <TurnList game={game} currentTurn={turn} onSelect={onSelectTurn} />
            {turn <= 0 || !current ? (
              game.preview ? (
                <PreviewCard preview={game.preview} />
              ) : (
                <p className="text-sm text-gray-500 dark:text-gray-400">The team preview wasn't graded.</p>
              )
            ) : current.kind === "decision" ? (
              <DecisionCard decision={current.decision} />
            ) : current.kind === "ungraded" ? (
              <p className="rounded-xl border border-dashed border-gray-300 p-4 text-sm text-gray-500 dark:border-gray-700">
                Turn {turn}: not graded. The engine couldn't follow this turn of the battle.
              </p>
            ) : (
              <p className="rounded-xl border border-dashed border-gray-300 p-4 text-sm text-gray-500 dark:border-gray-700">
                Turn {turn}: nothing for you to choose.
              </p>
            )}
            <GameSummary game={game} />
          </>
        )}
      </div>
    </div>
  );
}
