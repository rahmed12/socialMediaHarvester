import { IMPLEMENT_SPEC, IN_PROGRESS, PARKED, type PullRequestState } from "./factory.ts";

export type IssueState = "OPEN" | "CLOSED";

export interface Ticket {
  number: number;
  state: IssueState;
  labels: string[];
  /** Native "blocked by" links, including issues outside the spec. */
  blockedBy: { number: number; state: IssueState }[];
  /** When a person last reopened it, or null: work from before then no longer counts. */
  lastReopenedAt: string | null;
  /** When PARKED was last taken off it, or null. */
  lastUnparkedAt: string | null;
}

/** A pull request from this repository into the spec's branch, whoever opened it. */
export interface PullRequestIntoBranch {
  number: number;
  state: PullRequestState;
  labels: string[];
  /** Its description, which names its ticket: ticketNamedIn. */
  body: string;
  createdAt: string;
  /** When it was closed or merged; null while it is open. */
  closedAt: string | null;
}

export interface SpecFacts {
  spec: { number: number; state: IssueState; labels: string[] };
  /** The spec's sub-issues, in sub-issue order: the first SUB_ISSUE_LIMIT of them. */
  tickets: Ticket[];
  /** How many sub-issues the spec has, read or not. */
  subIssueCount: number;
  lastStopNoticeBody: string | null;
  lastBuiltByHandNoticeBody: string | null;
  /** The newest pull request from the spec's branch: the one that takes the whole spec to the default branch. */
  newestPullRequest: { number: number; state: PullRequestState } | null;
  commitsAheadOfDefault: number;
  /** Every one, open or not, in any order. */
  pullRequestsIntoBranch: PullRequestIntoBranch[];
}

export type SpecStep =
  | { action: "build"; ticket: number; reason: string }
  | { action: "close"; ticket: number; pullRequest: number; reason: string }
  /** Put PARKED on the ticket: its pull request stopped, or a person closed it. `todo` as in a stop. */
  | { action: "park"; ticket: number; pullRequest: number; reason: string; todo: string }
  | { action: "nothing"; reason: string }
  | { action: "built-by-hand"; reason: string }
  | { action: "create-tickets"; reason: string }
  /** `todo` says what a person can do about it, after the reason. */
  | { action: "stop"; reason: string; todo: string }
  | { action: "open-pr"; reason: string };

/**
 * The most sub-issues of a spec the factory reads, and so the most tickets
 * its ticket writer may write. A spec with more stalls rather than building a
 * part of its set.
 */
export const SUB_ISSUE_LIMIT = 50;

/** The one branch every ticket's pull request of a spec merges into. */
export function specBranch(spec: number): string {
  return `agent/spec-${spec}`;
}

/** The spec whose branch this is, as specBranch names it; null for any other branch. */
export function specOfBranch(branch: string): number | null {
  const match = /^agent\/spec-([1-9][0-9]*)$/.exec(branch);
  return match ? Number(match[1]) : null;
}

/**
 * The ticket a pull request's description names, or null. Read from the text,
 * since GitHub links "Closes #n" only on a pull request into the default
 * branch. The same pattern is written out in .github/actions/render-issue, and
 * in the steps "Collect the pull request and its ticket" of
 * agent-update-branch.yml and "Open a pull request for the rejected push" of
 * agent-review.yml, and in docs/agents/building-a-spec-by-hand.md: change them
 * together.
 */
export function ticketNamedIn(description: string): number | null {
  const match = /(?:closes|fixes|resolves) #([0-9]+)/i.exec(description);
  return match ? Number(match[1]) : null;
}

/** The triage label for work meant for the person, which the factory never builds. */
export const FOR_A_PERSON = "ready-for-human";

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
    const reason = `${specName} carries ${IN_PROGRESS}: something is working on it, such as a hand build with /implement-spec, so the factory leaves it alone.`;
    return saidOnce({ action: "built-by-hand", reason }, facts.lastBuiltByHandNoticeBody);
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
    return saidOnce({ action: "stop", reason, todo }, facts.lastStopNoticeBody);
  }
  if (facts.tickets.length === 0) {
    return {
      action: "create-tickets",
      reason: `${specName} has no sub-issues yet, so its tickets are written first.`,
    };
  }
  const open = facts.tickets.filter((t) => t.state === "OPEN");
  const inOrder = open.map((ticket) => ({ ticket, pullRequest: currentFor(ticket, facts.pullRequestsIntoBranch) }));
  // The run that merged it did not get to close it, or a person merged it. When
  // the ticket was reopened since, that merge is what the person wants changed.
  for (const { ticket, pullRequest } of inOrder) {
    if (pullRequest && settles(pullRequest, ticket)) {
      return {
        action: "close",
        ticket: ticket.number,
        pullRequest: pullRequest.number,
        reason: `#${ticket.number}'s pull request #${pullRequest.number} is merged into ${branch}, so it is closed without a rebuild.`,
      };
    }
  }
  for (const { ticket, pullRequest } of inOrder) {
    if (pullRequest?.state === "OPEN" && pullRequest.labels.includes(PARKED) && !ticket.labels.includes(PARKED)) {
      return {
        action: "park",
        ticket: ticket.number,
        pullRequest: pullRequest.number,
        reason: `#${ticket.number}'s pull request #${pullRequest.number} carries ${PARKED}, so its ticket waits for a person too.`,
        todo: `Settle it there and take \`${PARKED}\` off the pull request; this ticket closes when that merges.`,
      };
    }
    if (pullRequest?.state === "CLOSED" && !ticket.labels.includes(PARKED) && !askedForAgain(ticket, pullRequest)) {
      return {
        action: "park",
        ticket: ticket.number,
        pullRequest: pullRequest.number,
        reason: `#${ticket.number}'s pull request #${pullRequest.number} was closed without merging, so its ticket waits for a person.`,
        todo:
          `To have it built again, say here what should be different, then take \`${PARKED}\` off this ticket. ` +
          `To go on with #${pullRequest.number} instead, reopen it.`,
      };
    }
  }
  const next = inOrder.find(({ ticket, pullRequest }) => whyNotBuilt(ticket, pullRequest) === null);
  if (next) {
    return {
      action: "build",
      ticket: next.ticket.number,
      reason: `#${next.ticket.number} is the first open ticket with no open blocker or pull request.`,
    };
  }
  if (open.length > 0) {
    const whyNone = inOrder.map(({ ticket, pullRequest }) => whyNotBuilt(ticket, pullRequest)).join("; ");
    // Its merge starts the spec's next step, so nobody is called for yet.
    if (inOrder.some(({ pullRequest }) => pullRequest?.state === "OPEN" && !pullRequest.labels.includes(PARKED))) {
      return { action: "nothing", reason: `${specName} waits for its open pull requests: ${whyNone}.` };
    }
    const count = open.length === 1 ? "1 open ticket" : `${open.length} open tickets`;
    const reason = `${specName} has ${count} and none can be built: ${whyNone}.`;
    const todo =
      `The chain waits here until one of them can be built: take \`${PARKED}\` off a ticket to rebuild it, ` +
      "or off its open pull request to go on with that, or settle what holds it back.";
    return saidOnce({ action: "stop", reason, todo }, facts.lastStopNoticeBody);
  }
  const allClosedReason = `Every ticket of spec #${facts.spec.number} is closed`;
  // Once opened, the spec's one pull request is the person's: a closed one
  // stays closed until they reopen it.
  if (facts.newestPullRequest) {
    const { number, state } = facts.newestPullRequest;
    if (state === "CLOSED") {
      const reason = `${allClosedReason}, and its pull request #${number} was closed without merging.`;
      const todo = `Reopen #${number}, or remove \`${IMPLEMENT_SPEC}\` from the spec.`;
      return saidOnce({ action: "stop", reason, todo }, facts.lastStopNoticeBody);
    }
    return {
      action: "nothing",
      reason: `${allClosedReason}, and its pull request #${number} is ${state.toLowerCase()}.`,
    };
  }
  const intoBranch = facts.pullRequestsIntoBranch.filter((pr) => pr.state === "OPEN");
  if (intoBranch.length > 0) {
    const numbers = intoBranch.map(({ number }) => `#${number}`).join(", ");
    const reason = `${allClosedReason}, but the spec's pull request waits for open ones into ${branch}: ${numbers}.`;
    // One on its way to merging moves the spec on by itself.
    if (!intoBranch.every((pr) => pr.labels.includes(PARKED))) return { action: "nothing", reason };
    const todo = `Merge or close each: with \`${PARKED}\` on, the factory leaves them to you.`;
    return saidOnce({ action: "stop", reason, todo }, facts.lastStopNoticeBody);
  }
  if (facts.commitsAheadOfDefault === 0) {
    const reason = `${allClosedReason}, and ${branch} has no commits to open a pull request with.`;
    const todo = `Reopen the tickets still to be built, or, if they were built elsewhere, remove \`${IMPLEMENT_SPEC}\` from the spec.`;
    return saidOnce({ action: "stop", reason, todo }, facts.lastStopNoticeBody);
  }
  return { action: "open-pr", reason: `${allClosedReason}.` };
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

/**
 * The pull request into the spec's branch that says where the ticket is, or
 * null when it has none: the newest that is open or settles it, else the
 * newest. A review whose push was rejected opens a second one for the ticket,
 * and the person may close either.
 */
function currentFor(ticket: Ticket, pullRequests: PullRequestIntoBranch[]): PullRequestIntoBranch | null {
  const newestFirst = pullRequests
    .filter(({ body }) => ticketNamedIn(body) === ticket.number)
    .sort((a, b) => b.number - a.number);
  return newestFirst.find((pr) => pr.state === "OPEN" || settles(pr, ticket)) ?? newestFirst[0] ?? null;
}

/** Whether its merge finished the ticket: not when the ticket was reopened after it was opened. */
function settles({ state, createdAt }: PullRequestIntoBranch, ticket: Ticket): boolean {
  return state === "MERGED" && !isLater(ticket.lastReopenedAt, createdAt);
}

/** Whether a person asked for the ticket again after its pull request was closed: took PARKED off it, or reopened it. */
function askedForAgain(ticket: Ticket, { closedAt, createdAt }: PullRequestIntoBranch): boolean {
  const since = closedAt ?? createdAt;
  return isLater(ticket.lastUnparkedAt, since) || isLater(ticket.lastReopenedAt, since);
}

function isLater(at: string | null, than: string): boolean {
  return at !== null && Date.parse(at) > Date.parse(than);
}

/** Why an open ticket cannot be built now, or null when it can. */
function whyNotBuilt(ticket: Ticket, pullRequest: PullRequestIntoBranch | null): string | null {
  if (pullRequest?.state === "OPEN") {
    const state = pullRequest.labels.includes(PARKED) ? `parked with ${PARKED}` : "open";
    return `#${ticket.number}'s pull request #${pullRequest.number} is ${state}`;
  }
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
