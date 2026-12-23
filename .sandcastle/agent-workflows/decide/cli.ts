// `node cli.ts <question> < facts.json` prints the answer as JSON. The module
// imports only Node's own modules, so the survey job and the push action
// install no packages.
import { readFileSync } from "node:fs";
import { pushOrRefuse } from "./push.ts";
import { nextLoopStep } from "./review-loop.ts";
import { surveySpecs } from "./survey.ts";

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
  default:
    console.error(`Unknown question "${question}". Known: survey, push, loop.`);
    process.exit(2);
}
