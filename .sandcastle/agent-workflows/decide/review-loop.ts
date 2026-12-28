// What agent-review.yml does after a review, decided from the review's result
// and the rounds the pull request has used: an action and its reason.
import {
  type Door,
  DOORS,
  knownOrNull,
  LOOP_LABELS,
  markersIn,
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

/** The stop reasons in docs/agents/software-factory.md, "Stop reasons", by name. */
export const STOP_REASONS = {
  "one-way-door": "a one-way door",
  contradiction: "a contradiction in the ticket or spec",
  "security-or-data-loss": "a security or data-loss decision",
  "outside-the-repository": "something outside the repository",
  // Reason 5. The key is the name the review's schema gave it before it was a stop reason.
  "protected-file": "a file the factory may not change",
} as const;

export type StopReason = keyof typeof STOP_REASONS;

export type Severity = "serious" | "minor";

export interface Finding {
  summary: string;
  severity: Severity;
  fixed: boolean;
  /** The stop reason a finding was left unfixed for; null for a fixed one. */
  stop: StopReason | null;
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

/** A finding the review left for a person: one with a stop reason, whatever its severity, or a serious one. */
export const leftForAPerson = ({ severity, fixed, stop }: Pick<Finding, "severity" | "fixed" | "stop">) =>
  !fixed && (stop !== null || severity === "serious");

/** A finding left for a person, as the stop's reason and the verdict's `## Stops` name it. */
const withItsReason = ({ summary, stop }: Pick<Finding, "summary" | "stop">) =>
  `${summary} (${stop ? STOP_REASONS[stop] : "no reason given"})`;

/**
 * What a review's result says, whatever CI does. `fixed`: it fixed serious
 * findings, so its fixes need a fresh review. The reason starts a sentence for
 * `stop` and `passed`, and goes inside one for `fixed`.
 */
export type Judged =
  | { verdict: "stop"; reason: string }
  | { verdict: "fixed"; reason: string; fixed: string }
  | { verdict: "passed"; reason: string; risk: Risk | null; door: Door | null };

export function judge(review: ReviewResult | null): Judged {
  if (!review) return { verdict: "stop", reason: "The review produced no result, so nothing says it passed." };
  const reviewOf = `review of ${short(review.reviewedCommit)}`;
  const left = review.findings.filter(leftForAPerson);
  if (left.length > 0) {
    return {
      verdict: "stop",
      reason: `The ${reviewOf} left ${count(left.length, "finding")} for a person: ${left.map(withItsReason).join("; ")}.`,
    };
  }
  const serious = review.findings.filter((finding) => finding.severity === "serious");
  if (serious.length > 0) {
    return {
      verdict: "fixed",
      reason: `${reviewOf} fixed ${count(serious.length, "serious finding")}`,
      fixed: serious.map((finding) => finding.summary).join("; "),
    };
  }
  // The result comes from the agent's job, so only a known risk or door counts.
  const risk = review.risk && knownOrNull(RISKS, review.risk.value) ? review.risk : null;
  const door = review.door && knownOrNull(DOORS, review.door.value) ? review.door : null;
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
  return { verdict: "passed", risk: risk?.value ?? null, door: door?.value ?? null, reason: `${found}\n\n${judged}` };
}

/** What follows on a spec's pull request or a person's; on a single ticket's, after-review.ts decides. */
export function nextLoopStep(facts: LoopFacts): LoopStep {
  const { review } = facts;
  const judged = judge(review);
  if (judged.verdict === "stop" || !review) return { action: "stop", reason: judged.reason };
  if (judged.verdict === "fixed") {
    const rounds = roundsUsed(facts);
    if (rounds.length >= EXTRA_ROUNDS) {
      return roundsUsedUp(rounds, `the ${judged.reason} again`, `This review: fixed ${judged.fixed}, now at ${short(review.head)}.`);
    }
    const round = rounds.length + 1;
    return {
      action: "review-again",
      round,
      label: REVIEW,
      marker: roundMarker("review", REVIEW),
      reason:
        `Round ${round} of ${EXTRA_ROUNDS}: the ${judged.reason}, so a fresh review checks ` +
        `${short(review.head)}. Fixed: ${judged.fixed}.`,
    };
  }
  // The reviewer's own minor fixes are in the result, so it is for the head after them.
  const marker = reviewedMarker({ commit: review.head, risk: judged.risk, door: judged.door });
  return { action: "pass", marker, reason: judged.reason };
}

/** A finding as the review's structured output gives it, where it was left included. */
export interface VerdictFinding extends Finding {
  path: string | null;
  line: number | null;
  /** The inline comment: the rule or spec line it breaks, and what to do instead. */
  body: string | null;
}

/**
 * The verdict with its `## Stops` section made from the findings left for a
 * person, so a stop is never only in its text: in place of the agent's own
 * section, or else before the retro's list, or at the end.
 */
export function withStops(verdict: string, findings: VerdictFinding[]): string {
  const left = findings.filter(leftForAPerson);
  const items = left.map((finding) => {
    const where = finding.path ? ` \`${finding.path}${finding.line ? `:${finding.line}` : ""}\`` : "";
    const body = finding.body ? `\n\n${finding.body.replace(/^/gm, "  ")}` : "";
    return `- ${withItsReason(finding)}${where}${body}`;
  });
  const section = ["## Stops", "", ...(items.length > 0 ? items : ["None."]), ""];
  const lines = verdict.split("\n");
  const start = lines.findIndex((line) => /^## Stops\s*$/.test(line));
  if (start >= 0) {
    const next = lines.findIndex((line, i) => i > start && line.startsWith("## "));
    return [...lines.slice(0, start), ...section, ...lines.slice(next >= 0 ? next : lines.length)].join("\n");
  }
  const retro = lines.findIndex((line) => line.startsWith("## Rules this review wanted"));
  if (retro >= 0) return [...lines.slice(0, retro), ...section, ...lines.slice(retro)].join("\n");
  return [verdict.replace(/\n*$/, ""), "", ...section].join("\n");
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
  const announced: Round[] = markersIn(history.comments, readRoundMarker).map(({ marker, at, body }) => ({
    ...marker,
    at,
    summary: body.split("\n\n")[0],
  }));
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
export function roundsUsedUp(rounds: Pick<Round, "summary">[], again: string, last: string): { action: "stop"; reason: string } {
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
