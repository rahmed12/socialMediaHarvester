// Runs the workflow steps that gather facts for, or report on, a spec's final
// pull request, in bash with a stand-in `gh` on the PATH: the decision module's
// facts are not type-checked, so only this shows one a step forgets.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { FACTORY_COMMITTER } from "./decide/factory.ts";
import { resultsAnswer } from "./decide/results.ts";
import { finalFacts, passedReview, resultFacts, specProgress, green, HEAD } from "./decide/test-facts.ts";
import { stepScript } from "./workflow-step.ts";

const repository = fileURLToPath(new URL("../../", import.meta.url));

/** GitHub's answers, by what the call's arguments contain; `gh` fails on any other call. */
type Answers = Record<string, unknown>;

const GH = `#!/usr/bin/env node
const { readFileSync, appendFileSync } = require("node:fs");
const { spawnSync } = require("node:child_process");
const args = process.argv.slice(2);
const root = process.env.RUNNER_TEMP;
appendFileSync(root + "/calls", args.slice(0, 3).join(" ") + "\\n");
const body = args.indexOf("--body-file");
if (body >= 0) appendFileSync(root + "/comments", readFileSync(args[body + 1]));
const answers = JSON.parse(readFileSync(root + "/answers.json", "utf8"));
const key = Object.keys(answers).find((part) => args.join(" ").includes(part));
if (key === undefined) { console.error("unexpected: gh " + args.join(" ")); process.exit(1); }
const jq = args.indexOf("--jq");
const run = spawnSync("jq", ["-c", jq >= 0 ? args[jq + 1] : "."], { input: JSON.stringify(answers[key]), encoding: "utf8" });
process.stdout.write(run.stdout);
process.stderr.write(run.stderr);
process.exit(run.status);
`;

/** Runs the step from the repository's root, with these files in RUNNER_TEMP; `read` gives one of them afterwards. */
function runStep(
  t: { after: (fn: () => void) => void },
  { workflow, step, answers, files = {}, env = {} }: {
    workflow: string;
    step: string;
    answers: Answers;
    files?: Record<string, unknown>;
    env?: Record<string, string>;
  },
) {
  const root = mkdtempSync(join(tmpdir(), "final-steps-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const [name, content] of Object.entries({ ...files, "answers.json": answers })) {
    writeFileSync(join(root, name), JSON.stringify(content));
  }
  writeFileSync(join(root, "gh"), GH);
  chmodSync(join(root, "gh"), 0o755);
  writeFileSync(join(root, "step.sh"), stepScript(workflow, step));
  const run = spawnSync("bash", [join(root, "step.sh")], {
    cwd: repository,
    encoding: "utf8",
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      GITHUB_OUTPUT: join(root, "output"),
      GH_REPO: "o/r",
      PR_NUMBER: "900",
      RUN_URL: "https://github.test/runs/1",
      ...env,
    },
  });
  assert.equal(run.status, 0, run.stderr);
  return (name: string) => readFileSync(join(root, name), "utf8");
}

test("the final pull request's facts hold the commits it takes to main, with their parents and author", (t) => {
  const read = runStep(t, {
    workflow: "agent-ci-result.yml",
    step: "Read how far its spec is, when it is a spec's final pull request",
    files: { "pr.json": { headRefName: "agent/spec-100", baseRefName: "main", head: HEAD, isCrossRepository: false, state: "OPEN" } },
    answers: {
      "issues/100/sub_issues": [{ number: 101, state: "closed" }],
      "pr list --base agent/spec-100": [],
      [`compare/main...${HEAD}`]: {
        total_commits: 1,
        commits: [{ sha: HEAD, parents: [{ sha: "a" }, { sha: "b" }], commit: { author: { name: FACTORY_COMMITTER } } }],
      },
    },
  });

  assert.deepEqual(JSON.parse(read("spec.json")), {
    number: 100,
    tickets: [{ number: 101, state: "CLOSED" }],
    pullRequests: [],
    commits: [{ sha: HEAD, parents: ["a", "b"], author: "agent-factory[bot]" }],
    commitCount: 1,
  });
});

test("the pull request's facts say when it opened, which a wait is timed from", (t) => {
  const read = runStep(t, {
    workflow: "agent-ci-result.yml",
    step: "Read the pull request",
    answers: {
      "pr view 900": {
        number: 900, state: "OPEN", createdAt: "2026-12-23T11:00:00Z", headRefOid: HEAD, headRefName: "agent/spec-100",
        baseRefName: "main", isCrossRepository: false, mergeable: "CONFLICTING", labels: [],
      },
    },
  });

  assert.equal(JSON.parse(read("pr.json")).createdAt, "2026-12-23T11:00:00Z");
});

test("a final pull request is a draft again only once the comment that lets it go ready again is posted", (t) => {
  const reopened = specProgress({ tickets: [{ number: 101, state: "OPEN" }] });
  const read = runStep(t, {
    workflow: "agent-ci-result.yml",
    step: "Act on the decision",
    files: { "next.json": resultsAnswer(finalFacts({ spec: reopened })) },
    answers: { "pr view 900": { isDraft: false }, "pr comment 900": {}, "pr ready --undo": {} },
  });

  assert.deepEqual(read("calls").trim().split("\n"), ["pr view 900", "pr comment 900", "pr ready --undo"]);
  assert.ok(read("comments").trimEnd().endsWith(`factory:draft ${HEAD}\``));
});

/** The merge decision on a small pull request that passed, with these final pull requests open. */
function mergeDecision(t: { after: (fn: () => void) => void }, finals: unknown[]) {
  const read = runStep(t, {
    workflow: "agent-ci-result.yml",
    step: "Decide whether it merges itself",
    files: { "facts.json": resultFacts({ ci: green, comments: [passedReview(HEAD)] }, { number: 801, baseRefName: "agent/spec-100" }) },
    answers: {
      "pulls/801/files": [],
      "pr list --head agent/spec-100": finals,
      "issues/900/events": [{ event: "labeled", label: { name: "agent:in-progress" }, created_at: "2026-12-23T11:50:00Z" }],
      "issues/900/comments": [],
      "issues/900 ": { labels: [{ name: "agent:in-progress" }] },
      "pr view 801": { changedFiles: 0, isDraft: true, body: "Closes #101." },
    },
    env: { PR_NUMBER: "801", SMALL_SAFE_MERGE_SWITCH: "" },
  });
  return JSON.parse(read("merge.json")).action;
}

test("a small pull request's merge is on hold while its spec's final one has an agent on it", (t) => {
  const final = { number: 900, isCrossRepository: false, labels: [{ name: "agent:in-progress" }] };

  assert.equal(mergeDecision(t, [final]), "hold");
  assert.equal(mergeDecision(t, [{ ...final, labels: [] }]), "merge");
  assert.equal(mergeDecision(t, []), "merge");
});

test("update-branch's report says the merge was pushed when only what follows the push failed", (t) => {
  for (const [result, decision, said] of [
    ["failure", "push", /The merge \*\*was pushed\*\*/],
    ["cancelled", "push", /The merge \*\*was pushed\*\*/],
    ["failure", "", /so nothing was pushed\./],
  ] as const) {
    const read = runStep(t, {
      workflow: "agent-update-branch.yml",
      step: "Report back on the pull request",
      answers: { "pr edit 900": {}, "pr comment 900": {} },
      env: {
        BRANCH: "agent/spec-100",
        BASE_REF: "main",
        CLAIM_RESULT: "success",
        UPDATE_RESULT: "success",
        PUSH_RESULT: result,
        DECISION: decision,
        REASON: "",
        REVIEW: "",
        REVIEW_REASON: "",
        REVIEW_MARKER: "",
      },
    });

    assert.match(read("comments"), said);
  }
});
