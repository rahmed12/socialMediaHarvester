// What reopening a ticket holds, asked by agent-hold-spec.yml with its spec, as the spec's next step reads it: that spec,
// as long as the factory has something of it to build or merge. No GitHub calls: plain data in, plain data out.
import { IMPLEMENT_SPEC, IN_PROGRESS, PARKED } from "./factory.ts";
import type { SpecFacts } from "./spec-step.ts";

/** `hold`: take the spec's label off, make `pullRequest`, its final one, a draft when it is open, and comment `reason` on the ticket. */
export type HoldAnswer = { action: "hold"; pullRequest: number | null; reason: string } | { action: "nothing"; reason: string };

export function holdSpec(facts: SpecFacts): HoldAnswer {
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
    pullRequest: final,
    reason:
      `Spec #${number} is on hold, since this ticket was reopened: \`${IMPLEMENT_SPEC}\` is off it,${draft} no ticket starts, and nothing of it merges into the default branch. ` +
      "A ticket that is being built already is still finished and merged into the spec's branch.\n\n" +
      `Take your time, and say here what should be different. When you are ready, put \`${IMPLEMENT_SPEC}\` on #${number}. ` +
      "The factory then builds this ticket from its description and comments as they are at that moment, in a small pull request of its own. " +
      `If it carries \`${PARKED}\`, take that off too. If you reopened it by mistake, close it before you put the label on.`,
  };
}
