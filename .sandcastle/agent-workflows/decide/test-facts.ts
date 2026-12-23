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
