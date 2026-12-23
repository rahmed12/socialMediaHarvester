// What the decision module's questions share about the factory: its labels,
// its own branches, and the hidden markers that end its comments, each format
// written and read here. Plain data, no GitHub calls.

/** The label that starts a review. */
export const REVIEW = "agent:review";

/** The label that starts the implementer on a pull request, a CI fix included. */
export const IMPLEMENT = "agent:implement";

/** An agent's run is on the issue or pull request now. */
export const IN_PROGRESS = "agent:in-progress";

/** The factory stopped here, and its comment says why: a person decides what happens next. */
export const PARKED = "needs-a-human";

/**
 * The labels that start another round on a pull request: a fresh review, and
 * a CI fix. One a person adds starts the count again.
 */
export const LOOP_LABELS = [REVIEW, IMPLEMENT];

/**
 * The factory's own branches: every branch it opens a pull request from starts
 * `agent/`, and so do the fallback branches named after them, whose pull
 * requests open with `needs-a-human`. The pull request's author can't tell
 * them apart, since FACTORY_PAT acts as the maintainer.
 */
export const FACTORY_BRANCH_PREFIX = "agent/";

export type PullRequestState = "OPEN" | "CLOSED" | "MERGED";

/** GitHub's word on a merge with the base; UNKNOWN until it has worked it out. */
export type Mergeable = "MERGEABLE" | "CONFLICTING" | "UNKNOWN";

/** What the round count and the results are read from (.github/actions/pull-request-history). */
export interface PullRequestHistory {
  /** Every label added to the pull request, oldest first, from its events. */
  labelsAdded: { label: string; at: string }[];
  /** Comments by people with write access, the factory's included, oldest first. */
  comments: { body: string; at: string }[];
}

/** Why the factory leaves a pull request alone, or null when it is the factory's to act on. */
export function notTheFactorys(pr: { headRefName: string; isCrossRepository: boolean; labels: string[] }): string | null {
  if (pr.isCrossRepository) return "Its branch is in another repository, which the factory never pushes to.";
  if (!pr.headRefName.startsWith(FACTORY_BRANCH_PREFIX)) {
    return "Not a factory branch: the factory never changes a person's pull request for them.";
  }
  if (pr.labels.includes(PARKED)) return `It has \`${PARKED}\`: a person decides what happens next.`;
  return null;
}

export const short = (sha: string) => sha.slice(0, 7);

/**
 * Why the factory adds a loop label itself: docs/agents/software-factory.md,
 * "The review loop", says what each kind is for.
 */
export const ROUND_KINDS = ["review", "ci", "update", "unreviewed", "retry"] as const;

export type RoundKind = (typeof ROUND_KINDS)[number];

/**
 * Ends the comment the factory posts just before it adds a loop label itself,
 * so a later run knows the label was not a person's.
 */
export const roundMarker = (kind: RoundKind, label: string) => `<!-- factory:round ${kind} ${label} -->`;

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
  `<!-- factory:reviewed ${commit} risk:${risk ?? "none"} door:${door ?? "none"} -->`;

/**
 * Ends update-branch's report on a clean merge of the base: the merge, and the
 * head it merged into, whose results it keeps.
 */
export const cleanMergeMarker = (merge: string, startedFrom: string) =>
  `<!-- factory:clean-merge ${merge} ${startedFrom} -->`;

// Each marker counts only where it ends its comment, not quoted inside it.
const ROUND = /<!-- factory:round (\S+) (\S+) -->\s*$/;
// One from before risk and door were asked for has neither.
const REVIEWED = /<!-- factory:reviewed ([0-9a-f]{40})(?: risk:(\S+) door:(\S+))? -->\s*$/;
const CLEAN_MERGE = /<!-- factory:clean-merge ([0-9a-f]{40}) ([0-9a-f]{40}) -->\s*$/;

export function readRoundMarker(body: string): { kind: RoundKind; label: string } | null {
  const match = ROUND.exec(body);
  const kind = ROUND_KINDS.find((known) => known === match?.[1]);
  return match && kind ? { kind, label: match[2] } : null;
}

export function readReviewedMarker(body: string): ReviewedMarker | null {
  const match = REVIEWED.exec(body);
  return match ? { commit: match[1], risk: known(RISKS, match[2]), door: known(DOORS, match[3]) } : null;
}

/** value, when it is one of values; null otherwise, so an unknown one fails closed. */
export function known<T extends string>(values: readonly T[], value: string | undefined): T | null {
  return (values as readonly string[]).includes(value ?? "") ? (value as T) : null;
}

export function readCleanMergeMarker(body: string): { merge: string; startedFrom: string } | null {
  const match = CLEAN_MERGE.exec(body);
  return match ? { merge: match[1], startedFrom: match[2] } : null;
}
