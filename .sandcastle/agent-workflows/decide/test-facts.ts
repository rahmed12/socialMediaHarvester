// The facts the decision module's tests start from: a spec the workflow read
// with nothing on it yet but its label, each test overriding what it is about.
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
