// `node cli.ts <question> < facts.json` prints the answer as JSON. The module
// imports only Node's own modules, so the survey job and the push action
// install no packages.
import { readFileSync } from "node:fs";
import { mergeOrLeave } from "./merge.ts";
import { pushOrRefuse } from "./push.ts";
import { nextLoopStep } from "./review-loop.ts";
import { afterResults } from "./results.ts";
import { afterReviewRun } from "./review-run.ts";
import { surveySpecs } from "./survey.ts";
import { afterUpdate, checkConflicts, mayUpdate } from "./update-branch.ts";

const question = process.argv[2];
const facts = JSON.parse(readFileSync(0, "utf8"));

switch (question) {
  case "survey":
    console.log(JSON.stringify(surveySpecs(facts)));
    break;
  case "push":
    console.log(JSON.stringify(pushOrRefuse(facts)));
    break;
  case "loop":
    console.log(JSON.stringify(nextLoopStep(facts)));
    break;
  case "results":
    console.log(JSON.stringify(afterResults(facts)));
    break;
  case "merge":
    console.log(JSON.stringify(mergeOrLeave(facts)));
    break;
  case "review-run":
    console.log(JSON.stringify(afterReviewRun(facts)));
    break;
  case "conflicts":
    console.log(JSON.stringify(checkConflicts(facts)));
    break;
  case "update-branch":
    console.log(JSON.stringify(mayUpdate(facts)));
    break;
  case "after-update":
    console.log(JSON.stringify(afterUpdate(facts)));
    break;
  default:
    console.error(
      `Unknown question "${question}". Known: survey, push, loop, results, merge, review-run, conflicts, update-branch, after-update.`,
    );
    process.exit(2);
}
