// What agent-review.yml does after a review, decided from the review's result
// and the rounds the pull request has used: an action and its reason.

/**
 * Why a review leaves a finding to a person: the stop reasons in
 * docs/agents/software-factory.md, "Stop reasons", and a fix in the files only
 * a person changes (push.ts).
 */
export const STOP_REASONS = {
  "one-way-door": "a one-way door",
  contradiction: "a contradiction in the ticket or spec",
  "security-or-data-loss": "a security or data-loss decision",
  "outside-the-repository": "something outside the repository",
  "protected-file": "its fix is in .github/ or .sandcastle/, which the review may not change",
} as const;

export type StopReason = keyof typeof STOP_REASONS;

export type Severity = "serious" | "minor";

export interface Finding {
  summary: string;
  severity: Severity;
  fixed: boolean;
  /** Why a finding was left unfixed; null for a fixed one. */
  stop: StopReason | null;
}

export interface ReviewResult {
  /** The pull request's head the review started from. */
  reviewedCommit: string;
  /** The head after the review's own fixes: reviewedCommit when it made none. */
  head: string;
  findings: Finding[];
}

export interface LoopFacts {
  /** The result of the review this run just finished. */
  review: ReviewResult | null;
  /** Every label added to the pull request, oldest first, from its events. */
  labelsAdded: { label: string; at: string }[];
  /** Comments by people with write access, the factory's included, oldest first. */
  comments: { body: string; at: string }[];
}

export type LoopStep =
  | { action: "pass"; reason: string }
  | { action: "stop"; reason: string }
  | { action: "review-again"; round: number; label: string; marker: string; reason: string };

/** The label that starts a review. */
export const REVIEW = "agent:review";

/**
 * The labels that start another round on a pull request: a fresh review, and
 * (next) a CI fix. One a person adds starts the count again.
 */
export const LOOP_LABELS = [REVIEW, "agent:implement"];

/** The extra rounds a pull request gets after its first review. */
export const EXTRA_ROUNDS = 2;

/**
 * Why the factory adds a loop label itself. `review`: a fresh review after
 * serious fixes, one of the extra rounds. `update`: a fresh review after
 * update-branch resolved conflicts, which `main` moving caused, so it is the
 * factory's label but not a round.
 */
export type RoundKind = "review" | "update";

const COUNTED: RoundKind[] = ["review"];

/**
 * Ends the comment the factory posts just before it adds a loop label itself,
 * so a later run knows the label was not a person's, and counts the round:
 * `<!-- factory:round <kind> <label> -->`.
 */
export const roundMarker = (kind: RoundKind, label: string) => `<!-- factory:round ${kind} ${label} -->`;

export function nextLoopStep(facts: LoopFacts): LoopStep {
  const { review } = facts;
  if (!review) return { action: "stop", reason: "The review produced no result, so nothing says it passed." };
  const reviewOf = `review of ${short(review.reviewedCommit)}`;
  const serious = review.findings.filter((finding) => finding.severity === "serious");
  const left = serious.filter((finding) => !finding.fixed);
  if (left.length > 0) {
    const why = ({ summary, stop }: Finding) => `${summary} (${stop ? STOP_REASONS[stop] : "no reason given"})`;
    return {
      action: "stop",
      reason: `The ${reviewOf} left ${count(left.length, "serious finding")} for a person: ${left.map(why).join("; ")}.`,
    };
  }
  if (serious.length > 0) {
    const fixed = `fixed ${count(serious.length, "serious finding")}`;
    const what = serious.map((finding) => finding.summary).join("; ");
    const rounds = roundsUsed(facts);
    if (rounds.length >= EXTRA_ROUNDS) {
      return {
        action: "stop",
        reason: [
          `The ${EXTRA_ROUNDS} extra rounds are used up, and the ${reviewOf} ${fixed} again, so a person takes over. The rounds:`,
          "",
          ...rounds.map((round) => `- ${round.summary}`),
          `- This review: fixed ${what}, now at ${short(review.head)}.`,
        ].join("\n"),
      };
    }
    const round = rounds.length + 1;
    return {
      action: "review-again",
      round,
      label: REVIEW,
      marker: roundMarker("review", REVIEW),
      reason:
        `Round ${round} of ${EXTRA_ROUNDS}: the ${reviewOf} ${fixed}, so a fresh review checks ` +
        `${short(review.head)}. Fixed: ${what}.`,
    };
  }
  if (review.findings.length === 0) return { action: "pass", reason: `The ${reviewOf} found nothing.` };
  const fixedMinor = review.findings.filter((finding) => finding.fixed).length;
  return {
    action: "pass",
    reason:
      `The ${reviewOf} found nothing serious: ` +
      `${count(review.findings.length, "minor finding")}, ${fixedMinor} fixed.`,
  };
}

const short = (sha: string) => sha.slice(0, 7);

const count = (n: number, noun: string) => `${n} ${noun}${n === 1 ? "" : "s"}`;

/** A round marker ending its comment, not one quoted inside it. */
const MARKER = /<!-- factory:round (\S+) (\S+) -->\s*$/;

/**
 * How soon after its comment the factory's own label must follow. A label
 * call that failed leaves its comment unanswered, and a person's label much
 * later is still a person's.
 */
const ANNOUNCED_WITHIN = 10 * 60 * 1000;

interface Round {
  kind: string;
  label: string;
  at: number;
  /** The first paragraph of the round's comment. */
  summary: string;
}

/** The factory's rounds since a person last added a loop label. */
function roundsUsed(facts: LoopFacts): Round[] {
  const announced: Round[] = facts.comments.flatMap(({ body, at }) => {
    const match = MARKER.exec(body);
    return match ? [{ kind: match[1], label: match[2], at: Date.parse(at), summary: body.split("\n\n")[0] }] : [];
  });
  const labels = facts.labelsAdded
    .filter(({ label }) => LOOP_LABELS.includes(label))
    .map(({ label, at }) => ({ label, at: Date.parse(at) }));
  let rounds: Round[] = [];
  for (const added of labels) {
    const announcement = announced.find(
      (round) => round.label === added.label && round.at <= added.at && added.at - round.at <= ANNOUNCED_WITHIN,
    );
    if (announcement) {
      announced.splice(announced.indexOf(announcement), 1);
      if ((COUNTED as string[]).includes(announcement.kind)) rounds.push(announcement);
    } else {
      rounds = [];
    }
  }
  return rounds;
}
