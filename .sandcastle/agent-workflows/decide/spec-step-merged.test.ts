// A spec that is still open, or open again, once its final pull request merged.
import { test } from "node:test";
import assert from "node:assert/strict";
import { nextSpecStep } from "./spec-step.ts";
import { after, FIRST_TICKET, HEAD, NOW, PULL_REQUEST, specFacts, ticket } from "./test-facts.ts";

const finished = [ticket(FIRST_TICKET, { state: "CLOSED" })];
/** The final pull request #900, merged this long before NOW from the commit HEAD. */
const mergedAgo = (ms: number) => ({ number: PULL_REQUEST, state: "MERGED", head: HEAD, mergedAt: after(NOW, -ms) }) as const;
const DAY = 24 * 60 * 60_000;

test("one whose pull request has just merged changes nothing: GitHub deletes its branch and closes it in the next seconds", () => {
  // A squash leaves the branch's own commits ahead of the default branch, for as long as the branch is there.
  for (const branch of [{ branchTip: HEAD, commitsAheadOfDefault: 4 }, { branchExists: false, branchTip: null, commitsAheadOfDefault: 0 }]) {
    assert.deepEqual(nextSpecStep(specFacts({ tickets: finished, newestPullRequest: mergedAgo(5_000), ...branch })), {
      action: "nothing",
      reason: "Every ticket of spec #100 is closed, and its pull request #900 has just merged, which closes the spec.",
    });
  }
});

test("one reopened after its pull request merged gets a second one once something new is on its branch", () => {
  for (const ms of [5_000, DAY]) {
    const step = nextSpecStep(specFacts({ tickets: finished, newestPullRequest: mergedAgo(ms), branchTip: "beef", commitsAheadOfDefault: 1 }));

    assert.deepEqual(step, { action: "open-pr", reason: "Every ticket of spec #100 is closed." });
  }
});

test("one reopened with nothing new says so on the spec and opens nothing, also when its branch was cut again or never deleted", () => {
  for (const branch of [
    { branchExists: false, branchTip: null, commitsAheadOfDefault: 0 },
    { branchTip: "beef", commitsAheadOfDefault: 0 },
    { branchTip: HEAD, commitsAheadOfDefault: 4 },
  ]) {
    assert.deepEqual(nextSpecStep(specFacts({ tickets: finished, newestPullRequest: mergedAgo(DAY), ...branch })), {
      action: "stop",
      reason: "Every ticket of spec #100 is closed, and nothing was built since its pull request #900 merged.",
      todo:
        "If nothing is left to build, close the spec. Otherwise write new tickets in it, or reopen those still to be built. " +
        "Wait a minute after reopening one, since that takes the label off.",
    });
  }
});
