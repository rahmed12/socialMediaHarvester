// A spec's final pull request, from the spec's branch to the default branch:
// what of the spec still keeps it a draft, the conflicts on it a review still
// has to read, and its description. No GitHub calls: plain data in, plain data out.
import {
  FACTORY_COMMITTER,
  markersIn,
  type PullRequestHistory,
  type PullRequestState,
  readCleanMergeMarker,
  readResolvedMarker,
  readReviewedMarker,
  type ResolvedMarker,
} from "./factory.ts";
import { type IssueState, specBranch } from "./spec-step.ts";

/** A commit on the spec's branch that the default branch lacks. */
export interface SpecCommit {
  sha: string;
  /** First the commit it was made on, then what it merged in. */
  parents: string[];
  /** The author's name in the commit. */
  author: string;
}

/** How far the spec is, read together with its final pull request. */
export interface SpecProgress {
  number: number;
  /** Every sub-issue of the spec. */
  tickets: { number: number; state: IssueState }[];
  /** Every pull request into the spec's branch, whoever opened it. */
  pullRequests: {
    number: number;
    state: PullRequestState;
    /** With the owner before it, `owner:branch`, when it is in another repository, so it is never taken for a fix's. */
    headRefName: string;
    createdAt: string;
    /** When it was closed or merged; null while it is open. */
    closedAt: string | null;
  }[];
  /** The commits of the final pull request's head that its base lacks. */
  commits: SpecCommit[];
  /** How many of them GitHub says there are. */
  commitCount: number;
}

/** What of the spec is still open, or null when nothing is. */
export function stillOpen({ tickets, pullRequests }: {
  tickets: { number: number; state: IssueState }[];
  pullRequests: { number: number; state: PullRequestState }[];
}): string | null {
  const open = [
    named("ticket", tickets),
    named("pull request", pullRequests, " into its branch"),
  ].filter((part) => part !== null);
  return open.length > 0 ? open.join("; ") : null;
}

function named(noun: string, all: { number: number; state: string }[], where = ""): string | null {
  const open = all.filter(({ state }) => state === "OPEN").map(({ number }) => `#${number}`);
  if (open.length === 0) return null;
  return `${noun}${open.length === 1 ? "" : "s"} ${open.join(", ")}${where}`;
}

/**
 * The merges of the base whose conflicts an agent resolved since a review last
 * passed, in the order they were recorded. Only a final pull request has such records.
 */
export function unreviewedResolutions({ comments }: Pick<PullRequestHistory, "comments">): ResolvedMarker[] {
  const lastPass = markersIn(comments, readReviewedMarker).at(-1)?.at ?? -Infinity;
  return markersIn(comments, readResolvedMarker)
    .filter(({ at }) => at > lastPass)
    .map(({ marker }) => marker);
}

/**
 * The conflicts an agent resolved that a review still has to pass, with the one `toRecord`: update-branch's own
 * report, which records them, comes after its push, so a run that broke in between left none.
 */
export function owedReview(
  { comments, pullRequest }: Pick<PullRequestHistory, "comments"> & { pullRequest: { head: string } },
  spec: SpecProgress,
): { resolved: ResolvedMarker[]; toRecord: ResolvedMarker | null } {
  const unrecorded = unrecordedMerges(comments, spec, pullRequest.head);
  // A comment records one, so several become the stretch of the branch from the first to the last.
  const [newest] = unrecorded;
  const oldest = unrecorded.at(-1);
  const toRecord = newest && oldest ? { merge: newest.merge, startedFrom: oldest.startedFrom } : null;
  return { resolved: [...unreviewedResolutions({ comments }), ...(toRecord ? [toRecord] : [])], toRecord };
}

/**
 * The merges an agent made on the spec's branch that neither a marker nor a passing review since accounts for,
 * newest first. One without conflicts looks the same from here, and gets the review too. A person's merge is theirs.
 */
function unrecordedMerges(comments: PullRequestHistory["comments"], spec: SpecProgress, head: string): ResolvedMarker[] {
  const recorded = new Map(
    [readResolvedMarker, readCleanMergeMarker].flatMap((read) =>
      markersIn(comments, read).map(({ marker }) => [marker.merge, marker.startedFrom] as const),
    ),
  );
  const reviewed = new Set(markersIn(comments, readReviewedMarker).map(({ marker }) => marker.commit));
  const commits = new Map(spec.commits.map((commit) => [commit.sha, commit]));
  const found: ResolvedMarker[] = [];
  // Down the branch itself, not into what was merged. A review covers everything below the commit it passed.
  let commit = commits.get(head);
  while (commit && !reviewed.has(commit.sha)) {
    const { sha, parents, author } = commit;
    const startedFrom = recorded.get(sha);
    if (startedFrom === undefined && parents.length > 1 && author === FACTORY_COMMITTER) {
      found.push({ merge: sha, startedFrom: parents[0] });
    }
    // Each once, so a marker someone typed can't send this round in circles.
    commits.delete(sha);
    commit = commits.get(startedFrom ?? parents[0]);
  }
  return found;
}

/**
 * What a review of the pull request covers: the conflicts an agent resolved in
 * these merges and nothing else, or everything when there are none.
 */
export function reviewScope(history: Pick<PullRequestHistory, "comments">): { resolved: ResolvedMarker[] } {
  return { resolved: unreviewedResolutions(history) };
}

export interface DescriptionFacts {
  spec: number;
  /** The final pull request's description now; null when it is still to be opened. */
  description: string | null;
  /** Every pull request merged into the spec's branch, whoever merged it. */
  merged: { number: number; title: string }[];
}

const LIST_HEADING = "## Pull requests";
const LISTED = /^\s*[-*+] \[[ xX]\] #([0-9]+)\b/;

/**
 * The final pull request's description with every merged pull request in its
 * list. A line already there is left as it is, since a person ticks its box.
 * docs/agents/building-a-spec-by-hand.md gives the same shape.
 */
export function finalDescription({ spec, description, merged }: DescriptionFacts): { description: string; changed: boolean } {
  const before =
    description ??
    `Closes #${spec}.\n\nEvery ticket of the spec, built by the factory on \`${specBranch(spec)}\`, each in a small ` +
      "pull request of its own that was reviewed and tested before it merged there.\n";
  const lines = before.split("\n");
  const listed = lines.flatMap((line) => LISTED.exec(line)?.[1] ?? []).map(Number);
  const missing = merged
    .filter(({ number }) => !listed.includes(number))
    .sort((a, b) => a.number - b.number)
    .map(({ number, title }) => `- [ ] #${number} ${title}`);
  if (missing.length === 0) return { description: before, changed: false };
  const last = lines.map((line) => LISTED.test(line)).lastIndexOf(true);
  const after =
    last >= 0
      ? [...lines.slice(0, last + 1), ...missing, ...lines.slice(last + 1)].join("\n")
      : `${[before.trimEnd(), "", LIST_HEADING, "", ...missing].join("\n")}\n`;
  return { description: after, changed: true };
}
