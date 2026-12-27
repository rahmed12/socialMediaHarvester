// Runs agent-merge.yml's two scripts in bash with a stand-in `gh` and `sleep`
// on the PATH: that every fact the decision module asks for is read, that the
// facts are read again on each poll, and what the run does to the pull request.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { stepScript } from "./workflow-step.ts";

const repository = fileURLToPath(new URL("../../", import.meta.url));
const OLD_HEAD = "1111111000000000000000000000000000000000";
const HEAD = "c0ffee0000000000000000000000000000000000";

/** What GitHub says on one poll. */
interface Poll {
  head?: string;
  state?: string;
  mergeable?: string;
  isDraft?: boolean;
  /** CI's conclusion on the head; "running", or null when it has no run. */
  ci?: string | null;
  /** GitHub refuses this poll's merge. */
  refuses?: boolean;
  /** Reading the pull request fails. */
  unread?: boolean;
}

/**
 * Logs what changes the pull request, with the token it was done with, and
 * fails on a call it does not know. `sleep` moves on to the next poll; the
 * last one repeats.
 */
const GH = `#!/usr/bin/env node
const { readFileSync, appendFileSync, existsSync } = require("node:fs");
const { spawnSync } = require("node:child_process");
const args = process.argv.slice(2);
const line = args.join(" ");
const root = process.env.RUNNER_TEMP;
const polls = JSON.parse(readFileSync(root + "/polls.json", "utf8"));
const slept = existsSync(root + "/slept") ? readFileSync(root + "/slept", "utf8").length : 0;
const poll = { head: "${HEAD}", state: "OPEN", mergeable: "MERGEABLE", isDraft: false, ci: "success", ...polls[Math.min(slept, polls.length - 1)] };
const answer = (value) => {
  const jq = args.indexOf("--jq");
  const run = spawnSync("jq", ["-r", jq >= 0 ? args[jq + 1] : "."], { input: JSON.stringify(value), encoding: "utf8" });
  process.stdout.write(run.stdout);
  process.stderr.write(run.stderr);
  process.exit(run.status);
};
if (line.startsWith("pr view 900")) {
  if (poll.unread) process.exit(1);
  answer({
    number: 900, state: poll.state, headRefOid: poll.head, headRefName: process.env.TEST_BRANCH, baseRefName: "main",
    isCrossRepository: false, isDraft: poll.isDraft, mergeable: poll.mergeable, labels: [{ name: "agent:merge" }],
  });
}
if (line.includes("workflows/ci.yml/runs?head_sha=" + poll.head + "&event=pull_request")) {
  const done = poll.ci !== "running";
  answer({ workflow_runs: poll.ci === null ? [] : [{
    created_at: "2026-12-23T11:00:00Z", run_started_at: new Date().toISOString(), head_sha: poll.head,
    status: done ? "completed" : "in_progress", conclusion: done ? poll.ci : null, html_url: "https://github.test/runs/2",
  }] });
}
if (args[0] === "label") process.exit(0);
if (!/^pr (edit|ready|merge|comment) /.test(line)) { console.error("unexpected: gh " + line); process.exit(1); }
const body = args.indexOf("--body-file");
if (body >= 0) appendFileSync(root + "/comments", readFileSync(args[body + 1]));
appendFileSync(root + "/calls", process.env.GH_TOKEN + ": " + line.replace(/ --body-file .*/, "") + "\\n");
process.exit(args[1] === "merge" && poll.refuses ? 1 : 0);
`;

function runStep(
  t: { after: (fn: () => void) => void },
  { step, polls = [{}], env = {} }: { step: string; polls?: Poll[]; env?: Record<string, string> },
) {
  const root = mkdtempSync(join(tmpdir(), "merge-workflow-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const executable = (name: string, content: string) => {
    writeFileSync(join(root, name), content);
    chmodSync(join(root, name), 0o755);
  };
  executable("gh", GH);
  executable("sleep", '#!/usr/bin/env bash\nprintf x >> "$RUNNER_TEMP/slept"\n');
  writeFileSync(join(root, "polls.json"), JSON.stringify(polls));
  writeFileSync(join(root, "step.sh"), stepScript("agent-merge.yml", step));
  const run = spawnSync("bash", [join(root, "step.sh")], {
    cwd: repository,
    encoding: "utf8",
    timeout: 60_000,
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      GITHUB_OUTPUT: join(root, "output"),
      GH_REPO: "o/r",
      PR_NUMBER: "900",
      RUN_URL: "https://github.test/runs/1",
      DEFAULT_BRANCH: "main",
      TEST_BRANCH: "agent/issue-101-1",
      ...env,
    },
  });
  const read = (name: string) => (existsSync(join(root, name)) ? readFileSync(join(root, name), "utf8") : "");
  return { ...run, calls: read("calls").split("\n").filter(Boolean), comments: read("comments"), output: read("output") };
}

const WAIT = "Wait for CI on the head, then merge exactly that commit";
const wait = (t: Parameters<typeof runStep>[0], polls: Poll[], env: Record<string, string> = {}) =>
  runStep(t, { step: WAIT, polls, env: { GH_TOKEN: "reads", MERGE_TOKEN: "pat", ...env } });

const CLAIM = ["pat: pr edit 900 --add-label agent:in-progress", "pat: pr edit 900 --remove-label needs-a-human"];
const merge = (commit: string) => `pat: pr merge 900 --squash --match-head-commit ${commit}`;

test("waits while CI registers and runs, then marks a draft ready and merges the commit CI passed on", (t) => {
  const run = wait(t, [{ ci: null }, { ci: "running" }, { ci: "success", isDraft: true }]);

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls, [...CLAIM, "pat: pr ready 900", merge(HEAD)]);
  assert.match(run.output, /^claimed=true\naction=merge\nreason=Merged at c0ffee0/);
});

test("a commit pushed as it merges waits for its own CI", (t) => {
  const run = wait(t, [{ head: OLD_HEAD, refuses: true }, { ci: "running" }, { ci: "failure" }]);

  assert.deepEqual(run.calls, [...CLAIM, merge(OLD_HEAD)]);
  assert.match(run.output, /action=stop\nreason=\[CI\]\(https:\/\/github.test\/runs\/2\) failed on c0ffee0/);
});

test("a merge GitHub keeps refusing stops after three tries", (t) => {
  const run = wait(t, [{ refuses: true }]);

  assert.deepEqual(run.calls, [...CLAIM, merge(HEAD), merge(HEAD), merge(HEAD)]);
  assert.match(run.output, /action=stop\nreason=GitHub refused to merge c0ffee0 3 times/);
});

test("a conflict that appears while it waits is recognised, not waited out", (t) => {
  const run = wait(t, [{ ci: "running" }, { ci: "running", mergeable: "UNKNOWN" }, { ci: "running", mergeable: "CONFLICTING" }]);

  assert.deepEqual(run.calls, CLAIM);
  assert.match(run.output, /action=stop\nreason=c0ffee0 conflicts with `main`/);
});

test("a person's pull request is left as it is", (t) => {
  const run = wait(t, [{}], { TEST_BRANCH: "fix-login" });

  assert.deepEqual(run.calls, []);
  assert.match(run.output, /^action=decline\n/);
});

test("GitHub not answering is tried again, and fails the step in the end", (t) => {
  assert.equal(wait(t, [{ unread: true }, { unread: true }, {}]).status, 0);
  const run = wait(t, [{ unread: true }]);
  assert.notEqual(run.status, 0);
  assert.equal(run.output, "");
});

const finish = (t: Parameters<typeof runStep>[0], env: Record<string, string>, poll: Poll = {}) =>
  runStep(t, { step: "Report back on the pull request", polls: [poll], env: { GH_TOKEN: "pat", JOB_RESULT: "success", CLAIMED: "true", ACTION: "", REASON: "", ...env } });

test("a stop puts needs-a-human on, with the reason", (t) => {
  const run = finish(t, { ACTION: "stop", REASON: "CI failed." });

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls, ["pat: pr edit 900 --add-label needs-a-human", "pat: pr comment 900"]);
  assert.match(run.comments, /^CI failed\.\n\nSettle it, then add `agent:merge` again\.\n\n\[Logs\]/);
});

test("a cancelled run puts needs-a-human on, naming the step that stopped", (t) => {
  const run = finish(t, { JOB_RESULT: "cancelled" });

  assert.equal(run.calls[0], "pat: pr edit 900 --add-label needs-a-human");
  assert.match(run.comments, /^Waiting for CI and merging was cancelled/);
});

test("a merge is only commented on, and a run lost after its merge is not a stop", (t) => {
  assert.deepEqual(finish(t, { ACTION: "merge", REASON: "Merged." }, { state: "MERGED" }).calls, ["pat: pr comment 900"]);
  assert.deepEqual(finish(t, { JOB_RESULT: "failure" }, { state: "MERGED" }).calls, []);
});

test("agent:in-progress comes off only when the run put it on, or may have", (t) => {
  const labels = (CLAIMED: string, ACTION: string) =>
    runStep(t, { step: "Always take agent:merge and agent:in-progress off", env: { GH_TOKEN: "pat", CLAIMED, ACTION } }).calls;
  const merge = "pat: pr edit 900 --remove-label agent:merge";
  const inProgress = "pat: pr edit 900 --remove-label agent:in-progress";

  assert.deepEqual(labels("", "decline"), [merge]);
  assert.deepEqual(labels("true", "stop"), [merge, inProgress]);
  assert.deepEqual(labels("", ""), [merge, inProgress]);
});
