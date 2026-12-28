// A workflow step's `run:` script, for the tests that run one in bash with a stand-in `gh`.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

/**
 * Read without a YAML parser, as agent-jobs.test.ts reads the workflows. Its /tmp is the test's own folder: test files
 * run at the same time, and one would read what another wrote there.
 */
export function stepScript(workflow: string, name: string): string {
  const lines = readFileSync(new URL(`../../.github/workflows/${workflow}`, import.meta.url), "utf8").split("\n");
  const start = lines.findIndex((line) => line.trim() === `- name: ${name}`);
  assert.ok(start >= 0, `no step named "${name}" in ${workflow}`);
  const run = lines.findIndex((line, i) => i > start && /^\s*run: \|$/.test(line));
  const indent = lines[run].length - lines[run].trimStart().length;
  const body: string[] = [];
  for (const line of lines.slice(run + 1)) {
    if (line.trim() !== "" && line.length - line.trimStart().length <= indent) break;
    body.push(line.slice(indent + 2));
  }
  return body.join("\n").replaceAll("/tmp/", "$RUNNER_TEMP/");
}
