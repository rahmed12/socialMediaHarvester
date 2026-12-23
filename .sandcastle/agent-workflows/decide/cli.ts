// How a workflow asks the decision module a question, with no packages
// installed: `node cli.ts <question> < facts.json` prints the answer as JSON.
import { readFileSync } from "node:fs";
import { pushOrRefuse } from "./push.ts";
import { nextSpecStep } from "./spec-step.ts";
import { surveySpecs } from "./survey.ts";

const question = process.argv[2];
const facts = JSON.parse(readFileSync(0, "utf8"));

switch (question) {
  case "spec-step":
    console.log(JSON.stringify(nextSpecStep(facts)));
    break;
  case "survey":
    console.log(JSON.stringify(surveySpecs(facts)));
    break;
  case "push":
    console.log(JSON.stringify(pushOrRefuse(facts)));
    break;
  default:
    console.error(`Unknown question "${question}". Known: spec-step, survey, push.`);
    process.exit(2);
}
