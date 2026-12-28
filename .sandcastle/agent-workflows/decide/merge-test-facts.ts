// The merge decision's facts and answers, for merge.test.ts and merge-into-spec.test.ts.
import assert from "node:assert/strict";
import { mergeOrLeave, type MergeFacts } from "./merge.ts";
import { green, HEAD, passedReview, resultFacts } from "./test-facts.ts";

/** A pull request into spec #100's branch that merges itself; each test changes the one fact it is about. */
export function eligible(overrides: Partial<MergeFacts> = {}, pullRequest: Partial<MergeFacts["pullRequest"]> = {}): MergeFacts {
  return {
    ...resultFacts(
      { ci: green, comments: [passedReview(HEAD)] },
      { headRefName: "agent/issue-101-1", labels: ["points:2"], ...pullRequest },
    ),
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    mergeSwitch: "true",
    isDraft: true,
    specWork: null,
    finalPullRequest: null,
    body: "What was built.\n\n---\n\nCloses #101. Built unattended.",
    ...overrides,
  };
}

/** Why the pull request is left to a person; it fails when it would merge. */
export function leftBecause(facts: MergeFacts): string {
  const answer = mergeOrLeave(facts);
  assert.equal(answer.action, "leave");
  return answer.action === "leave" ? answer.reason : "";
}

/** The one reason a pull request that differs from eligible() in one fact is left to a person. */
export function onlyReason(facts: MergeFacts): string {
  const reason = leftBecause(facts);
  assert.equal(reason.match(/^- /gm)?.length, 1, reason);
  return reason;
}
