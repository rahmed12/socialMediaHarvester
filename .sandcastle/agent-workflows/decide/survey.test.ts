import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { IN_PROGRESS, PARKED } from "./factory.ts";
import { FOR_A_PERSON, SUB_ISSUE_LIMIT } from "./spec-step.ts";
import { surveySpecs } from "./survey.ts";
import { FIRST_TICKET, PULL_REQUEST, pullRequestFor, SPEC, spec, specFacts, ticket } from "./test-facts.ts";

const OTHER_SPEC = 200;
const OTHER_SPECS_TICKET = 201;
const THIRD_SPEC = 300;
const THIRD_SPECS_TICKET = 301;

const waitingForMerge = specFacts({
  tickets: [ticket(FIRST_TICKET, { state: "CLOSED" })],
  newestPullRequest: { number: PULL_REQUEST, state: "OPEN" },
});

describe("the timer, looking at every open labelled spec", () => {
  test("a finished spec waiting for its merge does not hide another spec's next ticket", () => {
    const survey = surveySpecs([
      waitingForMerge,
      specFacts({ spec: spec(OTHER_SPEC), tickets: [ticket(OTHER_SPECS_TICKET)] }),
    ]);

    assert.deepEqual(survey.work, {
      spec: OTHER_SPEC,
      branch: "agent/spec-200",
      step: {
        action: "build",
        ticket: OTHER_SPECS_TICKET,
        reason: "#201 is the first open ticket with no open blocker or pull request.",
      },
    });
    assert.deepEqual(survey.stops, []);
    assert.deepEqual(
      survey.steps.map(({ spec, step }) => [spec, step.reason]),
      [
        [SPEC, "Every ticket of spec #100 is closed, and its pull request #900 is open."],
        [OTHER_SPEC, "#201 is the first open ticket with no open blocker or pull request."],
      ],
    );
  });

  test("every stalled spec gets its notice, and the run still builds another spec", () => {
    const survey = surveySpecs([
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] })] }),
      specFacts({ spec: spec(OTHER_SPEC), tickets: [ticket(OTHER_SPECS_TICKET)] }),
      specFacts({ spec: spec(THIRD_SPEC), tickets: [ticket(THIRD_SPECS_TICKET, { labels: [FOR_A_PERSON] })] }),
    ]);

    assert.equal(survey.work?.spec, OTHER_SPEC);
    const todo =
      "The chain waits here until one of them can be built: take `needs-a-human` off a ticket to rebuild it, or off its open pull request to go on with that, or settle what holds it back.";
    assert.deepEqual(survey.stops, [
      {
        spec: SPEC,
        reason:
          "Spec #100 has 1 open ticket and none can be built: #101 is parked with needs-a-human.",
        todo,
      },
      {
        spec: THIRD_SPEC,
        reason:
          "Spec #300 has 1 open ticket and none can be built: #301 is labelled ready-for-human.",
        todo,
      },
    ]);
  });

  test("every spec built by hand that does not say so yet gets its notice", () => {
    const byHand = "Spec #200 carries agent:in-progress: something is working on it, such as a hand build with /implement-spec, so the factory leaves it alone.";
    const survey = surveySpecs([
      specFacts({ spec: spec(SPEC, [IN_PROGRESS]), tickets: [ticket(FIRST_TICKET)] }),
      specFacts({
        spec: spec(OTHER_SPEC, [IN_PROGRESS]),
        tickets: [ticket(OTHER_SPECS_TICKET)],
        lastBuiltByHandNoticeBody: `${byHand}\n\nIf nothing is working on it, take \`agent:in-progress\` off.\n\n\`factory:status\`\n\`factory:built-by-hand\``,
      }),
    ]);

    assert.equal(survey.work, null);
    assert.deepEqual(survey.byHand, [
      {
        spec: SPEC,
        reason:
          "Spec #100 carries agent:in-progress: something is working on it, such as a hand build with /implement-spec, so the factory leaves it alone.",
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

  test("a ticket a lost run left open after its merge is work too: it gets closed", () => {
    const survey = surveySpecs([
      waitingForMerge,
      specFacts({
        spec: spec(OTHER_SPEC),
        tickets: [ticket(OTHER_SPECS_TICKET)],
        pullRequestsIntoBranch: [pullRequestFor(OTHER_SPECS_TICKET, { state: "MERGED" })],
      }),
    ]);

    assert.equal(survey.work?.spec, OTHER_SPEC);
    assert.equal(survey.work?.step.action, "close");
  });

  test("a ticket whose pull request stopped is work too: it gets parked", () => {
    const survey = surveySpecs([
      specFacts({
        tickets: [ticket(FIRST_TICKET)],
        pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { labels: [PARKED] })],
      }),
    ]);

    assert.equal(survey.work?.step.action, "park");
  });

  test("a spec with no sub-issues is work too: its tickets get written", () => {
    const survey = surveySpecs([waitingForMerge, specFacts({ spec: spec(OTHER_SPEC), tickets: [] })]);

    assert.equal(survey.work?.spec, OTHER_SPEC);
    assert.equal(survey.work?.step.action, "create-tickets");
  });
});

describe("the workflow's command", () => {
  const cli = fileURLToPath(new URL("./cli.ts", import.meta.url));
  const ask = (args: string[], input = "") =>
    execFileSync(process.execPath, [cli, ...args], { input, encoding: "utf8", stdio: "pipe" });

  test("answers the survey from facts on stdin, as JSON", () => {
    const answer = ask(["survey"], JSON.stringify([specFacts({ tickets: [ticket(FIRST_TICKET)] })]));

    assert.deepEqual(JSON.parse(answer).work, {
      spec: SPEC,
      branch: "agent/spec-100",
      step: { action: "build", ticket: FIRST_TICKET, reason: "#101 is the first open ticket with no open blocker or pull request." },
    });
  });

  test("names a spec's branch, for the facts read before the survey", () => {
    assert.equal(ask(["branch", "100"]), "agent/spec-100\n");
  });

  test("names the spec of a final pull request's branch, and nothing for any other", () => {
    assert.equal(ask(["spec-of-branch", "agent/spec-100"]), "100\n");
    assert.equal(ask(["spec-of-branch", "agent/issue-101-1"]), "\n");
  });

  test("refuses a branch for something that is not a spec number", () => {
    assert.throws(() => ask(["branch", "100;x"]), /needs a spec number/);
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
