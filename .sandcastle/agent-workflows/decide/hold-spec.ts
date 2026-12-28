// What reopening an issue holds, asked by agent-hold-spec.yml: the spec it is a ticket of, as long as the factory has
// something of it to build or merge. No GitHub calls: plain data in, plain data out.
import { IMPLEMENT_SPEC, IN_PROGRESS } from "./factory.ts";
import type { SpecFacts } from "./spec-step.ts";

export interface ReopenedFacts {
  /** The issue that was reopened. */
  ticket: number;
  /** The spec it is a sub-issue of, as its next step reads it; null when it has none. */
  spec: SpecFacts | null;
}

/** `hold`: take the spec's label off, make `pullRequest`, its final one, a draft when it is open, and comment `reason` on the ticket. */
export type HoldAnswer =
  | { action: "hold"; spec: number; pullRequest: number | null; reason: string }
  | { action: "nothing"; reason: string };

export function holdSpec({ ticket, spec: facts }: ReopenedFacts): HoldAnswer {
  if (facts === null) return { action: "nothing", reason: `#${ticket} belongs to no spec.` };
  const { number, state, labels } = facts.spec;
  if (state !== "OPEN") return { action: "nothing", reason: `Its spec, #${number}, is closed.` };
  if (labels.includes(IN_PROGRESS)) return { action: "nothing", reason: `Its spec, #${number}, is built by hand.` };
  // The final merge deletes the branch, and a spec built by hand has another.
  if (!labels.includes(IMPLEMENT_SPEC) && !facts.branchExists) {
    return { action: "nothing", reason: `The factory is not building its spec, #${number}, and has no branch of it to merge.` };
  }
  const final = facts.newestPullRequest?.state === "OPEN" ? facts.newestPullRequest.number : null;
  const draft = final === null ? "" : ` its pull request #${final} is a draft again,`;
  return {
    action: "hold",
    spec: number,
    pullRequest: final,
    reason:
      `Spec #${number} is on hold, since this ticket was reopened: \`${IMPLEMENT_SPEC}\` is off it,${draft} no other ticket starts, and nothing of it merges into the default branch. ` +
      "A ticket that is being built already is still finished and merged into the spec's branch.\n\n" +
      `Take your time, and say here what should be different. When you are ready, put \`${IMPLEMENT_SPEC}\` on #${number}. ` +
      "The factory then builds this ticket from its description and comments as they are at that moment, in a small pull request of its own.",
  };
}
