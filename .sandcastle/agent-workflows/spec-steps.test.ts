// Runs what takes a spec from one ticket to the next: which facts are read, and which labels, comments and runs follow.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { AT, labelled, labels, LATER, MAIN, off, on, pullRequest, run, spec, type Test, ticket, TIP } from "./spec-github.ts";
import { stepScript } from "./workflow-step.ts";

const READ = `.github/actions/spec-facts/read-spec 100 "$RUNNER_TEMP/facts.json"`;

test("a spec's facts hold when each label went on, for its tickets and its open pull requests, and the branch's tip", (t) => {
  const ran = run(t, READ, spec({
    tickets: [ticket(101, { labels: labels("agent:in-progress"), labelings: labelled("agent:implement"), unlabelings: labelled("agent:implement", "needs-a-human"), reopenings: { nodes: [{ createdAt: AT }] } })],
    into: [
      pullRequest({ labels: [{ name: "agent:review" }] }),
      pullRequest({ number: 901, state: "MERGED", closedAt: LATER }),
      pullRequest({ number: 902, state: "CLOSED", closedAt: LATER, isCrossRepository: true, headRepositoryOwner: { login: "someone" } }),
    ],
    events: { "issues/900/events": [{ event: "labeled", label: { name: "agent:review" }, created_at: LATER }, { event: "unlabeled", label: { name: "x" }, created_at: LATER }] },
  }));

  assert.equal(ran.status, 0, ran.stderr);
  const { now, ...facts } = JSON.parse(ran.read("facts.json"));
  assert.ok(Math.abs(Date.parse(now) - Date.now()) < 60_000);
  assert.deepEqual(facts, {
    spec: { number: 100, state: "OPEN", labels: ["agent:implement-spec"], labelsAdded: [{ label: "agent:implement-spec", at: AT }] },
    tickets: [{
      number: 101, state: "OPEN", labels: ["agent:in-progress"], labelsAdded: [{ label: "agent:implement", at: AT }],
      labelsRemoved: [{ label: "agent:implement", at: AT }, { label: "needs-a-human", at: AT }],
      blockedBy: [], lastReopenedAt: AT, lastUnparkedAt: AT,
    }],
    subIssueCount: 1,
    lastStatusAt: null,
    newestPullRequest: null,
    branchExists: true,
    branchTip: TIP,
    commitsAheadOfDefault: 3,
    pullRequestsIntoBranch: [
      { number: 900, state: "OPEN", headRefName: "agent/issue-101-1", labels: ["agent:review"], body: "Closes #101.", createdAt: AT, closedAt: null, labelsAdded: [{ label: "agent:review", at: LATER }] },
      { number: 901, state: "MERGED", headRefName: "agent/issue-101-1", labels: [], body: "Closes #101.", createdAt: AT, closedAt: LATER, labelsAdded: [] },
      // From another repository: it could name any ticket.
      { number: 902, state: "CLOSED", headRefName: "someone:agent/issue-101-1", labels: [], body: "", createdAt: AT, closedAt: LATER, labelsAdded: [] },
    ],
  });
});

test("a spec being built by hand is told so once, however often the timer asks", (t) => {
  const on = ["agent:implement-spec", "agent:in-progress"];
  const by = (login: string, __typename: string) => ({ createdAt: LATER, author: { login, __typename } });

  assert.deepEqual(specRun(t, spec({ on, comments: [by("maintainer", "User")] })).calls, ["actions: issue comment 100"]);
  assert.deepEqual(specRun(t, spec({ on, comments: [by("github-actions", "Bot"), by("maintainer", "User")] })).calls, []);
});

test("a spec with no branch yet has no tip, and nothing ahead of the default branch", (t) => {
  const facts = JSON.parse(run(t, READ, spec({ tip: null })).read("facts.json"));

  assert.deepEqual([facts.branchExists, facts.branchTip, facts.commitsAheadOfDefault], [false, null, 0]);
});

test("the facts of a final pull request that merged say when, and from which commit", (t) => {
  const newest = (final: string) => JSON.parse(run(t, READ, spec({ final })).read("facts.json")).newestPullRequest;

  assert.deepEqual(newest("MERGED"), { number: 950, state: "MERGED", head: TIP, mergedAt: AT });
  assert.deepEqual(newest("OPEN"), { number: 950, state: "OPEN" });
});

test("facts that could not all be read fail, rather than leave one out", (t) => {
  for (const FAILS of ["graphql", "compare/", "pr list", "issues/900/events"]) {
    assert.notEqual(run(t, READ, spec({ into: [pullRequest()] }), { env: { FAILS } }).status, 0, FAILS);
  }
});

const NEXT = "workflow run agent-implement-spec.yml --ref main -f spec_issue=100";

/** What the last step of a run on pull request 900 does. */
const runEnded = (t: Test, pr: object, issue: object | null = { number: 101, state: "OPEN", timelineItems: { nodes: [] } }, env = {}) =>
  run(t, ".github/actions/next-spec-step/next-spec-step 900", {
    "pr view 900": { state: "MERGED", labels: [], baseRefName: "agent/spec-100", body: "Closes #101.", createdAt: AT, ...pr },
    graphql: { data: { repository: { issue } } },
  }, { env });

const CLOSED = ["actions: issue comment 101", "issue close 101", ...["agent:in-progress", "agent:implement", "needs-a-human"].map((label) => `issue edit 101 --remove-label ${label}`)];

test("a merge into a spec's branch closes its ticket, takes its labels off, then starts the spec's next step", (t) => {
  const ended = runEnded(t, {});

  assert.equal(ended.status, 0, ended.stderr);
  assert.deepEqual(ended.calls, [...CLOSED, NEXT]);
  assert.match(ended.comments, /^Closed: #900 is merged into spec #100's branch\./);
});

test("a stop starts the spec's next step and closes nothing", (t) => {
  assert.deepEqual(runEnded(t, { state: "OPEN", labels: [{ name: "needs-a-human" }] }).calls, [NEXT]);
});

test("one still on its way, or not into a spec's branch, starts nothing", (t) => {
  assert.deepEqual(runEnded(t, { state: "OPEN", labels: [{ name: "agent:review" }] }).calls, []);
  assert.deepEqual(runEnded(t, { baseRefName: "main" }).calls, []);
});

test("a ticket reopened while its pull request was on its way stays open, and the spec goes on", (t) => {
  assert.deepEqual(runEnded(t, {}, { number: 101, state: "OPEN", timelineItems: { nodes: [{ createdAt: LATER }] } }).calls, [NEXT]);
});

test("a ticket that is not there, or could not be closed, does not keep the spec from going on", (t) => {
  assert.deepEqual(runEnded(t, {}, null).calls, [NEXT]);
  for (const FAILS of ["graphql", "issue close"]) {
    const ended = runEnded(t, {}, undefined, { FAILS });
    assert.equal(ended.status, 0, ended.stderr);
    assert.equal(ended.calls.at(-1), NEXT, FAILS);
  }
});

/** What a run of the spec's workflow does on what GitHub says. */
const specRun = (t: Test, github: Record<string, unknown>, env = {}) =>
  run(
    t,
    `${stepScript("agent-implement-spec.yml", "Read the spec and decide its next step")}
    ${stepScript("agent-implement-spec.yml", "Carry out the next step")}`,
    { "issue view 101": { labels: [] }, ...github },
    { env },
  );

test("the next ticket gets agent:implement, off first, so a label left by a lost run starts one too", (t) => {
  const built = specRun(t, spec());

  assert.equal(built.status, 0, built.stderr);
  assert.deepEqual(built.calls, [...off("issue", 101, "agent:implement"), on("issue", 101, "agent:implement")]);
  assert.match(built.read("output"), /^mode=build$/m);
  assert.match(built.stdout, /^::notice title=Spec #100: build::#101 is the first open ticket/m);
});

test("the spec's branch is there before its first ticket gets agent:implement", (t) => {
  const first = { "git/ref/heads/main": { object: { sha: MAIN } }, ...spec({ tip: null }) };
  const { status, stderr, calls } = specRun(t, first);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [
    `api --method POST repos/o/r/git/refs -f ref=refs/heads/agent/spec-100 -f sha=${MAIN} --silent`,
    ...off("issue", 101, "agent:implement"),
    on("issue", 101, "agent:implement"),
  ]);
  // One that can't be cut keeps the label off: without the branch, the ticket could go into the default branch.
  const failed = specRun(t, first, { FAILS: "git/refs" });
  assert.notEqual(failed.status, 0);
  assert.deepEqual(failed.calls, []);
});

test("a branch that another run cut a moment ago is used as it is", (t) => {
  const cut = run(t, ".github/actions/spec-facts/cut-branch 100", {
    "git/ref/heads/main": { object: { sha: MAIN } }, "git/ref/heads/agent/spec-100": { object: { sha: TIP } },
  }, { env: { FAILS: "git/refs" } });

  assert.deepEqual([cut.status, cut.stdout.trim()], [0, TIP]);
});

test("a stop since the facts were read keeps agent:implement off the ticket, and the spec goes on", (t) => {
  const { calls } = specRun(t, { "issue view 101": { labels: [{ name: "needs-a-human" }] }, ...spec() });

  assert.deepEqual(calls, [...off("issue", 101, "agent:implement"), NEXT]);
});

test("while a ticket's pull request is on its way, nothing is changed", (t) => {
  const { calls } = specRun(t, spec({
    into: [pullRequest({ labels: [{ name: "agent:review" }] })],
    events: { "issues/900/events": [{ event: "labeled", label: { name: "agent:review" }, created_at: new Date().toISOString() }] },
  }));

  assert.deepEqual(calls, []);
});

test("a spec that cannot go on loses its label first, then says why", (t) => {
  const stuck = spec({ tickets: [ticket(101, { labels: labels("needs-a-human") })] });
  const stopped = specRun(t, stuck);

  assert.deepEqual(stopped.calls, [...off("issue", 100, "agent:implement-spec"), "actions: issue comment 100"]);
  assert.match(stopped.comments, /none can be built: #101 stopped[^]*put `agent:implement-spec` on this spec again/);
  // Without the label nothing says it again, so a comment that fails must fail the step.
  assert.notEqual(specRun(t, stuck, { FAILS: "issue comment" }).status, 0);
});

test("a spec that stops says why each ticket stopped, from the factory's last comment there, cut short", (t) => {
  const said = (body: string) => ({ state: "OPEN", comments: [
    { url: "https://x.test/1", author: { login: "github-actions" }, body },
    { url: "https://x.test/2", author: { login: "maintainer" }, body: "Mine." },
  ] });
  const github = {
    "pr view 900": said("CI failed."),
    ...spec({
      tickets: [ticket(101, { labels: labels("needs-a-human") }), ticket(102, { labels: labels("needs-a-human") })],
      into: [pullRequest({ labels: [{ name: "needs-a-human" }] })], events: { "issues/900/events": [] },
    }),
    "issue view 102": said(`The build failed.${"x".repeat(2000)}`),
  };
  const { status, stderr, calls, comments } = specRun(t, github);

  assert.equal(status, 0, stderr);
  assert.deepEqual(calls, [...off("issue", 100, "agent:implement-spec"), "actions: issue comment 100"]);
  assert.match(comments, /last status on #900\]\(https:\/\/x\.test\/1\):\n\n> CI failed\.[^]*last status on #102\]\(https:\/\/x\.test\/1\):\n\n> The build failed\./);
  assert.ok(comments.length < 2000 && !comments.includes("Mine."));
  // The label is off already, so a reason that can't be read must not keep the stop from being said.
  assert.match(specRun(t, github, { FAILS: "pr view 900" }).comments, /none can be built[^]*The build failed/);
});

test("a merged pull request's open ticket is closed, not built, and the spec goes on", (t) => {
  assert.deepEqual(specRun(t, spec({ into: [pullRequest({ state: "MERGED", closedAt: LATER })] })).calls, [...CLOSED, NEXT]);
});

test("a stopped pull request parks its ticket with the reason, and the spec goes on", (t) => {
  const parked = specRun(t, {
    "pr view 900": { state: "OPEN", comments: [{ url: "https://x.test/1", author: { login: "github-actions" }, body: "Review stopped." }] },
    ...spec({ into: [pullRequest({ labels: [{ name: "needs-a-human" }] })], events: { "issues/900/events": [] } }),
  });

  assert.equal(parked.status, 0, parked.stderr);
  assert.deepEqual(parked.calls, ["actions: issue comment 101", ...off("issue", 101, "agent:implement"), on("issue", 101, "needs-a-human"), NEXT]);
  assert.match(parked.comments, /#900 carries needs-a-human[^]*> Review stopped\./);
});

test("a ticket whose build was lost three times is parked, with the lost run's labels off", (t) => {
  const starts = ["01", "02", "03"].map((day) => ({ createdAt: `2026-12-${day}T10:00:00Z`, label: { name: "agent:implement" } }));
  const running = { createdAt: "2026-12-03T10:01:00Z", label: { name: "agent:in-progress" } };
  const parked = specRun(t, spec({ tickets: [ticket(101, { labels: labels("agent:in-progress", "agent:implement"), labelings: { nodes: [...starts, running] } })] }));

  assert.deepEqual(parked.calls, ["actions: issue comment 101", ...off("issue", 101, "agent:implement", "agent:in-progress"), on("issue", 101, "needs-a-human"), NEXT]);
});

/** Pull request 900, whose review started this often and was lost each time. */
const lost = (starts: number) => {
  const added = Array.from({ length: starts }, (_, i) => ({ event: "labeled", label: { name: "agent:review" }, created_at: `2026-12-0${i + 1}T10:00:00Z` }));
  return {
    "pr view 900": {
      state: "OPEN", headRefOid: TIP, headRefName: "agent/issue-101-1", baseRefName: "agent/spec-100", mergeable: "MERGEABLE", changedFiles: 1, labels: starts < 3 ? [] : [{ name: "needs-a-human" }], body: "Closes #101.", createdAt: AT,
    },
    "ci.yml/runs": { workflow_runs: [] },
    "pulls/900/files": [],
    ...spec({ into: [pullRequest({ labels: [{ name: "agent:review" }] })], events: { "issues/900/events": added } }),
    graphql: { data: { repository: { issue: null } } },
  };
};
const LOST_LABELS = off("pr", 900, "agent:in-progress", "agent:merge", "agent:implement", "agent:review");

test("a pull request whose run was lost goes to a fresh review, and says so", (t) => {
  const resumed = specRun(t, lost(1));

  assert.equal(resumed.status, 0, resumed.stderr);
  assert.deepEqual(resumed.calls, [...LOST_LABELS, "actions: pr comment 900", ...off("pr", 900, "agent:review"), on("pr", 900, "agent:review"), "actions: pr comment 900"]);
  assert.match(resumed.comments, /its run was lost[^]*Try 2 of 3 starts/);
});

test("after three lost runs the pull request stops for a person", (t) => {
  const stopped = specRun(t, lost(3));

  assert.equal(stopped.status, 0, stopped.stderr);
  assert.deepEqual(stopped.calls, [...LOST_LABELS, ...off("pr", 900, "agent:implement", "agent:review"), on("pr", 900, "needs-a-human"), "actions: pr comment 900", NEXT]);
});

test("with every ticket closed the final pull request opens as a draft", (t) => {
  const opened = specRun(t, { "issue view 100": { title: "S" }, ...spec({ tickets: [ticket(101, { state: "CLOSED" })] }) });

  assert.equal(opened.status, 0, opened.stderr);
  assert.deepEqual(opened.calls, ["pr create --draft --base main --head agent/spec-100 --title S"]);
  assert.match(opened.comments, /^Closes #100\.\n\nEvery ticket of the spec, built by the factory on `agent\/spec-100`/);
  assert.match(opened.read("output"), /^final=950$/m);
});

test("a reopened spec's second final pull request names the first, and one whose first has just merged opens none", (t) => {
  const closed = { tickets: [ticket(101, { state: "CLOSED" })], final: "MERGED" };
  const second = specRun(t, spec({ ...closed, finalHead: MAIN }));

  assert.equal(second.calls.length, 1, second.stderr);
  assert.match(second.calls[0], /^pr create --draft --base main --head agent\/spec-100 /);
  assert.match(second.comments, /^Closes #100\.[^]*#950 is merged already, so this one brings only what was built since\./);
  // Merged long ago: said on the spec, and its label comes off.
  assert.deepEqual(specRun(t, spec(closed)).calls, [...off("issue", 100, "agent:implement-spec"), "actions: issue comment 100"]);
});

test("a ticket added or reopened once the final pull request is open makes that a draft again before it is built", (t) => {
  assert.deepEqual(specRun(t, spec({ final: "OPEN" })).calls, ["pr ready --undo 950", ...off("issue", 101, "agent:implement"), on("issue", 101, "agent:implement")]);
});

const failedRun = (t: Test, env: Record<string, string>, on: string[] = []) =>
  run(t, stepScript("agent-implement-spec.yml", "Say on the spec which step stopped"), { "issue view 100": { labels: on.map((name) => ({ name })) } }, {
    env: { MODE: "", REASON: "", ...env },
  });

test("a run that failed says so on the spec once, but always what a stop could not say", (t) => {
  assert.deepEqual(failedRun(t, {}).calls, [on("issue", 100, "needs-a-human"), "actions: issue comment 100"]);
  assert.deepEqual(failedRun(t, { MODE: "close" }, ["needs-a-human"]).calls, []);
  const { comments } = failedRun(t, { MODE: "stop", REASON: "None can be built." }, ["needs-a-human"]);
  assert.match(comments, /None can be built\./);
});

test("the timer starts one run for each labelled spec, also when one could not be started", (t) => {
  const started = run(t, stepScript("agent-implement-spec.yml", "Start a run for each labelled spec"), { "issue list": [{ number: 100 }, { number: 200 }] }, {
    env: { FAILS: "spec_issue=100", REF: "main" },
  });

  assert.equal(started.status, 0, started.stderr);
  assert.deepEqual(started.calls, ["workflow run agent-implement-spec.yml --ref main -f spec_issue=200"]);
});

test("each run on a pull request ends by starting the spec's next step, however it went", () => {
  for (const workflow of ["agent-review.yml", "agent-implement-pr.yml", "agent-merge.yml"]) {
    const text = readFileSync(new URL(`../../.github/workflows/${workflow}`, import.meta.url), "utf8");
    const last = text.slice(text.lastIndexOf("      - name: "));

    assert.match(last, /^ +- name: Start the spec's next step\n/, workflow);
    assert.match(last, /\n {8}if: always\(\)\n/, workflow);
  }
});
