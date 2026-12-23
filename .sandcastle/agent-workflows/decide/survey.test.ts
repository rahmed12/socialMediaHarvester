import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { SUB_ISSUE_LIMIT } from "./spec-step.ts";
import { surveySpecs } from "./survey.ts";
import { spec, specFacts, ticket } from "./test-facts.ts";

const waitingForMerge = specFacts({
  tickets: [ticket(219, { state: "CLOSED" })],
  newestPullRequest: { number: 230, state: "OPEN" },
});

describe("the timer, looking at every open labelled spec", () => {
  test("a finished spec waiting for its merge does not hide another spec's next ticket", () => {
    const survey = surveySpecs([
      waitingForMerge,
      specFacts({ spec: spec(240), tickets: [ticket(241)] }),
    ]);

    assert.deepEqual(survey.work, {
      spec: 240,
      branch: "agent/spec-240",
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
    const todo =
      "The chain waits here until one of them can be built: take `needs-a-human` off a ticket to rebuild it, or settle what holds it back.";
    assert.deepEqual(survey.stops, [
      {
        spec: 206,
        reason:
          "Spec #206 has 1 open ticket and none can be built: #219 is parked with needs-a-human.",
        todo,
      },
      {
        spec: 250,
        reason:
          "Spec #250 has 1 open ticket and none can be built: #251 is labelled ready-for-human.",
        todo,
      },
    ]);
  });

  test("every spec built by hand that does not say so yet gets its notice", () => {
    const byHand = "Spec #240 carries agent:in-progress: something is working on it, such as a hand build with /implement-spec, so the factory leaves it alone.";
    const survey = surveySpecs([
      specFacts({ spec: spec(206, ["agent:in-progress"]), tickets: [ticket(219)] }),
      specFacts({
        spec: spec(240, ["agent:in-progress"]),
        tickets: [ticket(241)],
        lastBuiltByHandNoticeBody: `${byHand}\n\nIf nothing is working on it, take \`agent:in-progress\` off. <!-- factory:status --> <!-- factory:built-by-hand -->`,
      }),
    ]);

    assert.equal(survey.work, null);
    assert.deepEqual(survey.byHand, [
      {
        spec: 206,
        reason:
          "Spec #206 carries agent:in-progress: something is working on it, such as a hand build with /implement-spec, so the factory leaves it alone.",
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

  test("a ticket a lost run built is work too: it gets closed", () => {
    const survey = surveySpecs([
      waitingForMerge,
      specFacts({ spec: spec(240), tickets: [ticket(241)], ticketsOnBranch: [241] }),
    ]);

    assert.equal(survey.work?.spec, 240);
    assert.equal(survey.work?.step.action, "close");
  });

  test("a spec with no sub-issues is work too: its tickets get written", () => {
    const survey = surveySpecs([waitingForMerge, specFacts({ spec: spec(240), tickets: [] })]);

    assert.equal(survey.work?.spec, 240);
    assert.equal(survey.work?.step.action, "create-tickets");
  });
});

describe("the workflow's command", () => {
  const cli = fileURLToPath(new URL("./cli.ts", import.meta.url));
  const ask = (args: string[], input = "") =>
    execFileSync(process.execPath, [cli, ...args], { input, encoding: "utf8", stdio: "pipe" });

  test("answers the survey from facts on stdin, as JSON", () => {
    const answer = ask(["survey"], JSON.stringify([specFacts({ tickets: [ticket(219)] })]));

    assert.deepEqual(JSON.parse(answer).work, {
      spec: 206,
      branch: "agent/spec-206",
      step: { action: "build", ticket: 219, reason: "#219 is the first open ticket with no open blocker." },
    });
  });

  test("names a spec's branch, for the facts read before the survey", () => {
    assert.equal(ask(["branch", "206"]), "agent/spec-206\n");
  });

  test("refuses a branch for something that is not a spec number", () => {
    assert.throws(() => ask(["branch", "206;x"]), /needs a spec number/);
  });

  test("passes well-formed tickets, printing nothing", () => {
    const tickets = { tickets: [{ title: "T", body: "B", points: 1, blocked_by: [] }], assumptions: [] };

    assert.equal(ask(["check-tickets"], JSON.stringify(tickets)), "");
  });

  test("refuses tickets with problems, one a line, with a failing exit", () => {
    const tickets = { tickets: [{ title: "", body: "B", points: 4, blocked_by: [] }], assumptions: [] };

    assert.throws(
      () => ask(["check-tickets"], JSON.stringify(tickets)),
      (error: { status: number; stdout: string }) =>
        error.status === 1 &&
        error.stdout === "Ticket 0 has no title.\nTicket 0 has points 4, not 1, 2, 3, 5, 8, 13.\n",
    );
  });

  test("refuses an answer that is not JSON", () => {
    assert.throws(
      () => ask(["check-tickets"], "<tickets>"),
      (error: { status: number; stdout: string }) =>
        error.status === 1 && error.stdout === "The ticket writer's answer is not a JSON object.\n",
    );
  });

  test("gives the sub-issue limit, which the workflow's queries read", () => {
    assert.equal(ask(["sub-issue-limit"]), `${SUB_ISSUE_LIMIT}\n`);
  });
});
