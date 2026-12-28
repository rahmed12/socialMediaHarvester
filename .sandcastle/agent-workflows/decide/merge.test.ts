import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { mergeOrLeave } from "./merge.ts";
import { eligible, leftBecause } from "./merge-test-facts.ts";
import { ciRun, cleanMerge, green, HEAD, markedReady, passedReview, REVIEWED } from "./test-facts.ts";

describe("a pull request whose review and CI have not both passed for the head", () => {
  test("a person's pull request never merges itself", () => {
    const answer = mergeOrLeave(eligible({}, { headRefName: "fix-typo" }));

    assert.deepEqual(answer, {
      action: "leave",
      reason:
        "Left to a person: review and CI have not both passed for c0ffee0. " +
        "Its branch does not start `agent/`, so it is a person's.",
      marker: `\`factory:merge leave ${HEAD}\``,
      alreadyOnRecord: false,
    });
  });

  test("a branch named agent/ in another repository never merges itself", () => {
    assert.match(
      leftBecause(eligible({}, { isCrossRepository: true })),
      /^Left to a person: .*Its branch is in another repository/,
    );
  });

  test("a passing review of an older commit leaves it", () => {
    const older = "b0b0000000000000000000000000000000000000";

    assert.equal(mergeOrLeave(eligible({ comments: [passedReview(older)] })).action, "leave");
  });

  test("CI red on the head leaves it", () => {
    assert.equal(
      mergeOrLeave(eligible({ ci: { ...green, conclusion: "failure" } })).action,
      "leave",
    );
  });

  test("CI green on an older commit leaves it", () => {
    const older = "b0b0000000000000000000000000000000000000";

    assert.equal(
      mergeOrLeave(eligible({ ci: { ...green, commit: older } })).action,
      "leave",
    );
  });
});

describe("a decision already on record", () => {
  test("leaving the same commit again is not commented twice", () => {
    const recorded = {
      body: `Left to a person: …\n\n\`factory:status\`\n\`factory:merge leave ${HEAD}\``,
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ ci: ciRun("failure"), comments: [passedReview(HEAD), recorded] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, true);
  });

  test("a refused merge of the same commit is tried again, but not commented twice", () => {
    const refused = {
      body: `GitHub refused to merge c0ffee0 …\n\n\`factory:status\`\n\`factory:merge refused ${HEAD}\``,
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ comments: [passedReview(HEAD), refused] }));

    assert.equal(answer.action, "merge");
    assert.equal(answer.action === "merge" && answer.refused.alreadyOnRecord, true);
  });

  test("a head marked ready already, whose merge GitHub refused, is tried again, as the hourly run asks", () => {
    const refused = {
      body: `GitHub refused to merge c0ffee0 …\n\n\`factory:status\`\n\`factory:merge refused ${HEAD}\``,
      at: "2026-12-23T11:51:00Z",
    };
    const answer = mergeOrLeave(eligible({ isDraft: false, comments: [passedReview(HEAD), markedReady(HEAD), refused] }));

    assert.equal(answer.action, "merge");
    assert.equal(answer.action === "merge" && answer.refused.alreadyOnRecord, true);
  });

  test("a decision on an older commit is not this one's", () => {
    const recorded = {
      body: "Left to a person: …\n\n\`factory:status\`\n\`factory:merge leave b0b0000000000000000000000000000000000000\`",
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ ci: ciRun("failure"), comments: [passedReview(HEAD), recorded] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, false);
  });

  test("a draft a person made is left, and said once per commit", () => {
    const recorded = {
      body: `Left to a person: … a draft …\n\n\`factory:status\`\n\`factory:merge leave ${HEAD}\``,
      at: "2026-12-23T11:55:00Z",
    };
    const answer = mergeOrLeave(eligible({ isDraft: true, comments: [passedReview(HEAD), markedReady(HEAD), recorded] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, true);
  });

  test("a marker quoted inside a comment is not on record", () => {
    const quoted = {
      body: `A person quotes \`factory:merge leave ${HEAD}\` here.`,
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ ci: ciRun("failure"), comments: [passedReview(HEAD), quoted] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, false);
  });
});
