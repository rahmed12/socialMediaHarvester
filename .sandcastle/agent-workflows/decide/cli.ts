// `node cli.ts <question> [argument]` prints the answer. `survey`, `push` and
// `check-tickets` read JSON on stdin; `check-tickets` prints one problem a
// line and exits 1 when there are any. The module imports only Node's own
// modules, so the jobs and the push action that run it install no packages.
import { readFileSync } from "node:fs";
import { pushOrRefuse } from "./push.ts";
import { SUB_ISSUE_LIMIT, specBranch } from "./spec-step.ts";
import { surveySpecs } from "./survey.ts";
import { ticketProblems } from "./tickets.ts";

const [question, argument] = process.argv.slice(2);

switch (question) {
  case "survey":
    console.log(JSON.stringify(surveySpecs(JSON.parse(readFileSync(0, "utf8")))));
    break;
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
  case "sub-issue-limit":
    console.log(SUB_ISSUE_LIMIT);
    break;
  case "push":
    console.log(JSON.stringify(pushOrRefuse(JSON.parse(readFileSync(0, "utf8")))));
    break;
  default:
    console.error(`Unknown question "${question}". Known: survey, push, check-tickets, branch, sub-issue-limit.`);
    process.exit(2);
}

function parsedOrNull(json: string): unknown {
  try {
    return JSON.parse(json);
  } catch {
    return null;
  }
}
