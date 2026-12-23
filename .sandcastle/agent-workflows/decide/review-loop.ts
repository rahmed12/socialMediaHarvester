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

/** How likely the change is to break something: low, or not (high). */
export const RISKS = ["low", "high"] as const;
export type Risk = (typeof RISKS)[number];

/** Two-way: reverting the commit fully undoes the change. One-way: it does not. */
export const DOORS = ["two-way", "one-way"] as const;
export type Door = (typeof DOORS)[number];

export interface ReviewResult {
  /** The pull request's head the review started from. */
  reviewedCommit: string;
  /** The head after the review's own fixes: reviewedCommit when it made none. */
  head: string;
  findings: Finding[];
  /** The review's judgement of the change as a whole; null when it gave none. */
  risk: { level: Risk; reason: string } | null;
  door: { kind: Door; reason: string } | null;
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
  | { action: "pass"; marker: string; reason: string }
  | { action: "stop"; reason: string }
  | { action: "review-again"; round: number; label: string; marker: string; reason: string };

/** The label that starts a review. */
export const REVIEW = "agent:review";

/** The label that starts the implementer on a pull request, a CI fix included. */
export const IMPLEMENT = "agent:implement";

/**
 * The labels that start another round on a pull request: a fresh review, and
 * a CI fix. One a person adds starts the count again.
 */
export const LOOP_LABELS = [REVIEW, IMPLEMENT];

/** The extra rounds a pull request gets after its first review. */
export const EXTRA_ROUNDS = 2;

/**
 * Why the factory adds a loop label itself. `review`: a fresh review after
 * serious fixes, one of the extra rounds. `ci`: the implementer fixing a CI
 * failure, a round too, counted with the reviews. `update`: a fresh review
 * after update-branch resolved conflicts, which `main` moving caused, so it is
 * the factory's label but not a round. `unreviewed`: a fresh review of commits
 * that passed CI but that no passing review is for, such as a CI fix's; not a
 * round, since what made the commits was one, or was a person's.
 */
export type RoundKind = "review" | "ci" | "update" | "unreviewed";

const COUNTED: RoundKind[] = ["review", "ci"];

/**
 * Ends the comment the factory posts just before it adds a loop label itself,
 * so a later run knows the label was not a person's, and counts the round:
 * `<!-- factory:round <kind> <label> -->`.
 */
export const roundMarker = (kind: RoundKind, label: string) => `<!-- factory:round ${kind} ${label} -->`;

/**
 * Ends the comment review's finish job posts on a passing review: the commit
 * its result is for, the head after its own fixes, and the risk and door the
 * review stated, `none` for either it did not (results.ts, merge.ts).
 */
export const reviewedMarker = (commit: string, risk: Risk | "none", door: Door | "none") =>
  `<!-- factory:reviewed ${commit} risk:${risk} door:${door} -->`;

/**
 * Ends update-branch's report on a clean merge of the base: the merge, and the
 * head it merged into, whose results it keeps (results.ts).
 */
export const cleanMergeMarker = (merge: string, parent: string) => `<!-- factory:clean-merge ${merge} ${parent} -->`;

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
  // The reviewer's own minor fixes are in the result, so it is for the head after them.
  // The result comes from the agent's job, so only a known risk or door counts.
  const risk = review.risk && (RISKS as readonly string[]).includes(review.risk.level) ? review.risk : null;
  const door = review.door && (DOORS as readonly string[]).includes(review.door.kind) ? review.door : null;
  const marker = reviewedMarker(review.head, risk?.level ?? "none", door?.kind ?? "none");
  const judged = [
    risk ? `Risk: ${risk.level}. ${risk.reason}` : "Risk: not stated, so the review cannot count as low risk.",
    door ? `Door: ${door.kind}. ${door.reason}` : "Door: not stated, so the review cannot count as a two-way door.",
  ].join("\n");
  const fixedMinor = review.findings.filter((finding) => finding.fixed).length;
  const found =
    review.findings.length === 0
      ? `The ${reviewOf} found nothing.`
      : `The ${reviewOf} found nothing serious: ` +
        `${count(review.findings.length, "minor finding")}, ${fixedMinor} fixed.`;
  return { action: "pass", marker, reason: `${found}\n\n${judged}` };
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

export interface Round {
  kind: string;
  label: string;
  at: number;
  /** The first paragraph of the round's comment. */
  summary: string;
}

/** The factory's rounds since a person last added a loop label. */
export function roundsUsed(facts: Pick<LoopFacts, "labelsAdded" | "comments">): Round[] {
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
