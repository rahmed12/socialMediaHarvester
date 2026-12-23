// The facts the decision module's tests start from, each test overriding what
// it is about: a spec the workflow read with nothing on it yet but its label,
// a factory pull request whose CI failed on its head, and the factory's own
// comments on it.
import type { RoundKind } from "./factory.ts";
import type { ResultFacts } from "./results.ts";
import type { SpecFacts, Ticket } from "./spec-step.ts";

export function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], blockedBy: [], ...overrides };
}

export function specFacts(overrides: Partial<SpecFacts> = {}): SpecFacts {
  return {
    spec: { number: 206, labels: ["agent:implement-spec"] },
    tickets: [],
    stallNotice: null,
    builtByHandNotice: null,
    pullRequest: null,
    branchCommits: 4,
    ticketsOnBranch: [],
    ...overrides,
  };
}

export function spec(number: number, labels: string[] = []) {
  return { number, labels: ["agent:implement-spec", ...labels] };
}

export const HEAD = "c0ffee0000000000000000000000000000000000";
export const CI_URL = "https://github.test/runs/1";

export function resultFacts(
  overrides: Partial<ResultFacts> = {},
  pullRequest: Partial<ResultFacts["pullRequest"]> = {},
): ResultFacts {
  return {
    pullRequest: {
      state: "OPEN",
      head: HEAD,
      headRefName: "agent/issue-226-1",
      isCrossRepository: false,
      mergeable: "MERGEABLE",
      labels: [],
      ...pullRequest,
    },
    ci: { commit: HEAD, conclusion: "failure", url: CI_URL },
    labelsAdded: [{ label: "agent:review", at: "2026-12-23T10:00:00Z" }],
    comments: [],
    ...overrides,
  };
}

/** Review's finish job's comment on a passing review, with the risk and the door it stated. */
export const passedReview = (commit: string, risk = "low", door = "two-way") => ({
  body:
    `The review of ${commit.slice(0, 7)} found nothing.\n\nRisk: ${risk}. A message.\nDoor: ${door}. A revert.\n` +
    `<!-- factory:status --><!-- factory:reviewed ${commit} risk:${risk} door:${door} -->`,
  at: "2026-12-23T10:20:00Z",
});

/** The comment the factory posts for a round, and the label it adds a few seconds later. */
export function factoryRound(summary: string, kind: RoundKind, label: string, at: string) {
  return {
    comment: {
      body: `${summary}\n\n[Logs](https://example.test).\n<!-- factory:status --><!-- factory:round ${kind} ${label} -->`,
      at,
    },
    label: { label, at: new Date(Date.parse(at) + 5_000).toISOString() },
  };
}
