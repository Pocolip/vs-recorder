import apiClient from "./client";
import type {
  GradeStatus,
  GradeTarget,
  GradeView,
  PlanStatus,
  PlanSubmitResponse,
  SimulationDepth,
  SimulationStatus,
  SimulationDiagnostics,
} from "../../types";

/** A team's matchup engine simulation. */
export const simulationApi = {
  get: (teamId: number) =>
    apiClient.get(`/api/teams/${teamId}/simulation`) as Promise<SimulationStatus>,

  /** Owner only. `force` re-runs even if the paste is unchanged since a result this deep. */
  submit: (teamId: number, depth: SimulationDepth, force = false) =>
    apiClient.post(`/api/teams/${teamId}/simulation`, null, {
      params: force ? { depth, force: true } : { depth },
    }) as Promise<SimulationStatus>,

  /** Owner only. The job stays unfinished until the engine confirms. */
  cancel: (teamId: number) =>
    apiClient.delete(`/api/teams/${teamId}/simulation`) as Promise<SimulationStatus>,

  getDiagnostics: (teamId: number) =>
    apiClient.get(`/api/teams/${teamId}/simulation/diagnostics`) as Promise<SimulationDiagnostics>,

  /** Every Matchup Planner entry's simulated plan. */
  getPlans: (teamId: number) =>
    apiClient.get(`/api/teams/${teamId}/simulation/plans`) as Promise<PlanStatus>,

  /**
   * Owner only. One job per entry, started together. `force` re-runs entries whose
   * plan is up to date. Each entry gets an outcome: queued, or why not.
   */
  submitPlans: (teamId: number, gamePlanTeamIds: number[], force = false) =>
    apiClient.post(`/api/teams/${teamId}/simulation/plans`, { gamePlanTeamIds, force }) as Promise<PlanSubmitResponse>,

  /** Owner only. The job stays unfinished until the engine confirms. */
  cancelPlan: (teamId: number, gamePlanTeamId: number) =>
    apiClient.delete(`/api/teams/${teamId}/simulation/plans/${gamePlanTeamId}`) as Promise<PlanStatus>,

  /** Every replay's and match's grade, in brief. */
  getGrades: (teamId: number) =>
    apiClient.get(`/api/teams/${teamId}/simulation/grades`) as Promise<GradeStatus>,

  /** One replay's or match's grade in full. */
  getGrade: (teamId: number, target: GradeTarget) =>
    apiClient.get(`/api/teams/${teamId}/simulation/grades/${gradePath(target)}`) as Promise<GradeView>,

  /**
   * Owner only. `player` is the user's Showdown name, only for a mirror; `force`
   * re-grades even if the latest grade still holds.
   */
  submitGrade: (teamId: number, target: GradeTarget, options: { player?: string; force?: boolean } = {}) =>
    apiClient.post(`/api/teams/${teamId}/simulation/grades`, {
      replayId: target.replayId ?? null,
      matchId: target.matchId ?? null,
      player: options.player ?? null,
      force: options.force ?? false,
    }) as Promise<GradeView>,

  /** Owner only. The job stays unfinished until the engine confirms. */
  cancelGrade: (teamId: number, target: GradeTarget) =>
    apiClient.delete(`/api/teams/${teamId}/simulation/grades/${gradePath(target)}`) as Promise<GradeView>,
};

function gradePath(target: GradeTarget): string {
  return target.matchId != null ? `matches/${target.matchId}` : `replays/${target.replayId}`;
}

export default simulationApi;
