// Follows each way on that a stop's comment offers, with a stand-in `gh` that keeps the labels as GitHub does, the
// workflows' own steps and the real decision module: a label that is still on starts nothing when it is added again.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { nextMergeStep } from "./decide/merge-step.ts";
import { HEAD, NOW } from "./decide/test-facts.ts";
import { stepScript } from "./workflow-step.ts";

const repository = fileURLToPath(new URL("../..", import.meta.url));
const IMPLEMENT = "agent:implement";
const REVIEW = "agent:review";
const STOP = "needs-a-human";

interface State {
  labels: string[];
  labelsAdded: { label: string; at: string }[];
  comments: number;
}

/** Keeps the labels in state.json. Adding one that is on logs no event, as on GitHub; each other goes on a minute after the last. */
const GH = `#!/usr/bin/env node
const { readFileSync, writeFileSync } = require("node:fs");
const { execFileSync } = require("node:child_process");
const file = process.env.RUNNER_TEMP + "/state.json";
const args = process.argv.slice(2);
const line = args.join(" ");
const state = JSON.parse(readFileSync(file, "utf8"));
const named = state.labels.map((name) => ({ name }));
const answer = (json) => {
  const filter = args.includes("--jq") ? args[args.indexOf("--jq") + 1] : ".";
  process.stdout.write(execFileSync("jq", ["-r", filter], { input: JSON.stringify(json) }));
};
if (/^(pr|issue) edit /.test(line)) {
  const label = args[4];
  if (args[3] === "--remove-label") state.labels = state.labels.filter((on) => on !== label);
  else if (args[3] !== "--add-label") process.exit(1);
  else if (!state.labels.includes(label)) {
    state.labels.push(label);
    state.labelsAdded.push({ label, at: new Date(Date.parse("${NOW}") + state.labelsAdded.length * 60000).toISOString() });
  }
} else if (/^(pr|issue) comment /.test(line)) state.comments += 1;
else if (/^issue view /.test(line)) answer({ labels: named });
else if (/^pr view /.test(line)) {
  answer({ state: "OPEN", isDraft: true, headRefOid: "${HEAD}", headRefName: "agent/issue-101-1", baseRefName: "main",
    isCrossRepository: false, mergeable: "CONFLICTING", changedFiles: 1, labels: named });
} else if (/^api graphql /.test(line)) answer({ data: { repository: { issue: { parent: null } } } });
else if (line.includes("/events")) answer(state.labelsAdded.map(({ label, at }) => ({ event: "labeled", label: { name: label }, created_at: at })));
else if (line.includes("/comments") || line.includes("/files")) answer([]);
else if (line.includes("/runs?")) answer({ workflow_runs: [] });
else if (/^api repos\\/o\\/r\\/issues\\/\\d+ /.test(line)) answer({ labels: named });
else if (!/^label create /.test(line)) process.exit(1);
writeFileSync(file, JSON.stringify(state));
`;

type Test = { after: (fn: () => void) => void };

/** A ticket or pull request with a run on it, whose own label came off as it started. */
function underway(t: Test) {
  const root = mkdtempSync(join(tmpdir(), "after-a-stop-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  writeFileSync(join(root, "state.json"), JSON.stringify({ labels: [], labelsAdded: [], comments: 0 } satisfies State));
  writeFileSync(join(root, "gh"), GH);
  chmodSync(join(root, "gh"), 0o755);

  const run = (script: string, env: Record<string, string> = {}) => {
    const { status, stderr } = spawnSync("bash", ["-c", script], {
      cwd: repository,
      encoding: "utf8",
      env: {
        PATH: `${root}:${process.env.PATH}`,
        RUNNER_TEMP: root,
        GITHUB_OUTPUT: join(root, "output"),
        GH_REPO: "o/r",
        PR_NUMBER: "900",
        ISSUE_NUMBER: "900",
        GITHUB_SHA: HEAD,
        DEFAULT_BRANCH: "main",
        SPEC: "",
        BRANCH: "agent/issue-101-1",
        FALLBACK_BRANCH: "agent/issue-101-1-7",
        RUN_URL: "https://github.test/runs/1",
        ACTIONS_TOKEN: "actions",
        ...env,
      },
    });
    assert.equal(status, 0, stderr);
  };
  const state = (): State => JSON.parse(readFileSync(join(root, "state.json"), "utf8"));
  /** What the first job of the run `label` started does; its answer. */
  const check = (label: string, on: "ticket" | "pull request" = "pull request") => {
    const workflow = label === REVIEW ? "agent-review.yml" : on === "ticket" ? "agent-implement.yml" : "agent-implement-pr.yml";
    run(`.github/actions/pull-request-history/read-history 900 "$RUNNER_TEMP/history.json"`);
    run(stepScript(workflow, label === REVIEW ? "Decide whether the label starts a review" : "Decide whether the label starts the implementer"));
    const { action } = JSON.parse(readFileSync(join(root, "start.json"), "utf8")) as { action: string };
    if (action === "withdraw") run(stepScript(workflow, "Take the label off after a stop"));
    if (action === "start") run(stepScript(workflow, "Transition labels"));
    return action;
  };
  const it = {
    run,
    state,
    check,
    write: (name: string, content: object) => writeFileSync(join(root, name), JSON.stringify(content)),
    off: (label: string) => run(`gh pr edit 900 --remove-label ${label}`),
    /** Whether GitHub starts a run for it. */
    add: (label: string) => {
      const before = state().labelsAdded.length;
      run(`gh pr edit 900 --add-label ${label}`);
      return state().labelsAdded.length > before;
    },
  };
  it.add("agent:in-progress");
  return it;
}

type Underway = ReturnType<typeof underway>;

const FAILED = { CLAIM_RESULT: "success", IMPLEMENT_RESULT: "failure", PUSH_RESULT: "skipped", DECISION: "", REASON: "", PROBLEM: "", PR_URL: "", HELD: "", FALLBACK: "" };

/** Every place a review's or an implementer's run stops a pull request. */
const STOPS: Record<string, (it: Underway) => void> = {
  "a review that stops": (it) => {
    it.write("next.json", { action: "stop", reason: "A stop reason." });
    it.write("pr.json", { state: "OPEN" });
    it.run(stepScript("agent-review.yml", "Act on the decision"));
  },
  "a review whose last job broke": (it) => it.run(stepScript("agent-review.yml", "Stop for a person when no decision was made")),
  "an implementer that failed": (it) => it.run(stepScript("agent-implement-pr.yml", "Report back on the pull request"), FAILED),
  "an implementer whose report failed": (it) =>
    it.run(stepScript("agent-implement-pr.yml", "Stop for a person when reporting or the review's start failed")),
  "a merge step that stops": (it) =>
    it.run(stepScript("agent-merge.yml", "Report back on the pull request"), { JOB_RESULT: "success", ACTION: "stop", REASON: "CI failed." }),
  "a merge step whose report failed": (it) => it.run(stepScript("agent-merge.yml", "Stop for a person when reporting failed")),
  "a conflict before the review": (it) => it.run(".github/actions/send-to-review/send-to-review 900"),
};
const byThePerson = (it: Underway) => void it.add(STOP);

/** Labels on while the run stops. GitHub keeps one run waiting, the last one's, and drops the one before it. */
const BOTH = [IMPLEMENT, REVIEW];

/** Each way on that the stop's comment offers starts what it says, from the pull request as the stop left it. */
function everyWayOnWorks(it: Underway, what: string) {
  const stopped = it.state();
  for (const label of [IMPLEMENT, REVIEW]) {
    it.write("state.json", stopped);
    assert.ok(it.state().labels.includes(STOP), `${what}: the stop stands`);
    assert.ok(it.add(label), `${what}: ${label} is off, so adding it starts a run`);
    assert.equal(it.check(label), "start", `${what}: ${label}`);
    assert.deepEqual(it.state().labels, ["agent:in-progress"], what);
  }
  it.write("state.json", stopped);
  assert.ok(it.add("agent:merge"));
  const { labels, labelsAdded } = it.state();
  const step = (labels: string[], baseRefName = "agent/spec-100") => nextMergeStep({
    now: NOW, headSince: NOW, unknownSince: null, approved: null, refused: 0, spec: null, defaultBranch: "main", labelsAdded,
    ci: { commit: HEAD, conclusion: "success", startedAt: NOW, url: "https://github.test/runs/2" },
    pullRequest: { state: "OPEN", head: HEAD, headRefName: "agent/issue-101-1", baseRefName, isCrossRepository: false, mergeable: "MERGEABLE", labels },
  });
  assert.equal(step(labels).action, "unpark", what);
  assert.equal(step(labels.filter((label) => label !== STOP)).action, "merge", what);
  assert.equal(step(labels, "main").action, "decline", what);
}

describe("a pull request stopped with a label queued", () => {
  for (const [who, stop] of Object.entries({ ...STOPS, "the maintainer": byThePerson })) {
    test(`${who}: the queued run takes the label off and says nothing, and every way on works`, (t) => {
      // A run's own stop takes both off, whichever were queued.
      for (const queued of stop === byThePerson ? [[IMPLEMENT], [REVIEW]] : [BOTH]) {
        const it = underway(t);
        for (const label of queued) it.add(label);
        stop(it);
        it.off("agent:in-progress");
        const { comments } = it.state();
        assert.match(it.check(queued.at(-1)!), /^(withdraw|nothing)$/);
        assert.equal(it.state().comments, comments);
        everyWayOnWorks(it, queued.join(", then "));
      }
    });
  }

  for (const [who, stop] of Object.entries(STOPS)) {
    test(`${who}: also when the queued run was cancelled, so nothing answers its label`, (t) => {
      const it = underway(t);
      for (const label of BOTH) it.add(label);
      stop(it);
      it.off("agent:in-progress");
      everyWayOnWorks(it, who);
    });
  }
});

describe("a ticket stopped with agent:implement queued", () => {
  const fail = (it: Underway) => it.run(stepScript("agent-implement.yml", "Report back on the ticket"), FAILED);
  for (const [who, stop, runs] of [
    ["a build that failed", fail, true],
    ["a build that failed, and the queued run was cancelled", fail, false],
    ["the maintainer", byThePerson, true],
  ] as const) {
    test(`${who}: adding it again starts a build`, (t) => {
      const it = underway(t);
      it.add(IMPLEMENT);
      stop(it);
      it.off("agent:in-progress");
      if (runs) assert.match(it.check(IMPLEMENT, "ticket"), /^(withdraw|nothing)$/);

      assert.deepEqual(it.state().labels, [STOP]);
      assert.ok(it.add(IMPLEMENT));
      assert.equal(it.check(IMPLEMENT, "ticket"), "start");
      assert.deepEqual(it.state().labels, ["agent:in-progress"]);
    });
  }
});

test("a stop between a run's decision and its labels stays on", (t) => {
  for (const [workflow, label] of [["agent-implement.yml", IMPLEMENT], ["agent-implement-pr.yml", IMPLEMENT], ["agent-review.yml", REVIEW]]) {
    const it = underway(t);
    it.add(label);
    it.run(`.github/actions/pull-request-history/read-history 900 "$RUNNER_TEMP/history.json"`);
    it.add(STOP);
    it.run(stepScript(workflow, "Transition labels"));

    assert.deepEqual(it.state().labels, ["agent:in-progress", STOP], workflow);
  }
});
