import type { RoundKind } from "./factory.ts";
import type { SpecFacts, Ticket } from "./spec-step.ts";

export function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], blockedBy: [], closedBefore: false, ...overrides };
}

export function specFacts(overrides: Partial<SpecFacts> = {}): SpecFacts {
  const tickets = overrides.tickets ?? [];
  return {
    spec: spec(206),
    tickets,
    subIssueCount: tickets.length,
    lastStopNoticeBody: null,
    lastBuiltByHandNoticeBody: null,
    newestPullRequest: null,
    commitsAheadOfDefault: 4,
    ticketsOnBranch: [],
    ...overrides,
  };
}

export function spec(number: number, labels: string[] = []): SpecFacts["spec"] {
  return { number, state: "OPEN", labels: ["agent:implement-spec", ...labels] };
}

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
