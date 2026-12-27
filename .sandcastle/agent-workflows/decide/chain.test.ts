import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { isSingleTickets, type SendFacts, sendToReview } from "./chain.ts";
import { MERGEABLE_LIMIT } from "./ci-wait.ts";
import { IMPLEMENT, IN_PROGRESS, PARKED, REVIEW } from "./factory.ts";
import { after, HEAD, NOW } from "./test-facts.ts";

const added = (...labels: string[]) => labels.map((label, i) => ({ label, at: after(NOW, (i - labels.length) * 60_000) }));

const send = (overrides: Partial<SendFacts> = {}, pullRequest: Partial<SendFacts["pullRequest"]> = {}) =>
  sendToReview({
    now: NOW,
    unknownSince: null,
    labelsAdded: added(REVIEW, IMPLEMENT, IN_PROGRESS),
    pullRequest: { state: "OPEN", head: HEAD, baseRefName: "main", mergeable: "MERGEABLE", labels: [IN_PROGRESS], ...pullRequest },
    ...overrides,
  });

test("a single ticket's pull request is the factory's, and neither a spec's final one nor one into a spec's branch", () => {
  const pr = { headRefName: "agent/issue-101-1", baseRefName: "main", isCrossRepository: false };

  assert.equal(isSingleTickets(pr), true);
  assert.equal(isSingleTickets({ ...pr, headRefName: "agent/spec-100-12345" }), true, "a review's fallback of a spec's");
  assert.equal(isSingleTickets({ ...pr, headRefName: "agent/spec-100" }), false);
  assert.equal(isSingleTickets({ ...pr, baseRefName: "agent/spec-100" }), false);
  assert.equal(isSingleTickets({ ...pr, headRefName: "fix-login" }), false);
  assert.equal(isSingleTickets({ ...pr, isCrossRepository: true }), false);
});

describe("sending a pull request to review", () => {
  test("says which try it starts", () => {
    assert.deepEqual(send(), { action: "send", reason: "Try 2 of 3 starts: a fresh review checks c0ffee0." });
    assert.match(send({ labelsAdded: [] }, { labels: [] }).reason, /^Try 1 of 3/);
  });

  test("the implementer's work is reviewed even past the limit, since only a person asks for it there", () => {
    const step = send({ labelsAdded: added(REVIEW, REVIEW, REVIEW, IMPLEMENT, IN_PROGRESS) });

    assert.equal(step.action, "send");
    assert.match(step.reason, /^Try 4, past the usual 3, starts/);
  });

  test("a conflict stops, since the label would start nothing", () => {
    const step = send({}, { mergeable: "CONFLICTING" });

    assert.equal(step.action, "stop");
    assert.match(step.reason, /conflicts with `main`/);
  });

  test("unknown mergeability is waited for, then stops", () => {
    assert.equal(send({ unknownSince: NOW }, { mergeable: "UNKNOWN" }).action, "wait");
    assert.equal(send({ unknownSince: after(NOW, -MERGEABLE_LIMIT - 1000) }, { mergeable: "UNKNOWN" }).action, "stop");
  });

  test("a stop, or a label whose run comes next, is left as it is", () => {
    for (const label of [PARKED, REVIEW, IMPLEMENT]) {
      assert.equal(send({ labelsAdded: added(REVIEW, IN_PROGRESS, label) }, { labels: [IN_PROGRESS, label] }).action, "nothing");
    }
  });

  test("a review's label whose own run was replaced is sent again", () => {
    assert.equal(send({ labelsAdded: added(REVIEW, IMPLEMENT, IN_PROGRESS) }, { labels: [REVIEW, IN_PROGRESS] }).action, "send");
  });

  test("a closed pull request gets none", () => {
    assert.equal(send({}, { state: "CLOSED" }).action, "nothing");
  });
});
