// Runs the steps that take a spec's final pull request, 950, from open to merged, left to the maintainer or stopped: the
// spec workflow's own job, and what the merge step reads of the spec.
import { test } from "node:test";
import assert from "node:assert/strict";
import { AT, labels, LATER, MAIN, off, on, pullRequest, run, spec, type Test, ticket, TIP } from "./spec-github.ts";
import { stepScript } from "./workflow-step.ts";

const SQUASH = "5a5a000000000000000000000000000000000000";
const LABEL_OFF = off("issue", 100, "agent:implement-spec");
const NEXT = "workflow run agent-implement-spec.yml --ref main -f spec_issue=100";
const event = (name: string, login = "someone", kind = "labeled") => ({ event: kind, label: { name }, created_at: AT, actor: { login } });
/** `agent:merge` comes off after the merge, whoever added it. */
const merged = [{ event: "merged", created_at: AT, actor: { login: "someone" } }, event("agent:merge", "someone", "unlabeled")];

/** What GitHub says once spec 100's one ticket, of a point, was built, reviewed and merged by the factory, and CI passed on the whole. */
const github = ({ points = "points:1", state = "CLOSED", ci = "success", attempt = 1, on = [] as string[], mergedBy = "github-actions[bot]" } = {}) => ({
  "pr view 950": {
    state: "OPEN", isDraft: true, headRefOid: TIP, headRefName: "agent/spec-100", baseRefName: "main", isCrossRepository: false,
    mergeable: "MERGEABLE", changedFiles: 1, labels: on.map((name) => ({ name })), body: "Closes #100.",
  },
  "ci.yml/runs": { workflow_runs: [{ id: 7, head_sha: TIP, status: "completed", conclusion: ci, created_at: AT, run_started_at: AT, run_attempt: attempt, html_url: "https://github.test/runs/7" }] },
  "issues/950/events": [],
  "issues/900/events": [event("agent:review"), event("agent:merge", mergedBy), ...merged],
  "pulls/950/files": [{ filename: "App.java" }],
  "pulls/950/commits": [{ sha: SQUASH }],
  "pulls/950": { changed_files: 1, commits: 1 },
  "pulls/900": { number: 900, merge_commit_sha: SQUASH },
  ...spec({ final: "OPEN", tickets: [ticket(101, { state, labels: labels(points) })], into: [pullRequest({ state: "MERGED", closedAt: LATER })] }),
});

/** The job's wait and what it then does, with nothing but GitHub's answers handed from one to the other. */
const finish = (t: Test, answers: Record<string, unknown>, env = {}, sleep = "sleep() { :; }") =>
  run(
    t,
    // What GitHub does not answer is asked again after half a minute.
    `${sleep}; export -f sleep
    (GH_TOKEN=actions; ${stepScript("agent-implement-spec.yml", "Wait for CI on its newest commit, then decide whether it merges itself")})
    [ $? -eq 0 ] || exit 9
    ${stepScript("agent-implement-spec.yml", "Mark it ready, stop it, or let the spec go on")}`,
    answers,
    { env: { PR_NUMBER: "950", SMALL_SAFE_MERGE_SWITCH: "", ...env } },
  );
const MERGES = [
  ...off("pr", 950, "agent:merge"),
  "actions: api --method POST repos/o/r/issues/950/labels -f labels[]=agent:merge --silent",
  `workflow run agent-merge.yml --ref main -f pr=950 -f commit=${TIP}`,
];

test("an easy spec's goes ready and gets its merge asked for at the commit CI passed on, then the spec's label comes off", (t) => {
  const { status, stderr, calls, comments } = finish(t, github());

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, ["pr ready 950", "actions: pr comment 950", ...MERGES, ...LABEL_OFF]);
  assert.match(comments, /passed on c0ffee0[^]*`agent:merge` goes on and merges it/);
});

test("any other spec's goes ready and is left to the maintainer, with why", (t) => {
  for (const [facts, env, why] of [
    [github({ points: "points:3" }), {}, /#101: it is 3 points/],
    [github({ mergedBy: "someone" }), {}, /without the factory's review of a small pull request: 5a5a000/],
    [github(), { SMALL_SAFE_MERGE_SWITCH: "false" }, /switched off/],
  ] as const) {
    const { calls, comments } = finish(t, facts, env);

    assert.deepEqual(calls, ["pr ready 950", "actions: pr comment 950", ...LABEL_OFF]);
    assert.match(comments, why);
  }
});

test("a small one merged once the factory's agent:merge had come off again is left to the maintainer: nobody reviewed what came after", (t) => {
  const calledOff = [event("agent:merge", "github-actions[bot]"), event("agent:merge", "someone", "unlabeled"), ...merged];

  assert.match(finish(t, { ...github(), "issues/900/events": calledOff }).comments, /without the factory's review of a small pull request: 5a5a000/);
});

test("failed CI stops it with the log, and it stays a draft", (t) => {
  const { status, stderr, calls, comments } = finish(t, { "run view 7 --log-failed": "build\tTest\tThe test failed.", ...github({ ci: "failure", attempt: 2 }) });

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [...off("pr", 950, "agent:implement", "agent:review"), on("pr", 950, "needs-a-human"), "actions: pr comment 950", ...LABEL_OFF]);
  assert.match(comments, /No agent fixes that here[^]*The test failed\./);
});

const RERUN = "actions: api --method POST repos/o/r/actions/runs/7/rerun-failed-jobs --silent";

test("CI's first failure is rerun and said once, though GitHub goes on showing that failure at first; the rerun that passes counts", (t) => {
  // The stand-in's answers change as time passes: the third look sees the second attempt.
  const shown = JSON.stringify(github({ attempt: 2 }));
  const { status, stderr, calls, comments } = finish(t, github({ ci: "failure" }), { SHOWN: shown }, `
    sleep() { echo . >> "$RUNNER_TEMP/slept"; [ "$(wc -l < "$RUNNER_TEMP/slept")" -lt 2 ] || printf '%s' "$SHOWN" > "$RUNNER_TEMP/answers.json"; }`);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [RERUN, "actions: pr comment 950", "pr ready 950", "actions: pr comment 950", ...MERGES, ...LABEL_OFF]);
  assert.match(comments, /^\[CI\]\(https:\/\/github\.test\/runs\/7\) failed on c0ffee0\. Its failed jobs run once more/);
});

test("a rerun that cannot be started is asked for once, and the stop says so", (t) => {
  const { status, stderr, calls, comments } = finish(
    t,
    { "run view 7 --log-failed": "build\tTest\tThe test failed.", ...github({ ci: "failure" }) },
    { FAILS: "rerun-failed-jobs" },
  );

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [...off("pr", 950, "agent:implement", "agent:review"), on("pr", 950, "needs-a-human"), "actions: pr comment 950", ...LABEL_OFF]);
  assert.match(comments, /^\[CI\].* failed on c0ffee0, and the rerun could not be started/);
});

test("a ticket that opened meanwhile sends the spec on with its label, and nothing is said or marked", (t) => {
  assert.deepEqual(finish(t, github({ state: "OPEN" })).calls, [NEXT]);
});

test("the maintainer's agent:merge changes nothing: once it was turned away, the factory asks for the merge itself", (t) => {
  // The stand-in's answers change as time passes: the third look finds the label off.
  const { status, stderr, calls } = finish(t, github({ on: ["agent:merge"] }), { SHOWN: JSON.stringify(github()) }, `
    sleep() { echo . >> "$RUNNER_TEMP/slept"; [ "$(wc -l < "$RUNNER_TEMP/slept")" -lt 2 ] || printf '%s' "$SHOWN" > "$RUNNER_TEMP/answers.json"; }`);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, ["pr ready 950", "actions: pr comment 950", ...MERGES, ...LABEL_OFF]);
});

test("a merge that could not be started takes agent:merge off again and fails, with the spec's label still on for another try", (t) => {
  const failed = finish(t, github(), { FAILS: "workflow run agent-merge.yml" });

  assert.notEqual(failed.status, 0);
  assert.deepEqual(failed.calls.slice(-3), [...MERGES.slice(0, 2), ...off("pr", 950, "agent:merge")]);
});

test("facts that could not all be read decide nothing", (t) => {
  for (const FAILS of ["pulls/950", "pulls/950/files", "pulls/950/commits", "issues/900/events", "pulls/900"]) {
    const { status, calls } = finish(t, github(), { FAILS });
    assert.deepEqual([status, calls], [9, []], FAILS);
  }
});

/** The step before the wait; `mergeRuns` are the runs of agent-merge.yml that a label on the final one started. */
const start = (t: Test, mergeRuns: string[], env = {}, earlier: object[] = [], more: Record<string, unknown> = {}) =>
  run(t, stepScript("agent-implement-spec.yml", "Make it a draft with every small pull request listed"), {
    "pr view 950": { ...github()["pr view 950"], isDraft: false }, "pr list --base agent/spec-100 --state merged": [{ number: 900, title: "A", mergedAt: LATER }],
    "pr list --head agent/spec-100 --state merged": earlier,
    "run list --workflow agent-merge.yml --branch agent/spec-100 --event pull_request": mergeRuns.map((status) => ({ status })),
    ...more,
  }, { env: { PR_NUMBER: "950", ...env } });

test("before the wait it is a draft again, without the old stop or a leftover agent:merge, and lists each small pull request", (t) => {
  const { status, stderr, calls, comments } = start(t, ["completed"]);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [...off("pr", 950, "agent:merge", "needs-a-human"), "pr ready --undo 950", "pr edit 950"]);
  // GitHub said nothing of #900's comments: the list doesn't wait for them.
  assert.match(comments, /Closes #100\.[^]*- \[ \] #900 \(its reviews could not be read\)/);
});

test("the list links to the reviews the maintainer's and the factory's accounts posted, and shows their screenshots", (t) => {
  const picture = "https://github.com/user-attachments/assets/00000000-0000-4000-8000-000000000001";
  const comment = (n: number, more: object = {}) => ({
    author: { login: "maintainer", __typename: "User" }, authorAssociation: "OWNER", viewerDidAuthor: false, createdAt: LATER,
    url: `https://github.com/o/r/pull/900#issuecomment-${n}`, body: `Review of commit ${TIP}.\n\n## Standards: PASS\n\n## Spec: PASS\n\n$(touch "$RUNNER_TEMP/ran") ![after](${picture})\n`, ...more,
  });
  const comments = [comment(1), comment(2, { authorAssociation: "NONE" }), comment(3, { authorAssociation: "NONE", author: { login: "github-actions", __typename: "Bot" } }), comment(4, { authorAssociation: "COLLABORATOR", viewerDidAuthor: true })];
  const { status, stderr, read, comments: written } = start(t, ["completed"], {}, [], {
    "api graphql": { data: { repository: { pullRequest: { comments: { nodes: comments }, commits: { nodes: [{ commit: { oid: TIP, committedDate: AT } }] }, reviews: { nodes: [] }, reviewThreads: { nodes: [] } } } } },
  });

  assert.equal(status, 0, stderr);
  assert.ok(written.includes("- [ ] #900 ([review](https://github.com/o/r/pull/900#issuecomment-4): passed; earlier: [1](https://github.com/o/r/pull/900#issuecomment-1))\n"), written);
  assert.ok(written.includes(`## Screenshots\n\n- #900\n\n  ![after](${picture})\n`), written);
  assert.equal(read("ran"), "");
});

test("the review workflow's verdict names the commit it left, which the list compares with the one that merged", (t) => {
  const post = (PUSHED_HEAD: string) =>
    run(t, stepScript("agent-review.yml", "Post the verdict on the pull request"), {}, { env: { PR_NUMBER: "900", DECISION: "push", FALLBACK: "", HEAD_SHA: MAIN, PUSHED_HEAD } }).comments;

  assert.match(post(TIP), new RegExp(`^Reviewed by the review workflow at ${TIP} — \\[logs\\]`, "m"));
  assert.match(post(""), new RegExp(`^Reviewed by the review workflow at ${MAIN} `, "m"));
});

test("a reopened spec's second one lists only what merged into the branch after the first had merged", (t) => {
  const listed = (...earlier: object[]) => start(t, [], {}, earlier).calls.includes("pr edit 950");

  assert.equal(listed({ mergedAt: "2026-12-23T11:30:00Z", isCrossRepository: false }, { mergedAt: AT, isCrossRepository: false }), false);
  assert.equal(listed({ mergedAt: AT, isCrossRepository: false }), true);
  // A fork's branch can have the same name.
  assert.equal(listed({ mergedAt: "2026-12-23T11:30:00Z", isCrossRepository: true }), true);
  assert.notEqual(start(t, [], { FAILS: "--head" }).status, 0);
});

test("the maintainer's agent:merge stays while its run waits, and one whose runs could not be read fails the step", (t) => {
  for (const status of ["pending", "in_progress"]) {
    const waited = start(t, ["completed", status]);
    assert.equal(waited.status, 0, waited.stderr);
    assert.deepEqual(waited.calls, [...off("pr", 950, "needs-a-human"), "pr ready --undo 950", "pr edit 950"], status);
  }
  const unread = start(t, [], { FAILS: "run list" });
  assert.notEqual(unread.status, 0);
  assert.deepEqual(unread.calls, []);
});

test("the merge step merges a spec's final one when the spec's run asked and no ticket is open, never on the maintainer's label", (t) => {
  const merge = (state: string, APPROVED: string) =>
    run(t, stepScript("agent-merge.yml", "Wait for CI on the head, then merge exactly that commit"), {
      ...github({ state, on: ["agent:merge"] }), "issues/950/events": [event("agent:merge")], "pr merge": "merged", "pr ready": "ready",
    }, { env: { PR_NUMBER: "950", MERGE_TOKEN: "pat", APPROVED } }).read("output");

  for (const approved of [TIP, ""]) assert.match(merge("OPEN", approved), /^action=decline\nreason=.*Spec #100 still has open: ticket #101\./);
  assert.match(merge("CLOSED", TIP), /^action=merge$/m);
  assert.match(merge("CLOSED", ""), /^action=decline$/m);
});
