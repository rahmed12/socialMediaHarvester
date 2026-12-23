// Which pull requests update-branch merges the base into, and whether a review
// follows. No GitHub calls, no environment, no files: plain data in, an action
// and its reason out. Node runs it with no packages.
import { cleanMergeMarker, REVIEW, roundMarker } from "./review-loop.ts";

export interface OpenPullRequest {
  number: number;
  headRefName: string;
  isCrossRepository: boolean;
  /** GitHub's word on a merge with the base; UNKNOWN until it has worked it out. */
  mergeable: "MERGEABLE" | "CONFLICTING" | "UNKNOWN";
  labels: string[];
}

export interface Verdict {
  number: number;
  reason: string;
}

export interface ConflictCheck {
  /** Start update-branch for each of these. */
  update: Verdict[];
  /** Ask GitHub again: it has not worked out whether these merge. */
  recheck: Verdict[];
  /** Nothing to do, or nothing the factory may do. */
  leave: Verdict[];
}

/**
 * The factory's own branches: every branch it opens a pull request from starts
 * `agent/`, and so do the fallback branches named after them, whose pull
 * requests open with `needs-a-human`. The pull request's author can't tell
 * them apart, since FACTORY_PAT acts as the maintainer.
 */
export const FACTORY_BRANCH_PREFIX = "agent/";

type Action = keyof ConflictCheck;

function verdictOn(pr: OpenPullRequest): [Action, string] {
  if (pr.isCrossRepository) {
    return ["leave", "Its branch is in another repository, which the factory never pushes to."];
  }
  if (!pr.headRefName.startsWith(FACTORY_BRANCH_PREFIX)) {
    return ["leave", "Not a factory branch: the factory never updates a person's pull request for them."];
  }
  // A run that failed or was refused ended here, so a timer would only repeat it.
  if (pr.labels.includes("needs-a-human")) {
    return [
      "leave",
      "It has `needs-a-human`: a person decides what happens next, and can start update-branch on it by hand.",
    ];
  }
  if (pr.labels.includes("agent:in-progress")) {
    return ["leave", "An agent is working on it now; the next check looks again."];
  }
  if (pr.mergeable === "CONFLICTING") return ["update", "Conflicts with its base."];
  if (pr.mergeable === "UNKNOWN") {
    return ["recheck", "GitHub has not worked out yet whether it merges with its base."];
  }
  return ["leave", "Merges with its base as it is."];
}

export function checkConflicts(pullRequests: OpenPullRequest[]): ConflictCheck {
  const check: ConflictCheck = { update: [], recheck: [], leave: [] };
  for (const pr of pullRequests) {
    const [action, reason] = verdictOn(pr);
    check[action].push({ number: pr.number, reason });
  }
  return check;
}

export interface DispatchedPullRequest {
  state: "OPEN" | "CLOSED" | "MERGED";
  isCrossRepository: boolean;
}

export type UpdateAnswer = { action: "update" | "refuse"; reason: string };

/**
 * Whether a run of update-branch, started for one pull request by the check
 * above or by hand, goes on with it. By hand, any branch in this repository
 * may be updated: the person asked.
 */
export function mayUpdate(pr: DispatchedPullRequest): UpdateAnswer {
  if (pr.state !== "OPEN") {
    return {
      action: "refuse",
      reason: `The pull request is ${pr.state.toLowerCase()}, so there is nothing to bring up to date.`,
    };
  }
  if (pr.isCrossRepository) {
    return {
      action: "refuse",
      reason:
        "The pull request's branch is in another repository. The run checks out the branch's code and runs it with this repository's secrets, so it never runs on one.",
    };
  }
  return { action: "update", reason: "The pull request is open and its branch is in this repository." };
}

export interface UpdatedFacts {
  /** The push job's decision on the merge. */
  decision: "push" | "refuse" | "nothing";
  /**
   * What the merge changes beyond git's own merge of the two sides, as the push
   * job worked it out: the conflicts the agent resolved. Empty for a clean merge.
   */
  agentChangedFiles: string[];
  /** The pull request's labels when the run started. */
  labels: string[];
  /** The pull request's head the merge started from, and the branch's head after the push. */
  base: string;
  head: string;
}

/**
 * `review`: put `agent:review` on the pull request. Never more than one label:
 * this run holds the pull request's concurrency group until it ends, so a
 * second label's run would replace the first's while both wait.
 */
export type AfterUpdate =
  | { action: "review"; reason: string; marker: string }
  | { action: "nothing"; reason: string; marker?: string };

/** Ends the report before the label goes on: the factory's own `agent:review`, not a round (review-loop.ts). */
const REVIEW_MARKER = roundMarker("update", REVIEW);

export function afterUpdate(facts: UpdatedFacts): AfterUpdate {
  if (facts.decision !== "push") {
    return { action: "nothing", reason: "Nothing was pushed, so nothing on the pull request changed." };
  }
  if (facts.agentChangedFiles.length > 0) {
    return {
      action: "review",
      reason: "The agent resolved conflicts: new code, so a fresh review follows.",
      marker: REVIEW_MARKER,
    };
  }
  if (facts.labels.includes(REVIEW)) {
    return {
      action: "review",
      reason:
        "Its `agent:review` never started, since GitHub starts no pull request workflow while it has conflicts; with them gone, it starts now.",
      marker: REVIEW_MARKER,
    };
  }
  // The marker ends the report, so results.ts keeps the earlier review for the merge.
  return {
    action: "nothing",
    reason:
      "A clean merge: nobody's code changed, so the review of the head it merged into still counts, and CI on the push is its check.",
    marker: cleanMergeMarker(facts.head, facts.base),
  };
}
