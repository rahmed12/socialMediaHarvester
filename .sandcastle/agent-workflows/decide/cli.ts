// `node cli.ts <question> [argument]` prints the answer: `survey` reads the
// facts as JSON on stdin and answers as JSON; `branch <spec>` and
// `sub-issue-limit` answer what the workflow needs before it reads the facts.
// The module imports only Node's own modules, so the survey job installs no
// packages.
import { readFileSync } from "node:fs";
import { SUB_ISSUE_LIMIT, specBranch } from "./spec-step.ts";
import { surveySpecs } from "./survey.ts";

const [question, argument] = process.argv.slice(2);

switch (question) {
  case "survey":
    console.log(JSON.stringify(surveySpecs(JSON.parse(readFileSync(0, "utf8")))));
    break;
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
  default:
    console.error(`Unknown question "${question}". Known: survey, branch, sub-issue-limit.`);
    process.exit(2);
}
