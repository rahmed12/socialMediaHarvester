// What agent-merge.yml does with a pull request that got `agent:merge`: wait
// for CI on its head, merge exactly that commit, or stop for a person. Whoever
// added the label, only CI counts: merge.ts decides which pull requests the
// factory merges by itself. No GitHub calls: plain data in, an action and its
// reason out. Node runs it with no packages.
import { FACTORY_BRANCH_PREFIX, IN_PROGRESS, lastAdded, LOOP_LABELS, MERGE, PARKED, type PullRequestHistory, type PullRequestState, short, whyNotTheFactorys } from "./factory.ts";
import { type CiResult, FAILING, type ResultPullRequest } from "./results.ts";
import type { JobResult } from "./review-run.ts";

export interface MergeStepFacts {
  /** When the facts were read. */
  now: string;
  /** When this run first saw the head: a commit's own date can be long before its push. */
  headSince: string;
  /** Since when this run has seen the labels it has now. */
  labelsSince: string;
  /** Since when GitHub has not said whether the head merges with its base; null when it has. */
  unknownSince: string | null;
  /** How often GitHub refused to merge this head in this run. */
  refused: number;
  /** Every label ever added, oldest first. Read only when `needs-a-human` is on, and empty otherwise. */
  labelsAdded: PullRequestHistory["labelsAdded"];
  defaultBranch: string;
  pullRequest: Pick<
    ResultPullRequest,
    "state" | "head" | "headRefName" | "baseRefName" | "isCrossRepository" | "mergeable" | "labels"
  >;
  /** CI's latest run on the head; null when it has none. */
  ci: CiResult | null;
}

/**
 * `wait`: ask again shortly, with facts read afresh.
 * `merge`: merge `commit` and nothing else; `reason` is for after it.
 * `stop`: `needs-a-human`, with the reason.
 * `decline`: not one this step merges; the label comes off and a comment says why.
 * `nothing`: closed, merged or called off meanwhile.
 */
export type MergeStep =
  | { action: "wait" | "stop" | "decline" | "nothing"; reason: string }
  | { action: "merge"; commit: string; reason: string };

const MINUTE = 60 * 1000;
const HOUR = 60 * MINUTE;

/**
 * How long an agent's run or a person's session may hold the merge up: the longest agent job is capped at 90 minutes.
 * With the waits after it, it has to fit in agent-merge.yml's `timeout-minutes`, or a stop loses its own reason.
 */
export const AGENT_LIMIT = 3 * HOUR;

/** How long CI may take to register on a head: it takes seconds. */
export const CI_START_LIMIT = 15 * MINUTE;

/** How long GitHub may take to work out whether a head merges: it takes seconds. */
export const MERGEABLE_LIMIT = 15 * MINUTE;

/** How long a label may wait for its run while nothing is at work on the pull request: it takes a minute or two. */
export const LABEL_START_LIMIT = 15 * MINUTE;

/** How long a CI run may take: ci.yml's jobs that wait for one another are capped at 40 minutes each, plus time queued. */
export const CI_LIMIT = 2 * HOUR;

/** Refusals of one head before it stops: a refusal can be GitHub not having caught up yet. */
const REFUSALS = 3;

export function nextMergeStep(facts: MergeStepFacts): MergeStep {
  const { pullRequest: pr, ci } = facts;
  if (pr.state !== "OPEN") return { action: "nothing", reason: `The pull request is ${pr.state.toLowerCase()}.` };
  if (!pr.labels.includes(MERGE)) {
    return { action: "nothing", reason: `\`${MERGE}\` was taken off, so the merge is called off.` };
  }
  const notMerged = whyNotMergedHere(facts);
  if (notMerged) return { action: "decline", reason: `\`${MERGE}\` came off and nothing was merged. ${notMerged}` };

  // By when the labels went on, not by what this run saw first: a stop can land before its first look. One in the same
  // second counts as later, since not merging can be undone.
  if (pr.labels.includes(PARKED) && lastAdded(facts, PARKED) >= lastAdded(facts, MERGE)) {
    return stop(`\`${PARKED}\` went on after \`${MERGE}\`, so nothing was merged. If a run of the factory added it, that run's comment says why.`);
  }

  const head = short(pr.head);
  const since = (at: string) => Date.parse(facts.now) - Date.parse(at);
  // Before the conflict: update-branch may be settling it.
  if (pr.labels.includes(IN_PROGRESS)) {
    if (since(facts.labelsSince) <= AGENT_LIMIT) {
      return { action: "wait", reason: `It has \`${IN_PROGRESS}\`: a factory run or a person's session is working on it.` };
    }
    return stop(
      `\`${IN_PROGRESS}\` has been on for ${AGENT_LIMIT / HOUR} hours, so nothing was merged. If nothing is working on it any more, take it off.`,
    );
  }
  // Before CI: GitHub starts none on a conflict, so waiting for it would never end.
  if (pr.mergeable === "CONFLICTING") {
    return stop(`${head} conflicts with \`${pr.baseRefName}\`, so nothing was merged, and GitHub starts no CI until that is settled.`);
  }
  const starting = LOOP_LABELS.find((label) => pr.labels.includes(label));
  if (starting) {
    if (since(facts.labelsSince) <= LABEL_START_LIMIT) {
      return { action: "wait", reason: `It has \`${starting}\`: an agent's run on it is about to start.` };
    }
    return stop(
      `\`${starting}\` has been on for ${LABEL_START_LIMIT / MINUTE} minutes and its run has not started, so nothing was merged. ` +
        "Take it off; for that run after all, put it on again.",
    );
  }
  if (!ci || ci.commit !== pr.head) {
    if (since(facts.headSince) <= CI_START_LIMIT) return { action: "wait", reason: `CI has not registered on ${head} yet.` };
    return stop(
      `CI has not started on ${head} in ${CI_START_LIMIT / MINUTE} minutes, so nothing was merged. Start it by pushing to ` +
        "the branch, or by closing and reopening the pull request.",
    );
  }
  if (ci.conclusion === null) {
    if (since(ci.startedAt) <= CI_LIMIT) {
      return { action: "wait", reason: `CI is still running on ${head}.` };
    }
    return stop(
      `[CI](${ci.url}) has not finished on ${head} in ${CI_LIMIT / HOUR} hours, so nothing was merged. Cancel it and re-run it.`,
    );
  }
  if (FAILING.includes(ci.conclusion)) return stop(`[CI](${ci.url}) failed on ${head}, so nothing was merged.`);
  if (ci.conclusion !== "success") {
    return stop(`[CI](${ci.url}) ended \`${ci.conclusion}\` on ${head}, which says nothing about the code, so nothing was merged. Re-run it.`);
  }
  if (pr.mergeable !== "MERGEABLE") {
    if (since(facts.unknownSince ?? facts.now) <= MERGEABLE_LIMIT) {
      return { action: "wait", reason: `GitHub has not worked out yet whether ${head} merges with \`${pr.baseRefName}\`.` };
    }
    return stop(
      `GitHub has not worked out in ${MERGEABLE_LIMIT / MINUTE} minutes whether ${head} merges with \`${pr.baseRefName}\`, so nothing was merged.`,
    );
  }
  if (facts.refused >= REFUSALS) {
    return stop(`GitHub refused to merge ${head} ${facts.refused} times, although [CI](${ci.url}) passed on it. The logs have its answer.`);
  }
  return {
    action: "merge",
    commit: pr.head,
    reason: `Merged at ${head}, the commit [CI](${ci.url}) passed on, because of \`${MERGE}\`.`,
  };
}

const stop = (reason: string): MergeStep => ({ action: "stop", reason });

function whyNotMergedHere({ pullRequest: pr, defaultBranch }: MergeStepFacts): string | null {
  // `needs-a-human` doesn't count here: the maintainer puts `agent:merge` on a stopped one to approve it. A later stop does, in nextMergeStep.
  const notTheFactorys = whyNotTheFactorys({ ...pr, labels: pr.labels.filter((label) => label !== PARKED) });
  if (notTheFactorys) return `${notTheFactorys} Merge it yourself.`;
  if (pr.baseRefName !== defaultBranch) {
    return `It goes into \`${pr.baseRefName}\`, and this step merges only the factory's \`${FACTORY_BRANCH_PREFIX}…\` branches into \`${defaultBranch}\`.`;
  }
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
