import { IMPLEMENT_SPEC, type SpecFacts, type Ticket } from "./spec-step.ts";

// Made-up numbers. The messages the tests expect write them out: "Spec #100".
export const SPEC = 100;
export const FIRST_TICKET = 101;
export const SECOND_TICKET = 102;
export const THIRD_TICKET = 103;
export const TICKET_OUTSIDE_THE_SPEC = 500;
export const PULL_REQUEST = 900;

export function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], blockedBy: [], closedBefore: false, ...overrides };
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
    ticketsOnBranch: [],
    ...overrides,
  };
}

export function spec(number: number, labels: string[] = []): SpecFacts["spec"] {
  return { number, state: "OPEN", labels: [IMPLEMENT_SPEC, ...labels] };
}
