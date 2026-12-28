// Whether agent:implement or agent:review starts an agent where it was put, asked before the run changes anything. A
// run whose label is off does nothing, and one whose label was followed by a stop only takes it off. On a spec's final
// pull request an agent would go around the spec's small pull requests, so it is declined there; on a spec's ticket it
// starts only when that ticket is the spec's next.
// No GitHub calls: plain data in, plain data out.
import { IMPLEMENT, IMPLEMENT_SPEC, IN_PROGRESS, type Labelled, LOOP_LABELS, PARKED, type PullRequestHistory, REVIEW, stoppedSince } from "./factory.ts";
import { unreviewedResolutions } from "./final-pull-request.ts";
import { nextSpecStep, specBranch, type SpecFacts, specOfBranch } from "./spec-step.ts";

/**
 * `decline`: take the label off and comment the reason, which says what to do instead.
 * `withdraw`: take `labels` off and change nothing else, so adding one again starts a run; only the log says why.
 * `nothing`: change nothing at all, since another run or a person took the label off; only the log says why.
 */
export type StartAnswer =
  | { action: "start" | "decline" | "nothing"; reason: string }
  /** On a ticket of a spec being built: from the latest commit of `branch`, and into it. */
  | { action: "start"; spec: number; branch: string; reason: string }
  | { action: "withdraw"; labels: string[]; reason: string };

/**
 * Why a run's label no longer asks for it; null when it does. GitHub can log one label twice and start a run for each,
 * and a run can queue behind another for hours.
 */
function noLongerAsked(label: string, facts: Labelled): StartAnswer | null {
  if (!facts.labels.includes(label)) {
    return { action: "nothing", reason: `\`${label}\` is off: another run took it, or someone called it off. Add it again to start one.` };
  }
  if (stoppedSince(label, facts)) {
    // The other one too when the stop came after it as well: GitHub keeps one waiting run for a pull request, so its run is gone.
    const labels = LOOP_LABELS.filter((on) => facts.labels.includes(on) && stoppedSince(on, facts));
    return { action: "withdraw", labels, reason: `\`${PARKED}\` went on after \`${label}\`, so \`${label}\` comes off. Add it again to start a run.` };
  }
  return null;
}

const ASK_FOR_A_CHANGE =
  `To have something changed, reopen its ticket, which holds the spec, comment there what is wrong, and once the factory has said there that the spec is on hold, ` +
  `put \`${IMPLEMENT_SPEC}\` on the spec, or tell Claude in a chat session. The change arrives as a small pull request of its own.`;

const INTO_THE_DEFAULT_BRANCH =
  "Built here, the ticket would go into the default branch, without the code of the spec's other tickets.";

const declined = (label: string, why: string, instead: string): StartAnswer => ({
  action: "decline",
  reason: `\`${label}\` came off and nothing was started: ${why}\n\n${instead}`,
});

export interface ImplementFacts extends Labelled {
  headRefName: string;
}

export function mayImplementPullRequest(facts: ImplementFacts): StartAnswer {
  const off = noLongerAsked(IMPLEMENT, facts);
  if (off) return off;
  const { headRefName } = facts;
  const spec = specOfBranch(headRefName);
  if (spec === null) return { action: "start", reason: "Its branch is not a spec's." };
  return declined(
    IMPLEMENT,
    `this pull request's branch is spec #${spec}'s own, which changes only through small pull requests, never by a direct push.`,
    ASK_FOR_A_CHANGE,
  );
}

export interface ReviewFacts extends Labelled, Pick<PullRequestHistory, "comments"> {
  headRefName: string;
}

export function mayReview(facts: ReviewFacts): StartAnswer {
  const off = noLongerAsked(REVIEW, facts);
  if (off) return off;
  const { headRefName, comments } = facts;
  const spec = specOfBranch(headRefName);
  if (spec === null) return { action: "start", reason: "Its branch is not a spec's." };
  if (unreviewedResolutions({ comments }).length > 0) {
    return { action: "start", reason: "A conflict an agent resolved on it waits for its review." };
  }
  return declined(
    REVIEW,
    `each small pull request of spec #${spec} had its own review, and no agent reviews the whole.`,
    `${ASK_FOR_A_CHANGE} To have the whole read anyway, run \`/code-review\` on it in a chat session.`,
  );
}

export interface TicketFacts extends Labelled {
  ticket: number;
  /** The spec it is a sub-issue of, as its next step reads it; null when it has none. */
  spec: SpecFacts | null;
}

export function mayImplementTicket(facts: TicketFacts): StartAnswer {
  const off = noLongerAsked(IMPLEMENT, facts);
  if (off) return off;
  if (facts.spec === null) return { action: "start", reason: "It belongs to no spec." };
  const { number, state, labels } = facts.spec.spec;
  // The labels stay on a closed spec, and nothing builds its tickets. Its final merge deletes the branch.
  if (state !== "OPEN") {
    if (!facts.spec.branchExists) return { action: "start", reason: `Its spec, #${number}, is closed, and has no branch.` };
    return declined(
      IMPLEMENT,
      `its spec, #${number}, is closed, but its branch, \`${specBranch(number)}\`, is not merged yet. ${INTO_THE_DEFAULT_BRANCH}`,
      `Reopen this ticket if it is closed, then #${number}, and put \`${IMPLEMENT_SPEC}\` on that if it is off, and the factory builds this ticket when it is its turn. ` +
        "If you gave the spec up, delete that branch first.",
    );
  }
  // First, as in nextSpecStep: the factory leaves a spec with both to whoever works on it.
  if (labels.includes(IN_PROGRESS)) {
    return declined(
      IMPLEMENT,
      `this ticket's spec, #${number}, carries \`${IN_PROGRESS}\`, so it is being built by hand, on a branch of its own. ` +
        "Built here, the ticket would go into the default branch, and might be built twice.",
      "Ask for it in that chat session. If nothing is working on the spec any more, take " +
        `\`${IN_PROGRESS}\` off it first.`,
    );
  }
  if (labels.includes(IMPLEMENT_SPEC)) {
    const next = nextSpecStep(asIfNotAsked(facts.spec));
    if (next.action === "build" && next.ticket === facts.ticket) {
      return { action: "start", spec: number, branch: specBranch(number), reason: next.reason };
    }
    return declined(
      IMPLEMENT,
      `the factory builds this ticket with its spec, #${number}, one ticket at a time, and it is not this one's turn. ${next.reason}`,
      `It gets its turn by itself. If it carries \`${PARKED}\`, take that off to put it back in line, or, when its pull request is open, add the label there instead. ${ASK_FOR_A_CHANGE}`,
    );
  }
  return declined(
    IMPLEMENT,
    `its spec, #${number}, is open but does not carry \`${IMPLEMENT_SPEC}\`, so the factory is not building it. ${INTO_THE_DEFAULT_BRANCH}`,
    "If Claude built the spec in a chat session, ask there. Otherwise reopen this ticket if it is closed and wait a minute, " +
      `then put \`${IMPLEMENT_SPEC}\` on #${number}, and the factory builds this ticket when it is its turn. If it carries \`${PARKED}\`, take that off too. ` +
      `If #${number} is not a spec, take this ticket out of it and add \`${IMPLEMENT}\` again.`,
  );
}

/**
 * The label only asks. Two tickets that carry it at once then get the same answer, so exactly one of them starts. On
 * a stopped ticket it answers the stop, as taking `needs-a-human` off does.
 */
const asIfNotAsked = (spec: SpecFacts): SpecFacts => ({
  ...spec,
  tickets: spec.tickets.map((ticket) => {
    const answered = [IMPLEMENT, PARKED].every((label) => ticket.labels.includes(label)) && !stoppedSince(IMPLEMENT, ticket);
    const off = answered ? [IMPLEMENT, PARKED] : [IMPLEMENT];
    return { ...ticket, labels: ticket.labels.filter((label) => !off.includes(label)), lastUnparkedAt: answered ? spec.now : ticket.lastUnparkedAt };
  }),
});
