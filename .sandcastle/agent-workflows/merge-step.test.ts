// Runs agent-ci-result.yml's "Merge it, or leave it to a person" step in bash
// with a stand-in `gh` on the PATH, in a temp folder: whether the step fails,
// which the step after it turns into `needs-a-human`.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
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
const comment = (kind: string) => ({ reason: `${kind}.`, marker: `<!-- factory:merge ${kind} ${HEAD} -->`, alreadyOnRecord: false });
const toMerge: MergeAnswer = { action: "merge", commit: HEAD, merged: comment("merge"), refused: comment("refused") };
const toLeave: MergeAnswer = { action: "leave", ...comment("leave") };

/** The step's run, with `gh pr merge` and `gh pr comment` exiting as given. */
function runStep(t: { after: (fn: () => void) => void }, answer: MergeAnswer, exits: { merge: number; comment: number }) {
  const root = mkdtempSync(join(tmpdir(), "merge-step-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  writeFileSync(join(root, "merge.json"), JSON.stringify(answer));
  writeFileSync(join(root, "step.sh"), stepScript("Merge it, or leave it to a person"));
  writeFileSync(
    join(root, "gh"),
    '#!/usr/bin/env bash\ncase "$1 $2" in\n  "pr merge") exit "$MERGE_EXIT" ;;\n  "pr comment") exit "$COMMENT_EXIT" ;;\nesac\n',
  );
  chmodSync(join(root, "gh"), 0o755);
  return spawnSync("bash", [join(root, "step.sh")], {
    encoding: "utf8",
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      PR_NUMBER: "228",
      RUN_URL: "https://github.test/runs/1",
      MERGE_EXIT: String(exits.merge),
      COMMENT_EXIT: String(exits.comment),
    },
  });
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
