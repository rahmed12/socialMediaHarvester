// Which pull requests update-branch merges the base into, and whether a review
// follows. No GitHub calls, no environment, no files: plain data in, an action
// and its reason out. Node runs it with no packages.
import { isTheFactorysToChange, LEFT_TO_ITS_OWN_RUNS } from "./chain.ts";
import {
  cleanMergeMarker,
  IN_PROGRESS,
  type Mergeable,
  type PullRequestState,
  resolvedMarker,
  REVIEW,
  roundMarker,
  whyLeftToTheMergeStep,
  whyNotTheFactorys,
} from "./factory.ts";
import type { PushAnswer } from "./push.ts";
import { specOfBranch } from "./spec-step.ts";

export interface OpenPullRequest {
  number: number;
  headRefName: string;
  baseRefName: string;
  isCrossRepository: boolean;
  mergeable: Mergeable;
  labels: string[];
}

export interface ConflictVerdict {
  number: number;
  reason: string;
}

export interface ConflictCheck {
  /** Start update-branch for each of these. */
  update: ConflictVerdict[];
  /** Ask GitHub again: it has not worked out whether these merge. */
  recheck: ConflictVerdict[];
  /** Nothing to do, or nothing the factory may do. */
  leave: ConflictVerdict[];
}

type Action = keyof ConflictCheck;

function verdictOn(pr: OpenPullRequest): [Action, string] {
  // With `needs-a-human`, a run that failed or was refused ended here, so a timer would only repeat it.
  const leftAlone = (isTheFactorysToChange(pr) ? LEFT_TO_ITS_OWN_RUNS : null) ?? whyNotTheFactorys(pr) ?? whyLeftToTheMergeStep(pr);
  if (leftAlone) return ["leave", leftAlone];
  if (pr.labels.includes(IN_PROGRESS)) {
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
  state: PullRequestState;
  headRefName: string;
  baseRefName: string;
  isCrossRepository: boolean;
}

export type UpdateAnswer = { action: "update" | "refuse"; reason: string };

/**
 * Whether a run of update-branch, started for one pull request by the check
 * above or by hand, goes on with it. By hand, any branch in this repository
 * may be updated, since the person asked, except a ticket's: nothing
 * would start its next step after the update.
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
  if (isTheFactorysToChange(pr)) {
    return {
      action: "refuse",
      reason: `It is a ticket's pull request, whose conflicts are yours to settle: do it on the branch, then add \`${REVIEW}\`.`,
    };
  }
  return { action: "update", reason: "The pull request is open and its branch is in this repository." };
}

export interface UpdatedFacts {
  /** The pull request's branch: a spec's when it is the spec's final pull request. */
  headRefName: string;
  /** The push job's decision on the merge. */
  decision: PushAnswer["action"] | "nothing";
  /**
   * What the merge changes beyond git's own merge of the two sides, as the push
   * job worked it out: the conflicts the agent resolved. Empty for a clean merge.
   */
  agentChangedFiles: string[];
  /** The pull request's labels when the run started. */
  labels: string[];
  /** The pull request's head the merge started from. */
  startedFrom: string;
  /** The branch's head after the push. */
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

/** Ends the report before the label goes on: the factory's own review label, not a round. */
const UPDATE_ROUND_MARKER = roundMarker("update", REVIEW);

export function afterUpdate(facts: UpdatedFacts): AfterUpdate {
  if (facts.decision !== "push") {
    return { action: "nothing", reason: "Nothing was pushed, so nothing on the pull request changed." };
  }
  if (facts.agentChangedFiles.length > 0) {
    // The rest of a spec's final pull request was reviewed in its small ones.
    if (specOfBranch(facts.headRefName) !== null) {
      return {
        action: "review",
        reason: "The agent resolved conflicts: new code, so a review of the files it resolved, and nothing else, follows.",
        marker: `${UPDATE_ROUND_MARKER}\n${resolvedMarker({ merge: facts.head, startedFrom: facts.startedFrom })}`,
      };
    }
    return {
      action: "review",
      reason: "The agent resolved conflicts: new code, so a fresh review follows.",
      marker: UPDATE_ROUND_MARKER,
    };
  }
  if (facts.labels.includes(REVIEW)) {
    return {
      action: "review",
      reason:
        `Its \`${REVIEW}\` never started while it had conflicts; with them gone, it starts now.`,
      marker: UPDATE_ROUND_MARKER,
    };
  }
  // The marker ends the report, so results.ts keeps the earlier review for the merge.
  return {
    action: "nothing",
    reason:
      "A clean merge: nobody's code changed, so the review of the head it merged into still counts, and CI on the push is its check.",
    marker: cleanMergeMarker(facts.head, facts.startedFrom),
  };
}
