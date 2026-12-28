import { execFileSync } from "node:child_process";
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import { SUB_ISSUE_LIMIT } from "./spec-step.ts";
import { FIRST_TICKET, specFacts, ticket } from "./test-facts.ts";

describe("the workflow's command", () => {
  const cli = fileURLToPath(new URL("./cli.ts", import.meta.url));
  const ask = (args: string[], input = "") =>
    execFileSync(process.execPath, [cli, ...args], { input, encoding: "utf8", stdio: "pipe" });

  test("answers a spec's next step from facts on stdin, as JSON", () => {
    const answer = ask(["spec-step"], JSON.stringify(specFacts({ tickets: [ticket(FIRST_TICKET)] })));

    assert.deepEqual(JSON.parse(answer), {
      action: "build",
      ticket: FIRST_TICKET,
      reason: "#101 is the first open ticket with no open blocker or pull request.",
    });
  });

  test("names a spec's branch, for the facts read before its next step", () => {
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
