// What agent-ci-result.yml does with a factory pull request once CI's run on
// it ends, an agent's run on it does, or the hourly run asks: from the
// review's result, CI's, the commit each is for, the rounds used and how long
// it has waited. No GitHub calls: plain data in, an action and its reason
// out. Node runs it with no packages.
import {
  draftMarker,
  IMPLEMENT,
  IN_PROGRESS,
  lastAdded,
  LOOP_LABELS,
  markersIn,
  type Mergeable,
  PARKED,
  type PullRequestHistory,
  type PullRequestState,
  readCleanMergeMarker,
  readDraftMarker,
  readReadyMarker,
  readReviewedMarker,
  readyMarker,
  REVIEW,
  type ReviewedMarker,
  resolvedMarker,
  roundMarker,
  short,
  whyLeftToTheMergeStep,
  whyNotTheFactorys,
} from "./factory.ts";
import { owedReview, type SpecProgress, stillOpen } from "./final-pull-request.ts";
import { nextFix } from "./fix-spec.ts";
import { mayImplementPullRequest, mayReview } from "./may-start.ts";
import { EXTRA_ROUNDS, roundsUsed, roundsUsedUp } from "./review-loop.ts";

export interface CiResult {
  /** The commit CI's latest run on the pull request ran on. */
  commit: string;
  /** How that run ended, as GitHub reports it; null while it runs. */
  conclusion: string | null;
  /** When the run started, or its latest re-run did. */
  startedAt: string;
  url: string;
}

export interface ResultPullRequest {
  number: number;
  state: PullRequestState;
  /** The branch's head now. */
  head: string;
  createdAt: string;
  /** When the head's commit was made: it was pushed then or later. */
  headCommittedAt: string;
  /** When the base's latest commit was made: the base has not moved since. */
  baseCommittedAt: string;
  headRefName: string;
  /** The branch it merges into: `main`, or a spec's branch (specOfBranch). */
  baseRefName: string;
  isCrossRepository: boolean;
  mergeable: Mergeable;
  labels: string[];
}

export interface ResultFacts extends PullRequestHistory {
  /** When the facts were read. */
  now: string;
  pullRequest: ResultPullRequest;
  /** CI's latest run on the head; null when it has none. */
  ci: CiResult | null;
  /** On a spec's final pull request, how far the spec is; null on any other. */
  spec: SpecProgress | null;
}

/**
 * `nothing`: not the factory's to act on, or already marked ready, which
 * `markedReady` says.
 * `wait`: a result is still to come, and whatever brings it asks again, or
 * the hourly run does; with a `marker`, as a draft, and `marker` ends the
 * comment that says so. `mark-ready`: a passing review and a green CI are both
 * for the head, or it is a spec's final pull request, CI is green and nothing
 * of the spec is open; `marker` ends the comment that says so.
 * `fix-spec`: CI failed on a spec's final pull request; start agent-fix-spec.yml,
 * which opens a small one into the spec's branch.
 * `retry`: take `label` off and put it on again, since its run never started.
 * `stop`: `needs-a-human`; `failingLog` when CI's failing log goes with it, and
 * `todo`, after the log, what a person does then when it is not the usual.
 */
export type ResultStep =
  | { action: "nothing"; reason: string; markedReady?: true }
  | { action: "wait"; reason: string; marker?: string }
  | { action: "mark-ready"; marker: string; reason: string }
  | { action: "fix-ci"; round: number; label: string; marker: string; reason: string }
  | { action: "fix-spec"; round: number; marker: string; reason: string }
  | { action: "review-again"; label: string; marker: string; reason: string }
  | { action: "retry"; label: string; marker: string; reason: string }
  | { action: "stop"; reason: string; failingLog: boolean; todo?: string };

/**
 * How long a wait lasts before it stops for a person: longer than the longest
 * agent's run on a pull request, by the timeout-minutes of the jobs in
 * .github/workflows/agent-*.yml, with time queued.
 */
export const WAIT_LIMIT = 4 * 60 * 60 * 1000;

/** GitHub's conclusions that say the code fails; `cancelled` is a newer push's or a person's. */
export const FAILING = ["failure", "timed_out"];

export function afterResults(facts: ResultFacts): ResultStep {
  const { pullRequest: pr, spec } = facts;
  if (!spec) return nextStep(facts);
  // Before `needs-a-human` is looked at: nothing of the spec may be missed, whoever acts next.
  const open = pr.state === "OPEN" && !pr.isCrossRepository ? stillOpen(spec) : null;
  const step: ResultStep = open
    ? {
        action: "wait",
        reason:
          `Spec #${spec.number} still has open: ${open}. Its final pull request is a draft until nothing of the ` +
          "spec is open and CI is green.",
      }
    : nextStep(facts);
  if (step.action !== "wait" || (!open && greenOnHead(facts) && owedReview(facts, spec).resolved.length === 0)) return step;
  return { ...step, marker: draftMarker(pr.head) };
}

function greenOnHead({ ci, pullRequest }: ResultFacts): boolean {
  return ci?.commit === pullRequest.head && ci.conclusion === "success";
}

function nextStep(facts: ResultFacts): ResultStep {
  const { pullRequest: pr, ci } = facts;
  const leftAlone = whyLeftAlone(pr);
  if (leftAlone) return { action: "nothing", reason: leftAlone };
  const head = short(pr.head);
  const waiting = waitingLabels({ labels: pr.labels, labelsAdded: facts.labelsAdded });
  if (waiting.length > 0) {
    const coming = waiting.find(({ orphaned }) => !orphaned);
    if (coming) {
      return waitFor(facts, {
        reason: `It has \`${coming.label}\`: an agent's run on it is going or about to start, and asks again when it ends.`,
        since: coming.since,
        ...(coming.label === IN_PROGRESS
          ? {
              waitedFor: `the run or session that put \`${IN_PROGRESS}\` on to end`,
              todo: `If nothing is working on it any more, take \`${IN_PROGRESS}\` off, then take \`${PARKED}\` off.`,
            }
          : {
              waitedFor: `\`${coming.label}\`'s run, which has not started`,
              todo: `Take the label off and put it on again to try again, then take \`${PARKED}\` off.`,
            }),
      });
    }
    const blocked = unmergeable(facts, head);
    if (blocked) return blocked;
    const { label } = waiting[0];
    return {
      action: "retry",
      label,
      marker: roundMarker("retry", label),
      reason:
        `\`${label}\` went on before the last agent's run on the pull request started, and is still on, so its own ` +
        "run never started: GitHub starts none on a pull request with conflicts, and drops a waiting run when " +
        "another queues behind it. It goes on again.",
    };
  }
  if (!ci || ci.commit !== pr.head) {
    if (pr.mergeable === "CONFLICTING") return conflicting(facts, head);
    return waitFor(facts, {
      reason: `CI has no result for ${head}, the head, yet; its run asks again when it ends.`,
      since: Math.max(Date.parse(pr.headCommittedAt), Date.parse(pr.createdAt)),
      waitedFor: `CI to start on ${head}`,
      todo: `Start it, by pushing to the branch or closing and reopening the pull request, then take \`${PARKED}\` off.`,
    });
  }
  if (ci.conclusion === null) {
    return waitFor(facts, {
      reason: `CI is still running on ${head}.`,
      since: Date.parse(ci.startedAt),
      waitedFor: `[CI's run](${ci.url}) on ${head}, which has not finished`,
      todo: `Cancel it and re-run it, then take \`${PARKED}\` off.`,
    });
  }
  if (FAILING.includes(ci.conclusion)) {
    return facts.spec ? fixSpec(facts, facts.spec, head) : fixCi(facts, head);
  }
  if (ci.conclusion !== "success") {
    return {
      action: "stop",
      failingLog: false,
      reason:
        `[CI](${ci.url}) on \`${head}\` ended \`${ci.conclusion}\`, which says nothing about the code. ` +
        `Re-run it, then take \`${PARKED}\` off.`,
    };
  }
  // A pull request that cannot merge, or may not, is not ready, whatever its results.
  const blocked = unmergeable(facts, head);
  if (blocked) return blocked;
  if (facts.spec) return finalWithGreenCi(facts, facts.spec, head);
  const pass = lastPass(facts);
  const reviewed = pass && !pass.outdated ? pass.commit : null;
  if (reviewed && keptThrough(facts, reviewed, pr.head)) {
    const kept = reviewed === pr.head ? "" : `, kept through a clean merge of the base since ${short(reviewed)}`;
    return ready(facts, `The review passed and CI is green, both for ${head}${kept}.`);
  }
  return {
    action: "review-again",
    label: REVIEW,
    marker: roundMarker("unreviewed", REVIEW),
    reason: pass?.outdated
      ? `CI is green on ${head}, but a review started after the last one that passed, and did not pass, so a fresh review checks it.`
      : reviewed
        ? `CI is green on ${head}, but the last passing review was of ${short(reviewed)}: the commits since are new code, so a fresh review checks them.`
        : `CI is green on ${head}, but no review of it has passed, so a fresh review checks it.`,
  };
}

/**
 * No review of the whole: each small pull request had its own. Only a conflict
 * with the base that an agent resolved is new code nobody reviewed.
 */
function finalWithGreenCi(facts: ResultFacts, spec: SpecProgress, head: string): ResultStep {
  const { resolved, toRecord } = owedReview(facts, spec);
  if (resolved.length > 0) {
    const merges = resolved.map(({ merge }) => short(merge)).join(", ");
    return {
      action: "review-again",
      label: REVIEW,
      // Recorded here, so the review reads what it covers from the comments, as after any other.
      marker: [roundMarker("unreviewed", REVIEW), ...(toRecord ? [resolvedMarker(toRecord)] : [])].join("\n"),
      reason:
        `CI is green on ${head}, but no review has passed yet of the conflict with the base an agent resolved in ` +
        `${merges}, so a review checks that and nothing else.`,
    };
  }
  return ready(
    facts,
    `CI is green on ${head}, every ticket of spec #${spec.number} is closed, and no pull request into its branch is open.`,
  );
}

/** Ready, once per commit. */
function ready(facts: ResultFacts, reason: string): ResultStep {
  if (alreadyMarkedReady(facts)) {
    return {
      action: "nothing",
      markedReady: true,
      reason: `${reason} The factory marked it ready already, so a draft since is a person's.`,
    };
  }
  return { action: "mark-ready", marker: readyMarker(facts.pullRequest.head), reason };
}

/** The open pull requests agent-ci-result.yml's hourly run asks about: the factory's, by number. */
export function factoryPullRequests(
  pullRequests: (Parameters<typeof whyLeftAlone>[0] & { number: number })[],
): number[] {
  return pullRequests.filter((pr) => whyLeftAlone(pr) === null).map((pr) => pr.number);
}

/** The answers that make any pull request a draft again, whoever marked it ready: the failing ones. */
const DRAFT_AGAIN: ResultStep["action"][] = ["fix-ci", "fix-spec", "review-again", "stop"];

/**
 * Whether everything passed that makes the pull request ready: marked so now, or
 * already. The merge is decided then, so one GitHub refused is tried again
 * on a later run.
 */
export function bothPassed(step: ResultStep): boolean {
  return step.action === "mark-ready" || (step.action === "nothing" && step.markedReady === true);
}

/**
 * What agent-ci-result.yml carries out: the next step, whether it makes the
 * pull request a draft again, and whether the merge is decided.
 */
export function resultsAnswer(facts: ResultFacts): ResultStep & { draft: boolean; passed: boolean } {
  const step = afterResults(facts);
  const draft = DRAFT_AGAIN.includes(step.action) || (step.action === "wait" && step.marker !== undefined);
  return { ...step, draft, passed: bothPassed(step) };
}

/** Why agent-ci-result.yml leaves the pull request alone, or null when it acts on it. */
export function whyLeftAlone(pr: Pick<ResultPullRequest, "state" | "headRefName" | "isCrossRepository" | "labels">) {
  if (pr.state !== "OPEN") return `The pull request is ${pr.state.toLowerCase()}.`;
  return whyNotTheFactorys(pr) ?? whyLeftToTheMergeStep(pr);
}

function fixCi(facts: ResultFacts, head: string): ResultStep {
  const rounds = roundsUsed(facts);
  if (rounds.length >= EXTRA_ROUNDS) {
    return { ...roundsUsedUp(rounds, `CI failed again on ${head}`, `This CI run: failed on ${head}.`), failingLog: true };
  }
  // The implementer's label on a pull request with conflicts would start nothing.
  const blocked = unmergeable(facts, head);
  if (blocked) return blocked;
  const round = rounds.length + 1;
  return {
    action: "fix-ci",
    round,
    label: IMPLEMENT,
    marker: roundMarker("ci", IMPLEMENT),
    reason: `Round ${round} of ${EXTRA_ROUNDS}: CI failed on ${head}, so the implementer fixes it on this pull request.`,
  };
}

function fixSpec(facts: ResultFacts, spec: SpecProgress, head: string): ResultStep {
  const next = nextFix(facts, spec);
  if (next.action === "wait-for") return waitFor(facts, next.wait);
  // Update-branch's merge of the base gets a CI run of its own.
  return (next.action === "fix-spec" && unmergeable(facts, head)) || next;
}

export interface Wait {
  /** Why it waits, for the log. */
  reason: string;
  /** When the wait began, in milliseconds. */
  since: number;
  /** What it waits for, in the comment once the wait is too long. */
  waitedFor: string;
  /** What a person does then. */
  todo: string;
}

function waitFor(facts: ResultFacts, wait: Wait): ResultStep {
  if (Date.parse(facts.now) - wait.since <= WAIT_LIMIT) return { action: "wait", reason: wait.reason };
  return { action: "stop", failingLog: false, reason: `Waited since ${clock(wait.since)} for ${wait.waitedFor}. ${wait.todo}` };
}

function clock(ms: number): string {
  if (!Number.isFinite(ms)) return "an unknown time";
  const iso = new Date(ms).toISOString();
  return `${iso.slice(11, 16)} UTC on ${iso.slice(0, 10)}`;
}

/**
 * When either side last moved, or the pull request opened if that was later:
 * a spec's final one can open long after its commits were made, and nothing
 * looked for a conflict before.
 */
function lastMoved({ createdAt, headCommittedAt, baseCommittedAt }: ResultPullRequest): number {
  return Math.max(...[createdAt, headCommittedAt, baseCommittedAt].map(Date.parse));
}

/** A wait while the head conflicts with its base, or GitHub has not worked out whether it does; null when it merges. */
function unmergeable(facts: ResultFacts, head: string): ResultStep | null {
  const { mergeable } = facts.pullRequest;
  if (mergeable === "MERGEABLE") return null;
  if (mergeable === "CONFLICTING") return conflicting(facts, head);
  return waitFor(facts, {
    reason: `GitHub has not worked out yet whether ${head} merges with its base, so nothing acts on it; the hourly run asks again.`,
    since: lastMoved(facts.pullRequest),
    waitedFor: `GitHub to work out whether ${head} merges with its base`,
    todo: `Take \`${PARKED}\` off to ask again.`,
  });
}

function conflicting(facts: ResultFacts, head: string): ResultStep {
  const { number } = facts.pullRequest;
  return waitFor(facts, {
    reason:
      `${head} conflicts with its base: agent-check-conflicts.yml starts update-branch, and CI on its merge asks again.`,
    since: lastMoved(facts.pullRequest),
    waitedFor: `update-branch to merge the base into ${head}, which conflicts with it`,
    todo:
      `Start it by hand, \`gh workflow run agent-update-branch.yml --ref main -f pr=${number}\`, ` +
      `then take \`${PARKED}\` off.`,
  });
}

/**
 * The agent's label on the pull request, and the loop labels still waiting
 * for their runs. A run takes its loop label off as it puts
 * `agent:in-progress` on, so a loop label that went on before the last
 * `agent:in-progress` did, and is still on, has lost its run.
 */
export function waitingLabels(
  pr: Pick<PullRequestHistory, "labelsAdded"> & { labels: string[] },
): { label: string; since: number; orphaned: boolean }[] {
  const { labels } = pr;
  const lastStart = lastAdded(pr, IN_PROGRESS);
  if (labels.includes(IN_PROGRESS)) return [{ label: IN_PROGRESS, since: lastStart, orphaned: false }];
  return LOOP_LABELS.filter((label) => labels.includes(label))
    .map((label) => ({ label, since: lastAdded(pr, label) }))
    .sort((a, b) => a.since - b.since)
    .map(({ label, since }) => ({ label, since, orphaned: since < lastStart }));
}

/**
 * What the last passing review recorded (reviewedMarker). A review started
 * after it outdates it: that review stopped, failed or is still to come, so
 * the latest review of the commit has not passed.
 */
export function lastPass(
  facts: Pick<ResultFacts, "comments" | "labelsAdded">,
): (ReviewedMarker & { outdated: boolean }) | null {
  const last = markersIn(facts.comments, readReviewedMarker).at(-1);
  if (!last) return null;
  return { ...last.marker, outdated: lastAdded(facts, REVIEW) > last.at };
}

/**
 * Whether the factory marked the head ready since a loop label or
 * `needs-a-human` last went on, or its own draft marker: every answer that
 * makes it a draft again adds one of them. A label that was declined hands
 * nothing back, so a draft a person made before it is still theirs.
 */
function alreadyMarkedReady(facts: ResultFacts): boolean {
  const lastDraft = Math.max(
    lastAdded({ labelsAdded: facts.labelsAdded.filter((added) => !wasDeclined(facts, added)) }, ...LOOP_LABELS, PARKED),
    ...markersIn(facts.comments, readDraftMarker).map(({ at }) => at),
  );
  return markersIn(facts.comments, readReadyMarker).some(
    ({ marker, at }) => marker === facts.pullRequest.head && at > lastDraft,
  );
}

/** Whether the label started nothing, by the rule its workflow asked as it went on: from the comments there were then. */
function wasDeclined(facts: ResultFacts, { label, at }: PullRequestHistory["labelsAdded"][number]): boolean {
  const { headRefName } = facts.pullRequest;
  if (label === IMPLEMENT) return mayImplementPullRequest({ headRefName }).action === "decline";
  if (label !== REVIEW) return false;
  const comments = facts.comments.filter((comment) => Date.parse(comment.at) <= Date.parse(at));
  return mayReview({ headRefName, comments }).action === "decline";
}

/** Whether head is reviewed itself, or clean merges of the base lead to it from reviewed. */
export function keptThrough(facts: Pick<ResultFacts, "comments">, reviewed: string, head: string): boolean {
  const parentOf = new Map(
    markersIn(facts.comments, readCleanMergeMarker).map(({ marker }) => [marker.merge, marker.startedFrom] as const),
  );
  const seen = new Set<string>();
  for (let commit: string | undefined = head; commit && !seen.has(commit); commit = parentOf.get(commit)) {
    if (commit === reviewed) return true;
    seen.add(commit);
  }
  return false;
}
