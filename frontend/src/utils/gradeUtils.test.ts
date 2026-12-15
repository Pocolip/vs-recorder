import { describe, expect, it } from "vitest";
import {
  badges,
  battleLogText,
  describeGradeProgress,
  gradeErrorMessage,
  gradeForTurn,
  gradeState,
  gradedTurns,
  hasOpenTeamSheets,
  lostLabel,
  needsPlayer,
  playersOf,
  points,
  protectsLabel,
  share,
} from "./gradeUtils";
import { gradeJob, gradedReplay, sampleGames, setGradeView } from "../test/gradeFixtures";

describe("gradeUtils", () => {
  it("only costly choices get the warning; outside the mix with nothing lost is as good", () => {
    expect(badges(["outside", "costly"], 0.16)).toEqual(["costly"]);
    expect(badges(["outside"], 0.03)).toEqual(["outside"]);
    expect(badges(["outside"], 0.002)).toEqual(["asGood"]);
    // A set's leads carry no lost: only "outside".
    expect(badges(["outside"], null)).toEqual(["outside"]);
    expect(badges(["hidden"], 0)).toEqual(["hidden"]);
    expect(badges([], 0)).toEqual([]);
  });

  it("formats shares, points and what was lost", () => {
    expect(share(0.9151)).toBe("92%");
    expect(share(0.004)).toBe("<1%");
    expect(share(0)).toBe("0%");
    expect(share(null)).toBe("—");
    expect(points(0.1622)).toBe("16.2");
    expect(points(0)).toBe("0");
    expect(lostLabel(0.1622)).toBe("Lost 16.2 points of the engine's win probability");
    expect(lostLabel(0)).toBe("Lost nothing against the engine's mix");
    expect(protectsLabel(1, 3.1)).toBe("You chose Protect 1 time where the engine would 3.1 times.");
    expect(protectsLabel(0, 1.1037)).toBe("You chose Protect 0 times where the engine would 1.1 times.");
  });

  it("finds a turn's grade", () => {
    const game = sampleGames[0];
    const first = gradeForTurn(game, 1);
    expect(first.kind).toBe("decision");
    expect(first.kind === "decision" && first.decision.lost).toBe(0.1622);
    expect(gradeForTurn(game, 99).kind).toBe("none");
    const partial = { ...game, ungraded: [{ turn: 7, line: 120, reason: "unmatched" }] };
    expect(gradeForTurn(partial, 7).kind).toBe("ungraded");
    expect(gradedTurns(partial)).toEqual([1, 2, 3, 4, 5, 6, 7]);
  });

  it("reads the replay's sheets, log and players", () => {
    const replay = gradedReplay(1);
    expect(hasOpenTeamSheets(replay)).toBe(true);
    expect(hasOpenTeamSheets({ ...replay, openTeamSheets: false })).toBe(false);
    expect(hasOpenTeamSheets({ battleLog: '{"log":"|showteam|p1|x"}' })).toBe(true);
    expect(hasOpenTeamSheets({ battleLog: null })).toBe(false);
    expect(battleLogText(replay)).toContain("|turn|1");
    expect(playersOf(replay)).toEqual(["user", "opponent"]);
    expect(playersOf({ battleLog: "not json" })).toEqual([]);
  });

  it("describes progress, errors and the card's state", () => {
    expect(describeGradeProgress("games 1/3")).toBe("1 of 3 games graded");
    expect(gradeErrorMessage("no_team_sheet", null)).toBe("Only games with open team sheets can be graded.");
    expect(gradeErrorMessage("team_mismatch", "Custom")).toBe("Custom");
    expect(needsPlayer(gradeJob("FAILED", { errorCode: "player_needed" }))).toBe(true);
    expect(needsPlayer(gradeJob("FAILED", { errorCode: "no_team_sheet" }))).toBe(false);

    const view = setGradeView();
    expect(gradeState(view.job, view.info)).toBe("graded");
    expect(gradeState(gradeJob("RUNNING"), view.info)).toBe("running");
    expect(gradeState(gradeJob("FAILED", { id: "newer" }), view.info)).toBe("failed");
    expect(gradeState(view.job, { ...view.info!, stale: true, staleReason: "MODEL" })).toBe("stale");
    expect(gradeState(null, null)).toBe("none");
  });
});
