// Whether agent:implement or agent:review starts an agent where it was put. On
// a spec's final pull request and on the tickets of a spec being built, it
// would go around the spec's small pull requests, so it is declined there.
// No GitHub calls: plain data in, plain data out.
import { IMPLEMENT, IMPLEMENT_SPEC, IN_PROGRESS, PARKED, type PullRequestHistory, REVIEW } from "./factory.ts";
import { unreviewedResolutions } from "./final-pull-request.ts";
import { type IssueState, specOfBranch } from "./spec-step.ts";

/** `decline`: take the label off and comment the reason, which says what to do instead. */
export type StartAnswer = { action: "start" | "decline"; reason: string };

const ASK_FOR_A_CHANGE =
  "To have something changed, comment on its ticket saying what is wrong, then reopen the ticket, or tell Claude in a " +
  "chat session. The change arrives as a small pull request of its own.";

const declined = (label: string, why: string, instead: string): StartAnswer => ({
  action: "decline",
  reason: `\`${label}\` came off and nothing was started: ${why}\n\n${instead}`,
});

export function mayImplementPullRequest({ headRefName }: { headRefName: string }): StartAnswer {
  const spec = specOfBranch(headRefName);
  if (spec === null) return { action: "start", reason: "Its branch is not a spec's." };
  return declined(
    IMPLEMENT,
    `this pull request's branch is spec #${spec}'s own, which changes only through small pull requests, never by a direct push.`,
    ASK_FOR_A_CHANGE,
  );
}

export interface ReviewFacts extends Pick<PullRequestHistory, "comments"> {
  headRefName: string;
}

export function mayReview({ headRefName, comments }: ReviewFacts): StartAnswer {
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

export interface TicketFacts {
  /** The issue the ticket is a sub-issue of, its spec; null when it has none. */
  parent: { number: number; state: IssueState; labels: string[] } | null;
}

export function mayImplementTicket({ parent }: TicketFacts): StartAnswer {
  if (parent === null) return { action: "start", reason: "It belongs to no spec." };
  // The labels stay on a closed spec, and nothing builds its tickets.
  if (parent.state === "OPEN") {
    // First, as in nextSpecStep: the factory leaves a spec with both to whoever works on it.
    if (parent.labels.includes(IN_PROGRESS)) {
      return declined(
        IMPLEMENT,
        `this ticket's spec, #${parent.number}, carries \`${IN_PROGRESS}\`, so it is being built by hand, on a branch of its own. ` +
          "Built here, the ticket would go into the default branch, and might be built twice.",
        "Ask for it in that chat session. If nothing is working on the spec any more, take " +
          `\`${IN_PROGRESS}\` off it first.`,
      );
    }
    if (parent.labels.includes(IMPLEMENT_SPEC)) {
      return declined(
        IMPLEMENT,
        `the factory builds this ticket with its spec, #${parent.number}, in a pull request into the spec's branch. ` +
          "Built here, it would go into the default branch, and might be built twice.",
        `It gets its turn by itself; when it carries \`${PARKED}\`, take that off to put it back in line. ${ASK_FOR_A_CHANGE}`,
      );
    }
  }
  return { action: "start", reason: `Nothing is building its spec, #${parent.number}.` };
}
