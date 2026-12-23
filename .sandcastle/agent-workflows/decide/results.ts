// What agent-ci-result.yml does with a factory pull request once CI's run on
// it ends, or an agent's run on it does: from the review's result, CI's, the
// commit each is for and the rounds used. No GitHub calls: plain data in, an
// action and its reason out. Node runs it with no packages.
import { EXTRA_ROUNDS, IMPLEMENT, LOOP_LABELS, REVIEW, roundMarker, roundsUsed } from "./review-loop.ts";
import { FACTORY_BRANCH_PREFIX } from "./update-branch.ts";

export interface CiResult {
  /** The commit CI's latest run on the pull request ran on. */
  commit: string;
  /** How that run ended, as GitHub reports it; null while it runs. */
  conclusion: string | null;
  url: string;
}

export interface ResultFacts {
  pullRequest: {
    state: "OPEN" | "CLOSED" | "MERGED";
    /** The branch's head now. */
    head: string;
    headRefName: string;
    isCrossRepository: boolean;
    mergeable: "MERGEABLE" | "CONFLICTING" | "UNKNOWN";
    labels: string[];
  };
  /** CI's latest run on the head; null when it has none. */
  ci: CiResult | null;
  /** Every label added to the pull request, oldest first, from its events. */
  labelsAdded: { label: string; at: string }[];
  /** Comments by people with write access, the factory's included, oldest first. */
  comments: { body: string; at: string }[];
}

/**
 * `nothing`: not the factory's to act on. `wait`: a result is still to come,
 * and whatever brings it asks again; the pull request is not ready meanwhile.
 * `pass`: a passing review and a green CI are both for `commit`, the head.
 * `retry`: take `label` off and put it on again, since its run never started.
 */
export type ResultStep =
  | { action: "nothing"; reason: string }
  | { action: "wait"; reason: string }
  | { action: "pass"; commit: string; reason: string }
  | { action: "fix-ci"; round: number; label: string; marker: string; reason: string }
  | { action: "review-again"; label: string; marker: string; reason: string }
  | { action: "retry"; label: string; marker: string; reason: string }
  | { action: "stop"; reason: string };

/** GitHub's conclusions that say the code fails; `cancelled` is a newer push's or a person's. */
const FAILING = ["failure", "timed_out"];

export function afterResults(facts: ResultFacts): ResultStep {
  const { pullRequest: pr, ci } = facts;
  if (pr.state !== "OPEN") return { action: "nothing", reason: `The pull request is ${pr.state.toLowerCase()}.` };
  if (pr.isCrossRepository) {
    return { action: "nothing", reason: "Its branch is in another repository, which the factory never pushes to." };
  }
  if (!pr.headRefName.startsWith(FACTORY_BRANCH_PREFIX)) {
    return { action: "nothing", reason: "Not a factory branch: the factory never fixes a person's pull request for them." };
  }
  if (pr.labels.includes("needs-a-human")) {
    return { action: "nothing", reason: "It has `needs-a-human`: a person decides what happens next." };
  }
  const head = short(pr.head);
  const waiting = waitingLabels(facts);
  if (waiting.length > 0) {
    const coming = waiting.find(({ orphaned }) => !orphaned);
    if (coming) {
      return {
        action: "wait",
        reason: `It has \`${coming.label}\`: an agent's run on it is going or about to start, and asks again when it ends.`,
      };
    }
    if (pr.mergeable === "CONFLICTING") return conflicting(head);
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
    return { action: "wait", reason: `CI has no result for ${head}, the head, yet; its run asks again when it ends.` };
  }
  if (ci.conclusion === null) return { action: "wait", reason: `CI is still running on ${head}.` };
  if (FAILING.includes(ci.conclusion)) return fixCi(facts, head);
  if (ci.conclusion !== "success") {
    return {
      action: "nothing",
      reason: `CI's run on ${head} ended \`${ci.conclusion}\`, which says nothing about the code. Re-run it for a result.`,
    };
  }
  // A pull request that cannot merge is not ready, whatever its results.
  if (pr.mergeable === "CONFLICTING") return conflicting(head);
  const pass = lastPass(facts);
  const reviewed = pass && !pass.outdated ? pass.commit : null;
  if (reviewed && keptThrough(facts, reviewed, pr.head)) {
    const kept = reviewed === pr.head ? "" : `, kept through a clean merge of the base since ${short(reviewed)}`;
    return {
      action: "pass",
      commit: pr.head,
      reason: `The review passed and CI is green, both for ${head}${kept}.`,
    };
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

function fixCi(facts: ResultFacts, head: string): ResultStep {
  const rounds = roundsUsed(facts);
  if (rounds.length >= EXTRA_ROUNDS) {
    return {
      action: "stop",
      reason: [
        `The ${EXTRA_ROUNDS} extra rounds are used up, and CI failed again on ${head}, so a person takes over. The rounds:`,
        "",
        ...rounds.map((round) => `- ${round.summary}`),
        `- This CI run: failed on ${head}.`,
      ].join("\n"),
    };
  }
  // The implementer's label on a pull request with conflicts would start nothing.
  if (facts.pullRequest.mergeable === "CONFLICTING") return conflicting(head);
  const round = rounds.length + 1;
  return {
    action: "fix-ci",
    round,
    label: IMPLEMENT,
    marker: roundMarker("ci", IMPLEMENT),
    reason: `Round ${round} of ${EXTRA_ROUNDS}: CI failed on ${head}, so the implementer fixes it on this pull request.`,
  };
}

const conflicting = (head: string): ResultStep => ({
  action: "wait",
  reason:
    `${head} conflicts with its base, and GitHub starts no pull request workflow then. ` +
    "agent-check-conflicts.yml starts update-branch, and CI on its merge asks again.",
});

const short = (sha: string) => sha.slice(0, 7);

/**
 * The agent's label on the pull request, and the loop labels still waiting
 * for their runs. A run takes its loop label off as it puts
 * `agent:in-progress` on, so a loop label that went on before the last
 * `agent:in-progress` did, and is still on, has lost its run.
 */
function waitingLabels(facts: ResultFacts): { label: string; orphaned: boolean }[] {
  const { labels } = facts.pullRequest;
  if (labels.includes("agent:in-progress")) return [{ label: "agent:in-progress", orphaned: false }];
  const lastAdded = (label: string) =>
    Math.max(-Infinity, ...facts.labelsAdded.filter((added) => added.label === label).map(({ at }) => Date.parse(at)));
  const lastStart = lastAdded("agent:in-progress");
  return LOOP_LABELS.filter((label) => labels.includes(label))
    .map((label) => ({ label, at: lastAdded(label) }))
    .sort((a, b) => a.at - b.at)
    .map(({ label, at }) => ({ label, orphaned: at < lastStart }));
}

/** A marker ending its comment, not one quoted inside it. */
const REVIEWED = /<!-- factory:reviewed ([0-9a-f]{40}) -->\s*$/;
const CLEAN_MERGE = /<!-- factory:clean-merge ([0-9a-f]{40}) ([0-9a-f]{40}) -->\s*$/;

/**
 * The commit the last passing review's result is for. A review started after
 * it outdates it: that review stopped, failed or is still to come, so the
 * latest review of the commit has not passed.
 */
function lastPass(facts: ResultFacts): { commit: string; outdated: boolean } | null {
  const passes = facts.comments.flatMap(({ body, at }) => {
    const commit = REVIEWED.exec(body)?.[1];
    return commit ? [{ commit, at: Date.parse(at) }] : [];
  });
  const last = passes.at(-1);
  if (!last) return null;
  const outdated = facts.labelsAdded.some(({ label, at }) => label === REVIEW && Date.parse(at) > last.at);
  return { commit: last.commit, outdated };
}

/** Whether head is reviewed itself, or clean merges of the base lead to it from reviewed. */
function keptThrough(facts: ResultFacts, reviewed: string, head: string): boolean {
  const parentOf = new Map(
    facts.comments.flatMap(({ body }) => {
      const match = CLEAN_MERGE.exec(body);
      return match ? [[match[1], match[2]] as const] : [];
    }),
  );
  const seen = new Set<string>();
  for (let commit: string | undefined = head; commit && !seen.has(commit); commit = parentOf.get(commit)) {
    if (commit === reviewed) return true;
    seen.add(commit);
  }
  return false;
}
