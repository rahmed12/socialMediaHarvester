// Runs steps of the workflows that agent:review and agent:implement start, in bash with a stand-in `gh` and the
// real decision module: what the fallback pull request says of its ticket, and what a declined label leaves behind.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { ticketNamedIn } from "./decide/spec-step.ts";
import { HEAD, resolvedMerge, REVIEWED } from "./decide/test-facts.ts";
import { stepScript } from "./workflow-step.ts";

const repository = fileURLToPath(new URL("../..", import.meta.url));

/**
 * Prints the JSON file named after its first two words, through its own `--jq` as gh does; keeps its arguments, and
 * the file it is given as a body.
 */
const GH = `#!/usr/bin/env bash
printf '%s\\n' "$*" >> "$RUNNER_TEMP/calls"
answer="$RUNNER_TEMP/$1-$2.json"
filter=.
while [ $# -gt 0 ]; do
  case "$1" in
    --jq) filter="$2" ;;
    --body-file) cp "$2" "$RUNNER_TEMP/body" ;;
  esac
  shift
done
if [ -f "$answer" ]; then jq -r "$filter" "$answer"; fi
`;

/** `files`: what is in RUNNER_TEMP before the steps run, gh's answers included. */
function runSteps(
  t: { after: (fn: () => void) => void },
  workflow: string,
  steps: string[],
  files: Record<string, unknown>,
  env: Record<string, string> = {},
) {
  const root = mkdtempSync(join(tmpdir(), "pull-request-steps-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const [name, content] of Object.entries(files)) writeFileSync(join(root, name), JSON.stringify(content));
  writeFileSync(join(root, "gh"), GH);
  chmodSync(join(root, "gh"), 0o755);
  for (const step of steps) {
    writeFileSync(join(root, "step.sh"), stepScript(workflow, step));
    const run = spawnSync("bash", [join(root, "step.sh")], {
      cwd: repository,
      encoding: "utf8",
      env: {
        PATH: `${root}:${process.env.PATH}`,
        RUNNER_TEMP: root,
        GITHUB_OUTPUT: join(root, "output"),
        GITHUB_RUN_ID: "7",
        GH_REPO: "owner/repo",
        PR_NUMBER: "900",
        ISSUE_NUMBER: "101",
        RUN_URL: "https://github.test/runs/7",
        ...env,
      },
    });
    assert.equal(run.status, 0, run.stderr);
  }
  const written = (file: string) => (existsSync(join(root, file)) ? readFileSync(join(root, file), "utf8") : "");
  return { calls: written("calls"), body: written("body"), output: written("output") };
}

describe("the pull request opened for a review's rejected push", () => {
  const open = (t: Parameters<typeof runSteps>[0], body: string, labels: string[]) =>
    runSteps(
      t,
      "agent-review.yml",
      ["Open a pull request for the rejected push"],
      { "pr-view.json": { title: "First ticket", body, labels: labels.map((name) => ({ name })) } },
      { BRANCH: "agent/issue-101-1", FALLBACK_BRANCH: "agent/issue-101-1-7", BASE_REF: "agent/spec-100" },
    );

  test("names the original's ticket, and carries its points", (t) => {
    const run = open(t, "Closes #101, a ticket of spec #100.\n\nFixes #55 too.", ["points:3", "agent:in-progress"]);

    assert.equal(ticketNamedIn(run.body), 101);
    assert.match(run.calls, /^pr create .*--label needs-a-human --label points:3 /m);
    assert.doesNotMatch(run.calls, /agent:in-progress/);
  });

  test("names none, and has no points, when the original doesn't", (t) => {
    const run = open(t, "Bumps a library.", []);

    assert.equal(ticketNamedIn(run.body), null);
    assert.doesNotMatch(run.calls, /--label points:/);
  });
});

describe("a label that starts nothing", () => {
  const REVIEW_STEPS = ["Decide whether the label starts a review", "Decline the label"];
  const IMPLEMENT_STEPS = ["Decide whether the label starts the implementer", "Decline the label"];
  const history = { labelsAdded: [], comments: [resolvedMerge(HEAD, REVIEWED)] };
  const parent = (labels: string[]) => ({
    "api-graphql.json": {
      data: { repository: { issue: { parent: { number: 100, state: "OPEN", labels: { nodes: labels.map((name) => ({ name })) } } } } },
    },
  });

  test("agent:review on a spec's final pull request comes off, with a comment", (t) => {
    const files = { "history.json": { labelsAdded: [], comments: [] } };
    const run = runSteps(t, "agent-review.yml", REVIEW_STEPS, files, { BRANCH: "agent/spec-100" });

    assert.equal(run.output, "action=decline\n");
    assert.match(run.calls, /^pr edit 900 --remove-label agent:review\npr comment 900 /);
    assert.match(run.body, /^`agent:review` came off [^]*\n`factory:status`\n$/);
  });

  test("agent:review of a conflict an agent resolved there starts", (t) => {
    const run = runSteps(t, "agent-review.yml", [REVIEW_STEPS[0]], { "history.json": history }, { BRANCH: "agent/spec-100" });

    assert.equal(run.output, "action=start\n");
  });

  test("agent:implement on a spec's final pull request comes off, with a comment", (t) => {
    const run = runSteps(t, "agent-implement-pr.yml", IMPLEMENT_STEPS, {}, { BRANCH: "agent/spec-100" });

    assert.equal(run.output, "action=decline\n");
    assert.match(run.calls, /^pr edit 900 --remove-label agent:implement\npr comment 900 /);
    assert.match(run.body, /^`agent:implement` came off [^]*\n`factory:status`\n$/);
  });

  test("agent:implement on a ticket whose spec is being built comes off, with a comment", (t) => {
    const run = runSteps(t, "agent-implement.yml", IMPLEMENT_STEPS, parent(["agent:implement-spec"]));

    assert.equal(run.output, "action=decline\n");
    assert.match(run.calls, /\nissue edit 101 --remove-label agent:implement\nissue comment 101 /);
    assert.match(run.body, /^`agent:implement` came off [^]*\n`factory:status`\n$/);
  });

  test("agent:implement on any other ticket starts", (t) => {
    const noParent = { "api-graphql.json": { data: { repository: { issue: { parent: null } } } } };
    for (const files of [parent(["points:5"]), noParent]) {
      assert.equal(runSteps(t, "agent-implement.yml", [IMPLEMENT_STEPS[0]], files).output, "action=start\n");
    }
  });
});
