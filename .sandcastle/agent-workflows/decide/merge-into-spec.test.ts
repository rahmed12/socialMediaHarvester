import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, PARKED, REVIEW } from "./factory.ts";
import { mergeOrLeave, type MergeFacts } from "./merge.ts";
import { eligible, leftBecause, onlyReason } from "./merge-test-facts.ts";
import { WAIT_LIMIT } from "./results.ts";
import { after, green, HEAD, markedReady, NOW, passedReview, REVIEWED } from "./test-facts.ts";

/** eligible(), but into spec #100's branch. */
const intoSpec = (overrides: Partial<MergeFacts> = {}, pullRequest: Partial<MergeFacts["pullRequest"]> = {}) =>
  eligible(overrides, { baseRefName: "agent/spec-100", ...pullRequest });

describe("a small pull request into a spec's branch", () => {
  test("merges there on a passing review and a green CI for the head, then closes its ticket and goes on with the spec", () => {
    assert.deepEqual(mergeOrLeave(intoSpec()), {
      action: "merge",
      commit: HEAD,
      merged: {
        reason:
          "This pull request merged itself into spec #100's branch, `agent/spec-100`: the review passed and CI is " +
          "green, both for c0ffee0.",
        marker: `\`factory:merge merge ${HEAD}\``,
        alreadyOnRecord: false,
      },
      refused: {
        reason:
          "GitHub refused to merge c0ffee0, which passed everything that lets a pull request merge itself; the logs " +
          "say why. A new head gets its own CI and review, which decide again; otherwise a person merges it.",
        marker: `\`factory:merge refused ${HEAD}\``,
        alreadyOnRecord: false,
      },
      intoSpec: { spec: 100, ticket: 101 },
    });
  });

  test("merges whatever its points, risk, door, files and the switch", () => {
    const cases: MergeFacts[] = [
      intoSpec({}, { labels: [] }),
      intoSpec({}, { labels: ["points:13"] }),
      intoSpec({ comments: [passedReview(HEAD, "high", "one-way")] }),
      intoSpec({ comments: [passedReview(HEAD, "none", "none")] }),
      intoSpec({ files: [{ path: "pom.xml", previousPath: null }] }),
      intoSpec({ changedFiles: 5000 }),
      intoSpec({ mergeSwitch: "" }),
    ];

    for (const facts of cases) assert.equal(mergeOrLeave(facts).action, "merge");
  });

  test("waits without a passing review, or a green CI, for the head", () => {
    const cases: MergeFacts[] = [
      intoSpec({ comments: [] }),
      intoSpec({ comments: [passedReview(REVIEWED)] }),
      intoSpec({ ci: null }),
      intoSpec({ ci: { ...green, conclusion: null } }),
      intoSpec({ ci: { ...green, conclusion: "failure" } }),
      intoSpec({ ci: { ...green, commit: REVIEWED } }),
    ];

    for (const facts of cases) assert.match(leftBecause(facts), /^Left to a person: review and CI have not both passed for c0ffee0\./);
  });

  test("that a person made a draft after it went ready is left to them", () => {
    assert.match(
      onlyReason(intoSpec({ isDraft: true, comments: [passedReview(HEAD), markedReady(HEAD)] })),
      /- it is a draft: a person made it one after the factory marked it ready\.$/,
    );
  });

  test("that names no ticket merges, and closes none", () => {
    const answer = mergeOrLeave(intoSpec({ body: "Part of #100. Repairs what #101 and #102 break together." }));

    assert.deepEqual(answer.action === "merge" && answer.intoSpec, { spec: 100, ticket: null });
  });

  test("that names the spec closes no ticket: the final pull request closes the spec", () => {
    const answer = mergeOrLeave(intoSpec({ body: "Closes #100." }));

    assert.deepEqual(answer.action === "merge" && answer.intoSpec, { spec: 100, ticket: null });
  });

  test("into a branch that only starts like a spec's keeps the rules for main", () => {
    for (const baseRefName of ["agent/spec-100-12345", "agent/spec-", "spec-100"]) {
      assert.match(onlyReason(intoSpec({ mergeSwitch: "" }, { baseRefName })), /the switch .* is off/);
    }
  });
});

describe("a small pull request while an agent works on the spec's final one, whose branch it would move", () => {
  const JUST_NOW = "2026-12-23T11:50:00Z";
  /** With these labels put on final pull request #900 at the given times, and `on` still there. */
  const whileFinalHas = (on: string[], added: Record<string, string>) =>
    mergeOrLeave(
      intoSpec({
        finalPullRequest: { number: 900, labels: on, labelsAdded: Object.entries(added).map(([label, at]) => ({ label, at })) },
      }),
    );

  test("waits, without a comment, since the agent's push would be rejected", () => {
    assert.deepEqual(whileFinalHas([IN_PROGRESS], { [IN_PROGRESS]: JUST_NOW }), {
      action: "hold",
      reason:
        "Not merged yet: an agent is on spec #100's final pull request, #900 (`agent:in-progress`), and its push would be " +
        "rejected if this moved the spec's branch. The hourly run asks again.",
    });
  });

  test("waits for a run that is about to start, which has the branch's head from when its label went on", () => {
    for (const label of [REVIEW, IMPLEMENT]) {
      assert.equal(whileFinalHas([label], { [label]: JUST_NOW }).action, "hold");
    }
  });

  test("merges once the agent is off it, however its run ended", () => {
    assert.equal(whileFinalHas([], { [IN_PROGRESS]: JUST_NOW }).action, "merge");
    assert.equal(whileFinalHas([PARKED], { [IN_PROGRESS]: JUST_NOW, [PARKED]: JUST_NOW }).action, "merge");
  });

  test("merges once the label is older than any run lasts, since that run was lost", () => {
    assert.equal(whileFinalHas([IN_PROGRESS], { [IN_PROGRESS]: after(NOW, -WAIT_LIMIT - 60_000) }).action, "merge");
  });

  test("merges past a review's label whose run never started", () => {
    const added = { [REVIEW]: "2026-12-23T11:00:00Z", [IN_PROGRESS]: "2026-12-23T11:30:00Z" };

    assert.equal(whileFinalHas([REVIEW], added).action, "merge");
  });
});
