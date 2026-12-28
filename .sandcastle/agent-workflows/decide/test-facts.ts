import { FACTORY_COMMITTER, IMPLEMENT_SPEC, IN_PROGRESS, REVIEW, type RoundKind } from "./factory.ts";
import type { SpecCommit, SpecProgress } from "./final-pull-request.ts";
import type { MergedPullRequest, SpecWork } from "./merge.ts";
import type { AfterReviewFacts } from "./after-review.ts";
import type { ResultFacts } from "./results.ts";
import type { SpecFacts, Ticket, PullRequestIntoBranch } from "./spec-step.ts";

// Made-up numbers. The messages the tests expect write them out: "Spec #100".
export const SPEC = 100;
export const FIRST_TICKET = 101;
export const SECOND_TICKET = 102;
export const THIRD_TICKET = 103;
export const TICKET_OUTSIDE_THE_SPEC = 500;
export const PULL_REQUEST = 900;

export function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], labelsAdded: [], blockedBy: [], lastReopenedAt: null, lastUnparkedAt: null, ...overrides };
}

/** A pull request into the spec's branch for this ticket, as agent-implement.yml opens it: just now, with its review asked for. */
export function pullRequestFor(ticket: number, overrides: Partial<PullRequestIntoBranch> = {}): PullRequestIntoBranch {
  return {
    number: PULL_REQUEST,
    state: "OPEN",
    headRefName: `agent/issue-${ticket}-1`,
    labels: [REVIEW],
    labelsAdded: [{ label: REVIEW, at: after(NOW, -60_000) }],
    body: `Closes #${ticket}, a ticket.`,
    createdAt: "2026-12-23T10:00:00Z",
    closedAt: null,
    ...overrides,
  };
}

export function specFacts(overrides: Partial<SpecFacts> = {}): SpecFacts {
  const tickets = overrides.tickets ?? [];
  return {
    now: NOW,
    spec: spec(SPEC),
    tickets,
    subIssueCount: tickets.length,
    lastBuiltByHandNoticeBody: null,
    newestPullRequest: null,
    branchExists: true,
    commitsAheadOfDefault: 4,
    pullRequestsIntoBranch: [],
    ...overrides,
  };
}

export function spec(number: number, labels: string[] = []): SpecFacts["spec"] {
  return { number, state: "OPEN", labels: [IMPLEMENT_SPEC, ...labels] };
}

/** The comment the factory posts for a round, and the label it adds a few seconds later. */
export function factoryRound(summary: string, kind: RoundKind, label: string, at: string) {
  return {
    comment: {
      body: `${summary}\n\n[Logs](https://example.test).\n\n\`factory:status\`\n\`factory:round ${kind} ${label}\``,
      at,
    },
    label: { label, at: new Date(Date.parse(at) + 5_000).toISOString() },
  };
}

// agent-ci-result.yml's facts, for results*.test.ts: a pull request into spec #100's branch whose CI failed on its head.

export const HEAD = "c0ffee0000000000000000000000000000000000";
export const CI_URL = "https://github.test/runs/1";
export const NOW = "2026-12-23T12:00:00Z";

/** The time `ms` after `at`, or before it when negative. */
export const after = (at: string, ms: number) => new Date(Date.parse(at) + ms).toISOString();

/** These labels added in this order, a minute apart; the last one a minute before NOW. */
export const added = (...labels: string[]) => labels.map((label, i) => ({ label, at: after(NOW, (i - labels.length) * 60_000) }));

export const ciRun = (conclusion: string | null, commit = HEAD) => ({
  commit,
  conclusion,
  startedAt: "2026-12-23T11:30:00Z",
  url: CI_URL,
});

export function resultFacts(overrides: Partial<ResultFacts> = {}, pullRequest: Partial<ResultFacts["pullRequest"]> = {}): ResultFacts {
  return {
    now: NOW,
    pullRequest: {
      number: PULL_REQUEST,
      state: "OPEN",
      head: HEAD,
      createdAt: "2026-12-20T09:00:00Z",
      headCommittedAt: "2026-12-23T11:20:00Z",
      baseCommittedAt: "2026-12-23T09:00:00Z",
      headRefName: "agent/issue-101-1",
      baseRefName: "agent/spec-100",
      isCrossRepository: false,
      mergeable: "MERGEABLE",
      labels: [],
      ...pullRequest,
    },
    ci: ciRun("failure"),
    spec: null,
    labelsAdded: [{ label: REVIEW, at: "2026-12-23T10:00:00Z" }],
    comments: [],
    ...overrides,
  };
}

/** A pull request into spec #100's branch, merged before CI ran on the final one's head. */
export function intoSpecBranch(overrides: Partial<SpecProgress["pullRequests"][number]> = {}): SpecProgress["pullRequests"][number] {
  return {
    number: 801,
    state: "MERGED",
    headRefName: "agent/issue-101-1",
    createdAt: "2026-12-23T09:00:00Z",
    closedAt: "2026-12-23T10:00:00Z",
    ...overrides,
  };
}

/** What agent-ci-result.yml reads of spec #100: two closed tickets, each with its merged pull request. */
export function specProgress(overrides: Partial<SpecProgress> = {}): SpecProgress {
  return {
    number: SPEC,
    tickets: [
      { number: FIRST_TICKET, state: "CLOSED" },
      { number: SECOND_TICKET, state: "CLOSED" },
    ],
    pullRequests: [
      intoSpecBranch({ number: 801 }),
      intoSpecBranch({ number: 802 }),
    ],
    ...branchCommits(squashOf(801), squashOf(802)),
    ...overrides,
  };
}

/** The commits of the final pull request, oldest first, each on top of the one before; a sha alone is a squash. */
export function branchCommits(...commits: (string | Partial<SpecCommit>)[]): Pick<SpecProgress, "commits" | "commitCount"> {
  let parent = "ba5e000000000000000000000000000000000000";
  const chain = commits.map((commit) => {
    const made = { sha: HEAD, parents: [parent], author: "maintainer", ...(typeof commit === "string" ? { sha: commit } : commit) };
    parent = made.sha;
    return made;
  });
  return { commits: chain, commitCount: chain.length };
}

/** A merge of main into the spec's branch: update-branch's, unless `author` says a person made it. */
export const mergeOfMain = (startedFrom: string, sha = HEAD, author = FACTORY_COMMITTER): SpecCommit => ({
  sha,
  parents: [startedFrom, "3a14000000000000000000000000000000000000"],
  author,
});

/** The final pull request of spec #100, CI green on its head and never reviewed. */
export function finalFacts(overrides: Partial<ResultFacts> = {}, pullRequest: Partial<ResultFacts["pullRequest"]> = {}): ResultFacts {
  return resultFacts(
    { ci: ciRun("success"), labelsAdded: [], spec: specProgress(), ...overrides },
    { headRefName: "agent/spec-100", baseRefName: "main", ...pullRequest },
  );
}

export const REVIEWED = "b0b0000000000000000000000000000000000000";

/** Review's finish job's comment on a passing review, with the risk and the door it stated. */
export const passedReview = (commit: string, risk = "low", door = "two-way") => ({
  body:
    `The review of ${commit.slice(0, 7)} found nothing.\n\nRisk: ${risk}. A message.\nDoor: ${door}. A revert.\n` +
    `\n\`factory:status\`\n\`factory:reviewed ${commit} risk:${risk} door:${door}\``,
  at: "2026-12-23T10:20:00Z",
});

/** Update-branch's report on a clean merge. */
export const cleanMerge = (merge: string, parent: string) => ({
  body: `Update-branch run **success**.\n\nA clean merge.\n\n\`factory:status\`\n\`factory:clean-merge ${merge} ${parent}\`\n`,
  at: "2026-12-23T10:40:00Z",
});

/** agent-ci-result.yml's comment when it marks the pull request ready. */
export const markedReady = (commit: string, at = "2026-12-23T11:50:00Z") => ({
  body: `The review passed and CI is green.\n\n[Logs](https://example.test).\n\n\`factory:status\`\n\`factory:ready ${commit}\``,
  at,
});

/** agent-ci-result.yml's comment when it makes the final pull request a draft again. */
export const draftAgain = (commit: string, at: string) => ({
  body: `Spec #100 still has open: ticket #101.\n\n[Logs](https://example.test).\n\n\`factory:status\`\n\`factory:draft ${commit}\``,
  at,
});

/** agent-ci-result.yml's comment on the final pull request when it asks for a fix of its failed CI. */
export const askedForFix = (round: number, commit: string, at: string) => ({
  body:
    `Round ${round} of 2: CI failed on ${commit.slice(0, 7)}.\n\nThe log.\n\n` +
    `\`factory:fix ${commit}\`\n\`factory:draft ${commit}\``,
  at,
});

/** The pull request into spec #100's branch agent-fix-spec.yml opens for such a fix. */
export const fixPullRequest = (overrides: Partial<SpecProgress["pullRequests"][number]> = {}) =>
  intoSpecBranch({ number: 805, headRefName: "agent/fix-100-7", createdAt: "2026-12-23T11:00:00Z", ...overrides });

/** Update-branch's report on a merge whose conflicts an agent resolved, on a spec's final pull request. */
export const resolvedMerge = (merge: string, startedFrom: string, at = "2026-12-23T10:40:00Z") => ({
  body:
    `Update-branch run **success**.\n\n\`factory:status\`\n\`factory:round update ${REVIEW}\`\n` +
    `\`factory:resolved ${merge} ${startedFrom}\``,
  at,
});

export const green = ciRun("success");

/** A small pull request merged into spec #100's branch that was small and safe: `commit` its squash, `head` what it squashed. */
export function smallPullRequest(number: number, overrides: Partial<MergedPullRequest> = {}): MergedPullRequest {
  const head = `${number}`.padEnd(40, "a");
  return {
    number,
    headRefName: `agent/issue-${number}-1`,
    isCrossRepository: false,
    labels: ["points:2"],
    head,
    commit: squashOf(number),
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    comments: [passedReview(head)],
    labelsAdded: [{ label: REVIEW, at: "2026-12-23T10:00:00Z" }],
    ...overrides,
  };
}

/** The commit a small pull request became on the spec's branch. */
export const squashOf = (number: number) => `${number}`.padEnd(40, "c");

/** The small pull requests spec #100's final one is built from. */
export function specWork(pullRequests = [smallPullRequest(801), smallPullRequest(802)]): SpecWork {
  return { pullRequests };
}

/**
 * A single ticket's pull request, right after its first review found nothing
 * and CI passed: small and safe, so it merges. Each test changes the one fact
 * it is about.
 */
export function afterReviewFacts(
  overrides: Partial<AfterReviewFacts> = {},
  pullRequest: Partial<AfterReviewFacts["pullRequest"]> = {},
): AfterReviewFacts {
  return {
    now: NOW,
    headSince: after(NOW, -60_000),
    unknownSince: null,
    labelsAdded: [
      { label: REVIEW, at: "2026-12-23T11:00:00Z" },
      { label: IN_PROGRESS, at: "2026-12-23T11:00:20Z" },
    ],
    review: {
      reviewedCommit: HEAD,
      head: HEAD,
      findings: [],
      risk: { value: "low", reason: "A message." },
      door: { value: "two-way", reason: "A revert." },
    },
    defaultBranch: "main",
    pullRequest: {
      state: "OPEN",
      head: HEAD,
      headRefName: "agent/issue-101-1",
      baseRefName: "main",
      mergeable: "MERGEABLE",
      labels: ["points:2", IN_PROGRESS],
      ...pullRequest,
    },
    ci: { ...ciRun("success"), id: 1 },
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    mergeSwitch: "",
    ...overrides,
  };
}
