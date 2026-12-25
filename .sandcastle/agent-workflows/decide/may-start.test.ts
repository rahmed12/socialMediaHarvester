import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { mayImplementPullRequest, mayImplementTicket, mayReview } from "./may-start.ts";
import { HEAD, passedReview, resolvedMerge, REVIEWED, SPEC } from "./test-facts.ts";

const FINAL = "agent/spec-100";
/** Factory branches that are not a spec's own: a ticket's, a CI fix's, and a review's fallback from a spec's. */
const OTHERS = ["agent/issue-101-7", "agent/fix-100-7", "agent/spec-100-7", "fix-the-login"];

describe("agent:implement on a pull request", () => {
  test("is declined on a spec's final one, saying how to ask for a change", () => {
    assert.deepEqual(mayImplementPullRequest({ headRefName: FINAL }), {
      action: "decline",
      reason:
        "`agent:implement` came off and nothing was started: this pull request's branch is spec #100's own, which changes only " +
        "through small pull requests, never by a direct push.\n\n" +
        "To have something changed, comment on its ticket saying what is wrong, then reopen the ticket, or tell Claude in a " +
        "chat session. The change arrives as a small pull request of its own.",
    });
  });

  test("starts on any other", () => {
    for (const headRefName of OTHERS) assert.equal(mayImplementPullRequest({ headRefName }).action, "start", headRefName);
  });
});

describe("agent:review on a pull request", () => {
  test("is declined on a spec's final one, whose parts were each reviewed", () => {
    const answer = mayReview({ headRefName: FINAL, comments: [] });

    assert.equal(answer.action, "decline");
    assert.match(answer.reason, /^`agent:review` came off and nothing was started: .* no agent reviews the whole/);
    assert.match(answer.reason, /reopen the ticket, or tell Claude in a chat session/);
  });

  test("starts on a final one while a conflict an agent resolved waits for its review, and not once that passed", () => {
    const resolved = resolvedMerge(HEAD, REVIEWED);
    const passed = { ...passedReview(HEAD), at: "2026-12-23T11:00:00Z" };

    assert.equal(mayReview({ headRefName: FINAL, comments: [resolved] }).action, "start");
    assert.equal(mayReview({ headRefName: FINAL, comments: [resolved, passed] }).action, "decline");
  });

  test("starts on any other", () => {
    for (const headRefName of OTHERS) assert.equal(mayReview({ headRefName, comments: [] }).action, "start", headRefName);
  });
});

describe("agent:implement on a ticket", () => {
  const spec = (labels: string[], state: "OPEN" | "CLOSED" = "OPEN") => ({ parent: { number: SPEC, state, labels } });

  test("is declined while the factory builds its spec", () => {
    const answer = mayImplementTicket(spec(["points:5", "agent:implement-spec"]));

    assert.equal(answer.action, "decline");
    assert.match(answer.reason, /^`agent:implement` came off and nothing was started: the factory builds this ticket with its spec, #100/);
    assert.match(answer.reason, /then reopen the ticket, or tell Claude in a chat session/);
  });

  test("is declined while its spec is built by hand, also when the factory was asked for it too", () => {
    for (const labels of [["agent:in-progress"], ["agent:implement-spec", "agent:in-progress"]]) {
      const answer = mayImplementTicket(spec(labels));

      assert.equal(answer.action, "decline");
      assert.match(answer.reason, /#100, carries `agent:in-progress`/);
    }
  });

  test("starts on one with no spec, or whose spec carries neither label", () => {
    assert.equal(mayImplementTicket({ parent: null }).action, "start");
    assert.equal(mayImplementTicket(spec(["points:5"])).action, "start");
  });

  test("starts once the spec is closed: nothing builds its tickets any more", () => {
    assert.equal(mayImplementTicket(spec(["agent:implement-spec"], "CLOSED")).action, "start");
  });
});
