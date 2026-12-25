import { IMPLEMENT_SPEC, REVIEW, type RoundKind } from "./factory.ts";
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
  return { number, state: "OPEN", labels: [], blockedBy: [], lastReopenedAt: null, lastUnparkedAt: null, ...overrides };
}

/** A pull request into the spec's branch for this ticket, as agent-implement-spec.yml opens it. */
export function pullRequestFor(ticket: number, overrides: Partial<PullRequestIntoBranch> = {}): PullRequestIntoBranch {
  return {
    number: PULL_REQUEST,
    state: "OPEN",
    labels: [],
    body: `Closes #${ticket}, a ticket.`,
    createdAt: "2026-12-23T10:00:00Z",
    closedAt: null,
    ...overrides,
  };
}

export function specFacts(overrides: Partial<SpecFacts> = {}): SpecFacts {
  const tickets = overrides.tickets ?? [];
  return {
    spec: spec(SPEC),
    tickets,
    subIssueCount: tickets.length,
    lastStopNoticeBody: null,
    lastBuiltByHandNoticeBody: null,
    newestPullRequest: null,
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

// agent-ci-result.yml's facts, for results*.test.ts: a factory pull request whose CI failed on its head.

export const HEAD = "c0ffee0000000000000000000000000000000000";
export const CI_URL = "https://github.test/runs/1";
const NOW = "2026-12-23T12:00:00Z";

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
      headCommittedAt: "2026-12-23T11:20:00Z",
      baseCommittedAt: "2026-12-23T09:00:00Z",
      headRefName: "agent/issue-101-1",
      baseRefName: "main",
      isCrossRepository: false,
      mergeable: "MERGEABLE",
      labels: [],
      ...pullRequest,
    },
    ci: ciRun("failure"),
    labelsAdded: [{ label: REVIEW, at: "2026-12-23T10:00:00Z" }],
    comments: [],
    ...overrides,
  };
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

export const green = ciRun("success");
