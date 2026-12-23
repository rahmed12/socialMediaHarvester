// What agent-implement-spec.yml does next with one spec, decided from the
// facts the workflow read from GitHub: an action and its reason.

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
  /** The body of the last stall notice the factory posted on the spec. */
  stallNotice: string | null;
  /** The body of the last built-by-hand notice the factory posted on the spec. */
  builtByHandNotice: string | null;
  /** The newest pull request from the spec's branch, whatever its state. */
  pullRequest: { number: number; state: "OPEN" | "CLOSED" | "MERGED" } | null;
  /** Commits on agent/spec-<n> that the default branch lacks: 0 with no branch. */
  branchCommits: number;
  /** The tickets whose commits the factory pushed to agent/spec-<n>, closed or not. */
  ticketsOnBranch: number[];
}

export type SpecStep =
  | { action: "build"; ticket: number; reason: string }
  | { action: "close"; ticket: number; reason: string }
  | { action: "nothing"; reason: string }
  | { action: "built-by-hand"; reason: string }
  | { action: "create-tickets"; reason: string }
  | { action: "stop"; reason: string }
  | { action: "open-pr"; reason: string };

/** The label a failed build leaves on its ticket; a person takes it off to retry. */
export const PARKED = "needs-a-human";

/** The triage label for work meant for the person, which the factory never builds. */
export const FOR_A_PERSON = "ready-for-human";

/**
 * On a spec, the local /implement-spec is building it by hand, so the factory
 * leaves the spec alone. On a ticket, the factory's own run is building it.
 */
export const IN_PROGRESS = "agent:in-progress";

/**
 * On the spec while the factory writes its tickets: the set is unfinished, so
 * none of it is built. `/to-tickets` never adds it.
 */
export const CREATING_TICKETS = "agent:creating-tickets";

export function nextSpecStep(facts: SpecFacts): SpecStep {
  const specName = `Spec #${facts.spec.number}`;
  if (facts.spec.labels.includes(IN_PROGRESS)) {
    const reason = `${specName} carries ${IN_PROGRESS}: it is being built by hand with /implement-spec, so the factory leaves it alone.`;
    return saidOnce({ action: "built-by-hand", reason }, facts.builtByHandNotice);
  }
  if (facts.spec.labels.includes(CREATING_TICKETS)) {
    return {
      action: "nothing",
      reason: `${specName}'s tickets are still being written: ${CREATING_TICKETS} is on. If that run failed, its comment says what was created.`,
    };
  }
  if (facts.tickets.length === 0) {
    return {
      action: "create-tickets",
      reason: `${specName} has no sub-issues yet, so its tickets are written first.`,
    };
  }
  const open = facts.tickets.filter((t) => t.state === "OPEN");
  // A run lost between its push and the close: building it again would
  // find nothing left to commit, and park it.
  const pushed = open.find((t) => facts.ticketsOnBranch.includes(t.number));
  if (pushed) {
    return {
      action: "close",
      ticket: pushed.number,
      reason: `#${pushed.number}'s commits are on agent/spec-${facts.spec.number} already, so it is closed without a rebuild.`,
    };
  }
  const next = open.find((t) => whyNotBuilt(t) === null);
  if (next) {
    return {
      action: "build",
      ticket: next.number,
      reason: `#${next.number} is the first open ticket with no open blocker.`,
    };
  }
  if (open.length > 0) {
    const count = open.length === 1 ? "1 open ticket" : `${open.length} open tickets`;
    const reason = `${specName} has ${count} and none can be built: ${open.map(whyNotBuilt).join("; ")}.`;
    return saidOnce({ action: "stop", reason }, facts.stallNotice);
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

/**
 * A notice goes on the spec once: when the spec's last one already says the
 * same, a timer run leaves the spec alone instead of repeating it.
 */
function saidOnce(step: SpecStep, lastNotice: string | null): SpecStep {
  if (lastNotice?.includes(step.reason)) {
    return { action: "nothing", reason: `${step.reason} The spec already says so.` };
  }
  return step;
}

/** Why an open ticket cannot be built now, or null when it can. */
function whyNotBuilt(ticket: Ticket): string | null {
  if (ticket.labels.includes(PARKED)) {
    return `#${ticket.number} is parked with ${PARKED}`;
  }
  if (ticket.labels.includes(FOR_A_PERSON)) {
    return `#${ticket.number} is labelled ${FOR_A_PERSON}`;
  }
  const blockers = ticket.blockedBy.filter((b) => b.state === "OPEN");
  if (blockers.length > 0) {
    return `#${ticket.number} is blocked by ${blockers.map((b) => `#${b.number}`).join(", ")}`;
  }
  return null;
}
