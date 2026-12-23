// The facts the decision module's tests start from: a spec the workflow read
// with nothing on it yet but its label, each test overriding what it is about,
// and the factory's own round on a pull request.
import type { RoundKind } from "./factory.ts";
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
