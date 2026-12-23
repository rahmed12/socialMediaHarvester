// What agent-review.yml does after a review, decided from the review's result
// and the rounds the pull request has used: an action and its reason.
import {
  type Door,
  DOORS,
  known,
  LOOP_LABELS,
  type PullRequestHistory,
  readRoundMarker,
  REVIEW,
  reviewedMarker,
  type Risk,
  RISKS,
  type RoundKind,
  roundMarker,
  short,
} from "./factory.ts";
import { ONLY_A_PERSON_CHANGES } from "./push.ts";

/** The stop reasons in docs/agents/software-factory.md, "Stop reasons". */
export const STOP_REASONS = {
  "one-way-door": "a one-way door",
  contradiction: "a contradiction in the ticket or spec",
  "security-or-data-loss": "a security or data-loss decision",
  "outside-the-repository": "something outside the repository",
} as const;

export type StopReason = keyof typeof STOP_REASONS;

/**
 * Why a review leaves a serious finding to a person: one of the stop reasons,
 * or a fix in the files only a person changes, which is no stop reason, only
 * work the review may not do.
 */
export const WHY_LEFT = {
  ...STOP_REASONS,
  "protected-file": `its fix is in ${ONLY_A_PERSON_CHANGES.join(" or ")}, which the review may not change`,
} as const;

export type WhyLeft = keyof typeof WHY_LEFT;

export type Severity = "serious" | "minor";

export interface Finding {
  summary: string;
  severity: Severity;
  fixed: boolean;
  /** Why a finding was left unfixed; null for a fixed one. */
  stop: WhyLeft | null;
}

/** One of the review's judgements of the change as a whole, with its reason. */
export interface Judgement<T> {
  value: T;
  reason: string;
}

export interface ReviewResult {
  /** The pull request's head the review started from. */
  reviewedCommit: string;
  /** The head after the review's own fixes: reviewedCommit when it made none. */
  head: string;
  findings: Finding[];
  /** Null when the review gave none. */
  risk: Judgement<Risk> | null;
  door: Judgement<Door> | null;
}

export interface LoopFacts extends PullRequestHistory {
  /** The result of the review this run just finished. */
  review: ReviewResult | null;
}

export type LoopStep =
  | { action: "pass"; marker: string; reason: string }
  | { action: "stop"; reason: string }
  | { action: "review-again"; round: number; label: string; marker: string; reason: string };

/** The extra rounds a pull request gets after its first review. */
export const EXTRA_ROUNDS = 2;

/** The kinds of the factory's own loop labels that are rounds. */
const COUNTED: RoundKind[] = ["review", "ci"];

export function nextLoopStep(facts: LoopFacts): LoopStep {
  const { review } = facts;
  if (!review) return { action: "stop", reason: "The review produced no result, so nothing says it passed." };
  const reviewOf = `review of ${short(review.reviewedCommit)}`;
  const serious = review.findings.filter((finding) => finding.severity === "serious");
  const left = serious.filter((finding) => !finding.fixed);
  if (left.length > 0) {
    const why = ({ summary, stop }: Finding) => `${summary} (${stop ? WHY_LEFT[stop] : "no reason given"})`;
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
      return roundsUsedUp(rounds, `the ${reviewOf} ${fixed} again`, `This review: fixed ${what}, now at ${short(review.head)}.`);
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
  const risk = review.risk && known(RISKS, review.risk.value) ? review.risk : null;
  const door = review.door && known(DOORS, review.door.value) ? review.door : null;
  const marker = reviewedMarker({ commit: review.head, risk: risk?.value ?? null, door: door?.value ?? null });
  const judged = [
    risk ? `Risk: ${risk.value}. ${risk.reason}` : "Risk: not stated, so the review cannot count as low risk.",
    door ? `Door: ${door.value}. ${door.reason}` : "Door: not stated, so the review cannot count as a two-way door.",
  ].join("\n");
  const fixedMinor = review.findings.filter((finding) => finding.fixed).length;
  const found =
    review.findings.length === 0
      ? `The ${reviewOf} found nothing.`
      : `The ${reviewOf} found nothing serious: ` +
        `${count(review.findings.length, "minor finding")}, ${fixedMinor} fixed.`;
  return { action: "pass", marker, reason: `${found}\n\n${judged}` };
}

const count = (n: number, noun: string) => `${n} ${noun}${n === 1 ? "" : "s"}`;

/**
 * How soon after its comment the factory's own label must follow. A label
 * call that failed leaves its comment unanswered, and a person's label much
 * later is still a person's.
 */
const ANNOUNCED_WITHIN = 10 * 60 * 1000;

export interface Round {
  kind: RoundKind;
  label: string;
  at: number;
  /** The first paragraph of the round's comment. */
  summary: string;
}

/** The factory's rounds since a person last added a loop label. */
export function roundsUsed(history: PullRequestHistory): Round[] {
  const announced: Round[] = history.comments.flatMap(({ body, at }) => {
    const marker = readRoundMarker(body);
    return marker ? [{ ...marker, at: Date.parse(at), summary: body.split("\n\n")[0] }] : [];
  });
  const labels = history.labelsAdded
    .filter(({ label }) => LOOP_LABELS.includes(label))
    .map(({ label, at }) => ({ label, at: Date.parse(at) }));
  let rounds: Round[] = [];
  for (const added of labels) {
    const announcement = announced.find(
      (round) => round.label === added.label && round.at <= added.at && added.at - round.at <= ANNOUNCED_WITHIN,
    );
    if (announcement) {
      announced.splice(announced.indexOf(announcement), 1);
      if (COUNTED.includes(announcement.kind)) rounds.push(announcement);
    } else {
      rounds = [];
    }
  }
  return rounds;
}

/** The stop once the extra rounds are used up: what happened again, each round, and this one. */
export function roundsUsedUp(rounds: Round[], again: string, last: string): { action: "stop"; reason: string } {
  return {
    action: "stop",
    reason: [
      `The ${EXTRA_ROUNDS} extra rounds are used up, and ${again}, so a person takes over. The rounds:`,
      "",
      ...rounds.map((round) => `- ${round.summary}`),
      `- ${last}`,
    ].join("\n"),
  };
}
