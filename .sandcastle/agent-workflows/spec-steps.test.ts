// Runs the steps and scripts that take a spec from one ticket to the next, in bash with a stand-in `gh` and the real
// decision module: that every fact it asks for is read, and which labels, comments and runs follow.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { stepScript } from "./workflow-step.ts";

const repository = fileURLToPath(new URL("../../", import.meta.url));
const TIP = "c0ffee0000000000000000000000000000000000";
const MAIN = "1111111000000000000000000000000000000000";
const AT = "2026-12-23T10:00:00Z";
const LATER = "2026-12-23T11:00:00Z";

/** Logs each call that changes something, unless it has an answer, and answers the reads by what their arguments contain; `gh` fails on any other, and on FAILS. */
const GH = `#!/usr/bin/env node
const { readFileSync, appendFileSync } = require("node:fs");
const { spawnSync } = require("node:child_process");
const args = process.argv.slice(2);
const line = args.join(" ");
const root = process.env.RUNNER_TEMP;
if (process.env.FAILS && line.includes(process.env.FAILS)) process.exit(1);
const answers = JSON.parse(readFileSync(root + "/answers.json", "utf8"));
const key = Object.keys(answers).find((part) => line.includes(part));
if (key !== undefined) {
  const jq = args.indexOf("--jq");
  const run = spawnSync("jq", ["-r", jq >= 0 ? args[jq + 1] : "."], { input: JSON.stringify(answers[key]), encoding: "utf8" });
  process.stdout.write(run.stdout);
  process.stderr.write(run.stderr);
  process.exit(run.status);
}
if (args[0] === "label") process.exit(0);
if (!/^((pr|issue) (edit|comment|close|create) |workflow run |api --method POST )/.test(line)) { console.error("unexpected: gh " + line); process.exit(1); }
const body = args.indexOf("--body-file");
if (body >= 0) appendFileSync(root + "/comments", readFileSync(args[body + 1]));
const said = args.indexOf("--comment");
if (said >= 0) appendFileSync(root + "/comments", args[said + 1]);
appendFileSync(root + "/calls", line.replace(/ --(body-file|comment) [^]*/, "") + "\\n");
`;

type Test = { after: (fn: () => void) => void };

function run(t: Test, script: string, answers: Record<string, unknown>, { files = {}, env = {} }: { files?: Record<string, unknown>; env?: Record<string, string> } = {}) {
  const root = mkdtempSync(join(tmpdir(), "spec-steps-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const [name, content] of Object.entries({ ...files, "answers.json": answers })) writeFileSync(join(root, name), JSON.stringify(content));
  writeFileSync(join(root, "gh"), GH);
  chmodSync(join(root, "gh"), 0o755);
  const { status, stdout, stderr } = spawnSync("bash", ["-c", script], {
    cwd: repository,
    encoding: "utf8",
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      GITHUB_OUTPUT: join(root, "output"),
      GITHUB_SHA: MAIN,
      GH_REPO: "o/r",
      GH_TOKEN: "pat",
      DEFAULT_BRANCH: "main",
      RUN_URL: "https://github.test/runs/1",
      SPEC: "100",
      ...env,
    },
  });
  const read = (name: string) => (existsSync(join(root, name)) ? readFileSync(join(root, name), "utf8") : "");
  return { status, stdout, stderr, read, calls: read("calls").split("\n").filter(Boolean), comments: read("comments") };
}

const labels = (...names: string[]) => ({ nodes: names.map((name) => ({ name })) });
const labelled = (...names: string[]) => ({ nodes: names.map((name) => ({ createdAt: AT, label: { name } })) });

/** A ticket as GitHub's GraphQL answers it. */
const ticket = (number: number, more: object = {}) => ({
  number, state: "OPEN", labels: labels(), blockedBy: { nodes: [] },
  reopenings: { nodes: [] }, unlabelings: { nodes: [] }, labelings: { nodes: [] }, ...more,
});

/** What GitHub says of spec 100. */
function spec({ tickets = [ticket(101)], on = ["agent:implement-spec"], tip = TIP as string | null, into = [] as object[], events = {} } = {}): Record<string, unknown> {
  return {
    "query($owner: String!, $repo: String!, $n: Int!, $branch": {
      data: {
        repository: {
          defaultBranchRef: { name: "main" },
          ref: tip && { target: { oid: tip } },
          pullRequests: { nodes: [] },
          issue: {
            number: 100, state: "OPEN", labels: labels(...on), comments: { nodes: [] },
            subIssues: { totalCount: tickets.length, nodes: tickets },
          },
        },
      },
    },
    "compare/main...agent/spec-100": { ahead_by: 3 },
    "pr list --base agent/spec-100": into,
    ...events,
  };
}

const pullRequest = (more: object = {}) => ({
  number: 900, state: "OPEN", headRefName: "agent/issue-101-1", labels: [], body: "Closes #101.", createdAt: AT, closedAt: null, isCrossRepository: false, ...more,
});

const READ = `.github/actions/spec-facts/read-spec 100 "$RUNNER_TEMP/facts.json"`;

test("a spec's facts hold when each label went on, for its tickets and its open pull requests, and the branch's tip", (t) => {
  const ran = run(t, READ, spec({
    tickets: [ticket(101, { labels: labels("agent:in-progress"), labelings: labelled("agent:implement"), reopenings: { nodes: [{ createdAt: AT }] } })],
    into: [
      pullRequest({ labels: [{ name: "agent:review" }] }),
      pullRequest({ number: 901, state: "MERGED", closedAt: LATER }),
      pullRequest({ number: 902, isCrossRepository: true }),
    ],
    events: { "issues/900/events": [{ event: "labeled", label: { name: "agent:review" }, created_at: LATER }, { event: "unlabeled", label: { name: "x" }, created_at: LATER }] },
  }));

  assert.equal(ran.status, 0, ran.stderr);
  const { now, ...facts } = JSON.parse(ran.read("facts.json"));
  assert.ok(Math.abs(Date.parse(now) - Date.now()) < 60_000);
  assert.deepEqual(facts, {
    spec: { number: 100, state: "OPEN", labels: ["agent:implement-spec"] },
    tickets: [{
      number: 101, state: "OPEN", labels: ["agent:in-progress"], labelsAdded: [{ label: "agent:implement", at: AT }],
      blockedBy: [], lastReopenedAt: AT, lastUnparkedAt: null,
    }],
    subIssueCount: 1,
    lastBuiltByHandNoticeBody: null,
    newestPullRequest: null,
    branchExists: true,
    branchTip: TIP,
    commitsAheadOfDefault: 3,
    pullRequestsIntoBranch: [
      { number: 900, state: "OPEN", headRefName: "agent/issue-101-1", labels: ["agent:review"], body: "Closes #101.", createdAt: AT, closedAt: null, labelsAdded: [{ label: "agent:review", at: LATER }] },
      { number: 901, state: "MERGED", headRefName: "agent/issue-101-1", labels: [], body: "Closes #101.", createdAt: AT, closedAt: LATER, labelsAdded: [] },
    ],
  });
});

test("a spec with no branch yet has no tip, and nothing ahead of the default branch", (t) => {
  const facts = JSON.parse(run(t, READ, spec({ tip: null })).read("facts.json"));

  assert.deepEqual([facts.branchExists, facts.branchTip, facts.commitsAheadOfDefault], [false, null, 0]);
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

const CLOSED = ["issue close 101", ...["agent:in-progress", "agent:implement", "needs-a-human"].map((label) => `issue edit 101 --remove-label ${label}`)];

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

const off = (kind: string, number: number, ...names: string[]) => names.map((label) => `${kind} edit ${number} --remove-label ${label}`);
const on = (kind: string, number: number, label: string) => `${kind} edit ${number} --add-label ${label}`;

test("the next ticket gets agent:implement, off first, so a label left by a lost run starts one too", (t) => {
  const built = specRun(t, spec());

  assert.equal(built.status, 0, built.stderr);
  assert.deepEqual(built.calls, [...off("issue", 101, "agent:in-progress", "agent:implement"), on("issue", 101, "agent:implement")]);
  assert.match(built.read("output"), /^mode=build$/m);
});

test("a stop since the facts were read keeps agent:implement off the ticket", (t) => {
  const { calls } = specRun(t, { "issue view 101": { labels: [{ name: "needs-a-human" }] }, ...spec() });

  assert.ok(calls.every((call) => !call.includes("--add-label")));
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

  assert.deepEqual(stopped.calls, [...off("issue", 100, "agent:implement-spec"), "issue comment 100"]);
  assert.match(stopped.comments, /none can be built: #101 is parked[^]*put `agent:implement-spec` on this spec again/);
  // Without the label nothing says it again, so a comment that fails must fail the step.
  assert.notEqual(specRun(t, stuck, { FAILS: "issue comment" }).status, 0);
});

test("a merged pull request's open ticket is closed, not built, and the spec goes on", (t) => {
  assert.deepEqual(specRun(t, spec({ into: [pullRequest({ state: "MERGED", closedAt: LATER })] })).calls, [...CLOSED, NEXT]);
});

test("a stopped pull request parks its ticket with the reason, and the spec goes on", (t) => {
  const parked = specRun(t, {
    "pr view 900": { state: "OPEN", comments: [{ url: "https://x.test/1", authorAssociation: "OWNER", body: "Review stopped.\n\n`factory:status`" }] },
    ...spec({ into: [pullRequest({ labels: [{ name: "needs-a-human" }] })], events: { "issues/900/events": [] } }),
  });

  assert.equal(parked.status, 0, parked.stderr);
  assert.deepEqual(parked.calls, ["issue comment 101", ...off("issue", 101, "agent:implement"), on("issue", 101, "needs-a-human"), NEXT]);
  assert.match(parked.comments, /#900 carries needs-a-human[^]*> Review stopped\./);
});

test("a ticket whose build was lost three times is parked, with the lost run's labels off", (t) => {
  const starts = ["01", "02", "03"].map((day) => ({ createdAt: `2026-12-${day}T10:00:00Z`, label: { name: "agent:implement" } }));
  const parked = specRun(t, spec({ tickets: [ticket(101, { labels: labels("agent:implement"), labelings: { nodes: starts } })] }));

  assert.deepEqual(parked.calls, ["issue comment 101", ...off("issue", 101, "agent:implement", "agent:in-progress"), on("issue", 101, "needs-a-human"), NEXT]);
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
  assert.deepEqual(resumed.calls, [...LOST_LABELS, "pr comment 900", ...off("pr", 900, "agent:review"), on("pr", 900, "agent:review"), "pr comment 900"]);
  assert.match(resumed.comments, /its run was lost[^]*Try 2 of 3 starts/);
});

test("after three lost runs the pull request stops for a person", (t) => {
  const stopped = specRun(t, lost(3));

  assert.equal(stopped.status, 0, stopped.stderr);
  assert.deepEqual(stopped.calls, [...LOST_LABELS, ...off("pr", 900, "agent:implement", "agent:review"), on("pr", 900, "needs-a-human"), "pr comment 900", NEXT]);
});

test("with every ticket closed the final pull request opens as a draft", (t) => {
  const opened = specRun(t, { "pr list --base agent/spec-100 --state merged": [{ number: 900, title: "A" }], "issue view 100": { title: "S" }, ...spec({ tickets: [ticket(101, { state: "CLOSED" })] }) });

  assert.equal(opened.status, 0, opened.stderr);
  assert.deepEqual(opened.calls, ["pr create --draft --base main --head agent/spec-100 --title S"]);
  assert.match(opened.comments, /Closes #100[^]*#900/);
});

const failedRun = (t: Test, env: Record<string, string>, on: string[] = []) =>
  run(t, stepScript("agent-implement-spec.yml", "Say on the spec which step stopped"), { "issue view 100": { labels: on.map((name) => ({ name })) } }, {
    env: { STEP_RESULT: "failure", MODE: "", REASON: "", ...env },
  });

test("a run that failed says so on the spec once, but always what a stop could not say", (t) => {
  assert.deepEqual(failedRun(t, {}).calls, [on("issue", 100, "needs-a-human"), "issue comment 100"]);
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
