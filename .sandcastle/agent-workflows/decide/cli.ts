// `node cli.ts <question> < facts.json` prints the answer as JSON. The module
// imports only Node's own modules, so the survey job and the push action
// install no packages.
import { readFileSync } from "node:fs";
import { mergeOrLeave } from "./merge.ts";
import { pushOrRefuse } from "./push.ts";
import { afterResults, whyLeftAlone } from "./results.ts";
import { afterReviewRun } from "./review-run.ts";
import { surveySpecs } from "./survey.ts";
import { afterUpdate, checkConflicts, mayUpdate } from "./update-branch.ts";

// The facts are whatever the workflow wrote, so each question takes them as its own.
const QUESTIONS: Record<string, (facts: any) => unknown> = {
  survey: surveySpecs,
  push: pushOrRefuse,
  results: afterResults,
  merge: mergeOrLeave,
  "left-alone": (pullRequest) => ({ reason: whyLeftAlone(pullRequest) }),
  "review-run": afterReviewRun,
  conflicts: checkConflicts,
  "update-branch": mayUpdate,
  "after-update": afterUpdate,
};

const question = process.argv[2];
const answer = QUESTIONS[question];
if (!answer) {
  console.error(`Unknown question "${question}". Known: ${Object.keys(QUESTIONS).join(", ")}.`);
  process.exit(2);
}
console.log(JSON.stringify(answer(JSON.parse(readFileSync(0, "utf8")))));
