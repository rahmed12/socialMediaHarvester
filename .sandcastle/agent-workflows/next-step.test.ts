// Runs the steps that start the next step on a ticket's pull request, in bash with a stand-in `gh` and the real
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
      ACTIONS_TOKEN: "actions",
      ...env,
    },
  });
  const read = (name: string) => (existsSync(join(root, name)) ? readFileSync(join(root, name), "utf8") : "");
  return { ...run, calls: read("calls").split("\n").filter(Boolean), comments: read("comments"), next: read("next.json") };
}

const act = (t: Parameters<typeof runScript>[0], next: object, files: Record<string, unknown> = {}, env = {}) =>
  runScript(
    t,
    stepScript("agent-review.yml", "Act on the decision"),
    { "next.json": next, "pr.json": { state: "OPEN" }, "github.json": { isDraft: true, labels: [] }, ...files },
    env,
  );

test("a merge is asked for once agent:in-progress is off, with a label that starts nothing and a run that names the commit", (t) => {
  assert.deepEqual(act(t, { action: "merge", commit: HEAD, reason: "Both passed." }).calls, [
    "pat: pr ready 900",
    "actions: pr comment 900",
    "pat: pr edit 900 --remove-label agent:in-progress",
    "pat: pr edit 900 --remove-label agent:merge",
    "actions: api --method POST repos/o/r/issues/900/labels -f labels[]=agent:merge --silent",
    `pat: workflow run agent-merge.yml --ref main -f pr=900 -f commit=${HEAD}`,
  ]);
});

test("a merge run that could not be started takes agent:merge off again and fails the step, so a person is asked", (t) => {
  const failed = act(t, { action: "merge", commit: HEAD, reason: "" }, {}, { FAILS: "workflow run" });

  assert.notEqual(failed.status, 0);
  assert.equal(failed.calls.at(-1), "pat: pr edit 900 --remove-label agent:merge");
});

test("one left to the maintainer goes ready, with the reason and no label", (t) => {
  const run = act(t, { action: "ready", reason: "It is yours to merge." });

  assert.deepEqual(run.calls, ["pat: pr ready 900", "actions: pr comment 900"]);
  assert.match(run.comments, /^It is yours to merge\./);
});

test("failed CI goes to the implementer in a comment from the maintainer's account, which its run reads", (t) => {
  const run = act(t, { action: "implement", failedRun: 7, reason: "Try 2 of 3: CI failed." }, { "failing-log.md": "the log\n" });

  assert.deepEqual(run.calls.slice(-3), ["pat: pr edit 900 --remove-label agent:implement", "pat: pr edit 900 --add-label agent:implement", "pat: pr comment 900"]);
  assert.match(run.comments, /^Try 2 of 3: CI failed\.\n\nthe log\n/);
});

test("a stop's reason comes from github-actions[bot], as the last status the spec quotes, and only CI's log from the maintainer's account", (t) => {
  const run = act(t, { action: "stop", failedRun: 7, reason: "All 3 tries are used up." }, { "failing-log.md": "the log\n" });

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls.slice(-2), ["pat: pr comment 900", "actions: pr comment 900"]);
  assert.match(run.comments, /the log\n[^]*Review stopped for a person[^]*All 3 tries are used up\.\n$/);
});

test("one a person took over, or merged, keeps its labels", (t) => {
  assert.deepEqual(act(t, { action: "nothing", reason: "Left." }).calls, ["actions: pr comment 900"]);
  assert.deepEqual(act(t, { action: "nothing", reason: "Merged." }, { "pr.json": { state: "MERGED" } }).calls, []);
});

test("review's last job reads the head and the conflict afresh, not as the wait for CI left them", (t) => {
  const pr = { state: "OPEN", headRefOid: HEAD, headRefName: "agent/issue-101-1", baseRefName: "main", isCrossRepository: false, mergeable: "MERGEABLE", labels: [] };
  const after = (now: object) => {
    const run = runScript(
      t,
      stepScript("agent-review.yml", "Decide what happens next"),
      { "github.json": { ...pr, ...now }, "history.json": { labelsAdded: [], comments: [] } },
      {
        WAITED: JSON.stringify({ action: "implement", reason: "CI failed.", failedRun: 7 }),
        CLAIM_RESULT: "success", REVIEW_RESULT: "success", PUSH_RESULT: "success",
        DECISION: "nothing", REASON: "", FALLBACK: "", FALLBACK_URL: "", PUSHED_HEAD: "", HEAD_SHA: HEAD,
        BRANCH: "agent/issue-101-1", FALLBACK_BRANCH: "agent/issue-101-1-7",
      },
    );
    assert.equal(run.status, 0, run.stderr);
    return JSON.parse(run.next).action;
  };

  assert.equal(after({}), "implement");
  assert.equal(after({ mergeable: "CONFLICTING" }), "stop");
});

test("a stop during a review on a pull request into a spec's branch stays, and no label goes on, whatever the review found", (t) => {
  const FOUND = { left: { fixed: false, answer: "By id." }, fixed: { fixed: true, answer: null } };
  for (const [found, finding] of Object.entries(FOUND)) {
    const next = found === "left" ? "implement" : "review";
    const finish = (labels: string[]) =>
      runScript(
        t,
        `mkdir -p "$RUNNER_TEMP/handover/results"
        cp "$RUNNER_TEMP/result.json" "$RUNNER_TEMP/handover/results/review-result.json"
        echo "## Standards: PASS" > "$RUNNER_TEMP/handover/results/review-verdict.md"
        ${stepScript("agent-review.yml", "Decide what happens next")}
        ${stepScript("agent-review.yml", "Act on the decision")}`,
        {
          "github.json": {
            state: "OPEN", isDraft: true, headRefOid: HEAD, headRefName: "agent/issue-101-1", baseRefName: "agent/spec-100",
            isCrossRepository: false, mergeable: "MERGEABLE", labels: labels.map((name) => ({ name })),
          },
          "history.json": { labelsAdded: [], comments: [] },
          "result.json": { findings: [{ summary: "Which order", severity: "serious", stop: null, ...finding }], risk: null, door: null },
        },
        {
          WAITED: JSON.stringify({ action: next, reason: "Try 2 of 3." }), CLAIM_RESULT: "success", REVIEW_RESULT: "success", PUSH_RESULT: "success",
          DECISION: "nothing", REASON: "", FALLBACK: "", FALLBACK_URL: "", PUSHED_HEAD: "", HEAD_SHA: HEAD,
          BRANCH: "agent/issue-101-1", FALLBACK_BRANCH: "agent/issue-101-1-7",
        },
      );

    const goesOn = finish(["agent:in-progress"]);
    assert.equal(goesOn.status, 0, goesOn.stderr);
    assert.deepEqual(goesOn.calls.slice(-2), [`pat: pr edit 900 --add-label agent:${next}`, "actions: pr comment 900"]);

    const stopped = finish(["agent:in-progress", "needs-a-human"]);
    assert.equal(stopped.status, 0, stopped.stderr);
    assert.deepEqual(stopped.calls, ["actions: pr comment 900"], found);
    assert.match(stopped.comments, /^`needs-a-human` went on during this run/);
  }
});

/** What `failing-log 7` writes when gh prints `log`, or fails when it is null. */
function failingLog(t: Parameters<typeof runScript>[0], log: string | null): string {
  const root = mkdtempSync(join(tmpdir(), "failing-log-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  writeFileSync(join(root, "log"), log ?? "");
  writeFileSync(join(root, "gh"), `#!/usr/bin/env bash\ncat "$RUNNER_TEMP/log"\n${log === null ? "exit 1" : ""}\n`);
  chmodSync(join(root, "gh"), 0o755);
  const run = spawnSync("bash", [".github/actions/failing-log/failing-log", "7", join(root, "out.md")], {
    cwd: repository,
    encoding: "utf8",
    env: { PATH: `${root}:${process.env.PATH}`, RUNNER_TEMP: root },
  });
  assert.equal(run.status, 0, run.stderr);
  return readFileSync(join(root, "out.md"), "utf8");
}

test("a failing log that is empty, as after a lost runner, says so like one that can't be read, so the implementer still hears of it", (t) => {
  for (const log of [null, "", "\n \n"]) assert.match(failingLog(t, log), /^The failing log could not be read\.$/m, JSON.stringify(log));
  assert.match(failingLog(t, "lint\tRun shellcheck\t2026-12-27T23:00:00.0Z SC2086\n"), /^#### lint \/ Run shellcheck\n\n~~~~~text\nSC2086\n/);
});

test("a failed browser smoke test is named, with its message, also when gh prints the whole job and not only the failed step", (t) => {
  const line = (text: string) => `Browser smoke tests (./mvnw verify -Psmoke)\tUNKNOWN STEP\t2026-12-28T17:41:26.8607699Z ${text}\n`;
  // Shortened from a real run, whose clean-up after the failed step was 77 lines and Maven's output before it 53.
  const failed = [
    "  1) [chromium] › tests/sign-in.spec.js:35:1 › signing out ends the session and says so ────────────",
    "    Error: expect(locator).toHaveText(expected) failed",
    '    Expected: "You have been signed out."',
    '    Received: "You are signed out."',
    "  1 failed",
    ...Array(53).fill("[INFO] "),
    "[ERROR] Failed to execute goal org.apache.maven.plugins:maven-failsafe-plugin:3.6.1:verify (default) on project social-media-harvester: There are test failures.",
    "##[error]Process completed with exit code 1.",
  ];
  const cleanUp = ["##[group]Run actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9", ...Array(76).fill("Post job cleanup.")];
  const otherJob = "CI passed\tNo job failed or was cancelled\t2026-12-28T17:42:21.7037555Z ##[error]Job smoke: failure.\n";

  assert.equal(
    failingLog(t, [...failed, ...cleanUp].map(line).join("") + otherJob),
    `#### Browser smoke tests (./mvnw verify -Psmoke) / UNKNOWN STEP\n\n~~~~~text\n${failed.join("\n")}\n~~~~~\n\n` +
      "#### CI passed / No job failed or was cancelled\n\n~~~~~text\n##[error]Job smoke: failure.\n~~~~~\n\n",
  );
});

test("a failing log leaves out only the clean-up after a failure, not a later step's output or what follows a harmless error", (t) => {
  const log = (...lines: string[]) => failingLog(t, lines.map((text) => `Build\tUNKNOWN STEP\t2026-12-28T17:41:26.8607699Z ${text}\n`).join(""));
  const part = (...lines: string[]) => `#### Build / UNKNOWN STEP\n\n~~~~~text\n${lines.join("\n")}\n~~~~~\n\n`;
  const upload = "##[group]Run actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9";
  const summary = ["##[error]Process completed with exit code 1.", '##[group]Run summary="$RUNNER_TEMP/test-summary.txt"', "Java (Surefire): 900 tests, 1 failed"];

  assert.equal(log(...summary, upload, "Post job cleanup."), part(...summary));
  assert.equal(log("##[error]harmless", "the runner's last line"), part("##[error]harmless", "the runner's last line"));
  assert.equal(log(upload, "##[error]No space left", "Post job cleanup."), part(upload, "##[error]No space left"));
});

test("a stop since the decision keeps the next label off, and a comment says so", (t) => {
  for (const action of ["implement", "review"]) {
    const run = act(t, { action, reason: "Try 2 of 3: CI failed." }, { "github.json": { isDraft: true, labels: [{ name: "needs-a-human" }] } });

    assert.equal(run.status, 0, run.stderr);
    assert.ok(run.calls.every((call) => !call.includes("--add-label")), action);
    // Not a comment that starts "Try", which a later stop would list as a try.
    assert.match(run.comments, new RegExp(`^\`needs-a-human\` went on meanwhile, so \`agent:${action}\` did not\\.\n\nTry 2 of 3`));
  }
});

test("a last look for a stop that fails puts no label on, and fails the step", (t) => {
  const run = runScript(t, `gh() { [ "$1 $2" != "pr view" ] && command gh "$@"; }; export -f gh; .github/actions/labels/start-next 900 agent:implement "$RUNNER_TEMP/said.md"`, {
    "said.md": "Try 2 of 3.",
  });

  assert.notEqual(run.status, 0);
  assert.deepEqual(run.calls, ["pat: pr edit 900 --remove-label agent:implement"]);
});

test("a stop names the label it took off, and none that was not on", (t) => {
  const stop = (labels: string[]) => {
    const run = act(t, { action: "stop", reason: "A stop reason." }, { "github.json": { isDraft: true, labels: labels.map((name) => ({ name })) } });
    assert.equal(run.status, 0, run.stderr);
    return run.comments;
  };

  assert.match(stop(["agent:implement"]), /A stop reason\.\n\n`agent:implement` was waiting and came off with this stop\. Add it again if you still want it\.\n$/);
  assert.doesNotMatch(stop(["agent:in-progress"]), /came off/);
});

const send = (t: Parameters<typeof runScript>[0], mergeable: string) =>
  runScript(t, ".github/actions/send-to-review/send-to-review 900", {
    "github.json": { state: "OPEN", headRefOid: HEAD, headRefName: "agent/issue-101-1", baseRefName: "main", mergeable, changedFiles: 1, labels: [] },
  });

test("a pull request goes to review with a comment saying which try it is", (t) => {
  const run = send(t, "MERGEABLE");

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls, ["pat: pr edit 900 --remove-label agent:review", "pat: pr edit 900 --add-label agent:review", "actions: pr comment 900"]);
  assert.match(run.comments, /^Try 1 of 3 starts/);
});

test("one that conflicts gets needs-a-human, not a label that would start nothing", (t) => {
  const run = send(t, "CONFLICTING");

  assert.deepEqual(run.calls.slice(1), [
    "pat: pr edit 900 --remove-label agent:implement",
    "pat: pr edit 900 --remove-label agent:review",
    "pat: pr edit 900 --add-label needs-a-human",
    "actions: pr comment 900",
  ]);
  assert.match(run.comments, /conflicts with `main`/);
});

test("a stop between the answer and the label keeps agent:review off, and a comment says so", (t) => {
  // `gh` answers the first read without the stop, and each later one with it.
  const pr = { state: "OPEN", headRefOid: HEAD, headRefName: "agent/issue-101-1", baseRefName: "main", mergeable: "MERGEABLE", changedFiles: 1, labels: [] };
  const stopsNow = `gh() { command gh "$@"; local s=$?; case "$1 $2" in "pr view") jq '.labels = [{name: "needs-a-human"}]' "$RUNNER_TEMP/github.json" > "$RUNNER_TEMP/n" && mv "$RUNNER_TEMP/n" "$RUNNER_TEMP/github.json" ;; esac; return $s; }; export -f gh; `;
  const run = runScript(t, `${stopsNow}.github/actions/send-to-review/send-to-review 900`, { "github.json": pr });

  assert.equal(run.status, 0, run.stderr);
  assert.ok(run.calls.every((call) => !call.includes("--add-label")));
  assert.match(run.comments, /^`needs-a-human` went on meanwhile, so `agent:review` did not\./);
});
