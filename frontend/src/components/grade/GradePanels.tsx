import type { GradeDecision, GradeFlag, GradeGame, GradePreview, GradeSet } from "../../types";
import {
  BADGE_CLASS,
  BADGE_LABEL,
  BADGE_TITLE,
  badges,
  gradeForTurn,
  gradedTurns,
  lostLabel,
  points,
  probability,
  protectsLabel,
  share,
} from "../../utils/gradeUtils";

export function Badges({ flags, lost }: { flags: GradeFlag[]; lost: number | null | undefined }) {
  const list = badges(flags, lost);
  if (list.length === 0) return null;
  return (
    <div className="flex flex-wrap gap-1.5">
      {list.map((badge) => (
        <span
          key={badge}
          title={BADGE_TITLE[badge]}
          className={`rounded-full px-2 py-0.5 text-xs font-medium ${BADGE_CLASS[badge]}`}
        >
          {BADGE_LABEL[badge]}
        </span>
      ))}
    </div>
  );
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div>
      <p className="text-xs text-gray-500 dark:text-gray-400">{label}</p>
      <p className="text-sm font-semibold text-gray-800 dark:text-white/90">{value}</p>
    </div>
  );
}

/** One turn's grade: the user's choice, what it lost, and the engine's top choices. */
export function DecisionCard({ decision }: { decision: GradeDecision }) {
  const costly = decision.flags.includes("costly");
  return (
    <div
      className={`rounded-xl border p-4 ${
        costly ? "border-amber-300 dark:border-amber-500/40" : "border-gray-200 dark:border-gray-700"
      }`}
    >
      <div className="mb-2 flex items-start justify-between gap-2">
        <p className="text-xs font-semibold uppercase tracking-wide text-gray-500 dark:text-gray-400">
          Turn {decision.turn}: your choice
        </p>
        <Badges flags={decision.flags} lost={decision.lost} />
      </div>
      <p className="text-sm font-medium text-gray-800 dark:text-white/90">{decision.choice}</p>
      <p className={`mt-2 text-sm ${costly ? "text-amber-700 dark:text-amber-400" : "text-gray-600 dark:text-gray-300"}`}>
        {lostLabel(decision.lost)}.
      </p>
      <div className="mt-3 grid grid-cols-3 gap-3">
        <Stat label="Share of the engine's mix" value={share(decision.weight)} />
        <Stat label="Engine's win probability, your choice" value={probability(decision.winProbability)} />
        <Stat label="With the engine's mix" value={probability(decision.mixWinProbability)} />
      </div>
      {decision.top.length > 0 && (
        <div className="mt-4">
          <p className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-gray-500 dark:text-gray-400">
            The engine's top choices
          </p>
          <ol className="space-y-1.5">
            {decision.top.slice(0, 3).map((option, i) => (
              <li key={i} className="flex items-start justify-between gap-3 text-sm">
                <span className="text-gray-700 dark:text-gray-300">{option.choice}</span>
                <span className="shrink-0 tabular-nums text-gray-500 dark:text-gray-400">
                  {share(option.weight)} · {probability(option.winProbability)}
                </span>
              </li>
            ))}
          </ol>
        </div>
      )}
    </div>
  );
}

function Bring({ lead, back }: { lead: string[]; back: string[] }) {
  return (
    <span>
      {lead.join(" + ")}
      {back.length > 0 && <span className="text-gray-500 dark:text-gray-400"> / {back.join(" + ")}</span>}
    </span>
  );
}

/** The team preview: the user's leads and back against the engine's mix for the matchup. */
export function PreviewCard({ preview }: { preview: GradePreview }) {
  const costly = preview.flags.includes("costly");
  return (
    <div
      className={`rounded-xl border p-4 ${
        costly ? "border-amber-300 dark:border-amber-500/40" : "border-gray-200 dark:border-gray-700"
      }`}
    >
      <div className="mb-2 flex items-start justify-between gap-2">
        <p className="text-xs font-semibold uppercase tracking-wide text-gray-500 dark:text-gray-400">
          Team preview: you brought
        </p>
        <Badges flags={preview.flags} lost={preview.lost} />
      </div>
      <p className="text-sm font-medium text-gray-800 dark:text-white/90">
        <Bring lead={preview.leads} back={preview.back} />
      </p>
      {preview.backsGuessed.length > 0 && (
        <p className="mt-1 text-xs text-gray-500 dark:text-gray-400">
          {preview.backsGuessed.join(" and ")} never came in: the engine's guess for your back.
        </p>
      )}
      <p className={`mt-2 text-sm ${costly ? "text-amber-700 dark:text-amber-400" : "text-gray-600 dark:text-gray-300"}`}>
        {lostLabel(preview.lost)}.
      </p>
      <div className="mt-3 grid grid-cols-3 gap-3">
        <Stat label="These leads in the engine's mix" value={share(preview.leadWeight)} />
        <Stat label="This bring in the mix" value={preview.weight == null ? "Back not seen" : share(preview.weight)} />
        <Stat
          label="Engine's win probability: yours / its mix"
          value={`${probability(preview.winProbability)} / ${probability(preview.mixWinProbability)}`}
        />
      </div>
      <div className="mt-4 grid gap-4 sm:grid-cols-2">
        <PreviewOptions title="The engine's top options" options={preview.top} />
        <PreviewOptions title="What the opponent likely brings" options={preview.opponentTop} />
      </div>
    </div>
  );
}

function PreviewOptions({ title, options }: { title: string; options: GradePreview["top"] }) {
  if (options.length === 0) return null;
  return (
    <div>
      <p className="mb-1.5 text-xs font-semibold uppercase tracking-wide text-gray-500 dark:text-gray-400">{title}</p>
      <ol className="space-y-1">
        {options.slice(0, 3).map((option, i) => (
          <li key={i} className="flex items-start justify-between gap-3 text-sm">
            <span className="text-gray-700 dark:text-gray-300">
              <Bring lead={option.lead} back={option.back} />
            </span>
            <span className="shrink-0 tabular-nums text-gray-500 dark:text-gray-400">{share(option.weight)}</span>
          </li>
        ))}
      </ol>
    </div>
  );
}

/** Every turn the user chose for, as buttons: the current one marked, costly ones in the warning colour. */
export function TurnList({
  game,
  currentTurn,
  onSelect,
}: {
  game: GradeGame;
  currentTurn: number;
  onSelect: (turn: number) => void;
}) {
  const turns = gradedTurns(game);
  return (
    <div className="flex flex-wrap gap-1.5">
      <button
        type="button"
        onClick={() => onSelect(0)}
        className={turnButton(currentTurn <= 0, game.preview?.flags.includes("costly") ?? false, false)}
      >
        Preview
      </button>
      {turns.map((turn) => {
        const grade = gradeForTurn(game, turn);
        const costly = grade.kind === "decision" && grade.decision.flags.includes("costly");
        return (
          <button
            key={turn}
            type="button"
            onClick={() => onSelect(turn)}
            title={grade.kind === "ungraded" ? "Not graded" : undefined}
            className={turnButton(currentTurn === turn, costly, grade.kind === "ungraded")}
          >
            {turn}
          </button>
        );
      })}
    </div>
  );
}

function turnButton(current: boolean, costly: boolean, ungraded: boolean): string {
  const base = "min-w-8 rounded-md border px-2 py-1 text-xs font-medium tabular-nums transition-colors";
  if (current) return `${base} border-brand-500 bg-brand-500 text-white`;
  if (costly)
    return `${base} border-amber-300 bg-amber-50 text-amber-800 hover:bg-amber-100 dark:border-amber-500/40 dark:bg-amber-500/10 dark:text-amber-400`;
  if (ungraded)
    return `${base} border-dashed border-gray-300 text-gray-400 hover:bg-gray-50 dark:border-gray-600 dark:hover:bg-gray-800`;
  return `${base} border-gray-300 text-gray-700 hover:bg-gray-100 dark:border-gray-600 dark:text-gray-300 dark:hover:bg-gray-800`;
}

/** A game's totals. */
export function GameSummary({ game }: { game: GradeGame }) {
  const summary = game.summary;
  if (!summary) return null;
  return (
    <div className="rounded-xl bg-gray-50 p-4 dark:bg-white/[0.03]">
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <Stat label="Decisions graded" value={String(summary.decisions)} />
        <Stat label="Costly" value={String(summary.costly)} />
        <Stat label="Outside the engine's mix" value={String(summary.outside)} />
        <Stat label="Win probability lost, in all" value={`${points(summary.lost)} pts`} />
      </div>
      <p className="mt-3 text-sm text-gray-600 dark:text-gray-300">
        {protectsLabel(summary.protects, summary.engineProtects)}
      </p>
      {summary.ungraded > 0 && (
        <p className="mt-1 text-sm text-gray-500 dark:text-gray-400">
          {summary.ungraded} {summary.ungraded === 1 ? "turn" : "turns"} couldn't be followed, so weren't graded.
        </p>
      )}
    </div>
  );
}

/** A set's leads game by game, and its costliest decisions. */
export function SetSummary({
  set,
  onSelect,
}: {
  set: GradeSet;
  /** Go to a game (1-based) and turn. */
  onSelect: (game: number, turn: number) => void;
}) {
  return (
    <div className="grid gap-4 lg:grid-cols-2">
      <div className="rounded-xl border border-gray-200 p-4 dark:border-gray-700">
        <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-gray-500 dark:text-gray-400">
          Leads, game by game
        </p>
        <ul className="space-y-2">
          {set.leads.map((lead) => (
            <li key={lead.game} className="flex items-start justify-between gap-3 text-sm">
              <button
                type="button"
                onClick={() => onSelect(lead.game, 0)}
                className="text-left text-gray-700 hover:text-brand-600 dark:text-gray-300 dark:hover:text-brand-400"
              >
                <span className="font-medium">Game {lead.game}:</span> {lead.leads.join(" + ")}
                <span className="text-gray-500 dark:text-gray-400"> ({share(lead.leadWeight)} of the mix)</span>
              </button>
              <Badges flags={lead.flags} lost={null} />
            </li>
          ))}
        </ul>
      </div>
      <div className="rounded-xl border border-gray-200 p-4 dark:border-gray-700">
        <p className="mb-2 text-xs font-semibold uppercase tracking-wide text-gray-500 dark:text-gray-400">
          The set's costliest decisions
        </p>
        <ol className="space-y-2">
          {set.costliest.map((item, i) => (
            <li key={i}>
              <button
                type="button"
                onClick={() => onSelect(item.game, item.turn)}
                className="flex w-full items-start justify-between gap-3 text-left text-sm hover:text-brand-600 dark:hover:text-brand-400"
              >
                <span className="text-gray-700 dark:text-gray-300">
                  <span className="font-medium">
                    Game {item.game}, turn {item.turn}:
                  </span>{" "}
                  {item.choice}
                </span>
                <span className="shrink-0 tabular-nums text-amber-700 dark:text-amber-400">−{points(item.lost)} pts</span>
              </button>
            </li>
          ))}
        </ol>
      </div>
    </div>
  );
}
