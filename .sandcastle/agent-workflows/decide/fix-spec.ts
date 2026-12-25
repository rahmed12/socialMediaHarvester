// What follows a failed CI run on a spec's final pull request: a small pull
// request into the spec's branch that fixes it and belongs to no ticket, never
// a push to the final one's own branch, which is the spec's. No GitHub calls:
// plain data in, plain data out.
import {
  draftMarker,
  fixMarker,
  markersIn,
  PARKED,
  type PullRequestHistory,
  type PullRequestState,
  readFixMarker,
  short,
  whyNotTheFactorys,
} from "./factory.ts";
import type { SpecProgress } from "./final-pull-request.ts";
import type { ResultFacts, ResultStep, Wait } from "./results.ts";
import { EXTRA_ROUNDS, roundsUsedUp } from "./review-loop.ts";
import { specBranch, specOfBranch } from "./spec-step.ts";

type NextFix = { action: "wait-for"; wait: Wait } | Extract<ResultStep, { action: "fix-spec" | "stop" }>;

/** With CI failed on the head and nothing of the spec open. The last fix asked for ends one way or another before the next. */
export function nextFix(facts: ResultFacts, spec: SpecProgress): NextFix {
  const { head } = facts.pullRequest;
  const asked = fixesAskedFor(facts);
  const last = asked.at(-1);
  if (last) {
    const fix = newestFixSince(spec, last.at);
    if (!fix) {
      const failed = short(last.marker);
      return {
        action: "wait-for",
        wait: {
          reason: `The fix for ${failed} was asked for, and agent-fix-spec.yml has not opened its pull request yet.`,
          since: last.at,
          waitedFor: `the run that fixes ${failed}, which opened no pull request`,
          todo: `Take \`${PARKED}\` off to have the fix made again.`,
        },
      };
    }
    if (fix.state === "CLOSED") {
      return {
        action: "stop",
        failingLog: false,
        reason:
          `The fix for the failed CI, #${fix.number}, was closed without merging, so a person decides. ` +
          `To go on with it, reopen it and take \`${PARKED}\` off this one. To have another made, say here what ` +
          `should be different, then take \`${PARKED}\` off.`,
      };
    }
    if (last.marker === head) {
      return {
        action: "wait-for",
        wait: {
          reason: `The fix, #${fix.number}, merged, so ${short(head)} is no longer the head; CI on the new one asks again.`,
          since: Date.parse(fix.closedAt ?? fix.createdAt),
          waitedFor: `GitHub to show #${fix.number}'s merge on this pull request`,
          todo: `Take \`${PARKED}\` off to ask again.`,
        },
      };
    }
  }
  if (asked.length >= EXTRA_ROUNDS) {
    const rounds = asked.map(({ body }) => ({ summary: body.split("\n\n")[0] }));
    return {
      ...roundsUsedUp(rounds, `CI failed again on ${short(head)}`, `This CI run: failed on ${short(head)}.`),
      failingLog: true,
      todo:
        `Fix it in a pull request into the spec's branch, then take \`${PARKED}\` off this one. ` +
        "Taken off with CI still failing, the factory tries again, with the rounds counted from the start.",
    };
  }
  const round = asked.length + 1;
  return {
    action: "fix-spec",
    round,
    // The draft marker lets the same commit go ready again, once a new CI run on it passes.
    marker: `${fixMarker(head)}\n${draftMarker(head)}`,
    reason:
      `Round ${round} of ${EXTRA_ROUNDS}: CI failed on ${short(head)}, so a small pull request into spec ` +
      `#${spec.number}'s branch, which belongs to no ticket, fixes it.`,
  };
}

/** The fixes asked for since a person last took `needs-a-human` off: each is a round. */
function fixesAskedFor({ comments, labelsAdded }: PullRequestHistory) {
  // While it is on, nothing is decided, so the last one added has come off.
  const lastStop = Math.max(-Infinity, ...labelsAdded.filter(({ label }) => label === PARKED).map(({ at }) => Date.parse(at)));
  return markersIn(comments, readFixMarker).filter(({ at }) => at > lastStop);
}

/** The branch agent-fix-spec.yml makes a fix on: new on every run. */
const fixBranch = (spec: number, runId: string) => `agent/fix-${spec}-${runId}`;

/** As fixBranch names it. A review's fallback branch adds a second run's id, so it is none. */
const FIX_BRANCH = /^agent\/fix-([1-9][0-9]*)-[0-9]+$/;

const fixesOf = <T extends { headRefName: string }>(spec: number, pullRequests: T[]): T[] =>
  pullRequests.filter(({ headRefName }) => FIX_BRANCH.exec(headRefName)?.[1] === String(spec));

/** The newest fix opened after `since`, in milliseconds; undefined when none was. */
function newestFixSince({ number, pullRequests }: SpecProgress, since: number) {
  return fixesOf(number, pullRequests)
    .filter(({ createdAt }) => Date.parse(createdAt) > since)
    .sort((a, b) => a.number - b.number)
    .at(-1);
}

export interface FixRunFacts {
  /** The pull request agent-fix-spec.yml was started for. */
  pullRequest: { state: PullRequestState; headRefName: string; isCrossRepository: boolean; labels: string[] };
  /** Every open pull request from this repository into its branch. */
  open: { number: number; headRefName: string }[];
  /** The run's id, which makes its branch new. */
  runId: string;
}

/** `fix`: build it on `branch`, from the tip of `base`, the spec's branch, which its pull request goes into. */
export type FixRunAnswer =
  | { action: "fix"; spec: number; base: string; branch: string; reason: string }
  | { action: "refuse"; reason: string };

/** Asked as the run starts, since it may have waited, or been started twice. */
export function mayFixSpec({ pullRequest: pr, open, runId }: FixRunFacts): FixRunAnswer {
  if (pr.state !== "OPEN") return { action: "refuse", reason: `The pull request is ${pr.state.toLowerCase()}.` };
  const notTheFactorys = whyNotTheFactorys(pr);
  if (notTheFactorys) return { action: "refuse", reason: notTheFactorys };
  const spec = specOfBranch(pr.headRefName);
  if (spec === null) return { action: "refuse", reason: "It is not a spec's final pull request." };
  const [already] = fixesOf(spec, open);
  if (already) return { action: "refuse", reason: `#${already.number} already fixes the failed CI and is open.` };
  return {
    action: "fix",
    spec,
    base: specBranch(spec),
    branch: fixBranch(spec, runId),
    reason: `CI failed on spec #${spec}'s final pull request, and no fix for it is open.`,
  };
}
