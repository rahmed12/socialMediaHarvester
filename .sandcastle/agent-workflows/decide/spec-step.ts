// What agent-implement-spec.yml does next with one spec, decided from the
// facts the workflow read from GitHub: an action and its reason.

export type IssueState = "OPEN" | "CLOSED";

export interface Ticket {
  number: number;
  state: IssueState;
  labels: string[];
  /** Native "blocked by" links, including issues outside the spec. */
  blockedBy: { number: number; state: IssueState }[];
  /** Whether it was ever closed: an open ticket that was is one a person reopened. */
  closedBefore: boolean;
}

export interface SpecFacts {
  spec: { number: number; state: IssueState; labels: string[] };
  /** The spec's sub-issues, in sub-issue order: the first SUB_ISSUE_LIMIT of them. */
  tickets: Ticket[];
  /** How many sub-issues the spec has, read or not. */
  subIssueCount: number;
  /** The body of the last stall notice the factory posted on the spec. */
  stallNotice: string | null;
  /** The body of the last built-by-hand notice the factory posted on the spec. */
  builtByHandNotice: string | null;
  /** The newest pull request from the spec's branch, whatever its state. */
  pullRequest: { number: number; state: "OPEN" | "CLOSED" | "MERGED" } | null;
  /** Commits on the spec's branch that the default branch lacks: 0 with no branch. */
  branchCommits: number;
  /** The tickets whose commits the factory pushed to the spec's branch, closed or not. */
  ticketsOnBranch: number[];
}

export type SpecStep =
  | { action: "build"; ticket: number; reason: string }
  | { action: "close"; ticket: number; reason: string }
  | { action: "nothing"; reason: string }
  | { action: "built-by-hand"; reason: string }
  | { action: "create-tickets"; reason: string }
  /** `todo` says what a person can do about it, after the reason. */
  | { action: "stop"; reason: string; todo: string }
  | { action: "open-pr"; reason: string };

/** The label that puts a spec in the factory's queue. */
export const IMPLEMENT_SPEC = "agent:implement-spec";

/**
 * The most sub-issues of a spec the factory reads, and so the most tickets
 * its ticket writer may write. A spec with more stalls rather than building a
 * part of its set.
 */
export const SUB_ISSUE_LIMIT = 50;

/** The one branch every ticket of a spec is built on. */
export function specBranch(spec: number): string {
  return `agent/spec-${spec}`;
}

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
  const branch = specBranch(facts.spec.number);
  // A chain or a dispatched run names its spec, which may have closed or lost
  // its label since.
  if (facts.spec.state !== "OPEN") {
    return { action: "nothing", reason: `${specName} is closed, so the factory leaves it alone.` };
  }
  if (!facts.spec.labels.includes(IMPLEMENT_SPEC)) {
    return {
      action: "nothing",
      reason: `${specName} no longer carries ${IMPLEMENT_SPEC}, so the factory leaves it alone.`,
    };
  }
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
  if (facts.subIssueCount > facts.tickets.length) {
    const reason = `${specName} has ${facts.subIssueCount} sub-issues, more than the ${SUB_ISSUE_LIMIT} the factory reads, so none of them is built.`;
    const todo = `Split it into specs of at most ${SUB_ISSUE_LIMIT} tickets, or remove \`${IMPLEMENT_SPEC}\` and build it by hand.`;
    return saidOnce({ action: "stop", reason, todo }, facts.stallNotice);
  }
  if (facts.tickets.length === 0) {
    return {
      action: "create-tickets",
      reason: `${specName} has no sub-issues yet, so its tickets are written first.`,
    };
  }
  const open = facts.tickets.filter((t) => t.state === "OPEN");
  // A run lost between its push and the close: building it again would
  // find nothing left to commit, and park it. A ticket that was closed before
  // was reopened by a person, so it goes back in line to be built again; a
  // parked one waits, like any parked ticket, for its label to come off.
  const pushed = open.find(
    (t) => facts.ticketsOnBranch.includes(t.number) && !t.closedBefore && !t.labels.includes(PARKED),
  );
  if (pushed) {
    return {
      action: "close",
      ticket: pushed.number,
      reason: `#${pushed.number}'s commits are on ${branch} already, so it is closed without a rebuild.`,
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
    const todo =
      "The chain waits here until one of them can be built: take `needs-a-human` off a ticket to rebuild it, or settle what holds it back.";
    return saidOnce({ action: "stop", reason, todo }, facts.stallNotice);
  }
  const finished = `Every ticket of spec #${facts.spec.number} is closed`;
  // Once opened, the spec's one pull request is the person's: a closed one
  // stays closed until they reopen it.
  if (facts.pullRequest) {
    const { number, state } = facts.pullRequest;
    if (state === "CLOSED") {
      const reason = `${finished}, and its pull request #${number} was closed without merging.`;
      const todo = `Reopen #${number}, or remove \`${IMPLEMENT_SPEC}\` from the spec.`;
      return saidOnce({ action: "stop", reason, todo }, facts.stallNotice);
    }
    return {
      action: "nothing",
      reason: `${finished}, and its pull request #${number} is ${state.toLowerCase()}.`,
    };
  }
  if (facts.branchCommits === 0) {
    const reason = `${finished}, and ${branch} has no commits to open a pull request with.`;
    const todo = `Reopen the tickets still to be built, or, if they were built elsewhere, remove \`${IMPLEMENT_SPEC}\` from the spec.`;
    return saidOnce({ action: "stop", reason, todo }, facts.stallNotice);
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
