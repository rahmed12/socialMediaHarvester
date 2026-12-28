import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { SUB_ISSUE_LIMIT } from "./spec-step.ts";
import { ticketProblems, TITLE_MAX_LENGTH } from "./tickets.ts";

const ticket = (overrides: Record<string, unknown> = {}) => ({
  title: "Show the harvest's last run",
  body: "## What to build\n\nThe last run's time on the dashboard.",
  points: 2,
  blocked_by: [],
  ...overrides,
});
const answer = (overrides: Record<string, unknown> = {}) => ({
  tickets: [ticket(), ticket({ blocked_by: [0] })],
  assumptions: ["The time is shown in the browser's zone: no setting asks otherwise."],
  ...overrides,
});

describe("the ticket writer's answer", () => {
  test("well formed, has no problems", () => {
    assert.deepEqual(ticketProblems(answer()), []);
  });

  test("with no assumptions made, has no problems", () => {
    assert.deepEqual(ticketProblems(answer({ assumptions: [] })), []);
  });

  test("that is not an object is refused", () => {
    assert.deepEqual(ticketProblems([answer()]), ["The ticket writer's answer is not a JSON object."]);
  });

  test("with no tickets is refused", () => {
    assert.deepEqual(ticketProblems(answer({ tickets: [] })), ["The ticket writer returned no tickets."]);
    assert.deepEqual(ticketProblems(answer({ tickets: "none" })), ["The ticket writer returned no tickets."]);
  });

  test("with more tickets than the factory reads is refused", () => {
    const tickets = Array.from({ length: SUB_ISSUE_LIMIT + 1 }, () => ticket());

    assert.deepEqual(ticketProblems(answer({ tickets })), [
      `The ticket writer returned ${SUB_ISSUE_LIMIT + 1} tickets; the factory reads at most ${SUB_ISSUE_LIMIT}.`,
    ]);
  });

  test("with as many tickets as the factory reads has no problems", () => {
    const tickets = Array.from({ length: SUB_ISSUE_LIMIT }, () => ticket());

    assert.deepEqual(ticketProblems(answer({ tickets })), []);
  });

  test("with no list of assumptions is refused", () => {
    assert.deepEqual(ticketProblems(answer({ assumptions: undefined })), [
      "The ticket writer returned no list of assumptions.",
    ]);
  });

  test("with a blank assumption is refused", () => {
    assert.deepEqual(ticketProblems(answer({ assumptions: ["One.", " \n"] })), ["An assumption is blank."]);
  });
});

describe("one ticket", () => {
  const problemsOf = (overrides: Record<string, unknown>) =>
    ticketProblems(answer({ tickets: [ticket(), ticket(overrides)] }));

  test("with a blank or missing title is refused", () => {
    assert.deepEqual(problemsOf({ title: "  " }), ["Ticket 1 has no title."]);
    assert.deepEqual(problemsOf({ title: undefined }), ["Ticket 1 has no title."]);
  });

  test("with a title past the limit is refused, and one at it is not", () => {
    assert.deepEqual(problemsOf({ title: "x".repeat(TITLE_MAX_LENGTH + 1) }), [
      `Ticket 1 has a title longer than ${TITLE_MAX_LENGTH} characters.`,
    ]);
    assert.deepEqual(problemsOf({ title: "x".repeat(TITLE_MAX_LENGTH) }), []);
  });

  test("with a blank or missing body is refused", () => {
    assert.deepEqual(problemsOf({ body: "\n" }), ["Ticket 1 has no body."]);
    assert.deepEqual(problemsOf({ body: 7 }), ["Ticket 1 has no body."]);
  });

  test("with points off the scale is refused", () => {
    assert.deepEqual(problemsOf({ points: 4 }), ["Ticket 1 has points 4, not 1, 2, 3, 5, 8, 13."]);
    assert.deepEqual(problemsOf({ points: "2" }), ['Ticket 1 has points "2", not 1, 2, 3, 5, 8, 13.']);
  });

  test("with no blocked_by list is refused", () => {
    assert.deepEqual(problemsOf({ blocked_by: 0 }), ["Ticket 1 has no blocked_by list."]);
  });

  test("blocked by itself, a later ticket, or no ticket at all is refused", () => {
    assert.deepEqual(problemsOf({ blocked_by: [1, 2, -1, 0.5, "0"] }), [
      "Ticket 1 is blocked by 1, which is not an earlier ticket.",
      "Ticket 1 is blocked by 2, which is not an earlier ticket.",
      "Ticket 1 is blocked by -1, which is not an earlier ticket.",
      "Ticket 1 is blocked by 0.5, which is not an earlier ticket.",
      'Ticket 1 is blocked by "0", which is not an earlier ticket.',
    ]);
  });

  test("that is not an object has every field refused", () => {
    assert.deepEqual(ticketProblems(answer({ tickets: [null] })), [
      "Ticket 0 has no title.",
      "Ticket 0 has no body.",
      "Ticket 0 has points undefined, not 1, 2, 3, 5, 8, 13.",
      "Ticket 0 has no blocked_by list.",
    ]);
  });
});
