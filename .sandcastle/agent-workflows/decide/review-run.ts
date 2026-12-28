// What agent-review.yml's finish job does once the run's jobs have ended:
// stop for a person when the run did not get as far as the review's outcome,
// and otherwise whatever that outcome means: on a ticket's pull request
// after-review.ts says it, once CI has ended, and on a person's this file does.
import { again, type AfterReview, pushedSince } from "./after-review.ts";
import { conflict, isTheFactorysToChange, triesSoFar, whyLeftToOthers } from "./chain.ts";
import { IMPLEMENT, PARKED, type PullRequest, type PullRequestHistory, REVIEW, short } from "./factory.ts";
import type { PushAnswer } from "./push.ts";
import { asASentence, count, judge, type ReviewResult, withOptions } from "./review-loop.ts";

/** A job's result as GitHub Actions reports it in `needs.<job>.result`. */
export type JobResult = "success" | "failure" | "cancelled" | "skipped";

export interface ReviewRunFacts extends PullRequestHistory {
  /** The result of the review this run just finished. */
  review: ReviewResult | null;
  jobs: { claim: JobResult; review: JobResult; push: JobResult };
  /** The push action's answer; decision is null when it never answered. */
  push: { decision: PushAnswer["action"] | "nothing" | null; reason: string; fallback: boolean; fallbackUrl: string };
  /** The pull request's branch, and where the fixes go when its push is rejected. */
  branch: string;
  fallbackBranch: string;
  /** The pull request now, read again: the wait for CI can be long. */
  pullRequest: PullRequest;
  /** What the wait for CI ended on; null when it ended without an answer, and on any but a ticket's. */
  waited: AfterReview | null;
}

const GO_ON = `Answer in a comment or settle it, then add \`${IMPLEMENT}\` to have it changed, or \`${REVIEW}\` for a fresh review.`;
const RETRY = `Re-add \`${REVIEW}\` to retry.`;

export function afterReviewRun(facts: ReviewRunFacts): AfterReview {
  const cutShort = whyCutShort(facts);
  if (isTheFactorysToChange(facts.pullRequest)) return afterATickets(facts, cutShort);
  return cutShort ?? afterAPersons(facts);
}

/** A person's: ready on a pass, and no implementer starts by itself. A spec's final one gets no review (may-start.ts). */
function afterAPersons(facts: ReviewRunFacts): AfterReview {
  const { review, labelsAdded, pullRequest } = facts;
  const judged = judge(review);
  const stop = (reason: string): Stop => ({ action: "stop", reason: `${reason}\n\n${GO_ON} The tries start again.` });
  if (judged.verdict === "stop" || !review) return stop(judged.reason);
  if (judged.verdict === "left") {
    return stop(
      `The review of ${short(review.reviewedCommit)} left ${count(judged.findings.length, "finding")}, and no implementer ` +
        `starts by itself on this pull request:\n\n${withOptions(judged.findings, asASentence)}`,
    );
  }
  const others = whyLeftToOthers({ labels: pullRequest.labels, labelsAdded });
  if (judged.verdict === "fixed") {
    if (others) return { action: "nothing", reason: others };
    const next = again(facts, `the ${judged.reason}`, (reason) => ({
      action: "review",
      reason: `${reason}, so a fresh review checks ${short(review.head)}. Fixed: ${judged.fixed}.`,
    }));
    return next.action === "stop" ? stop(withTheTries(facts, next.reason)) : next;
  }
  if (pullRequest.labels.includes(PARKED)) return { action: "nothing", reason: `${others} ${judged.reason}` };
  // The reason ends with the risk and the door, a line each.
  return { action: "ready", reason: `${judged.reason}\n\nNot a factory branch, so it goes ready; the merge is yours.` };
}

/** The reason a run stopped once the tries were used up, and what each was for. */
const withTheTries = (facts: ReviewRunFacts, reason: string) =>
  [reason, ...triesSoFar(facts).map((line, i) => `${i === 0 ? "\n" : ""}- ${line}`)].join("\n");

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
  const reason = withWhatIsLeft(facts, waited.reason);
  return { ...waited, reason: `${waited.usedUp ? withTheTries(facts, reason) : reason}\n\n${GO_ON} The tries start again.` };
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
