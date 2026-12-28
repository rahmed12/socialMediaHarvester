// `node cli.ts <question> [argument]` prints the answer. Every question but
// `branch`, `spec-of-branch` and `sub-issue-limit` reads JSON on stdin;
// `check-tickets` prints one problem a line and exits 1 when there are any,
// the others print JSON.
// The module imports only Node's own modules, so the jobs and the push action
// that run it install no packages.
import { readFileSync } from "node:fs";
import { afterReview } from "./after-review.ts";
import { isTheFactorysToChange, sendToReview } from "./chain.ts";
import { finalMerge, finalStep } from "./final-step.ts";
import { finalDescription, reviewScope } from "./final-pull-request.ts";
import { mayFixSpec } from "./fix-spec.ts";
import { mayImplementPullRequest, mayImplementTicket, mayReview } from "./may-start.ts";
import { mergeOrLeave } from "./merge.ts";
import { afterMergeRun, nextMergeStep } from "./merge-step.ts";
import { pushOrRefuse } from "./push.ts";
import { factoryPullRequests, resultsAnswer, whyNotActedOn } from "./results.ts";
import { afterReviewRun } from "./review-run.ts";
import { nextSpecStep, SUB_ISSUE_LIMIT, specBranch, specOfBranch } from "./spec-step.ts";
import { afterRunOnPullRequest } from "./next-ticket.ts";
import { ticketProblems } from "./tickets.ts";
import { afterUpdate, checkConflicts, mayUpdate } from "./update-branch.ts";

// The facts are whatever the workflow wrote, so each question takes them as its own.
const JSON_QUESTIONS: Record<string, (facts: any) => unknown> = {
  "spec-step": nextSpecStep,
  "next-ticket": afterRunOnPullRequest,
  push: pushOrRefuse,
  results: resultsAnswer,
  "fix-spec": mayFixSpec,
  merge: mergeOrLeave,
  "merge-step": nextMergeStep,
  "merge-run": afterMergeRun,
  "left-alone": (pullRequest) => ({ reason: whyNotActedOn(pullRequest) }),
  "factory-pull-requests": factoryPullRequests,
  "final-step": finalStep,
  "final-merge": finalMerge,
  "final-description": finalDescription,
  "may-implement-pull-request": mayImplementPullRequest,
  "may-implement-ticket": mayImplementTicket,
  "may-review": mayReview,
  "review-scope": reviewScope,
  "after-review": afterReview,
  "review-run": afterReviewRun,
  "send-to-review": sendToReview,
  "a-tickets": (pullRequest) => ({ ticket: isTheFactorysToChange(pullRequest) }),
  conflicts: checkConflicts,
  "update-branch": mayUpdate,
  "after-update": afterUpdate,
};

const [question, argument] = process.argv.slice(2);

switch (question) {
  case "check-tickets": {
    const problems = ticketProblems(parsedOrNull(readFileSync(0, "utf8")));
    problems.forEach((problem) => console.log(problem));
    process.exit(problems.length > 0 ? 1 : 0);
  }
  case "branch":
    if (!/^[1-9][0-9]*$/.test(argument ?? "")) {
      console.error(`"branch" needs a spec number, not "${argument ?? ""}".`);
      process.exit(2);
    }
    console.log(specBranch(Number(argument)));
    break;
  case "spec-of-branch":
    // An empty line when the branch is not a spec's.
    console.log(specOfBranch(argument ?? "") ?? "");
    break;
  case "sub-issue-limit":
    console.log(SUB_ISSUE_LIMIT);
    break;
  default: {
    const answer = JSON_QUESTIONS[question];
    if (!answer) {
      const known = [...Object.keys(JSON_QUESTIONS), "check-tickets", "branch", "spec-of-branch", "sub-issue-limit"];
      console.error(`Unknown question "${question}". Known: ${known.join(", ")}.`);
      process.exit(2);
    }
    console.log(JSON.stringify(answer(JSON.parse(readFileSync(0, "utf8")))));
  }
}

function parsedOrNull(json: string): unknown {
  try {
    return JSON.parse(json);
  } catch {
    return null;
  }
}
