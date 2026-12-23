// How a workflow asks the decision module a question, with no packages
// installed: `node cli.ts <question> < facts.json` prints the answer as JSON.
import { readFileSync } from "node:fs";
import { nextSpecStep } from "./spec-step.ts";

const question = process.argv[2];
const facts = JSON.parse(readFileSync(0, "utf8"));

switch (question) {
  case "spec-step":
    console.log(JSON.stringify(nextSpecStep(facts)));
    break;
  default:
    console.error(`Unknown question "${question}". Known: spec-step.`);
    process.exit(2);
}
