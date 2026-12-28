// What the decision module's questions share about the factory: its labels,
// its own branches, and the tags that end its comments, each format written
// and read here. Plain data, no GitHub calls.

/** The label that starts a review. */
export const REVIEW = "agent:review";

/** The label that starts the implementer on a pull request, a CI fix included. */
export const IMPLEMENT = "agent:implement";

/** The label that merges a pull request once CI has passed on its head; a person's is their approval. */
export const MERGE = "agent:merge";

/** The label that puts a spec in the factory's queue. */
export const IMPLEMENT_SPEC = "agent:implement-spec";

/**
 * Something is working on the issue or pull request: a factory run or a
 * person's session, such as the local /implement-spec. The factory leaves a
 * spec carrying it alone, so it puts the label on the ticket it builds and
 * never on the spec.
 */
export const IN_PROGRESS = "agent:in-progress";

/** The factory stopped here, and its comment says why: a person decides what happens next. */
export const PARKED = "needs-a-human";

/**
 * The labels that start another round on a pull request: a fresh review, and
 * a CI fix. One a person adds starts the count again.
 */
export const LOOP_LABELS = [REVIEW, IMPLEMENT];

/**
 * Starts every branch the factory opens a pull request from, its fallback
 * branches included: the author can't tell its pull requests from the
 * maintainer's, since FACTORY_PAT acts as the maintainer.
 */
export const FACTORY_BRANCH_PREFIX = "agent/";

/** Who the factory's agents commit as: `git config user.name` in every agent job of .github/workflows/agent-*.yml. */
export const FACTORY_COMMITTER = "agent-factory[bot]";

export type PullRequestState = "OPEN" | "CLOSED" | "MERGED";

/**
 * GitHub's word on a merge with the base; UNKNOWN until it has worked it out.
 * While CONFLICTING, GitHub starts no pull_request workflow on it, CI included.
 */
export type Mergeable = "MERGEABLE" | "CONFLICTING" | "UNKNOWN";

/** What the round count and the results are read from (.github/actions/pull-request-history). */
export interface PullRequestHistory {
  /** Every label added to the pull request, oldest first, from its events. */
  labelsAdded: { label: string; at: string }[];
  /** Comments by people with write access, the factory's included, oldest first. */
  comments: { body: string; at: string }[];
}

/** When any of these labels last went on, in milliseconds; -Infinity when none ever did. */
export const lastAdded = ({ labelsAdded }: Pick<PullRequestHistory, "labelsAdded">, ...labels: string[]): number =>
  Math.max(-Infinity, ...labelsAdded.filter(({ label }) => labels.includes(label)).map(({ at }) => Date.parse(at)));

/** An issue or pull request with its labels now, and every one it ever got. */
export interface Labelled extends Pick<PullRequestHistory, "labelsAdded"> {
  labels: string[];
}

/**
 * Whether `needs-a-human` went on after `label` last did: a later stop beats what the label asks for, an earlier one is
 * answered by it. By when the labels went on, not by what is on now, since another run can have taken the stop off
 * again. One in the same second counts as later, since not starting can be undone.
 */
export function stoppedSince(label: string, { labels, labelsAdded }: Labelled): boolean {
  const stoppedAt = lastAdded({ labelsAdded }, PARKED);
  // On, with no event for it yet: it has only just gone on.
  if (stoppedAt === -Infinity) return labels.includes(PARKED);
  return stoppedAt >= lastAdded({ labelsAdded }, label);
}

/** How often one label may start a step before a person takes over. */
export const TRIES = 3;

/** GitHub can log one label twice within seconds. The second starts nothing (may-start.ts), and no run is this short. */
const SAME_LABEL_MS = 10_000;

/** How often the label went on since `needs-a-human` last did. */
export function startsSinceStop(history: Pick<PullRequestHistory, "labelsAdded">, label: string): number {
  const stoppedAt = lastAdded(history, PARKED);
  return history.labelsAdded
    .filter((added) => added.label === label && Date.parse(added.at) > stoppedAt)
    .filter(({ at }, i, starts) => i === 0 || Date.parse(at) - Date.parse(starts[i - 1].at) > SAME_LABEL_MS).length;
}

/**
 * Why a pull request is not a factory pull request, which
 * docs/agents/software-factory.md defines; null when it is one.
 */
export function whyNotTheFactorys(pr: { headRefName: string; isCrossRepository: boolean; labels: string[] }): string | null {
  if (pr.isCrossRepository) return "Its branch is in another repository, which the factory never pushes to.";
  if (!pr.headRefName.startsWith(FACTORY_BRANCH_PREFIX)) {
    return `Its branch does not start \`${FACTORY_BRANCH_PREFIX}\`, so it is a person's.`;
  }
  if (pr.labels.includes(PARKED)) return `It has \`${PARKED}\`: a person decides what happens next.`;
  return null;
}

/**
 * Why the workflows that react to conflicts and CI results leave a pull
 * request to the merge step (merge-step.ts); null when they need not. The step
 * says nothing on one that already conflicted when the label went on, since
 * GitHub starts no run there.
 */
export const whyLeftToTheMergeStep = ({ labels }: { labels: string[] }): string | null =>
  labels.includes(MERGE) ? `It has \`${MERGE}\`: merging it is agent-merge.yml's.` : null;

export const short = (sha: string) => sha.slice(0, 7);

/**
 * Why the factory adds a loop label itself:
 * docs/agents/software-factory-review-loop.md says what each kind is for.
 */
export const ROUND_KINDS = ["review", "ci", "update", "unreviewed", "retry"] as const;

export type RoundKind = (typeof ROUND_KINDS)[number];

// Comments, not labels or commit statuses: a label can't name the commit it is
// for, and commit statuses are GitHub's alone, where comments move to any host.
const tagLine = (tag: string) => `\`factory:${tag}\``;

/**
 * Ends the comment the factory posts just before it adds a loop label itself,
 * since a label event can't tell the factory from the maintainer:
 * docs/agents/software-factory-review-loop.md.
 */
export const roundMarker = (kind: RoundKind, label: string) => tagLine(`round ${kind} ${label}`);

/** The risk and the door of a change, as review/prompt.md defines them. */
export const RISKS = ["low", "high"] as const;
export type Risk = (typeof RISKS)[number];
export const DOORS = ["two-way", "one-way"] as const;
export type Door = (typeof DOORS)[number];

/** What a passing review recorded: the commit its result is for, and the risk and door it stated. */
export interface ReviewedMarker {
  commit: string;
  /** Null when the marker records none, or a value that is not one. */
  risk: Risk | null;
  door: Door | null;
}

/**
 * Ends the comment review's finish job posts on a passing review: the commit
 * its result is for, and the risk and the door it stated, `none` for either it
 * did not.
 */
export const reviewedMarker = ({ commit, risk, door }: ReviewedMarker) =>
  tagLine(`reviewed ${commit} risk:${risk ?? "none"} door:${door ?? "none"}`);

/**
 * Ends update-branch's report on a clean merge of the base: the merge, and the
 * head it merged into, whose results it keeps.
 */
export const cleanMergeMarker = (merge: string, startedFrom: string) => tagLine(`clean-merge ${merge} ${startedFrom}`);

/**
 * Ends agent-ci-result.yml's comment when it marks a pull request ready, so
 * it marks each commit ready once and a person's draft stays a draft.
 */
export const readyMarker = (commit: string) => tagLine(`ready ${commit}`);

/**
 * Ends agent-ci-result.yml's comment when it makes a spec's final pull request
 * a draft again, so it may mark the same commit ready once more: a draft
 * without one is a person's.
 */
export const draftMarker = (commit: string) => tagLine(`draft ${commit}`);

/** A merge of the base whose conflicts an agent resolved, and the head it merged into. */
export interface ResolvedMarker {
  merge: string;
  startedFrom: string;
}

/**
 * Ends update-branch's report on such a merge into a spec's final pull request, whose review covers only that. When
 * that report is missing, agent-ci-result.yml's comment as it asks for the review.
 */
export const resolvedMarker = ({ merge, startedFrom }: ResolvedMarker) => tagLine(`resolved ${merge} ${startedFrom}`);

/**
 * Ends agent-ci-result.yml's comment when CI failed on a spec's final pull
 * request, before it starts agent-fix-spec.yml: the commit CI failed on. Each
 * is a round.
 */
export const fixMarker = (commit: string) => tagLine(`fix ${commit}`);

/** What agent-ci-result.yml decided about merging a commit: merged it, saw GitHub refuse it, or left it to a person. */
export const MERGE_KINDS = ["merge", "refused", "leave"] as const;
export type MergeKind = (typeof MERGE_KINDS)[number];

/**
 * Ends agent-ci-result.yml's comment on its merge decision, so it says each
 * decision on a commit once.
 */
export const mergeMarker = (kind: MergeKind, commit: string) => tagLine(`merge ${kind} ${commit}`);

const TAG_LINE = /^`(factory:[^`]+)`$/;

/**
 * The tags in a comment's closing block: its last lines that are each one tag in a code span, trailing
 * whitespace ignored. The jq filters read it the same way: .github/actions/render-issue/closing-tags.jq.
 */
export function closingTags(body: string): string[] {
  const lines = body.split("\n").map((line) => line.replace(/[ \t\r]+$/, ""));
  while (lines.at(-1) === "") lines.pop();
  const tags: string[] = [];
  for (let line = lines.pop(); line !== undefined; line = lines.pop()) {
    const tag = TAG_LINE.exec(line)?.[1];
    if (tag === undefined) break;
    tags.unshift(tag);
  }
  return tags;
}

const ROUND = /^factory:round (\S+) (\S+)$/;
const REVIEWED = /^factory:reviewed ([0-9a-f]{40}) risk:(\S+) door:(\S+)$/;
const CLEAN_MERGE = /^factory:clean-merge ([0-9a-f]{40}) ([0-9a-f]{40})$/;
const READY = /^factory:ready ([0-9a-f]{40})$/;
const DRAFT = /^factory:draft ([0-9a-f]{40})$/;
const RESOLVED = /^factory:resolved ([0-9a-f]{40}) ([0-9a-f]{40})$/;
const FIX = /^factory:fix ([0-9a-f]{40})$/;
const MERGE_DECISION = /^factory:merge (\S+) ([0-9a-f]{40})$/;

/** The last tag of a comment's closing block that matches the pattern. */
const closingTag = (body: string, pattern: RegExp) =>
  closingTags(body)
    .map((tag) => pattern.exec(tag))
    .filter((match) => match !== null)
    .at(-1) ?? null;

/** The comments a marker ends, oldest first, each with what `read` found in it and when it was posted. */
export function markersIn<T>(comments: PullRequestHistory["comments"], read: (body: string) => T | null) {
  return comments.flatMap(({ body, at }) => {
    const marker = read(body);
    return marker === null ? [] : [{ marker, at: Date.parse(at), body }];
  });
}

export function readRoundMarker(body: string): { kind: RoundKind; label: string } | null {
  const match = closingTag(body, ROUND);
  const kind = ROUND_KINDS.find((known) => known === match?.[1]);
  return match && kind ? { kind, label: match[2] } : null;
}

export function readReviewedMarker(body: string): ReviewedMarker | null {
  const match = closingTag(body, REVIEWED);
  return match ? { commit: match[1], risk: knownOrNull(RISKS, match[2]), door: knownOrNull(DOORS, match[3]) } : null;
}

/** value, when it is one of values; null otherwise, so an unknown one fails closed. */
export function knownOrNull<T extends string>(values: readonly T[], value: string | undefined): T | null {
  return (values as readonly string[]).includes(value ?? "") ? (value as T) : null;
}

export function readCleanMergeMarker(body: string): { merge: string; startedFrom: string } | null {
  const match = closingTag(body, CLEAN_MERGE);
  return match ? { merge: match[1], startedFrom: match[2] } : null;
}

export function readReadyMarker(body: string): string | null {
  return closingTag(body, READY)?.[1] ?? null;
}

export function readDraftMarker(body: string): string | null {
  return closingTag(body, DRAFT)?.[1] ?? null;
}

export function readResolvedMarker(body: string): ResolvedMarker | null {
  const match = closingTag(body, RESOLVED);
  return match ? { merge: match[1], startedFrom: match[2] } : null;
}

export function readFixMarker(body: string): string | null {
  return closingTag(body, FIX)?.[1] ?? null;
}

export function readMergeMarker(body: string): { kind: MergeKind; commit: string } | null {
  const match = closingTag(body, MERGE_DECISION);
  const kind = knownOrNull(MERGE_KINDS, match?.[1]);
  return match && kind ? { kind, commit: match[2] } : null;
}
