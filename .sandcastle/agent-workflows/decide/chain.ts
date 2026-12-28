// What the steps of a single ticket's pull request share: which pull requests
// those are, how many tries one has had, what went on while a run was busy,
// and whether a run may send one to review. No GitHub calls: plain data in,
// plain data out. Why each step starts the next: docs/adr/0021-each-factory-step-starts-the-next.md.
import { unknownMergeability } from "./ci-wait.ts";
import {
  FACTORY_BRANCH_PREFIX,
  IN_PROGRESS,
  type Labelled,
  lastAdded,
  LOOP_LABELS,
  PARKED,
  type PullRequestHistory,
  REVIEW,
  short,
} from "./factory.ts";
import type { ResultPullRequest } from "./results.ts";
import { EXTRA_ROUNDS } from "./review-loop.ts";
import { specOfBranch } from "./spec-step.ts";

/** How often a pull request is reviewed before a person takes over. */
export const TRIES = 1 + EXTRA_ROUNDS;

type Branches = { headRefName: string; baseRefName: string; isCrossRepository: boolean };

/**
 * Whether the factory sends it back to its implementer by itself: a single ticket's, or its own into a spec's branch.
 * On a person's nobody asked for its commits, and a spec's final one changes only through small pull requests.
 */
export const isTheFactorysToChange = (pr: Omit<Branches, "baseRefName">): boolean =>
  !pr.isCrossRepository && pr.headRefName.startsWith(FACTORY_BRANCH_PREFIX) && specOfBranch(pr.headRefName) === null;

/** Whether it is the factory's own and neither a spec's final pull request nor one into a spec's branch. */
export const isSingleTickets = (pr: Branches): boolean => isTheFactorysToChange(pr) && specOfBranch(pr.baseRefName) === null;

/** Why the workflows that react to CI results and conflicts leave such a pull request alone. */
export const LEFT_TO_ITS_OWN_RUNS = "It is a single ticket's: each run on it starts the next, or stops for a person.";

/** GitHub can log one label twice within seconds. The second starts no review (may-start.ts), and no review is this short. */
const SAME_LABEL_MS = 10_000;

/** How often the pull request was sent to review since it last got `needs-a-human`. */
export function triesUsed(history: Pick<PullRequestHistory, "labelsAdded">): number {
  const stoppedAt = lastAdded(history, PARKED);
  return history.labelsAdded
    .filter(({ label, at }) => label === REVIEW && Date.parse(at) > stoppedAt)
    .filter(({ at }, i, reviews) => i === 0 || Date.parse(at) - Date.parse(reviews[i - 1].at) > SAME_LABEL_MS).length;
}

/** `Try 2 of 3`. Past the limit only when a person asked for more. */
export const tryNumber = (n: number) => (n <= TRIES ? `Try ${n} of ${TRIES}` : `Try ${n}, past the usual ${TRIES},`);

/** The first paragraph of each comment that announced a try since the last stop, for a person to read. Nothing is decided by it. */
export function triesSoFar(history: PullRequestHistory): string[] {
  const stoppedAt = lastAdded(history, PARKED);
  return history.comments
    .filter(({ body, at }) => /^Try \d+ of \d+: /.test(body) && Date.parse(at) > stoppedAt)
    .map(({ body }) => body.split("\n\n")[0]);
}

/** Why a run that is still on the pull request starts nothing: a person stopped it, or another step is next in line. Null when neither. */
export function whyLeftToOthers(pr: Labelled): string | null {
  if (pr.labels.includes(PARKED)) {
    return `\`${PARKED}\` went on during this run, so it started nothing: a person decides what happens next.`;
  }
  // The run took its own label off after `agent:in-progress` went on. One added since has a run waiting for this one to end.
  const queued = LOOP_LABELS.find((label) => pr.labels.includes(label) && lastAdded(pr, label) > lastAdded(pr, IN_PROGRESS));
  return queued ? `\`${queued}\` went on during this run, so its own run comes next, and this one started nothing.` : null;
}

export interface SendFacts extends Pick<PullRequestHistory, "labelsAdded"> {
  now: string;
  /** Since when GitHub has not said whether the head merges with its base; null when it has. */
  unknownSince: string | null;
  pullRequest: Pick<ResultPullRequest, "state" | "head" | "baseRefName" | "mergeable" | "labels">;
}

/**
 * `send`: comment the reason and put `agent:review` on. `wait`: ask again
 * shortly. `stop`: `needs-a-human`, with the reason. `nothing`: comment only.
 */
export type SendAnswer = { action: "send" | "wait" | "stop" | "nothing"; reason: string };

/** What a run that built or changed a pull request does last: send it to review, unless GitHub would start nothing. */
export function sendToReview(facts: SendFacts): SendAnswer {
  const { pullRequest: pr } = facts;
  if (pr.state !== "OPEN") return { action: "nothing", reason: `The pull request is ${pr.state.toLowerCase()}, so no review follows.` };
  if (pr.mergeable === "CONFLICTING") return { action: "stop", reason: conflict(pr) };
  const unknown = unknownMergeability(facts, "so no review was started");
  if (unknown) return unknown;
  const left = whyLeftToOthers({ labels: pr.labels, labelsAdded: facts.labelsAdded });
  if (left) return { action: "nothing", reason: left };
  return { action: "send", reason: `${tryNumber(triesUsed(facts) + 1)} starts: a fresh review checks ${short(pr.head)}.` };
}

export const conflict = ({ head, baseRefName }: { head: string; baseRefName: string }) =>
  `${short(head)} conflicts with \`${baseRefName}\`, and GitHub starts neither CI nor an agent until that is settled. ` +
  `Settle it on the branch, then add \`${REVIEW}\`.`;
