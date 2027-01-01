// Runs agent-implement.yml's steps that differ for a spec's ticket: where it starts from, where it goes, and
// what follows. Also what every workflow's report says after its agent's own job failed, how a run on a pull request
// ends once that merged or closed, and where explore sends a ticket.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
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

test("a spec's first ticket that a person labelled before the spec's run did has the branch cut", (t) => {
  const { output, calls } = check(t, PARENT, { "git/ref/heads/main": { object: { sha: MAIN } }, ...spec({ ...asked, tip: null }) });

  assert.equal(output.base, MAIN);
  assert.deepEqual(calls, [`api --method POST repos/o/r/git/refs -f ref=refs/heads/agent/spec-100 -f sha=${MAIN} --silent`]);
});

test("a ticket whose turn it is not is declined, and its spec still goes on after", (t) => {
  const { output, calls } = check(t, PARENT, spec({ ...asked, tickets: [ticket(102), asked.tickets[0]] }));

  assert.deepEqual([output.action, output["next-spec"], calls], ["decline", "100", []]);
});

const opened = (t: Test, env: Record<string, string>) =>
  run(t, stepScript("agent-implement.yml", "Open the draft pull request"), {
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

/** What handing pull request 900 to the reviewer does, with these labels on its ticket. */
const handedOver = (t: Test, onTicket: string[], env = {}, script = stepScript("agent-implement.yml", "Hand the pull request to the reviewer"), mergeable = "MERGEABLE") =>
  run(t, script, {
    "issue view 101": { labels: onTicket.map((name) => ({ name })) },
    "pr view 900": {
      state: "OPEN", headRefOid: TIP, headRefName: "agent/issue-101-7", baseRefName: "agent/spec-100", mergeable, changedFiles: 1, labels: [],
    },
    "ci.yml/runs": { workflow_runs: [] },
    "issues/900/": [],
    "pulls/900/files": [],
  }, { env: { ISSUE_NUMBER: "101", PR_URL: "https://github.test/o/r/pull/900", ...env } });

test("a new pull request goes to review", (t) => {
  const { status, stderr, calls } = handedOver(t, ["agent:in-progress"]);

  assert.equal(status, 0, stderr);
  assert.ok(calls.includes(on("pr", 900, "agent:review")));
});

test("with needs-a-human put on its ticket during the build, it stops for a person instead, and says how to go on", (t) => {
  const { status, stderr, calls, comments, read } = handedOver(t, ["agent:in-progress", "needs-a-human"]);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [...off("pr", 900, "agent:implement", "agent:review"), on("pr", 900, "needs-a-human"), "actions: pr comment 900"]);
  assert.match(comments, /`needs-a-human` went on #101 while it was built[^]*add `agent:review`/);
  assert.match(read("output"), /^held=true$/m);
});

test("needs-a-human put on its ticket while GitHub works out whether there is a conflict stops the review again", (t) => {
  const step = stepScript("agent-implement.yml", "Hand the pull request to the reviewer");
  // The stop lands with the review's label, the last thing the hand-over does.
  const lateStop = `gh() {
    if [[ "$*" == "issue view"* ]] && grep -qs "add-label agent:review" "$RUNNER_TEMP/calls"; then echo needs-a-human; else command gh "$@"; fi
  }`;
  const { status, stderr, calls } = handedOver(t, [], {}, `${lateStop}\n${step}`);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls.slice(-4), [...off("pr", 900, "agent:implement", "agent:review"), on("pr", 900, "needs-a-human"), "actions: pr comment 900"]);
});

test("a ticket whose labels could not be read keeps its pull request from review", (t) => {
  const { status, calls } = handedOver(t, [], { FAILS: "issue view 101" });

  assert.notEqual(status, 0);
  assert.deepEqual(calls, []);
});

const report = (t: Test, env: Record<string, string>) =>
  run(t, stepScript("agent-implement.yml", "Report back on the ticket"), {}, {
    env: {
      ISSUE_NUMBER: "101", BRANCH: "b", SPEC: "100", CLAIM_RESULT: "success", IMPLEMENT_RESULT: "success", PUSH_RESULT: "success",
      PROBLEM: "", DECISION: "push", REASON: "", PR_URL: "", HELD: "", ...env,
    },
  });

test("a build whose pull request was held says so on the ticket and leaves its stop on", (t) => {
  const { calls, comments } = report(t, { PR_URL: "https://github.test/o/r/pull/900", HELD: "true" });

  assert.deepEqual(calls, ["actions: issue comment 101"]);
  assert.match(comments, /\*\*success\*\*[^]*waits for you[^]*add `agent:review`/);
});

test("a pull request that could not be handed over stops for a person, as its ticket does, so the spec goes on", (t) => {
  const url = "https://github.test/o/r/pull/900";
  const { calls, comments } = report(t, { PUSH_RESULT: "failure", PR_URL: url });

  assert.deepEqual(calls, [
    ...off("issue", 101, "agent:implement"), on("issue", 101, "needs-a-human"), "actions: issue comment 101",
    ...["--remove-label agent:implement", "--remove-label agent:review", "--add-label needs-a-human"].map((change) => `pr edit ${url} ${change}`),
    `actions: pr comment ${url}`,
  ]);
  assert.match(comments, /not handed to the reviewer/);
});

test("a ticket whose commits were refused stops for a person, with the reason and a link to the run", (t) => {
  const REASON = "The full check, `scripts/verify-branch`, did not pass for commit c0ffee0, run by the workflow: `$(touch x)`.";
  const { calls, comments } = report(t, { PUSH_RESULT: "failure", DECISION: "refuse", REASON });

  assert.deepEqual(calls, [...off("issue", 101, "agent:implement"), on("issue", 101, "needs-a-human"), "actions: issue comment 101"]);
  assert.ok(comments.includes(REASON), comments);
  assert.ok(comments.includes("[logs](https://github.test/runs/1)"), comments);
});

test("the finish job knows the spec also when the first job failed before it answered", () => {
  const workflow = readFileSync(new URL("../../.github/workflows/agent-implement.yml", import.meta.url), "utf8");

  assert.ok(workflow.includes("SPEC: ${{ needs.check.outputs.spec || needs.check.outputs.next-spec }}"));
});

test("a spec's ticket that was not built says how to put it back in line, since agent:implement alone would be declined", (t) => {
  const cancelled = (SPEC: string) => report(t, { SPEC, IMPLEMENT_RESULT: "cancelled", PUSH_RESULT: "skipped", DECISION: "" });

  assert.match(cancelled("100").comments, /take `needs-a-human` off this ticket, and put `agent:implement-spec` on #100/);
  assert.match(cancelled("").comments, /Re-add `agent:implement` to retry/);
  assert.deepEqual(cancelled("100").calls, [...off("issue", 101, "agent:implement"), on("issue", 101, "needs-a-human"), "actions: issue comment 101"]);
});

test("after the agent's own job failed, the comment says to read the log before a retry", (t) => {
  const env = {
    CLAIM_RESULT: "success", IMPLEMENT_RESULT: "failure", EXPLORE_RESULT: "failure", CREATE_TICKETS: "failure",
    PUSH_RESULT: "skipped", APPLY_RESULT: "skipped", PROBLEM: "", PROBLEMS: "", CHECK_OUTCOME: "", DECISION: "", REASON: "", PR_URL: "", HELD: "",
    FALLBACK: "", FALLBACK_BRANCH: "", BRANCH: "b", BASE_REF: "main", SPEC: "", SPEC_BRANCH: "agent/spec-100", ISSUE_NUMBER: "101", PR_NUMBER: "900",
    BATCH: "[101]", CREATED: "", PUBLISH: "skipped", SUB_ISSUE_LIMIT: "50",
  };
  for (const [workflow, step] of [
    ["agent-implement.yml", "Report back on the ticket"],
    ["agent-implement-pr.yml", "Report back on the pull request"],
    ["agent-explore.yml", "Stop for a person on failure"],
    ["agent-implement-spec.yml", "Comment what was created"],
  ]) {
    const answers = { "api graphql": {}, "issue view 101": { labels: [{ name: "agent:in-progress" }] }, "pr view 900": { labels: [] } };
    const { comments, stderr } = run(t, stepScript(workflow, step), answers, { env });

    assert.match(comments, /Read the log before a retry: the same error twice means its cause has to be fixed first\./, `${workflow}: ${stderr}`);
  }
  const explore = { "issue view 101": { labels: [{ name: "agent:in-progress" }] } };
  const cancelled = run(t, stepScript("agent-explore.yml", "Stop for a person on failure"), explore, { env: { ...env, EXPLORE_RESULT: "cancelled" } });
  assert.match(cancelled.comments, /\*\*cancelled\*\*/);
  assert.doesNotMatch(cancelled.comments, /Read the log/);
  const refused = run(t, stepScript("agent-implement-spec.yml", "Comment what was created"), { "api graphql": {} }, {
    env: { ...env, CREATE_TICKETS: "success", PUBLISH: "failure", PROBLEMS: "- No tickets." },
  });
  assert.match(refused.comments, /- No tickets\./);
  assert.doesNotMatch(refused.comments, /Read the log/);
});

test("a pull request merged or closed during the implementer's run gets no comment, no label and no review", (t) => {
  const report = (state: string) =>
    run(t, stepScript("agent-implement-pr.yml", "Report back on the pull request"), { "pr view 900": { state, labels: [] } }, {
      env: { CLAIM_RESULT: "success", IMPLEMENT_RESULT: "success", PUSH_RESULT: "failure", DECISION: "push", REASON: "", FALLBACK: "", BRANCH: "b", FALLBACK_BRANCH: "b-7", PR_NUMBER: "900" },
    });

  for (const state of ["MERGED", "CLOSED"]) {
    const { status, calls, read } = report(state);
    assert.deepEqual([status, calls, read("output")], [0, [], "stopped=true\n"], state);
  }
  assert.ok(report("OPEN").calls.includes(on("pr", 900, "needs-a-human")));
});

/** What explore's last step does with ticket 101, an easy call, with these labels on it by then. */
const explored = (t: Test, onTicket: string[], env = {}) =>
  run(t, stepScript("agent-explore.yml", "Apply the plan"), { "issue view 101": { labels: onTicket.map((name) => ({ name })) } }, {
    env,
    files: { "plan.json": { issues: [{ number: 101, tag: "easy-call", comment: "The findings." }] } },
  });

test("an easy call goes from explore to the implementer", (t) => {
  const { status, stderr, calls, comments } = explored(t, ["agent:in-progress"]);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, ["issue comment 101", "issue edit 101 --remove-label agent:in-progress --add-label agent:implement"]);
  assert.match(comments, /^The findings\.[^]*Handed to the implementer\./);
});

test("needs-a-human put on a ticket while it is explored stays, and nothing is built", (t) => {
  const { status, stderr, calls, comments } = explored(t, ["agent:in-progress", "needs-a-human"]);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, ["issue comment 101", "issue edit 101 --remove-label agent:in-progress --add-label needs-a-human"]);
  assert.match(comments, /^The findings\.[^]*`needs-a-human` went on meanwhile, so nothing was started\. To go on, label `agent:implement` yourself\./);
});

test("a ticket whose labels explore could not read is not built", (t) => {
  const { status, calls } = explored(t, [], { FAILS: "issue view" });

  assert.deepEqual([status, calls], [1, []]);
});
