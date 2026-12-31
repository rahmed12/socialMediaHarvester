import { IMPLEMENT_SPEC, IN_PROGRESS, REVIEW } from "./factory.ts";
import type { AfterReviewFacts } from "./after-review.ts";
import type { SpecFacts, Ticket, PullRequestIntoBranch } from "./spec-step.ts";

// Made-up numbers. The messages the tests expect write them out: "Spec #100".
export const SPEC = 100;
export const FIRST_TICKET = 101;
export const SECOND_TICKET = 102;
export const THIRD_TICKET = 103;
export const TICKET_OUTSIDE_THE_SPEC = 500;
export const PULL_REQUEST = 900;

export function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], labelsAdded: [], labelsRemoved: [], blockedBy: [], lastReopenedAt: null, lastUnparkedAt: null, ...overrides };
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
    lastStatusAt: null,
    newestPullRequest: null,
    branchExists: true,
    branchTip: HEAD,
    commitsAheadOfDefault: 4,
    pullRequestsIntoBranch: [],
    ...overrides,
  };
}

export function spec(number: number, labels: string[] = []): SpecFacts["spec"] {
  return { number, state: "OPEN", labels: [IMPLEMENT_SPEC, ...labels], labelsAdded: [] };
}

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

/** The same as facts hold it: on this attempt of CI on the commit. The first one that failed is rerun. */
export const ciAttempt = (attempt: 1 | 2, conclusion: string | null, commit = HEAD) => ({ ...ciRun(conclusion, commit), id: 7, rerunBefore: attempt > 1 });

/** The commit a small pull request became on the spec's branch. */
export const squashOf = (number: number) => `${number}`.padEnd(40, "c");

/**
 * A single ticket's pull request into main, right after its first review found nothing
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
    ci: ciAttempt(1, "success"),
    rerun: null,
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    mergeSwitch: "",
    ...overrides,
  };
}
