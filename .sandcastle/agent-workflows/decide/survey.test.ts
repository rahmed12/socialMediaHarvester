import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { surveySpecs } from "./survey.ts";
import { spec, specFacts, ticket } from "./test-facts.ts";

const waitingForMerge = specFacts({
  tickets: [ticket(219, { state: "CLOSED" })],
  pullRequest: { number: 230, state: "OPEN" },
});

describe("the timer, looking at every open labelled spec", () => {
  test("a finished spec waiting for its merge does not hide another spec's next ticket", () => {
    const survey = surveySpecs([
      waitingForMerge,
      specFacts({ spec: spec(240), tickets: [ticket(241)] }),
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
      specFacts({ tickets: [ticket(219, { labels: ["needs-a-human"] })] }),
      specFacts({ spec: spec(240), tickets: [ticket(241)] }),
      specFacts({ spec: spec(250), tickets: [ticket(251, { labels: ["ready-for-human"] })] }),
    ]);

    assert.equal(survey.work?.spec, 240);
    assert.deepEqual(survey.stops, [
      {
        spec: 206,
        reason:
          "Spec #206 has 1 open ticket and none can be built: #219 is parked with needs-a-human.",
      },
      {
        spec: 250,
        reason:
          "Spec #250 has 1 open ticket and none can be built: #251 is labelled ready-for-human.",
      },
    ]);
  });

  test("every spec built by hand that does not say so yet gets its notice", () => {
    const byHand = "Spec #240 carries agent:in-progress: it is being built by hand with /implement-spec, so the factory leaves it alone.";
    const survey = surveySpecs([
      specFacts({ spec: spec(206, ["agent:in-progress"]), tickets: [ticket(219)] }),
      specFacts({
        spec: spec(240, ["agent:in-progress"]),
        tickets: [ticket(241)],
        builtByHandNotice: `${byHand}\n\nIf nobody is building it, take \`agent:in-progress\` off. <!-- factory:status --> <!-- factory:built-by-hand -->`,
      }),
    ]);

    assert.equal(survey.work, null);
    assert.deepEqual(survey.byHand, [
      {
        spec: 206,
        reason:
          "Spec #206 carries agent:in-progress: it is being built by hand with /implement-spec, so the factory leaves it alone.",
      },
    ]);
    assert.deepEqual(survey.steps[1]?.step, {
      action: "nothing",
      reason: `${byHand} The spec already says so.`,
    });
  });

  test("with nothing to build or open, the run has no work", () => {
    const survey = surveySpecs([waitingForMerge]);

    assert.equal(survey.work, null);
  });

  test("a spec with no sub-issues is work too: its tickets get written", () => {
    const survey = surveySpecs([waitingForMerge, specFacts({ spec: spec(240), tickets: [] })]);

    assert.equal(survey.work?.spec, 240);
    assert.equal(survey.work?.step.action, "create-tickets");
  });
});

test("the workflow's command answers the survey from facts on stdin, as JSON", () => {
  const cli = fileURLToPath(new URL("./cli.ts", import.meta.url));
  const answer = execFileSync(process.execPath, [cli, "survey"], {
    input: JSON.stringify([specFacts({ tickets: [ticket(219)] })]),
    encoding: "utf8",
  });

  assert.deepEqual(JSON.parse(answer).work, {
    spec: 206,
    step: { action: "build", ticket: 219, reason: "#219 is the first open ticket with no open blocker." },
  });
});
