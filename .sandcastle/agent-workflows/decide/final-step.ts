// A spec's final pull request, asked by the spec's own run (agent-implement-spec.yml) once every ticket is closed: first
// again and again while it waits for CI, then, once that passed, whether the factory merges it or leaves it to the
// maintainer. No GitHub calls: plain data in, an action and its reason out.
import { ciOnHead, refusedRerun, type RerunFacts, rerunOnce, unknownMergeability, type WaitFacts } from "./ci-wait.ts";
import { IMPLEMENT_SPEC, lastAdded, MERGE, PARKED, type PullRequestHistory, type PullRequestState, short } from "./factory.ts";
import { type Change, whyFilesLeaveIt, whySizeLeavesIt, whySwitchedOff } from "./merge.ts";
import { nextSpecStep, specBranch, type SpecFacts, type Ticket, ticketNamedIn } from "./spec-step.ts";

export interface FinalStepFacts extends WaitFacts, Pick<RerunFacts, "rerun"> {
  pullRequest: WaitFacts["pullRequest"] & { state: PullRequestState; labels: string[] };
  ci: RerunFacts["ci"];
  /** The spec, read again on each look. */
  spec: SpecFacts;
}

/**
 * `wait`: ask again shortly, with facts read afresh.
 * `rerun`: CI's failed jobs, on `commit`, then ask again.
 * `go-on`: something else of the spec comes first, so its next step starts.
 * `ready`: `commit` passed; ask finalMerge.
 * `stop`: `needs-a-human` on it, with the failing log when there is a `failedRun`.
 * `nothing`: someone else decides what comes next. After this, `ready` and `stop` the factory has finished with the spec.
 */
export type FinalStep =
  | { action: "wait" | "go-on" | "nothing"; reason: string }
  | { action: "rerun"; run: number; commit: string; reason: string }
  | { action: "ready"; commit: string; reason: string }
  | { action: "stop"; reason: string; failedRun?: number };

export function finalStep(facts: FinalStepFacts): FinalStep {
  const { pullRequest: pr, spec } = facts;
  const { number } = spec.spec;
  if (pr.state === "MERGED") return { action: "nothing", reason: "It is merged." };
  const next = nextSpecStep(spec);
  if (next.action !== "finish") return { action: "go-on", reason: next.reason };
  // The run took off one that was on when it started, so this is a new stop.
  if (pr.labels.includes(PARKED)) return { action: "nothing", reason: `\`${PARKED}\` went on meanwhile: a person decides what happens next.` };
  if (pr.labels.includes(MERGE)) return { action: "nothing", reason: `It has \`${MERGE}\`: merging it is agent-merge.yml's.` };

  const head = short(pr.head);
  const thenMerge =
    `Then add \`${MERGE}\` to this pull request, which merges it once CI passes, or \`${IMPLEMENT_SPEC}\` to #${number}, ` +
    "which has it tested again and left ready for you.";
  // Before CI: GitHub starts none on a conflict, so waiting for it would never end.
  if (pr.mergeable === "CONFLICTING") {
    return {
      action: "stop",
      reason:
        `${head} conflicts with \`${pr.baseRefName}\`, and GitHub starts no CI until that is settled. No agent does that here. ` +
        `Merge \`${pr.baseRefName}\` into \`${specBranch(number)}\` and push it, or ask Claude for it in a chat session. ${thenMerge}`,
    };
  }
  const therefore = "so this pull request is not ready";
  const rerun = rerunOnce(facts, therefore);
  if (rerun) return rerun.action === "stop" ? { action: "stop", reason: `${rerun.reason} ${thenMerge}` } : rerun;
  const ci = ciOnHead(facts, therefore);
  if (ci.action === "wait") return { action: "wait", reason: ci.reason };
  if (ci.action === "stop") return { action: "stop", reason: `${ci.reason} ${thenMerge}` };
  if (ci.action === "failed") {
    return {
      action: "stop",
      failedRun: ci.ci.id,
      reason:
        `[CI](${ci.ci.url}) failed on ${head}${refusedRerun(facts)}, ${therefore}. No agent fixes that here. ` +
        `Say what is wrong on the ticket it belongs to, reopen that and wait for the factory's comment there, ` +
        `or write a new ticket in the spec. Then add \`${IMPLEMENT_SPEC}\` to #${number}. If the code is right, re-run CI and add \`${MERGE}\` to this pull request.`,
    };
  }
  const unknown = unknownMergeability(facts, "so this pull request is not ready");
  if (unknown) return unknown.action === "wait" ? { action: "wait", reason: unknown.reason } : { action: "stop", reason: `${unknown.reason} ${thenMerge}` };
  return {
    action: "ready",
    commit: pr.head,
    reason: `${ci.reason} Every ticket of spec #${number} is closed, and no pull request into its branch is open.`,
  };
}

/** GITHUB_TOKEN's account, which puts `agent:merge` on once a review passed (agent-review.yml). The maintainer's own label comes from another. */
export const GITHUB_TOKEN_ACCOUNT = "github-actions[bot]";

/** Read once CI passed; nothing of it is kept from earlier. */
export interface FinalMergeFacts {
  tickets: Pick<Ticket, "number" | "labels" | "labelsAdded">[];
  pullRequest: Omit<Change, "labels"> & {
    labelsAdded: PullRequestHistory["labelsAdded"];
    /** The commits it takes to the default branch, and how many GitHub says there are. */
    commits: string[];
    commitCount: number;
  };
  /** Every pull request into the spec's branch, whoever opened it, and what became of it. */
  intoBranch: {
    number: number;
    state: PullRequestState;
    body: string;
    labelsAdded: PullRequestHistory["labelsAdded"];
    /** Who added the `agent:merge` that was on when it merged; null when none was. */
    mergeAskedBy: string | null;
    /** The commit a merged one became on the spec's branch. */
    mergeCommit: string | null;
  }[];
  /** The value of SMALL_SAFE_MERGE_SWITCH, "" when it is not set. */
  mergeSwitch: string;
}

export type FinalMerge = { action: "merge" | "leave"; reason: string };

export function finalMerge(facts: FinalMergeFacts): FinalMerge {
  const { tickets, pullRequest: pr, intoBranch } = facts;
  const stopped = [...tickets, ...intoBranch].filter((one) => everStopped(one)).map(({ number }) => `#${number} had \`${PARKED}\`, so it needed a person.`);
  const foreign = intoBranch
    .filter(({ body }) => !tickets.some(({ number }) => number === ticketNamedIn(body)))
    .map(({ number }) => `#${number} belongs to none of the spec's tickets.`);
  // The factory asks only for the commit its review and CI passed for. The maintainer's label or button merges any.
  const reviewed = intoBranch.filter((small) => small.state === "MERGED" && small.mergeAskedBy === GITHUB_TOKEN_ACCOUNT).map(({ mergeCommit }) => mergeCommit);
  const unreviewed = pr.commits.filter((commit) => !reviewed.includes(commit));
  const reasons = [
    ...tickets.flatMap(({ number, labels }) => whySizeLeavesIt(labels).map((reason) => `#${number}: ${reason}`)),
    ...whyFilesLeaveIt(pr),
    ...stopped,
    ...(everStopped(pr) ? ["it stopped for a person before."] : []),
    ...foreign,
    ...(unreviewed.length > 0
      ? [`it has commits that reached the spec's branch without the factory's review of a small pull request: ${unreviewed.map(short).join(", ")}.`]
      : []),
    ...(pr.commits.length === pr.commitCount ? [] : [`GitHub listed ${pr.commits.length} of its ${pr.commitCount} commits, so the rest are unchecked.`]),
    ...whySwitchedOff(facts.mergeSwitch),
  ];
  if (reasons.length > 0) {
    return {
      action: "leave",
      reason: `It is yours to merge, since\n\n${reasons.map((reason) => `- ${reason}`).join("\n")}\n\nMerge it, or add \`${MERGE}\`.`,
    };
  }
  return {
    action: "merge",
    reason:
      "Every ticket is 1 or 2 points, no file only a person merges changed, and no ticket, no pull request into its branch, and not this one ever needed a person, so " +
      `\`${MERGE}\` goes on and merges it. If it has not merged in a few minutes, take \`${MERGE}\` off if it is on, and add it yourself.`,
  };
}

const everStopped = (one: Pick<PullRequestHistory, "labelsAdded">): boolean => lastAdded(one, PARKED) !== -Infinity;
