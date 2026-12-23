// `node cli.ts <question> < facts.json` prints the answer as JSON. The module
// imports only Node's own modules, so the survey job and the push action
// install no packages.
import { readFileSync } from "node:fs";
import { pushOrRefuse } from "./push.ts";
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
    console.error(`Unknown question "${question}". Known: survey, push, conflicts, update-branch, after-update.`);
    process.exit(2);
}
