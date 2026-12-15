import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { simulationApi } from "../services/api/simulationApi";
import type { GradeStatus, GradeTargetStatus } from "../types";

/** While a grade is unfinished. The backend polls the engine once a minute. */
const ACTIVE_POLL_MS = 30_000;
/** While idle, to notice grades someone else started. */
const IDLE_POLL_MS = 5 * 60_000;
const RETRY_MS = 15_000;

export interface ReplayGrades {
  /** Null while loading or with no team. */
  status: GradeStatus | null;
  /** Each graded replay's grades (graded alone), by replay id. */
  byReplay: Map<number, GradeTargetStatus>;
  /** Each graded match's grades (as a set), by match id. */
  byMatch: Map<number, GradeTargetStatus>;
  anyUnfinished: boolean;
  /** Grading is on and the viewer may grade this team's replays, or see grades of them. */
  visible: boolean;
  refresh: () => Promise<void>;
}

/**
 * Follows the active team's replay grades in brief: fast while any is unfinished,
 * slowly otherwise. The popup reads a grade in full itself.
 *
 * A read is applied only if nothing newer was sent since, as in usePlanSimulations.
 */
export function useReplayGrades(teamId: number | null): ReplayGrades {
  const [status, setStatus] = useState<GradeStatus | null>(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const generation = useRef(0);
  const sequence = useRef(0);
  const readsInFlight = useRef(0);

  useEffect(() => {
    generation.current += 1;
    sequence.current += 1;
    setStatus(null);
    setLoadFailed(false);
  }, [teamId]);

  const refresh = useCallback(async () => {
    if (teamId == null) return;
    const gen = generation.current;
    const seq = ++sequence.current;
    readsInFlight.current += 1;
    try {
      const next = await simulationApi.getGrades(teamId);
      if (generation.current === gen && sequence.current === seq) {
        setStatus(next);
        setLoadFailed(false);
      }
    } catch (err) {
      console.warn("Failed to load replay grades:", err);
      if (generation.current === gen && sequence.current === seq) setLoadFailed(true);
    } finally {
      readsInFlight.current -= 1;
    }
  }, [teamId]);

  useEffect(() => {
    refresh();
  }, [refresh]);

  const anyUnfinished =
    (status?.replays.some((r) => r.job?.unfinished) ?? false) ||
    (status?.matches.some((m) => m.job?.unfinished) ?? false);
  const enabled = status?.enabled ?? true;
  useEffect(() => {
    if (teamId == null || !enabled) return;
    if (loadFailed && status == null) {
      const timer = setTimeout(refresh, RETRY_MS);
      return () => clearTimeout(timer);
    }
    const timer = setInterval(() => {
      if (readsInFlight.current === 0) refresh();
    }, anyUnfinished ? ACTIVE_POLL_MS : IDLE_POLL_MS);
    return () => clearInterval(timer);
  }, [teamId, enabled, anyUnfinished, loadFailed, status, refresh]);

  useEffect(() => {
    if (teamId == null) return;
    const onVisible = () => {
      if (document.visibilityState === "visible") refresh();
    };
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [teamId, refresh]);

  const byReplay = useMemo(
    () => new Map((status?.replays ?? []).filter((r) => r.replayId != null).map((r) => [r.replayId as number, r])),
    [status],
  );
  const byMatch = useMemo(
    () => new Map((status?.matches ?? []).filter((m) => m.matchId != null).map((m) => [m.matchId as number, m])),
    [status],
  );
  const visible =
    !!status?.enabled &&
    (status.canRun || status.runsLeftToday != null || status.replays.length > 0 || status.matches.length > 0);

  return { status, byReplay, byMatch, anyUnfinished, visible, refresh };
}

export default useReplayGrades;
