// Runs agent-merge.yml's two scripts in bash with a stand-in `gh` and `sleep`
// on the PATH: that every fact the decision module asks for is read, that the
// facts are read again on each poll, and what the run does to the pull request.
import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { CI_LIMIT, CI_START_LIMIT, MERGEABLE_LIMIT } from "./decide/ci-wait.ts";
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
  /** Its labels; `agent:merge` alone when left out. */
  labels?: string[];
  /** Every label added so far, a minute apart, oldest first; `agent:merge` alone when left out. */
  added?: string[];
  /** Reading the pull request fails. */
  unread?: boolean;
}

/**
 * Logs what changes the pull request, with the token it was done with, and
 * fails on a call it does not know. `sleep` moves on to the next poll; the
 * last one repeats. A `needs-a-human` taken off stays off for as many polls as list no later one.
 */
const GH = `#!/usr/bin/env node
const { readFileSync, appendFileSync, existsSync, writeFileSync } = require("node:fs");
const { spawnSync } = require("node:child_process");
const args = process.argv.slice(2);
const line = args.join(" ");
const root = process.env.RUNNER_TEMP;
const polls = JSON.parse(readFileSync(root + "/polls.json", "utf8"));
const slept = existsSync(root + "/slept") ? readFileSync(root + "/slept", "utf8").length : 0;
const poll = { head: "${HEAD}", state: "OPEN", mergeable: "MERGEABLE", isDraft: false, ci: "success", labels: ["agent:merge"], added: ["agent:merge"], ...polls[Math.min(slept, polls.length - 1)] };
const unparked = existsSync(root + "/unparked") ? Number(readFileSync(root + "/unparked", "utf8")) : 0;
const stops = poll.added.filter((name) => name === "needs-a-human").length;
if (stops <= unparked) poll.labels = poll.labels.filter((name) => name !== "needs-a-human");
if (args[1] === "edit" && args[3] === "--remove-label" && args[4] === "needs-a-human") writeFileSync(root + "/unparked", String(stops));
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
    isCrossRepository: false, isDraft: poll.isDraft, mergeable: poll.mergeable, labels: poll.labels.map((name) => ({ name })),
  });
}
if (line.includes("workflows/ci.yml/runs?head_sha=" + poll.head + "&event=pull_request")) {
  const done = poll.ci !== "running";
  answer({ workflow_runs: poll.ci === null ? [] : [{
    created_at: "2026-12-23T11:00:00Z", run_started_at: process.env.TEST_CLOCK || new Date().toISOString(), head_sha: poll.head,
    status: done ? "completed" : "in_progress", conclusion: done ? poll.ci : null, html_url: "https://github.test/runs/2",
  }, {
    created_at: "2026-12-23T10:00:00Z", run_started_at: "2026-12-23T10:00:00Z", head_sha: poll.head,
    status: "completed", conclusion: poll.ci === "failure" ? "success" : "failure", html_url: "https://github.test/runs/older",
  }] });
}
if (line.startsWith("api --paginate repos/o/r/issues/900/events")) {
  answer([{ event: "unlabeled", label: { name: "needs-a-human" }, created_at: "2026-12-23T12:00:00Z" },
    ...poll.added.map((name, i) => ({ event: "labeled", label: { name }, created_at: new Date(Date.UTC(2026, 11, 23, 10, i)).toISOString() }))]);
}
if (args[0] === "label") process.exit(0);
if (!/^pr (edit|ready|merge|comment) /.test(line)) { console.error("unexpected: gh " + line); process.exit(1); }
const body = args.indexOf("--body-file");
if (body >= 0) appendFileSync(root + "/comments", readFileSync(args[body + 1]));
appendFileSync(root + "/calls", process.env.GH_TOKEN + ": " + line.replace(/ --body-file .*/, "") + "\\n");
if (process.env.UNPARK_FAILS && args[4] === "needs-a-human") process.exit(1);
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
  // With TEST_CLOCK, a clock that each `sleep` moves on by a minute.
  executable(
    "date",
    `#!/usr/bin/env bash
[ -n "\${TEST_CLOCK:-}" ] || exec /usr/bin/env PATH="\${PATH#*:}" date "$@"
slept="$(cat "$RUNNER_TEMP/slept" 2> /dev/null || true)"
exec /usr/bin/env PATH="\${PATH#*:}" date -d "$TEST_CLOCK + \${#slept} minutes" "$@"
`,
  );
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
      ACTIONS_TOKEN: "actions",
      DEFAULT_BRANCH: "main",
      TEST_BRANCH: "agent/issue-101-1",
      APPROVED: "",
      ...env,
    },
  });
  const read = (name: string) => (existsSync(join(root, name)) ? readFileSync(join(root, name), "utf8") : "");
  return { ...run, calls: read("calls").split("\n").filter(Boolean), comments: read("comments"), output: read("output"), slept: read("slept").length };
}

const WAIT = "Wait for CI on the head, then merge exactly that commit";
const wait = (t: Parameters<typeof runStep>[0], polls: Poll[], env: Record<string, string> = {}) =>
  runStep(t, { step: WAIT, polls, env: { GH_TOKEN: "reads", MERGE_TOKEN: "pat", ...env } });

const UNPARK = "pat: pr edit 900 --remove-label needs-a-human";
const merge = (commit: string) => `pat: pr merge 900 --squash --match-head-commit ${commit}`;

test("waits while CI registers and runs, then marks a draft ready and merges the commit CI passed on", (t) => {
  const run = wait(t, [{ ci: null }, { ci: "running" }, { ci: "success", isDraft: true }]);

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls, ["pat: pr ready 900", merge(HEAD)]);
  assert.match(run.output, /^action=merge\nreason=Merged at c0ffee0/);
});

test("a commit pushed as it merges waits for its own CI", (t) => {
  const run = wait(t, [{ head: OLD_HEAD, refuses: true }, { ci: "running" }, { ci: "failure" }]);

  assert.deepEqual(run.calls, [merge(OLD_HEAD)]);
  assert.match(run.output, /action=stop\nreason=\[CI\]\(https:\/\/github.test\/runs\/2\) failed on c0ffee0/);
});

test("an agent label there at the first look, or added while it waits for CI, ends the run without a merge", (t) => {
  for (const label of ["agent:in-progress", "agent:review", "agent:implement"]) {
    const busy = { labels: ["agent:merge", label] };
    for (const polls of [[busy, {}], [{ ci: "running" }, busy, {}]]) {
      const run = wait(t, polls);

      assert.equal(run.status, 0, run.stderr);
      assert.deepEqual(run.calls, []);
      assert.match(run.output, new RegExp(`^action=decline\nreason=.*It has \`${label}\`, so something is still working on it`));
    }
  }
});

test("a stop that another run took off again between two looks still stops the merge", (t) => {
  const added = ["agent:implement", "agent:merge", "needs-a-human", "agent:in-progress"];

  // The queued run is at work, or has ended too.
  assert.match(wait(t, [{ ci: "running" }, { labels: ["agent:merge", "agent:in-progress"], added }, { added }]).output, /^action=decline\n/);
  const run = wait(t, [{ ci: "running" }, { added }]);
  assert.match(run.output, /^action=stop\nreason=`needs-a-human` went on after `agent:merge`/);
  assert.deepEqual(run.calls, []);
});

test("needs-a-human added while the merge waits stops the merge", (t) => {
  const run = wait(t, [
    { ci: "running" },
    { isDraft: true, labels: ["agent:merge", "needs-a-human"], added: ["agent:merge", "needs-a-human"] },
  ]);

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls, []);
  assert.match(run.output, /^action=stop\nreason=`needs-a-human` went on after `agent:merge`/);
});

test("a commit pushed after the review that asked for the merge is not merged, though CI passed on it", (t) => {
  const run = wait(t, [{ ci: "success" }], { APPROVED: OLD_HEAD });

  assert.deepEqual(run.calls, []);
  assert.match(run.output, /^action=stop\nreason=c0ffee0 was pushed after the review of 1111111/);
  assert.deepEqual(wait(t, [{ ci: "success" }], { APPROVED: HEAD }).calls, [merge(HEAD)]);
});

test("needs-a-human there at the first look counts by when it went on: after agent:merge it stops, before it merges", (t) => {
  const labels = ["agent:merge", "needs-a-human"];

  assert.deepEqual(wait(t, [{ labels, added: ["agent:merge", "needs-a-human"] }]).calls, []);
  assert.deepEqual(wait(t, [{ labels, added: ["needs-a-human", "agent:merge"] }]).calls, [UNPARK, merge(HEAD)]);
});

test("the maintainer's label takes needs-a-human off at once, before CI ended, and one added after that stops the merge", (t) => {
  const answered = { labels: ["agent:merge", "needs-a-human"], added: ["needs-a-human", "agent:merge"] };
  const running = { ...answered, ci: "running" };

  assert.deepEqual(wait(t, [running, running, answered]).calls, [UNPARK, merge(HEAD)]);
  const again = { ...answered, added: [...answered.added, "needs-a-human"] };
  const run = wait(t, [running, again]);
  assert.deepEqual(run.calls, [UNPARK]);
  assert.match(run.output, /^action=stop\nreason=`needs-a-human` went on after `agent:merge`/);
  // Put on by hand as the review asked for its merge.
  assert.deepEqual(wait(t, [answered], { APPROVED: HEAD }).calls, []);
});

test("a needs-a-human that will not come off ends the run at the first try, and merges nothing", (t) => {
  const run = wait(t, [{ labels: ["agent:merge", "needs-a-human"], added: ["needs-a-human", "agent:merge"] }], { UNPARK_FAILS: "1" });

  // Not `notEqual(0)`: a step that ignores the failure tries again until the time limit, which is no 0 either.
  assert.equal(run.status, 1);
  assert.deepEqual(run.calls, [UNPARK]);
});

test("a label turned away leaves needs-a-human on", (t) => {
  const stopped = { labels: ["agent:merge", "needs-a-human"], added: ["needs-a-human", "agent:merge"] };

  assert.deepEqual(wait(t, [stopped], { TEST_BRANCH: "fix-login" }).calls, []);
  assert.deepEqual(wait(t, [{ ...stopped, labels: [...stopped.labels, "agent:review"] }]).calls, []);
});

test("no other workflow's run can replace a merge run that waits its turn: it shares its group with none", () => {
  const groups = readdirSync(join(repository, ".github/workflows")).flatMap((file) =>
    [...readFileSync(join(repository, ".github/workflows", file), "utf8").matchAll(/^ +group: (.*)$/gm)].map(([, group]) => ({
      file,
      prefixes: [...group.matchAll(/agent-[a-z-]+/g)].map(([prefix]) => prefix),
    })),
  );
  const own = groups.filter(({ file }) => file === "agent-merge.yml").flatMap(({ prefixes }) => prefixes);
  const others = groups.filter(({ file }) => file !== "agent-merge.yml").flatMap(({ prefixes }) => prefixes);

  assert.ok(own.length > 0 && others.includes("agent-pr-"), "read no groups");
  assert.deepEqual(own.filter((prefix) => others.includes(prefix)), []);
});

test("a merge GitHub keeps refusing stops after three tries", (t) => {
  const run = wait(t, [{ refuses: true }]);

  assert.deepEqual(run.calls, [merge(HEAD), merge(HEAD), merge(HEAD)]);
  assert.match(run.output, /action=stop\nreason=GitHub refused to merge c0ffee0 3 times/);
});

test("a conflict that appears while it waits is recognised, not waited out", (t) => {
  const run = wait(t, [{ ci: "running" }, { ci: "running", mergeable: "UNKNOWN" }, { ci: "running", mergeable: "CONFLICTING" }]);

  assert.deepEqual(run.calls, []);
  assert.match(run.output, /action=stop\nreason=c0ffee0 conflicts with `main`/);
});

test("a person's pull request is left as it is", (t) => {
  const run = wait(t, [{}], { TEST_BRANCH: "fix-login" });

  assert.deepEqual(run.calls, []);
  assert.match(run.output, /^action=decline\n/);
});

test("GitHub not answering is tried again, and fails the step after five times in a row", (t) => {
  const four = Array.from({ length: 4 }, () => ({ unread: true }));
  assert.equal(wait(t, [...four, { ci: "running" }, ...four, {}]).status, 0);
  const run = wait(t, [{ unread: true }]);
  assert.notEqual(run.status, 0);
  assert.equal(run.output, "");
});

test("mergeability GitHub never works out stops after its limit, not at the job's", (t) => {
  // Each poll is a minute after the last by this clock.
  const run = wait(t, [{ ci: "running" }, { mergeable: "UNKNOWN" }], { TEST_CLOCK: "2026-12-23T11:00:00Z" });

  assert.match(run.output, /action=stop\nreason=GitHub has not worked out in 15 minutes whether c0ffee0 merges/);
  // One poll before it was unknown, then 15 minutes that are not over, then one more.
  assert.equal(run.slept, 17);
});

test("mergeability worked out in between starts that limit again", (t) => {
  const unknown = Array.from({ length: 10 }, () => ({ mergeable: "UNKNOWN" }));
  const run = wait(t, [...unknown, { ci: "running" }, ...unknown, {}], { TEST_CLOCK: "2026-12-23T11:00:00Z" });

  assert.match(run.output, /^action=merge\n/);
});

test("a new head gets its own time for CI to start, and its own tries at the merge", (t) => {
  const none = (head: string) => Array.from({ length: 10 }, () => ({ head, ci: null }));
  assert.match(wait(t, [...none(OLD_HEAD), ...none(HEAD), {}], { TEST_CLOCK: "2026-12-23T11:00:00Z" }).output, /^action=merge\n/);

  const refused = { head: OLD_HEAD, refuses: true };
  const run = wait(t, [refused, refused, { refuses: true }, {}]);
  assert.deepEqual(run.calls, [merge(OLD_HEAD), merge(OLD_HEAD), merge(HEAD), merge(HEAD)]);
  assert.match(run.output, /^action=merge\n/);
});

test("the job has time for every wait after another, so the last one still ends with its own reason", () => {
  const workflow = readFileSync(join(repository, ".github/workflows/agent-merge.yml"), "utf8");
  const job = Number(/timeout-minutes: (\d+)/.exec(workflow)?.[1]);
  const waits = (CI_START_LIMIT + CI_LIMIT + MERGEABLE_LIMIT) / 60_000;

  assert.ok(waits + 10 <= job, `${waits} minutes of waits in a job of ${job}`);
});

const finish = (t: Parameters<typeof runStep>[0], env: Record<string, string>, poll: Poll = {}) =>
  runStep(t, { step: "Report back on the pull request", polls: [poll], env: { GH_TOKEN: "pat", JOB_RESULT: "success", ACTION: "", REASON: "", ...env } });

/** Both agent labels come off first: left on, neither would start anything when it is added again. */
const STOPPED = ["--remove-label agent:implement", "--remove-label agent:review", "--add-label needs-a-human"].map((edit) => `pat: pr edit 900 ${edit}`).concat("actions: pr comment 900");

test("a stop puts needs-a-human on, with the reason", (t) => {
  const run = finish(t, { ACTION: "stop", REASON: "CI failed." });

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(run.calls, STOPPED);
  assert.match(run.comments, /^CI failed\.\n\nSettle it, then add `agent:merge` again\.\n\n\[Logs\]/);
});

test("a cancelled run puts needs-a-human on, naming the step that stopped", (t) => {
  const run = finish(t, { JOB_RESULT: "cancelled" });

  assert.deepEqual(run.calls, STOPPED);
  assert.match(run.comments, /^Waiting for CI and merging was cancelled/);
});

test("a merge is commented on, by who may on a locked one; a run lost after it says nothing", (t) => {
  assert.deepEqual(finish(t, { ACTION: "merge", REASON: "Merged." }, { state: "MERGED" }).calls, ["pat: pr comment 900"]);
  assert.deepEqual(finish(t, { JOB_RESULT: "failure" }, { state: "MERGED" }).calls, []);
});

test("a stop on a pull request merged or closed by hand meanwhile asks no one for anything", (t) => {
  assert.deepEqual(finish(t, { ACTION: "stop", REASON: "CI failed." }, { state: "CLOSED" }).calls, []);
});

/** A step's `if`: `failure()` and `success()` are both false once the job ran out of time. */
const condition = (step: string) => {
  const workflow = readFileSync(join(repository, ".github/workflows/agent-merge.yml"), "utf8");
  return /^.*\n(?: +#.*\n)* +if: (.*)/.exec(workflow.slice(workflow.indexOf(`- name: ${step}`)))?.[1] ?? "";
};

test("when reporting failed or ran out of time, a person is asked, unless it is merged or closed", (t) => {
  const step = "Stop for a person when reporting failed";
  const fallback = (state: string) => runStep(t, { step, polls: [{ state }], env: { GH_TOKEN: "pat" } });

  assert.deepEqual(fallback("OPEN").calls, STOPPED);
  for (const state of ["MERGED", "CLOSED"]) assert.deepEqual(fallback(state).calls, []);
  assert.match(condition(step), /^always\(\) &&/);
});

const labels = (t: Parameters<typeof runStep>[0], ACTION: string, poll: Poll = {}, ANSWERED = "1") =>
  runStep(t, { step: "Always take agent:merge off", polls: [poll], env: { GH_TOKEN: "pat", ACTION, ANSWERED } }).calls;

test("a merge into main that is called off starts nothing and says nothing, also on a pull request that had stopped", (t) => {
  const added = ["needs-a-human", "agent:merge"];
  const run = wait(t, [{ ci: "running", labels: ["agent:merge", "needs-a-human"], added }, { labels: [], added }]);

  assert.match(run.output, /^action=nothing\n/);
  assert.deepEqual(run.calls, [UNPARK]);
  assert.deepEqual(finish(t, { ACTION: "nothing", REASON: "Called off." }).calls, []);
});

test("agent:merge comes off however the run ended, but not one put on again after the merge was called off", (t) => {
  const off = ["pat: pr edit 900 --remove-label agent:merge"];

  for (const ACTION of ["merge", "stop", "decline"]) assert.deepEqual(labels(t, ACTION), off);
  assert.deepEqual(labels(t, "", {}, ""), off);
  assert.deepEqual(labels(t, "nothing", { state: "CLOSED" }), off);
  assert.deepEqual(labels(t, "nothing"), []);
  assert.equal(condition("Always take agent:merge off"), "always()");
});

test("an agent:merge that went on after the run's last look stays, since its own run waits for this one", (t) => {
  // The maintainer's label is turned away while the review ends, and the review then asks for the merge itself.
  const busy = { labels: ["agent:merge", "agent:in-progress"], added: ["agent:in-progress", "agent:merge"] };
  const run = wait(t, [busy]);
  assert.match(run.output, /^action=decline\n[^]*\nanswered=1\n$/);

  const again = { added: [...busy.added, "agent:merge"] };
  assert.deepEqual(labels(t, "decline", again), []);
  assert.deepEqual(labels(t, "stop", again), []);
  assert.deepEqual(labels(t, "decline", busy), ["pat: pr edit 900 --remove-label agent:merge"]);
});
