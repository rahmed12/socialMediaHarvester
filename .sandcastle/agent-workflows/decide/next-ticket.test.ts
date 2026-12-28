import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { PARKED, REVIEW } from "./factory.ts";
import { afterRunOnPullRequest, type EndedRunFacts } from "./next-ticket.ts";
import { FIRST_TICKET, SPEC } from "./test-facts.ts";

const ended = (pullRequest: Partial<EndedRunFacts["pullRequest"]>, ticket: Partial<NonNullable<EndedRunFacts["ticket"]>> = {}) =>
  afterRunOnPullRequest({
    pullRequest: { state: "MERGED", labels: [], baseRefName: "agent/spec-100", body: "Closes #101, a ticket.", createdAt: "2026-12-23T10:00:00Z", ...pullRequest },
    ticket: { number: FIRST_TICKET, state: "OPEN", lastReopenedAt: null, ...ticket },
  });

describe("a run that ended on a pull request into a spec's branch", () => {
  test("closes the ticket and starts the spec's next step once it merged", () => {
    assert.deepEqual(ended({}), { action: "start", spec: SPEC, close: FIRST_TICKET, reason: "It merged, so spec #100 goes on." });
  });

  test("starts the spec's next step when it stopped or was closed, and leaves the ticket open", () => {
    for (const pr of [{ state: "OPEN", labels: [PARKED] }, { state: "CLOSED" }] as const) {
      const answer = ended({ ...pr, labels: [PARKED] });
      assert.equal(answer.action === "start" && answer.close, null);
    }
  });

  test("closes no ticket when the description names none that could be read", () => {
    const answer = afterRunOnPullRequest({
      pullRequest: { state: "MERGED", labels: [], baseRefName: "agent/spec-100", body: "Part of #100.", createdAt: "2026-12-23T10:00:00Z" },
      ticket: null,
    });
    assert.equal(answer.action === "start" && answer.close, null);
  });

  test("starts nothing while the pull request is on its way", () => {
    assert.equal(ended({ state: "OPEN", labels: [REVIEW] }).action, "nothing");
  });

  test("starts nothing on one into the default branch", () => {
    for (const labels of [[], [PARKED]]) assert.equal(ended({ baseRefName: "main", state: "OPEN", labels }).action, "nothing");
  });

  test("leaves a ticket open that was reopened after the pull request opened: that asks for more", () => {
    const answer = ended({}, { lastReopenedAt: "2026-12-23T11:00:00Z" });
    assert.equal(answer.action === "start" && answer.close, null);
  });

  test("closes neither a closed ticket again nor the spec itself", () => {
    // As agent-fix-spec.yml words it, with the agent's own text after it.
    const fix = "Fixes #100 as a whole, not one of its tickets: CI failed on its final pull request, #900.\n\n---\n\nFixes #101's test.";
    for (const answer of [ended({}, { state: "CLOSED" }), ...["Closes #100.", fix].map((body) => ended({ body }, { number: SPEC })), ended({ body: fix })]) {
      assert.equal(answer.action === "start" && answer.close, null);
    }
  });
});
