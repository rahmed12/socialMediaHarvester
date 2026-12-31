// What CI and GitHub say about a pull request's head while a run waits on it:
// shared by the review (after-review.ts), a spec's run (final-step.ts) and the merge step (merge-step.ts).
import { type Mergeable, short } from "./factory.ts";

export interface CiResult {
  /** The commit CI's latest run on the pull request ran on. */
  commit: string;
  /** How that run ended, as GitHub reports it; null while it runs. */
  conclusion: string | null;
  /** When the run started, or its latest re-run did. */
  startedAt: string;
  url: string;
}

/** What `rerunOnce` needs to know, besides what CI says. */
export interface RerunFacts extends Pick<WaitFacts, "now"> {
  pullRequest: Pick<WaitFacts["pullRequest"], "head">;
  /** With GitHub's number for the run, and whether CI on this commit has had a second attempt, whoever started it. */
  ci: (CiResult & { id: number; rerunBefore: boolean }) | null;
  /** The last rerun this wait asked for, and whether the request failed, so that none started; null when it asked for none. */
  rerun: { commit: string; at: string; notStarted: boolean } | null;
}

/** GitHub's conclusions that say the code fails; `cancelled` is a newer push's or a person's. */
const FAILING = ["failure", "timed_out"];

const MINUTE = 60 * 1000;
const HOUR = 60 * MINUTE;

// Together, the start and run limits twice for a rerun, these have to fit in the waiting jobs' `timeout-minutes`, or a stop loses its own reason.
/** How long CI may take to register on a head, and GitHub to show a rerun: it takes seconds. */
export const CI_START_LIMIT = 15 * MINUTE;

/** How long GitHub may take to work out whether a head merges: it takes seconds. */
export const MERGEABLE_LIMIT = 15 * MINUTE;

/** How long a CI run may take: ci.yml's jobs that wait for one another are capped at 40 minutes each, plus time queued. */
export const CI_LIMIT = 2 * HOUR;

export interface WaitFacts {
  /** When the facts were read. */
  now: string;
  /** When this run first saw the head: a commit's own date can be long before its push. */
  headSince: string;
  /** Since when GitHub has not said whether the head merges with its base; null when it has. */
  unknownSince: string | null;
  pullRequest: { head: string; baseRefName: string; mergeable: Mergeable };
  /** CI's latest run on the head; null when it has none. */
  ci: CiResult | null;
}

type WaitOrStop = { action: "wait" | "stop"; reason: string };

/** How long ago `at` was when the facts were read, in milliseconds. */
export const since = ({ now }: Pick<WaitFacts, "now">, at: string) => Date.parse(now) - Date.parse(at);

/**
 * CI on the head: `passed`, `failed`, a wait or a stop. `therefore` says what
 * a stop or a failure means for the caller, such as "so nothing was merged".
 */
export function ciOnHead<Ci extends CiResult>(
  facts: Pick<WaitFacts, "now" | "headSince" | "pullRequest"> & { ci: Ci | null },
  therefore: string,
): WaitOrStop | { action: "passed" | "failed"; reason: string; ci: Ci } {
  const { pullRequest: pr, ci } = facts;
  const head = short(pr.head);
  if (!ci || ci.commit !== pr.head) {
    if (since(facts, facts.headSince) <= CI_START_LIMIT) return { action: "wait", reason: `CI has not registered on ${head} yet.` };
    return {
      action: "stop",
      reason:
        `CI has not started on ${head} in ${CI_START_LIMIT / MINUTE} minutes, ${therefore}. Start it by pushing to ` +
        "the branch, or by closing and reopening the pull request.",
    };
  }
  if (ci.conclusion === null) {
    if (since(facts, ci.startedAt) <= CI_LIMIT) return { action: "wait", reason: `CI is still running on ${head}.` };
    return {
      action: "stop",
      reason: `[CI](${ci.url}) has not finished on ${head} in ${CI_LIMIT / HOUR} hours, ${therefore}. Cancel it and re-run it.`,
    };
  }
  if (FAILING.includes(ci.conclusion)) return { action: "failed", ci, reason: `[CI](${ci.url}) failed on ${head}, ${therefore}.` };
  if (ci.conclusion !== "success") {
    return {
      action: "stop",
      reason: `[CI](${ci.url}) ended \`${ci.conclusion}\` on ${head}, which says nothing about the code, ${therefore}. Re-run it.`,
    };
  }
  return { action: "passed", ci, reason: `[CI](${ci.url}) passed on ${head}.` };
}

/** CI's failed jobs run once more: `run` is GitHub's number for the run, on `commit`. */
export type Rerun = { action: "rerun"; run: number; commit: string; reason: string };

/**
 * The one rerun a commit's failed CI gets before the failure counts, and the wait until GitHub shows it: until then
 * GitHub still gives the first attempt. Null when ciOnHead says what CI comes to.
 */
export function rerunOnce(facts: RerunFacts, therefore: string): WaitOrStop | Rerun | null {
  const { ci, pullRequest: { head } } = facts;
  if (!ci || ci.commit !== head || ci.rerunBefore) return null;
  const rerun = facts.rerun?.commit === head ? facts.rerun : null;
  if (rerun?.notStarted || (!rerun && !FAILING.includes(ci.conclusion ?? ""))) return null;
  if (!rerun) {
    return {
      action: "rerun",
      run: ci.id,
      commit: head,
      reason:
        `[CI](${ci.url}) failed on ${short(head)}. Its failed jobs run once more on the same commit, in case the cause was outside the code. ` +
        "A second failure counts as real.",
    };
  }
  if (since(facts, rerun.at) <= CI_START_LIMIT) return { action: "wait", reason: `GitHub does not show the rerun of CI on ${short(head)} yet.` };
  return {
    action: "stop",
    reason: `The rerun of [CI](${ci.url}) has not started on ${short(head)} in ${CI_START_LIMIT / MINUTE} minutes, ${therefore}. Re-run it.`,
  };
}

/** What a failure's reason adds when the request to rerun it failed; "" otherwise. */
export const rerunNotStartedNote = ({ ci, rerun, pullRequest }: RerunFacts): string =>
  rerun?.notStarted && rerun.commit === pullRequest.head && !ci?.rerunBefore ? ", and the rerun could not be started" : "";

/** The wait or stop while GitHub has not worked out whether the head merges with its base; null once it has. */
export function unknownMergeability(
  facts: Pick<WaitFacts, "now" | "unknownSince"> & { pullRequest: Pick<WaitFacts["pullRequest"], "head" | "baseRefName" | "mergeable"> },
  therefore: string,
): WaitOrStop | null {
  const { head, baseRefName, mergeable } = facts.pullRequest;
  if (mergeable !== "UNKNOWN") return null;
  if (since(facts, facts.unknownSince ?? facts.now) <= MERGEABLE_LIMIT) {
    return { action: "wait", reason: `GitHub has not worked out yet whether ${short(head)} merges with \`${baseRefName}\`.` };
  }
  return {
    action: "stop",
    reason: `GitHub has not worked out in ${MERGEABLE_LIMIT / MINUTE} minutes whether ${short(head)} merges with \`${baseRefName}\`, ${therefore}.`,
  };
}
