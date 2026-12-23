// What agent-implement-spec.yml does next with one spec, decided from facts
// the workflow read from GitHub. No GitHub calls, no environment, no files:
// plain data in, an action and its reason out. Node runs it with no packages.

export type IssueState = "OPEN" | "CLOSED";

export interface Ticket {
  number: number;
  state: IssueState;
  labels: string[];
  /** Native "blocked by" links, including issues outside the spec. */
  blockedBy: { number: number; state: IssueState }[];
}

export interface SpecFacts {
  spec: { number: number; labels: string[] };
  /** The spec's sub-issues, in sub-issue order. */
  tickets: Ticket[];
  /** The body of the last stall notice the factory posted on the spec, if any. */
  stallNotice?: string | null;
  /** The newest pull request from the spec's branch, whatever its state. */
  pullRequest?: { number: number; state: "OPEN" | "CLOSED" | "MERGED" } | null;
  /** Commits on agent/spec-<n> that the default branch lacks: 0 with no branch. */
  branchCommits?: number;
}

export type SpecStep =
  | { action: "build"; ticket: number; reason: string }
  | { action: "nothing"; reason: string }
  | { action: "built-by-hand"; reason: string }
  | { action: "create-tickets"; reason: string }
  | { action: "stop"; reason: string }
  | { action: "open-pr"; reason: string };

/** The label a failed build leaves on its ticket; a person takes it off to retry. */
export const PARKED = "needs-a-human";

/** The triage label for work meant for the person, which the factory never builds. */
export const FOR_A_PERSON = "ready-for-human";

/** The label the local /implement-spec puts on a spec while it builds it by hand. */
export const BUILT_BY_HAND = "agent:in-progress";

/**
 * On the spec while the factory writes its tickets: the set is unfinished, so
 * none of it is built. `/to-tickets` never adds it.
 */
export const CREATING_TICKETS = "agent:creating-tickets";

export function nextSpecStep(facts: SpecFacts): SpecStep {
  const spec = `Spec #${facts.spec.number}`;
  if (facts.spec.labels.includes(BUILT_BY_HAND)) {
    return {
      action: "built-by-hand",
      reason: `${spec} carries ${BUILT_BY_HAND}: it is being built by hand with /implement-spec, so the factory leaves it alone.`,
    };
  }
  if (facts.spec.labels.includes(CREATING_TICKETS)) {
    return {
      action: "nothing",
      reason: `${spec}'s tickets are still being written: ${CREATING_TICKETS} is on. If that run failed, its comment says what was created.`,
    };
  }
  if (facts.tickets.length === 0) {
    return {
      action: "create-tickets",
      reason: `${spec} has no sub-issues yet, so its tickets are written first.`,
    };
  }
  const open = facts.tickets.filter((t) => t.state === "OPEN");
  const next = open.find(
    (t) =>
      !t.labels.includes(PARKED) &&
      !t.labels.includes(FOR_A_PERSON) &&
      t.blockedBy.every((b) => b.state === "CLOSED"),
  );
  if (next) {
    return {
      action: "build",
      ticket: next.number,
      reason: `#${next.number} is the first open ticket with no open blocker.`,
    };
  }
  if (open.length > 0) {
    const reason = `${spec} has ${open.length} open tickets and none can be built: ${open.map(whyNotBuilt).join("; ")}.`;
    // Said once: a timer run that finds the same stall leaves the spec alone.
    if (facts.stallNotice?.includes(reason)) {
      return { action: "nothing", reason: `${reason} The spec already says so.` };
    }
    return { action: "stop", reason };
  }
  const finished = `Every ticket of spec #${facts.spec.number} is closed`;
  // Once opened, the spec's one pull request is the person's: a closed one
  // stays closed until they reopen it.
  if (facts.pullRequest) {
    const { number, state } = facts.pullRequest;
    return {
      action: "nothing",
      reason: `${finished}, and its pull request #${number} is ${state.toLowerCase()}.`,
    };
  }
  if (facts.branchCommits === 0) {
    return {
      action: "nothing",
      reason: `${finished}, and agent/spec-${facts.spec.number} has no commits to open a pull request with.`,
    };
  }
  return { action: "open-pr", reason: `${finished}.` };
}

function whyNotBuilt(ticket: Ticket): string {
  if (ticket.labels.includes(PARKED)) {
    return `#${ticket.number} is parked with ${PARKED}`;
  }
  if (ticket.labels.includes(FOR_A_PERSON)) {
    return `#${ticket.number} is labelled ${FOR_A_PERSON}`;
  }
  const blockers = ticket.blockedBy.filter((b) => b.state === "OPEN");
  return `#${ticket.number} is blocked by ${blockers.map((b) => `#${b.number}`).join(", ")}`;
}
