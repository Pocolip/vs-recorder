import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import GradeModal from "./GradeModal";
import { simulationApi } from "../../services/api/simulationApi";
import { gradeJob, gradeStatus, gradedReplay, setGradeView } from "../../test/gradeFixtures";
import type { GradeStatus, GradeView } from "../../types";

vi.mock("../../services/api/simulationApi", () => ({
  simulationApi: { getGrade: vi.fn(), submitGrade: vi.fn(), cancelGrade: vi.fn() },
}));
vi.mock("../../services/replayService", () => ({ getById: vi.fn() }));

const replays = [gradedReplay(11, 1), gradedReplay(12, 2), gradedReplay(13, 3)];

async function renderModal(view: GradeView, status: GradeStatus = gradeStatus()) {
  vi.mocked(simulationApi.getGrade).mockResolvedValue(view);
  const onChanged = vi.fn();
  render(
    <GradeModal
      isOpen
      onClose={vi.fn()}
      teamId={7}
      target={{ matchId: 5 }}
      replays={replays}
      status={status}
      onChanged={onChanged}
      title="Set grade: vs opponent"
    />,
  );
  await screen.findByText("Set grade: vs opponent");
  await waitFor(() => expect(simulationApi.getGrade).toHaveBeenCalledWith(7, { matchId: 5 }));
  return { onChanged };
}

/** What Showdown's viewer in the frame sends. */
function viewerSays(data: Record<string, unknown>) {
  const frame = document.querySelector("iframe") as HTMLIFrameElement;
  act(() => {
    window.dispatchEvent(
      new MessageEvent("message", { data: { source: "vsr-replay-viewer", ...data }, source: frame.contentWindow }),
    );
  });
  return frame;
}

describe("GradeModal", () => {
  it("shows a set's games as they arrive", async () => {
    await renderModal(setGradeView(1));

    expect(await screen.findByText("1 of 3 games graded")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Game 1 · 1 costly" })).toBeTruthy();
    expect(screen.getByRole("button", { name: "Game 2 · grading…" })).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Set summary" })).toBeNull();
    // Before the first turn: the team preview.
    expect(screen.getByText("Team preview: you brought")).toBeTruthy();
    expect(screen.getByText("Cancel")).toBeTruthy();

    fireEvent.click(screen.getByRole("button", { name: "Game 2 · grading…" }));
    expect(screen.getByText("This game is still being graded.")).toBeTruthy();
  });

  it("follows the viewer's turn, and seeks it from the turn list", async () => {
    await renderModal(setGradeView(3));
    await screen.findByText("Team preview: you brought");

    const frame = viewerSays({ type: "turn", turn: 1 });
    expect(screen.getByText("Turn 1: your choice")).toBeTruthy();
    expect(screen.getByText("Whimsicott: Moonblast → their Staraptor + Kingambit: switch to Basculegion")).toBeTruthy();
    expect(screen.getByTitle(/Lost 5 points or more/).textContent).toBe("Costly");
    expect(screen.getByText("Lost 16.2 points of the engine's win probability.")).toBeTruthy();
    expect(screen.getByText("The engine's top choices")).toBeTruthy();

    // Turn 2's choice was the engine's own pick: no badge.
    const post = vi.spyOn(frame.contentWindow as Window, "postMessage");
    viewerSays({ type: "ready" });
    fireEvent.click(screen.getByRole("button", { name: "2" }));
    expect(post).toHaveBeenCalledWith({ source: "vsr-grade", type: "seek", turn: 2 }, "*");
    expect(screen.getByText("Turn 2: your choice")).toBeTruthy();
    expect(screen.queryByTitle(/Lost 5 points or more/)).toBeNull();
  });

  it("ignores messages from other frames", async () => {
    await renderModal(setGradeView(3));
    await screen.findByText("Team preview: you brought");
    act(() => {
      window.dispatchEvent(
        new MessageEvent("message", { data: { source: "vsr-replay-viewer", type: "turn", turn: 1 }, source: window }),
      );
    });
    expect(screen.queryByText("Turn 1: your choice")).toBeNull();
  });

  it("summarizes a complete set and goes to its costliest decisions", async () => {
    await renderModal(setGradeView(3));
    fireEvent.click(await screen.findByRole("button", { name: "Set summary" }));
    expect(screen.getByText("Leads, game by game")).toBeTruthy();
    expect(screen.getByText("The set's costliest decisions")).toBeTruthy();

    fireEvent.click(screen.getByText("Game 3, turn 4:"));
    expect(screen.getByText("Turn 4: your choice")).toBeTruthy();
    expect(screen.getByText("Charizard: Protect + Whimsicott: Moonblast → their Tyranitar")).toBeTruthy();
  });

  it("asks which player the user was in a mirror", async () => {
    vi.mocked(simulationApi.submitGrade).mockResolvedValue(setGradeView(0, { job: gradeJob("QUEUED"), info: null }));
    const { onChanged } = await renderModal({
      ...setGradeView(0, { info: null }),
      job: gradeJob("FAILED", {
        errorCode: "player_needed",
        errorMessage: "Both players used this team. Choose which one was you.",
      }),
    });

    expect(await screen.findByText("Which player were you?")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "user" }));
    await waitFor(() =>
      expect(simulationApi.submitGrade).toHaveBeenCalledWith(7, { matchId: 5 }, { player: "user", force: true }),
    );
    expect(onChanged).toHaveBeenCalled();
  });

  it("offers a grade with the queue's wait, and shows a stale grade", async () => {
    vi.mocked(simulationApi.submitGrade).mockResolvedValue(setGradeView(0, { job: gradeJob("QUEUED"), info: null }));
    await renderModal({ ...setGradeView(0), job: null, info: null, set: null });
    expect(await screen.findByText(/Not graded yet/)).toBeTruthy();
    expect(screen.getByText(/9 grades left today/)).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: "Grade set" }));
    await waitFor(() => expect(simulationApi.submitGrade).toHaveBeenCalledWith(7, { matchId: 5 }, {}));
  });

  it("marks a grade out of date", async () => {
    const view = setGradeView(3);
    await renderModal({ ...view, info: { ...view.info!, stale: true, staleReason: "MODEL" } });
    expect(await screen.findByText("The engine has a newer model since this grade.")).toBeTruthy();
    expect(screen.getByRole("button", { name: "Re-grade" })).toBeTruthy();
  });

  it("lets collaborators view but not grade", async () => {
    await renderModal(setGradeView(3), gradeStatus({ canRun: false, runsLeftToday: null }));
    await screen.findByText("Team preview: you brought");
    expect(screen.queryByRole("button", { name: "Re-grade" })).toBeNull();
  });
});
