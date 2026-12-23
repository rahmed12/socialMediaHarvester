import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { surveySpecs } from "./survey.ts";
import type { Ticket } from "./spec-step.ts";

function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], blockedBy: [], ...overrides };
}

function spec(number: number) {
  return { number, labels: ["agent:implement-spec"] };
}

describe("the timer, looking at every open labelled spec", () => {
  test("a finished spec waiting for its merge does not hide another spec's next ticket", () => {
    const survey = surveySpecs([
      {
        spec: spec(206),
        tickets: [ticket(219, { state: "CLOSED" })],
        pullRequest: { number: 230, state: "OPEN" },
      },
      { spec: spec(240), tickets: [ticket(241)] },
    ]);

    assert.deepEqual(survey.work, {
      spec: 240,
      step: {
        action: "build",
        ticket: 241,
        reason: "#241 is the first open ticket with no open blocker.",
      },
    });
    assert.deepEqual(survey.stops, []);
    assert.deepEqual(
      survey.steps.map(({ spec, step }) => [spec, step.reason]),
      [
        [206, "Every ticket of spec #206 is closed, and its pull request #230 is open."],
        [240, "#241 is the first open ticket with no open blocker."],
      ],
    );
  });

  test("every stalled spec gets its notice, and the run still builds another spec", () => {
    const survey = surveySpecs([
      { spec: spec(206), tickets: [ticket(219, { labels: ["needs-a-human"] })] },
      { spec: spec(240), tickets: [ticket(241)] },
      { spec: spec(250), tickets: [ticket(251, { labels: ["ready-for-human"] })] },
    ]);

    assert.equal(survey.work?.spec, 240);
    assert.deepEqual(survey.stops, [
      {
        spec: 206,
        reason:
          "Spec #206 has 1 open tickets and none can be built: #219 is parked with needs-a-human.",
      },
      {
        spec: 250,
        reason:
          "Spec #250 has 1 open tickets and none can be built: #251 is labelled ready-for-human.",
      },
    ]);
  });

  test("with nothing to build or open, the run has no work", () => {
    const survey = surveySpecs([
      {
        spec: spec(206),
        tickets: [ticket(219, { state: "CLOSED" })],
        pullRequest: { number: 230, state: "OPEN" },
      },
    ]);

    assert.equal(survey.work, null);
  });

  test("a spec with no sub-issues is work too: its tickets get written", () => {
    const survey = surveySpecs([
      {
        spec: spec(206),
        tickets: [ticket(219, { state: "CLOSED" })],
        pullRequest: { number: 230, state: "OPEN" },
      },
      { spec: spec(240), tickets: [] },
    ]);

    assert.equal(survey.work?.spec, 240);
    assert.equal(survey.work?.step.action, "create-tickets");
  });
});
