// What agent-merge.yml does with a pull request that got `agent:merge`: wait
// for CI on its head, merge exactly that commit, or stop for a person. Whoever
// added the label, only CI counts: merge.ts decides which pull requests the
// factory merges by itself. No GitHub calls: plain data in, an action and its
// reason out. Node runs it with no packages.
import { isTheFactorysToChange } from "./chain.ts";
import { ciOnHead, unknownMergeability, type WaitFacts } from "./ci-wait.ts";
import { stillOpen } from "./final-pull-request.ts";
import { IN_PROGRESS, LOOP_LABELS, MERGE, PARKED, type PullRequestHistory, type PullRequestState, REVIEW, short, stoppedSince, whyNotTheFactorys } from "./factory.ts";
import type { ResultPullRequest } from "./results.ts";
import type { JobResult } from "./review-run.ts";
import { type SpecFacts, specOfBranch } from "./spec-step.ts";

export interface MergeStepFacts extends WaitFacts {
  /**
   * The commit the review, or a spec's run, asked to merge: only that one may, since a later one never passed. Null when the
   * maintainer added the label: that is their approval of whatever CI passes.
   */
  approved: string | null;
  /** How often GitHub refused to merge this head in this run. */
  refused: number;
  /** Every label ever added, oldest first. */
  labelsAdded: PullRequestHistory["labelsAdded"];
  defaultBranch: string;
  /** The spec whose final pull request this is, read again on each look; null on any other. */
  spec: Pick<SpecFacts, "spec" | "tickets" | "pullRequestsIntoBranch"> | null;
  pullRequest: Pick<
    ResultPullRequest,
    "state" | "head" | "headRefName" | "baseRefName" | "isCrossRepository" | "mergeable" | "labels"
  >;
}

/**
 * `wait`: ask again shortly, with facts read afresh.
 * `unpark`: take `needs-a-human` off, which the maintainer's label answers, then ask again. One on after that is a new stop.
 * `merge`: merge `commit` and nothing else; `reason` is for after it.
 * `stop`: `needs-a-human`, with the reason.
 * `decline`: not one this step merges, or an agent is on it, or its spec still has something open; the label comes off and
 * a comment says why.
 * `nothing`: closed, merged or called off meanwhile.
 */
export type MergeStep =
  | { action: "wait" | "unpark" | "stop" | "decline" | "nothing"; reason: string }
  | { action: "merge"; commit: string; reason: string };

/** Refusals of one head before it stops: a refusal can be GitHub not having caught up yet. */
const REFUSALS = 3;

export function nextMergeStep(facts: MergeStepFacts): MergeStep {
  const { pullRequest: pr, approved } = facts;
  if (pr.state !== "OPEN") return { action: "nothing", reason: `The pull request is ${pr.state.toLowerCase()}.` };
  if (!pr.labels.includes(MERGE)) {
    // Nothing else would move the spec on: a stop says so, and lets its other tickets go on. A person's holds none up.
    const next = [PARKED, IN_PROGRESS, ...LOOP_LABELS].some((label) => pr.labels.includes(label));
    if (isTheFactorysToChange(pr) && specOfBranch(pr.baseRefName) !== null && !next) return stop(`\`${MERGE}\` was taken off, so the merge is called off.`);
    return { action: "nothing", reason: `\`${MERGE}\` was taken off, so the merge is called off.` };
  }
  const declined = whyDeclined(facts);
  if (declined) return { action: "decline", reason: `\`${MERGE}\` came off and nothing was merged. ${declined}` };

  const parked = pr.labels.includes(PARKED);
  // The factory's runs take a stop off as they start, so on a merge one of them asked for, one that is on came later too.
  if (stoppedSince(MERGE, { labels: pr.labels, labelsAdded: facts.labelsAdded }) || (approved !== null && parked)) {
    return stop(`\`${PARKED}\` went on after \`${MERGE}\`, so nothing was merged. If a run of the factory added it, that run's comment says why.`);
  }
  if (parked) return { action: "unpark", reason: `\`${MERGE}\` answers \`${PARKED}\`, so that comes off.` };

  const head = short(pr.head);
  if (approved !== null && pr.head !== approved) {
    if (facts.spec) return stop(`${head} was pushed after CI passed on ${short(approved)}, so nothing was merged.`);
    return stop(
      `${head} was pushed after the review of ${short(approved)}, so nobody reviewed it and nothing was merged. ` +
        `Add \`${REVIEW}\` for a fresh review.`,
    );
  }
  // Before CI: GitHub starts none on a conflict, so waiting for it would never end.
  if (pr.mergeable === "CONFLICTING") {
    return stop(`${head} conflicts with \`${pr.baseRefName}\`, so nothing was merged, and GitHub starts no CI until that is settled.`);
  }
  const ci = ciOnHead(facts, "so nothing was merged");
  if (ci.action === "wait") return { action: "wait", reason: ci.reason };
  if (ci.action !== "passed") return stop(ci.reason);
  const unknown = unknownMergeability(facts, "so nothing was merged");
  if (unknown) return unknown;
  if (facts.refused >= REFUSALS) {
    return stop(`GitHub refused to merge ${head} ${facts.refused} times, although [CI](${ci.ci.url}) passed on it. The logs have its answer.`);
  }
  return {
    action: "merge",
    commit: pr.head,
    reason: `Merged at ${head}, the commit [CI](${ci.ci.url}) passed on, because of \`${MERGE}\`.`,
  };
}

const stop = (reason: string): MergeStep => ({ action: "stop", reason });

function whyDeclined({ pullRequest: pr, defaultBranch, spec }: MergeStepFacts): string | null {
  // `needs-a-human` doesn't count here: nextMergeStep asks whether `agent:merge` answers it.
  const notTheFactorys = whyNotTheFactorys({ ...pr, labels: pr.labels.filter((label) => label !== PARKED) });
  if (notTheFactorys) return `${notTheFactorys} Merge it yourself.`;
  if (pr.baseRefName !== defaultBranch && specOfBranch(pr.baseRefName) === null) {
    return `It goes into \`${pr.baseRefName}\`, and this step merges only into \`${defaultBranch}\` or a spec's branch.`;
  }
  const agent = [IN_PROGRESS, ...LOOP_LABELS].find((label) => pr.labels.includes(label));
  if (agent) return `It has \`${agent}\`, so something is still working on it. Add \`${MERGE}\` again when it has finished.`;
  const open = spec && stillOpen({ tickets: spec.tickets, pullRequests: spec.pullRequestsIntoBranch });
  if (open) return `Spec #${spec.spec.number} still has open: ${open}. Add \`${MERGE}\` again when nothing of it is open.`;
  return null;
}

export interface MergeRunFacts {
  /** The pull request's state once the merge job has ended. */
  state: PullRequestState;
  job: JobResult;
  /** What the job ended on, `merge` only once GitHub had merged; null when it ended without an answer. */
  answer: { action: "merge" | "stop" | "decline" | "nothing"; reason: string } | null;
}

/** `report`: comment the reason. `stop`: `needs-a-human` too. `nothing`: only the log says it. */
export type MergeRunStep = { action: "report" | "stop" | "nothing"; reason: string };

export function afterMergeRun({ state, job, answer }: MergeRunFacts): MergeRunStep {
  if (answer?.action === "nothing") return { action: "nothing", reason: answer.reason };
  if (answer?.action === "merge" || answer?.action === "decline") return { action: "report", reason: answer.reason };
  // Someone merged or closed it since the job read it.
  if (state !== "OPEN") {
    return { action: "nothing", reason: `The pull request is ${state.toLowerCase()}, so there is nothing to stop for.` };
  }
  if (answer) return { action: "stop", reason: `${answer.reason}\n\nSettle it, then add \`${MERGE}\` again.` };
  const how = job === "failure" ? "failed" : "was cancelled or ran out of time";
  return { action: "stop", reason: `Waiting for CI and merging ${how}, so nothing was merged. Add \`${MERGE}\` again to retry.` };
}
