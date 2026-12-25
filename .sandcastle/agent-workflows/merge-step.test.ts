// Runs agent-ci-result.yml's "Merge it, or leave it to a person" step, and the
// one that follows a merge into a spec's branch, in bash with a stand-in `gh`
// on the PATH, in a temp folder: whether the step fails, which the last step
// turns into `needs-a-human`.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { MergeAnswer } from "./decide/merge.ts";

const workflow = readFileSync(new URL("../../.github/workflows/agent-ci-result.yml", import.meta.url), "utf8");

/** The step's `run:` script, read without a YAML parser, as agent-jobs.test.ts reads the workflows. */
function stepScript(name: string): string {
  const lines = workflow.split("\n");
  const start = lines.findIndex((line) => line.trim() === `- name: ${name}`);
  assert.ok(start >= 0, `no step named "${name}"`);
  const run = lines.findIndex((line, i) => i > start && /^\s*run: \|$/.test(line));
  const indent = lines[run].length - lines[run].trimStart().length;
  const body: string[] = [];
  for (const line of lines.slice(run + 1)) {
    if (line.trim() !== "" && line.length - line.trimStart().length <= indent) break;
    body.push(line.slice(indent + 2));
  }
  return body.join("\n");
}

const HEAD = "c0ffee0000000000000000000000000000000000";
const comment = (kind: string) => ({ reason: `${kind}.`, marker: `\`factory:merge ${kind} ${HEAD}\``, alreadyOnRecord: false });
const toMerge: MergeAnswer = { action: "merge", commit: HEAD, merged: comment("merge"), refused: comment("refused") };
const toLeave: MergeAnswer = { action: "leave", ...comment("leave") };

/** The step's run, with `gh pr merge` and `gh pr comment` exiting as given. */
function runStep(
  t: { after: (fn: () => void) => void },
  answer: MergeAnswer,
  exits: { merge?: number; comment?: number; close?: number },
  step = "Merge it, or leave it to a person",
) {
  const root = mkdtempSync(join(tmpdir(), "merge-step-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  writeFileSync(join(root, "merge.json"), JSON.stringify(answer));
  writeFileSync(join(root, "step.sh"), stepScript(step));
  writeFileSync(
    join(root, "gh"),
    '#!/usr/bin/env bash\necho "$*" >> "$RUNNER_TEMP/calls"\ncase "$1 $2" in\n  "pr merge") exit "$MERGE_EXIT" ;;\n  "pr comment") exit "$COMMENT_EXIT" ;;\n  "issue close") exit "$CLOSE_EXIT" ;;\nesac\n',
  );
  chmodSync(join(root, "gh"), 0o755);
  const run = spawnSync("bash", [join(root, "step.sh")], {
    encoding: "utf8",
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      GITHUB_OUTPUT: join(root, "output"),
      GITHUB_REF_NAME: "main",
      PR_NUMBER: "900",
      RUN_URL: "https://github.test/runs/1",
      MERGE_EXIT: String(exits.merge ?? 0),
      COMMENT_EXIT: String(exits.comment ?? 0),
      CLOSE_EXIT: String(exits.close ?? 0),
    },
  });
  const written = (file: string) => (existsSync(join(root, file)) ? readFileSync(join(root, file), "utf8") : "");
  return { ...run, calls: written("calls"), output: written("output") };
}

test("a merge whose comment then fails is a warning, not a failure that asks a person", (t) => {
  const run = runStep(t, toMerge, { merge: 0, comment: 1 });

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /::warning::It merged, but the comment saying why could not be posted/);
});

test("a refused merge whose comment fails fails the step", (t) => {
  assert.notEqual(runStep(t, toMerge, { merge: 1, comment: 1 }).status, 0);
});

test("a leave whose comment fails fails the step", (t) => {
  assert.notEqual(runStep(t, toLeave, { merge: 0, comment: 1 }).status, 0);
});

test("a merge and its comment both done pass", (t) => {
  assert.equal(runStep(t, toMerge, { merge: 0, comment: 0 }).status, 0);
});

test("only a merge that happened is followed up", (t) => {
  assert.equal(runStep(t, toMerge, { merge: 0 }).output, "merged=true\n");
  assert.equal(runStep(t, toMerge, { merge: 1 }).output, "");
  assert.equal(runStep(t, toLeave, {}).output, "");
});

const FOLLOW_UP = "Close its ticket and start the spec's next step";
const NEXT_STEP = "workflow run agent-implement-spec.yml --ref main -f spec_issue=100";

test("a merge into a spec's branch closes its ticket, then starts the spec's next step", (t) => {
  const run = runStep(t, { ...toMerge, intoSpec: { spec: 100, ticket: 101 } }, {}, FOLLOW_UP);

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.calls, new RegExp(`^issue close 101 [^]*\n${NEXT_STEP}\n$`));
});

test("a ticket that could not be closed is a warning, and the spec goes on", (t) => {
  const run = runStep(t, { ...toMerge, intoSpec: { spec: 100, ticket: 101 } }, { close: 1 }, FOLLOW_UP);

  assert.equal(run.status, 0, run.stderr);
  assert.match(run.stdout, /::warning::#900 merged, but its ticket #101 could not be closed/);
  assert.ok(run.calls.endsWith(`${NEXT_STEP}\n`));
});

test("a merge that names no ticket only starts the spec's next step", (t) => {
  assert.equal(runStep(t, { ...toMerge, intoSpec: { spec: 100, ticket: null } }, {}, FOLLOW_UP).calls, `${NEXT_STEP}\n`);
});

test("a merge into main is followed up by nothing", (t) => {
  assert.equal(runStep(t, toMerge, {}, FOLLOW_UP).calls, "");
});
