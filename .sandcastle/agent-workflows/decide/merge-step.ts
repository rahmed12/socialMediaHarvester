// What agent-merge.yml does with a pull request that got `agent:merge`: wait
// for CI on its head, merge exactly that commit, or stop for a person. Into the
// default branch only for the factory, never for a person's label. Otherwise
// only CI counts: merge.ts decides which pull requests the factory merges by
// itself. No GitHub calls: plain data in, an action and its reason out. Node
// runs it with no packages.
import { isTheFactorysToChange } from "./chain.ts";
import { ciOnHead, unknownMergeability, type WaitFacts } from "./ci-wait.ts";
import { stillOpen } from "./final-pull-request.ts";
import { HOW_A_PERSON_MERGES, IMPLEMENT_SPEC, IN_PROGRESS, LOOP_LABELS, MERGE, PARKED, type PullRequest, type PullRequestHistory, type PullRequestState, REVIEW, short, stoppedSince, whyNotTheFactorys } from "./factory.ts";
import type { JobResult } from "./review-run.ts";
import { type SpecFacts, specOfBranch } from "./spec-step.ts";

export interface MergeStepFacts extends WaitFacts {
  /**
   * The commit the review, or a spec's run, asked to merge: only that one may, since a later one never passed. Null when the
   * maintainer added the label: into a spec's branch that approves whatever CI passes, into the default branch nothing.
   */
  approved: string | null;
  /** How often GitHub refused to merge this head in this run. */
  refused: number;
  /** Every label ever added, oldest first. */
  labelsAdded: PullRequestHistory["labelsAdded"];
  defaultBranch: string;
  /** The spec whose final pull request this is, read again on each look; null on any other. */
  spec: Pick<SpecFacts, "spec" | "tickets" | "pullRequestsIntoBranch"> | null;
  pullRequest: PullRequest;
}

/**
 * `wait`: ask again shortly, with facts read afresh.
 * `unpark`: take `needs-a-human` off, which the maintainer's label answers, then ask again. One on after that is a new stop.
 * `merge`: merge `commit` and nothing else; `reason` is for after it.
 * `stop`: `needs-a-human`, with the reason.
 * `decline`: not one this step merges, or a person's label on one into the default branch, or an agent is on it, or its
 * spec still has something open; the label comes off, a comment says why, and `needs-a-human` stays as it was.
 * `nothing`: closed, merged or called off meanwhile.
 */
export type MergeStep =
  | { action: "wait" | "unpark" | "stop" | "decline" | "nothing"; reason: string }
  | { action: "merge"; commit: string; reason: string };

/** Refusals of one head before it stops: a refusal can be GitHub not having caught up yet. */
const REFUSALS = 3;

export function nextMergeStep(facts: MergeStepFacts): MergeStep {
  const step = stepWithoutAdvice(facts);
  // On one line, as a workflow's step output has to be.
  return step.action === "stop" ? { ...step, reason: `${step.reason} Settle it, then ${howToGoOn(facts)}` } : step;
}

function stepWithoutAdvice(facts: MergeStepFacts): MergeStep {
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
    return stop(`${head} was pushed after the review of ${short(approved)}, so nobody reviewed it and nothing was merged.`);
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

/** What works on this pull request once whatever stopped it is settled. */
function howToGoOn({ pullRequest: pr, spec }: MergeStepFacts): string {
  if (specOfBranch(pr.baseRefName) !== null) return `add \`${MERGE}\` again, or \`${REVIEW}\` for a fresh review.`;
  if (spec) return `add \`${IMPLEMENT_SPEC}\` to #${spec.spec.number}, which builds what is open and tests the whole again, or press Merge on GitHub.`;
  return `add \`${REVIEW}\` for a fresh review, or press Merge on GitHub.`;
}

function whyDeclined(facts: MergeStepFacts): string | null {
  const { pullRequest: pr, defaultBranch, spec, approved } = facts;
  // `needs-a-human` doesn't count here: stepWithoutAdvice asks whether `agent:merge` answers it.
  const notTheFactorys = whyNotTheFactorys({ ...pr, labels: pr.labels.filter((label) => label !== PARKED) });
  if (notTheFactorys) return `${notTheFactorys} Merge it yourself.`;
  if (pr.baseRefName !== defaultBranch && specOfBranch(pr.baseRefName) === null) {
    return `It goes into \`${pr.baseRefName}\`, and this step merges only into \`${defaultBranch}\` or a spec's branch.`;
  }
  const agent = [IN_PROGRESS, ...LOOP_LABELS].find((label) => pr.labels.includes(label));
  const working = agent ? `It has \`${agent}\`, so something is still working on it.` : null;
  const open = spec && stillOpen({ tickets: spec.tickets, pullRequests: spec.pullRequestsIntoBranch });
  const unfinished = open ? `Spec #${spec.spec.number} still has open: ${open}.` : null;
  const addedByAPerson = approved === null;
  if (addedByAPerson && pr.baseRefName === defaultBranch) {
    return [
      `Only the factory's own checks merge a pull request into \`${defaultBranch}\`, not this label.`,
      working ?? unfinished,
      HOW_A_PERSON_MERGES,
    ].filter((sentence) => sentence !== null).join(" ");
  }
  if (working) return `${working} When it has finished, ${howToGoOn(facts)}`;
  if (unfinished) return `${unfinished} To go on, ${howToGoOn(facts)}`;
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
  if (answer) return { action: "stop", reason: answer.reason };
  const how = job === "failure" ? "failed" : "was cancelled or ran out of time";
  return {
    action: "stop",
    reason:
      `Waiting for CI and merging ${how}, so nothing was merged. Into a spec's branch, add \`${MERGE}\` again. ` +
      `Into the default branch, add \`${REVIEW}\` to a single ticket's, or \`${IMPLEMENT_SPEC}\` to the spec for a spec's final one, or press Merge on GitHub.`,
  };
}
