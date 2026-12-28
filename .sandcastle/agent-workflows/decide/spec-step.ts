import {
  FACTORY_BRANCH_PREFIX,
  IMPLEMENT,
  IMPLEMENT_SPEC,
  IN_PROGRESS,
  type Labelled,
  lastAdded,
  LOOP_LABELS,
  MERGE,
  PARKED,
  type PullRequestHistory,
  type PullRequestState,
  REVIEW,
  startsSinceStop,
  TRIES,
} from "./factory.ts";

export type IssueState = "OPEN" | "CLOSED";

export interface Ticket extends Labelled {
  number: number;
  state: IssueState;
  /** Native "blocked by" links, including issues outside the spec. */
  blockedBy: { number: number; state: IssueState }[];
  /** When a person last reopened it, or null: work from before then no longer counts. */
  lastReopenedAt: string | null;
  /** Its last labels to come off, oldest first. */
  labelsRemoved: PullRequestHistory["labelsAdded"];
  /** When PARKED was last taken off it, or null. */
  lastUnparkedAt: string | null;
}

/** A pull request from this repository into the spec's branch, whoever opened it. */
export interface PullRequestIntoBranch extends Labelled {
  number: number;
  state: PullRequestState;
  headRefName: string;
  /** Its description, which names its ticket: ticketNamedIn. */
  body: string;
  createdAt: string;
  /** When it was closed or merged; null while it is open. */
  closedAt: string | null;
}

export interface SpecFacts {
  /** When the facts were read. */
  now: string;
  spec: { number: number; state: IssueState; labels: string[] };
  /** The spec's sub-issues, in sub-issue order: the first SUB_ISSUE_LIMIT of them. */
  tickets: Ticket[];
  /** How many sub-issues the spec has, read or not. */
  subIssueCount: number;
  lastBuiltByHandNoticeBody: string | null;
  /** The newest pull request from the spec's branch: the one that takes the whole spec to the default branch. */
  newestPullRequest: { number: number; state: PullRequestState } | null;
  /** Whether the spec's branch is there: the spec's run cuts it before the first build, and the final merge deletes it. */
  branchExists: boolean;
  commitsAheadOfDefault: number;
  /** Every one, open or not, in any order. */
  pullRequestsIntoBranch: PullRequestIntoBranch[];
}

export type SpecStep =
  /** Start the implementer on the ticket. */
  | { action: "build"; ticket: number; reason: string }
  | { action: "close"; ticket: number; pullRequest: number; reason: string }
  /** Put PARKED on the ticket: its pull request stopped or was closed by a person, or, with none, its builds got lost. */
  | { action: "park"; ticket: number; pullRequest: number | null; reason: string; todo: string }
  /** The run on a pull request was lost: start a fresh review of it. `give-up`: put PARKED on it instead, after TRIES or when its ticket has it. */
  | { action: "resume" | "give-up"; pullRequest: number; reason: string }
  | { action: "nothing"; reason: string }
  | { action: "built-by-hand"; reason: string }
  | { action: "create-tickets"; reason: string }
  /** Say why on the spec and take its label off, so it is said once. `todo`: what a person can do, before labelling it again. */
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
 * agent-review.yml, in .github/actions/next-spec-step/next-spec-step, and in
 * docs/agents/building-a-spec-by-hand.md: change them together.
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
    // Its label stays on, so a timer run would say it again.
    if (facts.lastBuiltByHandNoticeBody?.includes(reason)) return { action: "nothing", reason: `${reason} The spec already says so.` };
    return { action: "built-by-hand", reason };
  }
  // The run that writes them holds the spec's concurrency group until it ends, so with the label on, it was lost.
  if (facts.spec.labels.includes(CREATING_TICKETS)) {
    return {
      action: "stop",
      reason: `The run that wrote ${specName}'s tickets ended without finishing: ${CREATING_TICKETS} is still on, so none of them is built.`,
      todo: `Check the spec's sub-issues, or delete them to have them written again, and take \`${CREATING_TICKETS}\` off.`,
    };
  }
  if (facts.subIssueCount > facts.tickets.length) {
    const reason = `${specName} has ${facts.subIssueCount} sub-issues, more than the ${SUB_ISSUE_LIMIT} the factory reads, so none of them is built.`;
    const todo = `Split it into specs of at most ${SUB_ISSUE_LIMIT} tickets.`;
    return { action: "stop", reason, todo };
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
        todo: `Answer there and add \`${IMPLEMENT}\` to the pull request, or \`${REVIEW}\` or \`${MERGE}\`; this ticket closes when that merges.`,
      };
    }
    if (pullRequest?.state === "CLOSED" && !ticket.labels.includes(PARKED) && !askedForAgain(ticket, pullRequest)) {
      return {
        action: "park",
        ticket: ticket.number,
        pullRequest: pullRequest.number,
        reason: `#${ticket.number}'s pull request #${pullRequest.number} was closed without merging, so its ticket waits for a person.`,
        todo:
          `To have it built again, say here what should be different, then take \`${PARKED}\` off this ticket and put \`${IMPLEMENT_SPEC}\` on the spec if it is off. ` +
          `To go on with #${pullRequest.number} instead, reopen it.`,
      };
    }
  }
  const running = runUnderWay(facts, inOrder);
  if (running) return running;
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
    const count = open.length === 1 ? "1 open ticket" : `${open.length} open tickets`;
    const reason = `${specName} has ${count} and none can be built: ${whyNone}.`;
    const todo =
      `Answer on a pull request that stopped and add \`${IMPLEMENT}\` to it, take \`${PARKED}\` off a ticket without one, ` +
      "or settle what else holds it back.";
    return { action: "stop", reason, todo };
  }
  const allClosedReason = `Every ticket of spec #${facts.spec.number} is closed`;
  // Once opened, the spec's one pull request is the person's: a closed one
  // stays closed until they reopen it.
  if (facts.newestPullRequest) {
    const { number, state } = facts.newestPullRequest;
    if (state === "CLOSED") {
      const reason = `${allClosedReason}, and its pull request #${number} was closed without merging.`;
      const todo = `Reopen #${number} if you still want it.`;
      return { action: "stop", reason, todo };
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
    // The factory's own on its way to merging was found above.
    const todo = "Merge or close each: they are left to you.";
    return { action: "stop", reason, todo };
  }
  if (facts.commitsAheadOfDefault === 0) {
    const reason = `${allClosedReason}, and ${branch} has no commits to open a pull request with.`;
    const todo = "Reopen the tickets still to be built. If they were built elsewhere, close the spec.";
    return { action: "stop", reason, todo };
  }
  return { action: "open-pr", reason: `${allClosedReason}.` };
}

const MINUTE = 60 * 1000;

/** How long a label may wait for its run, or a pull request for its next label: seconds, but GitHub can be busy. */
export const START_LIMIT = 30 * MINUTE;

/** How long a run may last: longer than any job's `timeout-minutes` and the waits in ci-wait.ts let one. */
export const RUN_LIMIT = 8 * 60 * MINUTE;

/** Since when a run has been on it or its label waiting, in milliseconds, and whether that is too long to still be so. */
function runOn(on: Labelled, now: string, idleSince: string): { what: string; lost: boolean } {
  const running = [IN_PROGRESS, MERGE].find((label) => on.labels.includes(label));
  const waiting = LOOP_LABELS.filter((label) => on.labels.includes(label));
  const since = running
    ? lastAdded(on, running)
    : waiting.length > 0
      ? lastAdded(on, ...waiting)
      : Math.max(Date.parse(idleSince), lastAdded(on, ...on.labelsAdded.map(({ label }) => label)));
  // A label with no event yet has only just gone on.
  const lost = Number.isFinite(since) && Date.parse(now) - since > (running ? RUN_LIMIT : START_LIMIT);
  const label = running ?? waiting[0];
  return { what: label ? `has \`${label}\`` : "has no label that says what comes next", lost };
}

/**
 * `agent:in-progress` a person put on a ticket. The factory's went on while `agent:implement` was on, which its run
 * takes off just after. A run that finds the label off once its own is on ends there ("Transition labels" of
 * agent-implement.yml), so one that goes on had it on then, or on again since. A stop says nothing here: one put on a
 * ticket during its build does not end the build.
 */
function isAPersonsWork(ticket: Ticket): boolean {
  if (!ticket.labels.includes(IN_PROGRESS)) return false;
  const startedAt = lastAdded(ticket, IN_PROGRESS);
  // On, with no event for it yet: it has only just gone on.
  const started = startedAt === -Infinity ? Infinity : startedAt;
  const askedAt = lastAdded({ labelsAdded: ticket.labelsAdded.filter(({ at }) => Date.parse(at) <= started) }, IMPLEMENT);
  if (askedAt === -Infinity) return true;
  // Off just before, as the timer takes a label that waited too long, and on again.
  if (lastAdded(ticket, IMPLEMENT) > started) return false;
  // GitHub gives whole seconds. In the same second as either, the run took it off as it started, or put it on afresh.
  return ticket.labelsRemoved.some(({ label, at }) => label === IMPLEMENT && Date.parse(at) > askedAt && Date.parse(at) < started);
}

/**
 * One ticket at a time: `nothing` while a run is on a ticket or on one of the
 * factory's pull requests into the branch, or about to be. When that run was
 * lost, the answer that starts it again, or gives up after TRIES; only the
 * backup timer finds one. Null when nothing is under way.
 */
function runUnderWay(facts: SpecFacts, open: { ticket: Ticket; pullRequest: PullRequestIntoBranch | null }[]): SpecStep | null {
  const lost: SpecStep[] = [];
  const waitsFor = (what: string): SpecStep => ({
    action: "nothing",
    reason: `Spec #${facts.spec.number} builds one ticket at a time, and ${what}.`,
  });
  for (const { ticket, pullRequest } of open) {
    if (![IN_PROGRESS, IMPLEMENT].some((label) => ticket.labels.includes(label)) || isAPersonsWork(ticket)) continue;
    const run = runOn(ticket, facts.now, facts.now);
    if (!run.lost) return waitsFor(`#${ticket.number} ${run.what}`);
    // The build got as far as its pull request, which is looked at below, or a stop was put on the ticket meanwhile.
    if (pullRequest?.state === "OPEN" || ticket.labels.includes(PARKED)) continue;
    if (startsSinceStop(ticket, IMPLEMENT) < TRIES) {
      lost.push({ action: "build", ticket: ticket.number, reason: `#${ticket.number} still ${run.what}, but its run was lost, so it is built again.` });
    } else {
      lost.push({
        action: "park",
        ticket: ticket.number,
        pullRequest: null,
        reason: `The run that builds #${ticket.number} was lost ${TRIES} times without saying why.`,
        todo: `Look at the runs of agent-implement.yml, then take \`${PARKED}\` off this ticket and put \`${IMPLEMENT_SPEC}\` on the spec if it is off.`,
      });
    }
  }
  for (const pr of facts.pullRequestsIntoBranch) {
    if (pr.state !== "OPEN" || pr.labels.includes(PARKED) || !pr.headRefName.startsWith(FACTORY_BRANCH_PREFIX)) continue;
    const run = runOn(pr, facts.now, pr.createdAt);
    if (!run.lost) return waitsFor(`pull request #${pr.number} is on its way: it ${run.what}`);
    const reason = `This pull request ${run.what}, for longer than a run would leave it so, and so its run was lost.`;
    // Perhaps put there during the build, by a run that was lost before it could hand the stop on (agent-implement.yml).
    const ticket = facts.tickets.find(({ number }) => number === ticketNamedIn(pr.body));
    if (ticket?.labels.includes(PARKED)) {
      lost.push({ action: "give-up", pullRequest: pr.number, reason: `${reason} No fresh review starts, since its ticket, #${ticket.number}, has \`${PARKED}\`.` });
      continue;
    }
    lost.push(
      startsSinceStop(pr, REVIEW) < TRIES
        ? { action: "resume", pullRequest: pr.number, reason: `${reason} A fresh review goes on from here.` }
        : { action: "give-up", pullRequest: pr.number, reason: `${reason} All ${TRIES} tries are used up, so a person takes over.` },
    );
  }
  return lost[0] ?? null;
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
export function settles({ state, createdAt }: Pick<PullRequestIntoBranch, "state" | "createdAt">, ticket: Pick<Ticket, "lastReopenedAt">): boolean {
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
    const state = pullRequest.labels.includes(PARKED) ? `parked with ${PARKED}` : "a person's to merge";
    return `#${ticket.number}'s pull request #${pullRequest.number} is ${state}`;
  }
  if (ticket.labels.includes(PARKED)) {
    return `#${ticket.number} is parked with ${PARKED}`;
  }
  if (ticket.labels.includes(FOR_A_PERSON)) {
    return `#${ticket.number} is labelled ${FOR_A_PERSON}`;
  }
  if (isAPersonsWork(ticket)) {
    return `#${ticket.number} carries ${IN_PROGRESS}, so someone is working on it`;
  }
  const blockers = ticket.blockedBy.filter((b) => b.state === "OPEN");
  if (blockers.length > 0) {
    return `#${ticket.number} is blocked by ${blockers.map((b) => `#${b.number}`).join(", ")}`;
  }
  return null;
}
