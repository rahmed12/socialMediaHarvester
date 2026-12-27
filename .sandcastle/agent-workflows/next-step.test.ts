// Runs the steps that start the next step on a single ticket's pull request, in bash with a stand-in `gh` and the real
// decision module: in which order the labels change, and with which token.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { HEAD } from "./decide/test-facts.ts";
import { stepScript } from "./workflow-step.ts";

const repository = fileURLToPath(new URL("../..", import.meta.url));

/** Logs each call that changes something, with its token, and answers the reads from pr.json; fails on FAILS. */
const GH = `#!/usr/bin/env bash
line="$*"
filter=.
while [ $# -gt 0 ]; do
  case "$1" in
    --jq) filter="$2" ;;
    --body-file) cat "$2" >> "$RUNNER_TEMP/comments" ;;
  esac
  shift
done
case "$line" in
  "pr view "*) jq -r "$filter" "$RUNNER_TEMP/github.json" ;;
  *actions/workflows/ci.yml/runs*) echo '{"workflow_runs": []}' | jq "$filter" ;;
  *"/events "* | *"/files?"*) echo '[]' | jq "$filter" ;;
  *)
    echo "$GH_TOKEN: \${line%% --body-file*}" >> "$RUNNER_TEMP/calls"
    [ -z "\${FAILS:-}" ] || [[ "$line" != *"$FAILS"* ]]
    ;;
esac
`;

function runScript(t: { after: (fn: () => void) => void }, script: string, files: Record<string, unknown>, env: Record<string, string> = {}) {
  const root = mkdtempSync(join(tmpdir(), "next-step-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const [name, content] of Object.entries(files)) {
    writeFileSync(join(root, name), typeof content === "string" ? content : JSON.stringify(content));
  }
  writeFileSync(join(root, "gh"), GH);
  chmodSync(join(root, "gh"), 0o755);
  const run = spawnSync("bash", ["-c", script], {
    cwd: repository,
    encoding: "utf8",
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      GH_REPO: "o/r",
      PR_NUMBER: "900",
      DEFAULT_BRANCH: "main",
      RUN_URL: "https://github.test/runs/1",
      GH_TOKEN: "pat",
      LABEL_TOKEN: "actions",
      ...env,
    },
  });
  const read = (name: string) => (existsSync(join(root, name)) ? readFileSync(join(root, name), "utf8") : "");
  return { ...run, calls: read("calls").split("\n").filter(Boolean), comments: read("comments") };
}

const act = (t: Parameters<typeof runScript>[0], next: object, files: Record<string, unknown> = {}, env = {}) =>
  runScript(
    t,
    stepScript("agent-review.yml", "Act on the decision"),
    { "next.json": next, "pr.json": { state: "OPEN" }, "github.json": { isDraft: true }, ...files },
    env,
  );

test("a merge is asked for once agent:in-progress is off, with a label that starts nothing and a run that names the commit", (t) => {
  assert.deepEqual(act(t, { action: "merge", commit: HEAD, reason: "Both passed." }).calls, [
    "pat: pr ready 900",
    "pat: pr comment 900",
    "pat: pr edit 900 --remove-label agent:in-progress",
    "pat: pr edit 900 --remove-label agent:merge",
    "actions: api --method POST repos/o/r/issues/900/labels -f labels[]=agent:merge --silent",
    `pat: workflow run agent-merge.yml --ref main -f pr=900 -f commit=${HEAD}`,
  ]);
});

test("a merge run that could not be started fails the step, so a person is asked", (t) => {
  assert.notEqual(act(t, { action: "merge", commit: HEAD, reason: "" }, {}, { FAILS: "workflow run" }).status, 0);
});

test("one left to the maintainer goes ready, with the reason and no label", (t) => {
  const run = act(t, { action: "ready", reason: "It is yours to merge." });

  assert.deepEqual(run.calls, ["pat: pr ready 900", "pat: pr comment 900"]);
  assert.match(run.comments, /^It is yours to merge\./);
});

test("failed CI goes to the implementer in a comment its run reads: no tag that would hide it", (t) => {
  const run = act(t, { action: "implement", failedRun: 7, reason: "Try 2 of 3: CI failed." }, { "failing-log.md": "the log\n" });

  assert.deepEqual(run.calls.slice(-2), ["pat: pr edit 900 --remove-label agent:implement", "pat: pr edit 900 --add-label agent:implement"]);
  assert.match(run.comments, /^Try 2 of 3: CI failed\.\n\nthe log\n/);
  assert.doesNotMatch(run.comments, /factory:status/);
});

test("one a person took over, or merged, keeps its labels", (t) => {
  assert.deepEqual(act(t, { action: "nothing", reason: "Left." }).calls, ["pat: pr comment 900"]);
  assert.deepEqual(act(t, { action: "nothing", reason: "Merged." }, { "pr.json": { state: "MERGED" } }).calls, []);
});

const send = (t: Parameters<typeof runScript>[0], mergeable: string) =>
  runScript(t, ".github/actions/send-to-review/send-to-review 900", {
    "github.json": { state: "OPEN", headRefOid: HEAD, headRefName: "agent/issue-101-1", baseRefName: "main", mergeable, changedFiles: 1, labels: [] },
  });

test("a pull request goes to review with a comment saying which try it is", (t) => {
  const run = send(t, "MERGEABLE");

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls, ["pat: pr comment 900", "pat: pr edit 900 --remove-label agent:review", "pat: pr edit 900 --add-label agent:review"]);
  assert.match(run.comments, /^Try 1 of 3 starts/);
});

test("one that conflicts gets needs-a-human, not a label that would start nothing", (t) => {
  const run = send(t, "CONFLICTING");

  assert.deepEqual(run.calls.slice(1), ["pat: pr edit 900 --add-label needs-a-human", "pat: pr comment 900"]);
  assert.match(run.comments, /conflicts with `main`/);
});
