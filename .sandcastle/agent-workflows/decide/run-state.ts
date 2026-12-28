// Whether a run is on a spec's ticket or pull request, or about to be, read from when its labels went on. No GitHub
// calls: plain data in, plain data out.
import { IMPLEMENT, IN_PROGRESS, type Labelled, lastAdded, LOOP_LABELS, MERGE, PARKED, stoppedSince } from "./factory.ts";
import type { Ticket } from "./spec-step.ts";

const MINUTE = 60 * 1000;

/** How long a label may wait for its run, or a pull request for its next label: seconds, but GitHub can be busy. */
export const START_LIMIT = 30 * MINUTE;

/** How long a run may last: longer than any job's `timeout-minutes` and the waits in ci-wait.ts let one. */
export const RUN_LIMIT = 8 * 60 * MINUTE;

/** Since when a run has been on it or its label waiting, in milliseconds, and whether that is too long to still be so. */
export function runOn(on: Labelled, now: string, idleSince: string): { what: string; lost: boolean } {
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
 * Whether a pull request waits for a person: not once a label answers its `needs-a-human`, whose run takes that off as
 * it starts. When GitHub starts none, as on a conflict, it waits for a person again after START_LIMIT.
 */
export function isStopped(pr: Labelled, now: string): boolean {
  const answered = [...LOOP_LABELS, MERGE].some(
    (label) => pr.labels.includes(label) && !stoppedSince(label, pr) && Date.parse(now) - lastAdded(pr, label) <= START_LIMIT,
  );
  return pr.labels.includes(PARKED) && !answered;
}

/**
 * `agent:in-progress` a person put on a ticket. The factory's went on while `agent:implement` was on, which its run
 * takes off just after. A run that finds the label off once its own is on ends there ("Transition labels" of
 * agent-implement.yml), so one that goes on had it on then, or on again since. A stop says nothing here: one put on a
 * ticket during its build does not end the build.
 */
export function isAPersonsWork(ticket: Ticket): boolean {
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
