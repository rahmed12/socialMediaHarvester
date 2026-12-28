// Runs the steps that take a spec's final pull request, 950, from open to merged, left to the maintainer or stopped: the
// spec workflow's own job, and what the merge step reads of the spec.
import { test } from "node:test";
import assert from "node:assert/strict";
import { AT, labels, LATER, off, on, pullRequest, run, spec, type Test, ticket, TIP } from "./spec-github.ts";
import { stepScript } from "./workflow-step.ts";

const SQUASH = "5a5a000000000000000000000000000000000000";
const LABEL_OFF = off("issue", 100, "agent:implement-spec");
const NEXT = "workflow run agent-implement-spec.yml --ref main -f spec_issue=100";
const event = (name: string, login = "someone") => ({ event: "labeled", label: { name }, created_at: AT, actor: { login } });

/** What GitHub says once spec 100's one ticket, of a point, was built, reviewed and merged by the factory, and CI passed on the whole. */
const github = ({ points = "points:1", state = "CLOSED", ci = "success", on = [] as string[], mergedBy = "github-actions[bot]" } = {}) => ({
  "pr view 950": {
    state: "OPEN", isDraft: true, headRefOid: TIP, headRefName: "agent/spec-100", baseRefName: "main", isCrossRepository: false,
    mergeable: "MERGEABLE", changedFiles: 1, labels: on.map((name) => ({ name })), body: "Closes #100.",
  },
  "ci.yml/runs": { workflow_runs: [{ id: 7, head_sha: TIP, status: "completed", conclusion: ci, created_at: AT, run_started_at: AT, html_url: "https://github.test/runs/7" }] },
  "issues/950/events": [],
  "issues/900/events": [event("agent:review"), event("agent:merge", mergedBy)],
  "pulls/950/files": [{ filename: "App.java" }],
  "pulls/950/commits": [{ sha: SQUASH }],
  "pulls/950": { changed_files: 1, commits: 1 },
  "pulls/900": { number: 900, merge_commit_sha: SQUASH },
  ...spec({ final: "OPEN", tickets: [ticket(101, { state, labels: labels(points) })], into: [pullRequest({ state: "MERGED", closedAt: LATER })] }),
});

/** The job's wait and what it then does, with nothing but GitHub's answers handed from one to the other. */
const finish = (t: Test, answers: Record<string, unknown>, env = {}) =>
  run(
    t,
    // What GitHub does not answer is asked again after half a minute.
    `sleep() { :; }; export -f sleep
    (${stepScript("agent-implement-spec.yml", "Wait for CI on its newest commit, then decide whether it merges itself")})
    [ $? -eq 0 ] || exit 9
    ${stepScript("agent-implement-spec.yml", "Mark it ready, stop it, or let the spec go on")}`,
    answers,
    { env: { PR_NUMBER: "950", LABEL_TOKEN: "github-token", SMALL_SAFE_MERGE_SWITCH: "", ...env } },
  );
const MERGES = [
  "github-token: api --method POST repos/o/r/issues/950/labels -f labels[]=agent:merge --silent",
  `workflow run agent-merge.yml --ref main -f pr=950 -f commit=${TIP}`,
];

test("an easy spec's goes ready and gets its merge asked for at the commit CI passed on, then the spec's label comes off", (t) => {
  const { status, stderr, calls, comments } = finish(t, github());

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, ["pr ready 950", "pr comment 950", ...MERGES, ...LABEL_OFF]);
  assert.match(comments, /passed on c0ffee0[^]*`agent:merge` goes on and merges it/);
});

test("any other spec's goes ready and is left to the maintainer, with why", (t) => {
  for (const [facts, env, why] of [
    [github({ points: "points:3" }), {}, /#101: it is 3 points/],
    [github({ mergedBy: "someone" }), {}, /without the factory's review of a small pull request: 5a5a000/],
    [github(), { SMALL_SAFE_MERGE_SWITCH: "false" }, /switched off/],
  ] as const) {
    const { calls, comments } = finish(t, facts, env);

    assert.deepEqual(calls, ["pr ready 950", "pr comment 950", ...LABEL_OFF]);
    assert.match(comments, why);
  }
});

test("failed CI stops it with the log, and it stays a draft", (t) => {
  const { status, stderr, calls, comments } = finish(t, { "run view 7 --log-failed": "build\tTest\tThe test failed.", ...github({ ci: "failure" }) });

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [...off("pr", 950, "agent:implement", "agent:review"), on("pr", 950, "needs-a-human"), "pr comment 950", ...LABEL_OFF]);
  assert.match(comments, /No agent fixes that here[^]*The test failed\./);
});

test("a ticket that opened meanwhile sends the spec on with its label, and nothing is said or marked", (t) => {
  assert.deepEqual(finish(t, github({ state: "OPEN" })).calls, [NEXT]);
});

test("one the maintainer added agent:merge to is left to that, and the factory has finished", (t) => {
  assert.deepEqual(finish(t, github({ on: ["agent:merge"] })).calls, LABEL_OFF);
});

test("a merge that could not be started takes agent:merge off again and fails, with the spec's label still on for another try", (t) => {
  const failed = finish(t, github(), { FAILS: "workflow run agent-merge.yml" });

  assert.notEqual(failed.status, 0);
  assert.deepEqual(failed.calls.slice(-2), [MERGES[0], ...off("pr", 950, "agent:merge")]);
});

test("facts that could not all be read decide nothing", (t) => {
  for (const FAILS of ["pulls/950", "pulls/950/files", "pulls/950/commits", "issues/900/events", "pulls/900"]) {
    const { status, calls } = finish(t, github(), { FAILS });
    assert.deepEqual([status, calls], [9, []], FAILS);
  }
});

test("before the wait it is a draft again, without the old stop, and lists each small pull request", (t) => {
  const { "pr view 950": final } = github();
  const { status, stderr, calls, comments } = run(t, stepScript("agent-implement-spec.yml", "Make it a draft with every small pull request listed"), {
    "pr view 950": { ...final, isDraft: false }, "pr list --base agent/spec-100 --state merged": [{ number: 900, title: "A" }],
  }, { env: { PR_NUMBER: "950" } });

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [...off("pr", 950, "needs-a-human"), "pr ready --undo 950", "pr edit 950"]);
  assert.match(comments, /Closes #100\.[^]*- \[ \] #900 A/);
});

test("the merge step turns the maintainer's label away while a ticket of the spec is open", (t) => {
  const merge = (state: string) =>
    run(t, stepScript("agent-merge.yml", "Wait for CI on the head, then merge exactly that commit"), {
      ...github({ state, on: ["agent:merge"] }), "issues/950/events": [event("agent:merge")], "pr merge": "merged", "pr ready": "ready",
    }, { env: { PR_NUMBER: "950", MERGE_TOKEN: "pat", APPROVED: "" } }).read("output");

  assert.match(merge("OPEN"), /^action=decline\nreason=.*Spec #100 still has open: ticket #101\./);
  assert.match(merge("CLOSED"), /^action=merge$/m);
});
