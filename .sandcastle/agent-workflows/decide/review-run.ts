// What agent-review.yml's finish job does once the run's jobs have ended:
// stop for a person when the run did not get as far as the review's outcome,
// and otherwise whatever that outcome means: on a ticket's pull request
// after-review.ts says it, once CI has ended, and on any other review-loop.ts.
import { type AfterReview, pushedSince } from "./after-review.ts";
import { conflict, isTheFactorysToChange, triesSoFar, whyLeftToOthers } from "./chain.ts";
import { IMPLEMENT, PARKED, REVIEW, short } from "./factory.ts";
import type { PushAnswer } from "./push.ts";
import type { ResultPullRequest } from "./results.ts";
import { judge, nextLoopStep, type LoopFacts, type LoopStep } from "./review-loop.ts";
import { specOfBranch } from "./spec-step.ts";

/** A job's result as GitHub Actions reports it in `needs.<job>.result`. */
export type JobResult = "success" | "failure" | "cancelled" | "skipped";

export interface ReviewRunFacts extends LoopFacts {
  jobs: { claim: JobResult; review: JobResult; push: JobResult };
  /** The push action's answer; decision is null when it never answered. */
  push: { decision: PushAnswer["action"] | "nothing" | null; reason: string; fallback: boolean; fallbackUrl: string };
  /** The pull request's branch, and where the fixes go when its push is rejected. */
  branch: string;
  fallbackBranch: string;
  /** The pull request now, read again: the wait for CI can be long. */
  pullRequest: Pick<ResultPullRequest, "state" | "head" | "headRefName" | "baseRefName" | "isCrossRepository" | "mergeable" | "labels">;
  /** What the wait for CI ended on; null when it ended without an answer, and on any but a ticket's. */
  waited: AfterReview | null;
}

/**
 * A pass marks the pull request ready only when it is a person's: on a spec's
 * final one, agent-ci-result.yml does once CI is green on the same commit.
 */
export type ReviewRunStep =
  | Exclude<LoopStep, { action: "pass" }>
  | (Extract<LoopStep, { action: "pass" }> & { ready: boolean });

const GO_ON = `Answer in a comment or settle it, then add \`${IMPLEMENT}\` to have it changed, or \`${REVIEW}\` for a fresh review.`;
const RETRY = `Re-add \`${REVIEW}\` to retry.`;

export function afterReviewRun(facts: ReviewRunFacts): ReviewRunStep | AfterReview {
  const cutShort = whyCutShort(facts);
  if (isTheFactorysToChange(facts.pullRequest)) return afterATickets(facts, cutShort);
  if (cutShort) return cutShort;
  const step = nextLoopStep(facts);
  const { labels } = facts.pullRequest;
  if (step.action === "pass") {
    const ready = specOfBranch(facts.branch) === null;
    // On a spec's final one the pass is recorded all the same: it marks nothing ready, and unrecorded the review would run again.
    if (ready && labels.includes(PARKED)) {
      return { action: "nothing", reason: `${whyLeftToOthers({ labels, labelsAdded: facts.labelsAdded })} ${step.reason}` };
    }
    const next = ready
      ? "Not a factory branch, so it goes ready; the merge is yours."
      : "CI on this commit decides what comes next.";
    // The reason ends with the risk and the door, a line each.
    return { ...step, ready, reason: `${step.reason}\n\n${next}` };
  }
  if (step.action !== "stop") {
    const others = whyLeftToOthers({ labels, labelsAdded: facts.labelsAdded });
    return others ? { action: "nothing", reason: others } : step;
  }
  const goOn =
    specOfBranch(facts.pullRequest.headRefName) === null
      ? `${GO_ON} A`
      : // Where agent:implement is declined (may-start.ts).
        `Settle it, then re-add \`${REVIEW}\`: a`;
  return { action: "stop", reason: `${step.reason}\n\n${goOn} label you add starts the round count again.` };
}

/** A ticket's: carry out what the wait for CI ended on, unless something changed since its last look. */
function afterATickets(facts: ReviewRunFacts, cutShort: Stop | null): AfterReview {
  const { pullRequest } = facts;
  if (pullRequest.state !== "OPEN") return { action: "nothing", reason: `The pull request is ${pullRequest.state.toLowerCase()}.` };
  if (cutShort) return { ...cutShort, reason: withWhatIsLeft(facts, cutShort.reason) };
  if (!facts.waited) {
    return {
      action: "stop",
      reason: withWhatIsLeft(facts, `The review is done, but waiting for CI after it failed, was cancelled or ran out of time. ${RETRY}`),
    };
  }
  const waited = sinceTheWait(facts, facts.waited);
  // A stop the maintainer added during the review: its comment is where they look for how to go on.
  if (waited.action === "nothing" && pullRequest.labels.includes(PARKED)) return { ...waited, reason: `${withWhatIsLeft(facts, waited.reason)}\n\n${GO_ON}` };
  if (waited.action !== "stop") return waited;
  const tries = waited.usedUp ? triesSoFar(facts) : [];
  return {
    ...waited,
    reason: [
      withWhatIsLeft(facts, waited.reason),
      ...(tries.length > 0 ? [tries.map((line) => `- ${line}`).join("\n")] : []),
      `${GO_ON} The tries start again.`,
    ].join("\n\n"),
  };
}

/** The reason, and what the review left for the implementer when the reason does not say it. */
function withWhatIsLeft({ review, jobs, push }: ReviewRunFacts, reason: string): string {
  const judged = judge(review);
  if (judged.verdict !== "left" || reason.includes(judged.reason)) return reason;
  // The implementer reads the answers in the verdict, which the push job posts, after a refused push too.
  const posted = jobs.push === "success" || push.decision === "refuse";
  const goOn = posted
    ? `\`${IMPLEMENT}\` has its answers built.`
    : `Its verdict may not have reached the pull request, so add \`${REVIEW}\`, not \`${IMPLEMENT}\`.`;
  return `${reason}\n\nThe ${judged.reason}. ${goOn}`;
}

/** The wait's answer, or another when the pull request changed in the half minute since. */
function sinceTheWait({ pullRequest: pr, labelsAdded, review }: ReviewRunFacts, waited: AfterReview): AfterReview {
  if (waited.action === "stop" || waited.action === "nothing") return waited;
  if (pr.mergeable === "CONFLICTING") return { action: "stop", reason: conflict(pr) };
  const left = whyLeftToOthers({ labels: pr.labels, labelsAdded });
  if (left) return { action: "nothing", reason: left };
  // The merge and the maintainer meet a conflict themselves; a label would start nothing, and nobody would hear of it.
  if (pr.mergeable === "UNKNOWN" && (waited.action === "implement" || waited.action === "review")) {
    return { action: "stop", reason: `GitHub has not said whether ${short(pr.head)} still merges with \`${pr.baseRefName}\`, so nothing was started.` };
  }
  if (review && pr.head !== review.head && (waited.action === "merge" || waited.action === "ready")) {
    return pushedSince({ labelsAdded }, pr.head, review.head);
  }
  return waited;
}

type Stop = { action: "stop"; reason: string };

/** The stop when the run did not get as far as a review of commits that are on the pull request; null when it did. */
function whyCutShort(facts: ReviewRunFacts): Stop | null {
  const { push } = facts;
  if (push.decision === "refuse") {
    return {
      action: "stop",
      reason:
        `The push job refused this review's fixes, so nothing was pushed. ${push.reason} The verdict lists what ` +
        "the review found. If it names files only a person changes, make those changes yourself, then re-add " +
        `\`${REVIEW}\` to review again.`,
    };
  }
  if (facts.jobs.claim !== "success") {
    return {
      action: "stop",
      reason:
        `Claiming the pull request or reading its ticket failed or was cancelled, so no review ran. ${RETRY}`,
    };
  }
  if (facts.jobs.review === "failure") {
    return {
      action: "stop",
      reason:
        "The review's job failed before it handed its verdict and fixes over, so nothing was pushed or posted. " +
        `Read the log before a retry: the same error twice means its cause has to be fixed first. ${RETRY}`,
    };
  }
  if (facts.jobs.push === "failure") {
    return {
      action: "stop",
      reason:
        push.decision === null
          ? `The push job failed before the review's fixes were pushed. ${RETRY}`
          : "The review's fixes, if any, were pushed, but posting the verdict or the inline comments failed. See the logs.",
    };
  }
  if (facts.jobs.review !== "success" || facts.jobs.push !== "success") {
    return {
      action: "stop",
      reason:
        "The run was cancelled, so the review's fixes and verdict may not all have reached the pull request; the " +
        `logs say how far it got. ${RETRY}`,
    };
  }
  if (push.fallback) {
    const opened = push.fallbackUrl ? `, opened as ${push.fallbackUrl}` : "";
    return {
      action: "stop",
      reason:
        `\`${facts.branch}\` moved during the run, so the review's fixes went to \`${facts.fallbackBranch}\`${opened}. ` +
        "Keep one of the two pull requests and close the other.",
    };
  }
  return null;
}
