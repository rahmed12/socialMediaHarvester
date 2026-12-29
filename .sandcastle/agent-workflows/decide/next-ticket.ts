// Whether a run on a pull request that has just ended lets its spec go on, asked last by every workflow that runs on one
// (.github/actions/next-spec-step). No GitHub calls: plain data in, plain data out.
import { PARKED, type PullRequestState } from "./factory.ts";
import { settles, specOfBranch, type Ticket, ticketNamedIn } from "./spec-step.ts";

export interface EndedRunFacts {
  pullRequest: { state: PullRequestState; labels: string[]; baseRefName: string; body: string; createdAt: string };
  /** The issue its description names; null when it names none, or one that could not be read. */
  ticket: Pick<Ticket, "number" | "state" | "lastReopenedAt"> | null;
}

/** `start`: close the ticket when there is one, since GitHub closes none on a merge into a spec's branch, then start the spec's next step. */
export type EndedRunAnswer =
  | { action: "start"; spec: number; close: number | null; reason: string }
  | { action: "nothing"; reason: string };

export function afterRunOnPullRequest({ pullRequest: pr, ticket }: EndedRunFacts): EndedRunAnswer {
  const spec = specOfBranch(pr.baseRefName);
  if (spec === null) return { action: "nothing", reason: "It does not go into a spec's branch." };
  if (pr.state === "OPEN" && !pr.labels.includes(PARKED)) {
    return { action: "nothing", reason: "It is still on its way, and the spec's next ticket waits for it." };
  }
  // The description is partly an agent's text, and closing the spec would end the build.
  const close =
    ticket && ticket.number === ticketNamedIn(pr.body) && ticket.number !== spec && ticket.state === "OPEN" && settles(pr, ticket)
      ? ticket.number
      : null;
  const ended = pr.state === "OPEN" ? "stopped for a person" : pr.state === "MERGED" ? "merged" : "was closed";
  return { action: "start", spec, close, reason: `It ${ended}, so spec #${spec} goes on.` };
}
