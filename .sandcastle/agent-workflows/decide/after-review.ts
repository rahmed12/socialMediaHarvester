// What follows a review of a ticket's pull request, asked again and
// again while agent-review.yml waits for CI on the commit the review left. No
// GitHub calls: plain data in, an action and its reason out.
import { conflict, tryNumber, triesUsed, whyLeftToOthers } from "./chain.ts";
import { CI_START_LIMIT, type CiResult, ciOnHead, since, unknownMergeability, type WaitFacts } from "./ci-wait.ts";
import { IN_PROGRESS, LOOP_LABELS, MERGE, type PullRequestHistory, REVIEW, reviewedMarker, short, TRIES } from "./factory.ts";
import { type Change, namedAfterASpec, whyNotSmallAndSafe, whySwitchedOff } from "./merge.ts";
import type { ResultPullRequest } from "./results.ts";
import { BUILDS_ITS_ANSWERS, judge, type ReviewResult } from "./review-loop.ts";
import { specOfBranch } from "./spec-step.ts";

export interface AfterReviewFacts extends WaitFacts, Pick<PullRequestHistory, "labelsAdded"> {
  review: ReviewResult | null;
  defaultBranch: string;
  pullRequest: Pick<ResultPullRequest, "state" | "head" | "headRefName" | "baseRefName" | "mergeable" | "labels">;
  /** CI's latest run on the head, with GitHub's number for it; null when it has none. */
  ci: (CiResult & { id: number }) | null;
  files: Change["files"];
  changedFiles: number;
  /** The value of SMALL_SAFE_MERGE_SWITCH, "" when it is not set. */
  mergeSwitch: string;
}

/**
 * `wait`: ask again shortly, with facts read afresh.
 * `merge`: ready, then `agent:merge` for `commit` and no other. Into a spec's branch, `marker` ends the comment: the
 * spec's final pull request reads the risk and the door from it (merge.ts).
 * `ready`: ready, and the maintainer merges it.
 * `implement`: `agent:implement`, with the failing log when there is a `failedRun`. What the review left is in its verdict.
 * `review`: `agent:review`, for a fresh review.
 * `stop`: `needs-a-human`; with the log when there is a `failedRun`, and the tries so far when `usedUp`.
 * `nothing`: someone else decides what comes next.
 */
export type AfterReview =
  | { action: "wait" | "ready" | "review" | "nothing"; reason: string }
  | { action: "merge"; commit: string; reason: string; marker?: string }
  | { action: "implement"; reason: string; failedRun?: number }
  | { action: "stop"; reason: string; failedRun?: number; usedUp?: true };

export function afterReview(facts: AfterReviewFacts): AfterReview {
  const { pullRequest: pr, review } = facts;
  if (pr.state !== "OPEN") return { action: "nothing", reason: `The pull request is ${pr.state.toLowerCase()}.` };
  const judged = judge(review);
  if (judged.verdict === "stop" || !review) return { action: "stop", reason: judged.reason };
  // Before CI and any label: GitHub starts nothing on a conflict, so waiting would never end.
  if (pr.mergeable === "CONFLICTING") return { action: "stop", reason: conflict(pr) };
  const unknown = unknownMergeability(facts, "so nothing was started");
  if (unknown) return unknown;

  const labels = { labels: pr.labels, labelsAdded: facts.labelsAdded };
  const left = whyLeftToOthers(labels);
  if (left) return { action: "nothing", reason: left };
  const lost = LOOP_LABELS.find((label) => pr.labels.includes(label));
  if (lost) {
    return {
      action: "stop",
      reason: `\`${lost}\` went on before this run put \`${IN_PROGRESS}\` on, and this run replaced its own, which never started.`,
    };
  }

  if (pr.head !== review.head) {
    // The review's own push can take GitHub a moment to show.
    if (pr.head === review.reviewedCommit && since(facts, facts.headSince) <= CI_START_LIMIT) {
      return { action: "wait", reason: `GitHub does not show the review's push of ${short(review.head)} yet.` };
    }
    return pushedSince(facts, pr.head, review.head);
  }
  const ci = ciOnHead(facts, "so nothing was started");
  if (ci.action !== "passed" && ci.action !== "failed") return { action: ci.action, reason: ci.reason };
  if (ci.action === "failed") {
    const failedRun = ci.ci.id;
    const left = judged.verdict === "left" ? `, and the ${judged.reason}` : "";
    return again(
      facts,
      `[CI](${ci.ci.url}) failed on ${short(pr.head)}${left}`,
      (reason) => ({ action: "implement", failedRun, reason: `${reason}, so the implementer fixes it, then a fresh review checks the result.` }),
      failedRun,
    );
  }
  if (judged.verdict === "left") {
    return again(facts, `the ${judged.reason}`, (reason) => ({ action: "implement", reason: `${reason}, ${BUILDS_ITS_ANSWERS}` }));
  }
  if (judged.verdict === "fixed") {
    return again(facts, `the ${judged.reason}`, (reason) => ({
      action: "review",
      reason: `${reason}, so a fresh review checks ${short(pr.head)}. Fixed: ${judged.fixed}.`,
    }));
  }

  const passed = `The review and [CI](${ci.ci.url}) both passed for ${short(pr.head)}.`;
  const goesOn = `so \`${MERGE}\` goes on and merges it. If it has not merged in a few minutes, take \`${MERGE}\` off if it is on, and add it yourself.`;
  const spec = specOfBranch(pr.baseRefName);
  // The criteria and the switch are for the default branch: the spec's final pull request is held to them.
  if (spec !== null) {
    return {
      action: "merge",
      commit: pr.head,
      reason: `${passed} It goes into spec #${spec}'s own branch, ${goesOn}\n\n${judged.reason}`,
      marker: reviewedMarker({ commit: pr.head, risk: judged.risk, door: judged.door }),
    };
  }
  const reasons = whyLeftToTheMaintainer(facts, { risk: judged.risk, door: judged.door });
  if (reasons.length > 0) {
    return {
      action: "ready",
      reason:
        `${passed} It is yours to merge, since\n\n${reasons.map((reason) => `- ${reason}`).join("\n")}\n\n` +
        `Merge it, or add \`${MERGE}\`.\n\n${judged.reason}`,
    };
  }
  return {
    action: "merge",
    commit: pr.head,
    reason: `${passed} It is small and safe, ${goesOn}\n\n${judged.reason}`,
  };
}

/** What follows when `head` was pushed after the review of `reviewed`. */
export const pushedSince = (facts: Pick<AfterReviewFacts, "labelsAdded">, head: string, reviewed: string): AfterReview =>
  again(facts, `${short(head)} was pushed after the review of ${short(reviewed)}`, (reason) => ({
    action: "review",
    reason: `${reason}, so a fresh review checks it.`,
  }));

/** Another try because of `why`, or a stop once they are used up. */
function again(facts: Pick<AfterReviewFacts, "labelsAdded">, why: string, next: (reason: string) => AfterReview, failedRun?: number): AfterReview {
  const used = triesUsed(facts);
  if (used < TRIES) return next(`${tryNumber(used + 1)}: ${why}`);
  return {
    action: "stop",
    usedUp: true,
    ...(failedRun === undefined ? {} : { failedRun }),
    reason: `All ${TRIES} tries are used up, and ${why}, so a person takes over.`,
  };
}

/** The criteria for merging into the default branch that it does not meet; empty when it meets them all. */
function whyLeftToTheMaintainer(facts: AfterReviewFacts, judged: Parameters<typeof whyNotSmallAndSafe>[1]): string[] {
  const { headRefName, baseRefName, labels } = facts.pullRequest;
  return [
    ...(baseRefName === facts.defaultBranch ? [] : [`it goes into \`${baseRefName}\`, not \`${facts.defaultBranch}\`.`]),
    ...namedAfterASpec(headRefName),
    ...whyNotSmallAndSafe({ labels, files: facts.files, changedFiles: facts.changedFiles }, judged),
    ...whySwitchedOff(facts.mergeSwitch),
  ];
}
