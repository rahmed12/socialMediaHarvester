// What agent-review.yml's finish job does once the run's jobs have ended:
// stop for a person when the run did not get as far as the review's outcome,
// and otherwise whatever that outcome means (review-loop.ts).
import { FACTORY_BRANCH_PREFIX, REVIEW } from "./factory.ts";
import type { PushAnswer } from "./push.ts";
import { nextLoopStep, type LoopFacts, type LoopStep } from "./review-loop.ts";

/** A job's result as GitHub Actions reports it in `needs.<job>.result`. */
export type JobResult = "success" | "failure" | "cancelled" | "skipped";

export interface ReviewRunFacts extends LoopFacts {
  jobs: { claim: JobResult; review: JobResult; push: JobResult };
  /** The push action's answer; decision is null when it never answered. */
  push: { decision: PushAnswer["action"] | "nothing" | null; reason: string; fallback: boolean; fallbackUrl: string };
  /** The pull request's branch, and where the fixes go when its push is rejected. */
  branch: string;
  fallbackBranch: string;
}

/**
 * A pass marks the pull request ready only when it is a person's: on the
 * factory's own, agent-ci-result.yml does once CI is green on the same commit.
 */
export type ReviewRunStep =
  | Exclude<LoopStep, { action: "pass" }>
  | (Extract<LoopStep, { action: "pass" }> & { ready: boolean });

const RETRY = `Re-add \`${REVIEW}\` to retry.`;

export function afterReviewRun(facts: ReviewRunFacts): ReviewRunStep {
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
        RETRY,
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
  const step = nextLoopStep(facts);
  if (step.action === "pass") {
    const ready = !facts.branch.startsWith(FACTORY_BRANCH_PREFIX);
    const next = ready
      ? "Not a factory branch, so it goes ready; the merge is yours."
      : "CI on this commit decides what comes next.";
    // The reason ends with the risk and the door, a line each.
    return { ...step, ready, reason: `${step.reason}\n\n${next}` };
  }
  if (step.action !== "stop") return step;
  return {
    action: "stop",
    reason: `${step.reason}\n\nSettle it, then re-add \`${REVIEW}\`: a label you add starts the round count again.`,
  };
}
