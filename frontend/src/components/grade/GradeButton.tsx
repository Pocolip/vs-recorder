import { GraduationCap, Loader2 } from "lucide-react";
import type { GradeStatus, GradeTargetStatus } from "../../types";
import { gradeChip, gradeState } from "../../utils/gradeUtils";

interface GradeButtonProps {
  status: GradeStatus | null;
  /** The target's grades, if it has any. */
  grade: GradeTargetStatus | undefined;
  /** "Grade" or "Grade set". */
  label: string;
  /** Why it can't be graded (no open team sheets), or null. */
  unavailableReason: string | null;
  onOpen: () => void;
}

/**
 * A replay's or a match's grade entry point: "Grade" opens the popup, which says what a
 * run costs before starting it; once graded, "View grade" with a one-line state.
 */
export default function GradeButton({ status, grade, label, unavailableReason, onOpen }: GradeButtonProps) {
  if (!status?.enabled) return null;
  const state = gradeState(grade?.job, grade?.result);
  const hasGrade = state !== "none" || grade?.job != null;
  const owner = status.runsLeftToday != null;
  if (!hasGrade && !owner) return null;

  const base =
    "inline-flex shrink-0 items-center gap-1 rounded-md px-2 py-1 text-xs font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50";

  if (!hasGrade) {
    return (
      <button
        type="button"
        onClick={onOpen}
        disabled={unavailableReason != null}
        title={unavailableReason ?? `${label}: the engine scores each of your decisions`}
        className={`${base} text-brand-600 hover:bg-brand-50 dark:text-brand-400 dark:hover:bg-brand-500/10`}
      >
        <GraduationCap className="h-3.5 w-3.5" />
        {label}
      </button>
    );
  }

  const chip = (() => {
    switch (state) {
      case "running":
        return grade?.job?.status === "QUEUED" ? "Queued" : "Grading…";
      case "failed":
        return "Failed";
      case "stale":
        return "Out of date";
      case "graded":
        return grade?.result ? gradeChip(grade.result) : null;
      default:
        return null;
    }
  })();
  const chipClass =
    state === "failed"
      ? "text-red-600 dark:text-red-400"
      : state === "stale" || (state === "graded" && (grade?.result?.costly ?? 0) > 0)
        ? "text-amber-700 dark:text-amber-400"
        : "text-gray-500 dark:text-gray-400";

  return (
    <button
      type="button"
      onClick={onOpen}
      className={`${base} text-brand-600 hover:bg-brand-50 dark:text-brand-400 dark:hover:bg-brand-500/10`}
    >
      {state === "running" ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <GraduationCap className="h-3.5 w-3.5" />}
      {label === "Grade" ? "Grade" : "Set grade"}
      {chip && <span className={`font-normal ${chipClass}`}>· {chip}</span>}
    </button>
  );
}
