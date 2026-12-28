// Runs agent-implement.yml's steps that differ for a spec's ticket: where it starts from, where it goes, and what follows.
import { test } from "node:test";
import assert from "node:assert/strict";
import { AT, labelled, labels, MAIN, off, on, run, spec, type Test, ticket, TIP } from "./spec-github.ts";
import { stepScript } from "./workflow-step.ts";

/** What `agent:implement` on ticket 101, whose parent GitHub answers so, comes to. */
function check(t: Test, parent: object | null, github = {}) {
  const checked = run(t, stepScript("agent-implement.yml", "Decide whether the label starts the implementer"), { "parent {": { data: { repository: { issue: { parent } } } }, ...github }, {
    env: { ISSUE_NUMBER: "101" },
    files: { "history.json": { labels: ["agent:implement"], labelsAdded: [{ label: "agent:implement", at: AT }], comments: [] } },
  });
  assert.equal(checked.status, 0, checked.stderr);
  const output = Object.fromEntries(checked.read("output").split("\n").filter(Boolean).map((line) => line.split(/=(.*)/).slice(0, 2)));
  return { output, calls: checked.calls };
}
const asked = { tickets: [ticket(101, { labels: labels("agent:implement"), labelings: labelled("agent:implement") }), ticket(102)] };
const PARENT = { number: 100, state: "OPEN", labels: labels("agent:implement-spec") };

test("a single ticket is built from the event's commit into the default branch", (t) => {
  assert.deepEqual(check(t, null).output, { action: "start", spec: "", "base-ref": "main", base: MAIN, "next-spec": "" });
});

test("a spec's next ticket is built from the latest commit of the spec's branch, and into it", (t) => {
  assert.deepEqual(check(t, PARENT, spec(asked)).output, { action: "start", spec: "100", "base-ref": "agent/spec-100", base: TIP, "next-spec": "100" });
});

test("a spec's first ticket has the branch cut from the event's commit", (t) => {
  const { output, calls } = check(t, PARENT, spec({ ...asked, tip: null }));

  assert.equal(output.base, MAIN);
  assert.deepEqual(calls, [`api --method POST repos/o/r/git/refs -f ref=refs/heads/agent/spec-100 -f sha=${MAIN} --silent`]);
});

test("a ticket whose turn it is not is declined, and its spec still goes on after", (t) => {
  const { output, calls } = check(t, PARENT, spec({ ...asked, tickets: [ticket(102), asked.tickets[0]] }));

  assert.deepEqual([output.action, output["next-spec"], calls], ["decline", "100", []]);
});

const opened = (t: Test, env: Record<string, string>) =>
  run(t, stepScript("agent-implement.yml", "Open the draft pull request").replaceAll("/tmp/", "$RUNNER_TEMP/"), {
    "issue view 101 --json title": { title: "Fix $(touch x)" },
    "issue view 101 --json labels": { labels: [{ name: "points:2" }] },
  }, { env: { ISSUE_NUMBER: "101", BRANCH: "agent/issue-101-7", ...env }, files: { "pr-body.md": "Fixes #100" } });

test("a pull request goes into the branch its ticket started from, and names its ticket before the agent's words", (t) => {
  const intoSpec = opened(t, { SPEC: "100", BASE_REF: "agent/spec-100" });

  assert.equal(intoSpec.status, 0, intoSpec.stderr);
  assert.deepEqual(intoSpec.calls, ["pr create --draft --base agent/spec-100 --head agent/issue-101-7 --title Fix $(touch x)"]);
  assert.match(intoSpec.comments, /^Closes #101, a ticket of spec #100\.[^]*Fixes #100/);
  assert.match(opened(t, { SPEC: "", BASE_REF: "main" }).comments, /^Closes #101\. [^]*Fixes #100/);
});

test("a spec's ticket that was not built says how to put it back in line, since agent:implement alone would be declined", (t) => {
  const report = (SPEC: string) =>
    run(t, stepScript("agent-implement.yml", "Report back on the ticket").replaceAll("/tmp/", "$RUNNER_TEMP/"), {}, {
      env: { ISSUE_NUMBER: "101", BRANCH: "b", SPEC, CLAIM_RESULT: "success", IMPLEMENT_RESULT: "cancelled", PUSH_RESULT: "skipped", PROBLEM: "", DECISION: "", REASON: "", PR_URL: "" },
    });

  assert.match(report("100").comments, /take `needs-a-human` off this ticket, and put `agent:implement-spec` on #100/);
  assert.match(report("").comments, /Re-add `agent:implement` to retry/);
  assert.deepEqual(report("100").calls, [...off("issue", 101, "agent:implement"), on("issue", 101, "needs-a-human"), "issue comment 101"]);
});
