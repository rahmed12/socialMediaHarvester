// What the decision module's questions share about the factory: its labels, its
// own branches, and what they read of a pull request. Plain data, no GitHub calls.

/** The label that starts a review. */
export const REVIEW = "agent:review";

/** The label that starts the implementer, on a ticket or a pull request. */
export const IMPLEMENT = "agent:implement";

/** The label that merges a pull request once CI has passed on its head. A person's works only into a spec's branch, as their approval. */
export const MERGE = "agent:merge";

/** How a person merges a pull request into the default branch, where their `agent:merge` is turned away. */
export const HOW_A_PERSON_MERGES = "Press Merge on GitHub, or ask Claude in a chat session.";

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

/** The labels that start an agent on a pull request: a fresh review, and the implementer. */
export const LOOP_LABELS = [REVIEW, IMPLEMENT];

/**
 * Starts every branch the factory opens a pull request from, its fallback
 * branches included: the author can't tell its pull requests from the
 * maintainer's, since FACTORY_PAT acts as the maintainer.
 */
export const FACTORY_BRANCH_PREFIX = "agent/";

export type PullRequestState = "OPEN" | "CLOSED" | "MERGED";

/**
 * GitHub's word on a merge with the base; UNKNOWN until it has worked it out.
 * While CONFLICTING, GitHub starts no pull_request workflow on it, CI included.
 */
export type Mergeable = "MERGEABLE" | "CONFLICTING" | "UNKNOWN";

/** What the count of tries is read from (.github/actions/pull-request-history). */
export interface PullRequestHistory {
  /** Every label added to the pull request, oldest first, from its events. */
  labelsAdded: { label: string; at: string }[];
  /** Comments by people with write access, the factory's included, oldest first. */
  comments: { body: string; at: string }[];
}

/** A pull request as the runs on it read it. */
export interface PullRequest {
  state: PullRequestState;
  /** The branch's head now. */
  head: string;
  headRefName: string;
  /** The branch it merges into: `main`, or a spec's branch (specOfBranch). */
  baseRefName: string;
  isCrossRepository: boolean;
  mergeable: Mergeable;
  labels: string[];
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

export const short = (sha: string) => sha.slice(0, 7);

/** The risk and the door of a change, as review/prompt.md defines them. */
export const RISKS = ["low", "high"] as const;
export type Risk = (typeof RISKS)[number];
export const DOORS = ["two-way", "one-way"] as const;
export type Door = (typeof DOORS)[number];

/** value, when it is one of values; null otherwise, so an unknown one fails closed. */
export function knownOrNull<T extends string>(values: readonly T[], value: string | undefined): T | null {
  return (values as readonly string[]).includes(value ?? "") ? (value as T) : null;
}
