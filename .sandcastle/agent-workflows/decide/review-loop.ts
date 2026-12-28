// What agent-review.yml does after a review, decided from the review's result
// and the rounds the pull request has used: an action and its reason.
import {
  type Door,
  DOORS,
  IMPLEMENT,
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
  /** The stop reason a finding was left for a person for; null for a fixed one, and for one left for the implementer. */
  stop: StopReason | null;
  /** What to do about a finding the review left: decided for the implementer, or with a stop reason, the option to propose. */
  answer: string | null;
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
  /** Whether a finding left for the implementer starts one: only on the factory's own work (isTheFactorysToChange, chain.ts). */
  implementerFollows: boolean;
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

type Stopping = Finding & { stop: StopReason };

/** A finding the review left for a person: one with a stop reason, whatever its severity. */
const leftForAPerson = (finding: Finding): finding is Stopping => !finding.fixed && finding.stop !== null;

/** One it left for the implementer: anything else it did not fix. */
const leftForTheImplementer = ({ fixed, stop }: Finding) => !fixed && stop === null;

/** Its summary inside a sentence, without the mark the agent may have ended it with. */
const inASentence = ({ summary }: Pick<Finding, "summary">) => summary.replace(/[.?!]$/, "");

/** Its summary as a sentence of its own. */
const asASentence = ({ summary }: Pick<Finding, "summary">) => (/[.?!]$/.test(summary) ? summary : `${summary}.`);

/** A finding left for a person, as the stop's reason and the verdict's `## Stops` name it. */
const withItsReason = (finding: Stopping) => `${inASentence(finding)} (${STOP_REASONS[finding.stop]})`;

const NO_OPTION = "The review named no option.";

/** What introduces the option the factory proposes to a person. */
const WOULD_TAKE = "The factory would take";

/** The findings as a stop lists them, each with the option the factory would take. */
const withOptions = <F extends Finding>(findings: F[], named: (finding: F) => string) =>
  findings.map((finding) => `- ${named(finding)} ${finding.answer ? `${WOULD_TAKE}: ${finding.answer}` : NO_OPTION}`).join("\n");

/**
 * What a review's result says, whatever CI does. `left`: it left findings for
 * the implementer. `fixed`: it fixed serious findings, so its fixes need a
 * fresh review. The reason starts a sentence for `stop` and `passed`, and goes
 * inside one for `left` and `fixed`.
 */
export type Judged =
  | { verdict: "stop"; reason: string }
  | { verdict: "left"; reason: string; findings: Finding[] }
  | { verdict: "fixed"; reason: string; fixed: string }
  | { verdict: "passed"; reason: string; risk: Risk | null; door: Door | null };

export function judge(review: ReviewResult | null): Judged {
  if (!review) return { verdict: "stop", reason: "The review produced no result, so nothing says it passed." };
  const reviewOf = `review of ${short(review.reviewedCommit)}`;
  const left = review.findings.filter(leftForAPerson);
  if (left.length > 0) {
    return {
      verdict: "stop",
      reason:
        `The ${reviewOf} left ${count(left.length, "finding")} for a person:\n\n` + withOptions(left, (finding) => `${withItsReason(finding)}.`),
    };
  }
  const forTheImplementer = review.findings.filter(leftForTheImplementer);
  if (forTheImplementer.length > 0) {
    return {
      verdict: "left",
      reason:
        `${reviewOf} left ${count(forTheImplementer.length, "finding")} for the implementer: ` +
        forTheImplementer.map(inASentence).join("; "),
      findings: forTheImplementer,
    };
  }
  const serious = review.findings.filter((finding) => finding.severity === "serious");
  if (serious.length > 0) {
    return {
      verdict: "fixed",
      reason: `${reviewOf} fixed ${count(serious.length, "serious finding")}`,
      fixed: serious.map(inASentence).join("; "),
    };
  }
  // The result comes from the agent's job, so only a known risk or door counts.
  const risk = review.risk && knownOrNull(RISKS, review.risk.value) ? review.risk : null;
  const door = review.door && knownOrNull(DOORS, review.door.value) ? review.door : null;
  const judged = [
    risk ? `Risk: ${risk.value}. ${risk.reason}` : "Risk: not stated, so the review cannot count as low risk.",
    door ? `Door: ${door.value}. ${door.reason}` : "Door: not stated, so the review cannot count as a two-way door.",
  ].join("\n");
  const found =
    review.findings.length === 0
      ? `The ${reviewOf} found nothing.`
      : `The ${reviewOf} found nothing serious: ` +
        `${count(review.findings.length, "minor finding")}, all fixed.`;
  return { verdict: "passed", risk: risk?.value ?? null, door: door?.value ?? null, reason: `${found}\n\n${judged}` };
}

/** How the comment that starts the implementer on a review's findings ends. */
export const BUILDS_ITS_ANSWERS = "so the implementer builds its answers, then a fresh review checks the result.";

/** What follows on a spec's pull request or a person's; on a single ticket's, after-review.ts decides. */
export function nextLoopStep(facts: LoopFacts): LoopStep {
  const { review } = facts;
  const judged = judge(review);
  if (judged.verdict === "stop" || !review) return { action: "stop", reason: judged.reason };
  if (judged.verdict === "left" && !facts.implementerFollows) {
    return {
      action: "stop",
      reason:
        `The review of ${short(review.reviewedCommit)} left ${count(judged.findings.length, "finding")}, and no implementer ` +
        `starts by itself on this pull request:\n\n${withOptions(judged.findings, asASentence)}`,
    };
  }
  if (judged.verdict === "fixed" || judged.verdict === "left") {
    const rounds = roundsUsed(facts);
    if (rounds.length >= EXTRA_ROUNDS) {
      return judged.verdict === "fixed"
        ? roundsUsedUp(rounds, `the ${judged.reason} again`, `This review: fixed ${judged.fixed}, now at ${short(review.head)}.`)
        : roundsUsedUp(rounds, `the ${judged.reason}`, "This review: its verdict lists them.");
    }
    const round = rounds.length + 1;
    if (judged.verdict === "left") {
      return {
        action: "review-again",
        round,
        label: IMPLEMENT,
        marker: roundMarker("review", IMPLEMENT),
        reason: `Round ${round} of ${EXTRA_ROUNDS}: the ${judged.reason}, ${BUILDS_ITS_ANSWERS}`,
      };
    }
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
  /** The inline comment: the rule or spec line it breaks, or what is open. */
  body: string | null;
}

/** What a finding left says under its summary: its comment, then the answer or the option. The inline comment is the same text. */
export function commentOn({ body, stop, answer }: VerdictFinding): string {
  const label = stop ? WOULD_TAKE : "Answer";
  const last = answer ? `**${label}:** ${answer}` : stop ? NO_OPTION : null;
  return [body, last].filter((part) => part !== null).join("\n\n");
}

/**
 * The verdict with its `## For the implementer` and `## Stops` sections made
 * from the findings left, so what the next step works from is never only in the
 * agent's own text: in place of its own sections, before the retro's list or
 * at the end.
 */
export function withFindingsLeft(verdict: string, findings: VerdictFinding[]): string {
  const item = (finding: VerdictFinding, name: string) => {
    const where = finding.path ? ` \`${finding.path}${finding.line ? `:${finding.line}` : ""}\`` : "";
    const comment = commentOn(finding);
    return `- ${name}${where}${comment ? `\n\n${comment.replace(/^(?=.)/gm, "  ")}` : ""}`;
  };
  const section = (heading: string, items: string[]) => [heading, "", ...(items.length > 0 ? items : ["None."]), ""];
  const sections = [
    ...section(FOR_THE_IMPLEMENTER, findings.filter(leftForTheImplementer).map((finding) => item(finding, finding.summary))),
    ...section(STOPS, findings.flatMap((finding) => (leftForAPerson(finding) ? [item(finding, withItsReason(finding))] : []))),
  ];
  let ours = false;
  const lines = verdict.split("\n").filter((line) => {
    if (line.startsWith("## ")) ours = [FOR_THE_IMPLEMENTER, STOPS].includes(line.trim());
    return !ours;
  });
  const retro = lines.findIndex((line) => line.startsWith("## Rules this review wanted"));
  const [before, after] = retro >= 0 ? [lines.slice(0, retro), lines.slice(retro)] : [lines, []];
  const start = before.join("\n").trimEnd();
  return [...(start ? [start, ""] : []), ...sections, ...after].join("\n");
}

const FOR_THE_IMPLEMENTER = "## For the implementer";
const STOPS = "## Stops";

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

/** The stop once the extra rounds are used up: why another was needed, each round, and this one. */
export function roundsUsedUp(rounds: Pick<Round, "summary">[], why: string, last: string): { action: "stop"; reason: string } {
  return {
    action: "stop",
    reason: [
      `The ${EXTRA_ROUNDS} extra rounds are used up, and ${why}, so a person takes over. The rounds:`,
      "",
      ...rounds.map((round) => `- ${round.summary}`),
      `- ${last}`,
    ].join("\n"),
  };
}
