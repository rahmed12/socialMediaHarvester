// The facts the decision module's tests start from: a spec the workflow read
// with nothing on it yet but its label, each test overriding what it is about.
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
    stallNotice: null,
    builtByHandNotice: null,
    pullRequest: null,
    branchCommits: 4,
    ticketsOnBranch: [],
    ...overrides,
  };
}

export function spec(number: number, labels: string[] = []): SpecFacts["spec"] {
  return { number, state: "OPEN", labels: ["agent:implement-spec", ...labels] };
}
