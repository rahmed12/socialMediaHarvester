// Runs the shared step that finds or makes the full check's result, with the real scripts/verify-branch, on a throwaway
// repository whose build is a stand-in that waits until the test lets it end.
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { randomUUID } from "node:crypto";
import { cpSync, existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { setTimeout as sleep } from "node:timers/promises";
import { fileURLToPath } from "node:url";
import type { CheckResult } from "../decide/push.ts";
import { stepScript } from "../workflow-step.ts";

const repository = fileURLToPath(new URL("../../../", import.meta.url));
const script = join(repository, ".github/actions/find-or-run-check/find-or-run-check");
const ACTION = "../actions/find-or-run-check/action.yml";
const PLENTY_SECONDS = 60;

const STAND_INS = {
  // Starts a server of its own as Java does, without the files it inherited, and then ignores the polite signal.
  mvnw: `#!/usr/bin/env bash
echo $PPID >>"$GATES/checks"
echo $$ >>"$GATES/builds"
( exec 8>&- 9>&-; trap 'touch "$GATES/server-stopped"; exit' TERM; while :; do sleep 0.1; done ) &
server=$!
echo $server >>"$GATES/servers"
trap '' TERM
until [ -e "$GATES/build-may-end" ]; do sleep 0.05; done
kill $server
echo "::error::from the build"
[ ! -e broken ] && [ ! -e "$GATES/outage" ]
`,
  "scripts/mutation-test": `#!/usr/bin/env bash
printf 'Mutants: none%b\\n' "$(cat "$GATES/mutants-text" 2>/dev/null)"
`,
  "scripts/test-summary": "#!/usr/bin/env bash\necho 'Java (Surefire): 1 tests'\n",
};

type Test = { after: (fn: () => Promise<void>) => void };

function checkout(t: Test) {
  const root = mkdtempSync(join(tmpdir(), "find-or-run-check-"));
  const repo = join(root, "repo");
  const gates = join(root, "gates");
  // scripts/verify-branch keeps its reports by branch name and by commit, in a folder every checkout shares.
  const branch = `find-or-run-check-${randomUUID().slice(0, 12)}`;
  const env = {
    PATH: process.env.PATH,
    HOME: root,
    RUNNER_TEMP: root,
    GITHUB_OUTPUT: join(root, "output"),
    GATES: gates,
    GIT_CONFIG_NOSYSTEM: "1",
    GIT_AUTHOR_NAME: "test",
    GIT_AUTHOR_EMAIL: "test@example.com",
    GIT_COMMITTER_NAME: "test",
    GIT_COMMITTER_EMAIL: "test@example.com",
  };
  const git = (...args: string[]) => execFileSync("git", ["-C", repo, ...args], { env, encoding: "utf8" }).trim();
  const commit = (message: string, file = "src/a.txt") => {
    mkdirSync(join(repo, "src"), { recursive: true });
    writeFileSync(join(repo, file), message);
    git("add", "-A");
    git("commit", "-q", "-m", message);
    return git("rev-parse", "HEAD");
  };
  const run = (cwd: string, command: string, ...args: string[]) => {
    const child = spawn(command, args, { cwd, env, detached: true });
    let log = "";
    child.stdout.on("data", (data) => (log += data));
    child.stderr.on("data", (data) => (log += data));
    return new Promise<{ status: number | null; log: string }>((resolve) =>
      child.on("close", (status) => resolve({ status, log })),
    );
  };
  const pids = (name: string) =>
    existsSync(join(gates, name)) ? readFileSync(join(gates, name), "utf8").trim().split("\n").map(Number) : [];
  const running = () => [...pids("builds"), ...pids("servers")].filter(isRunning);

  mkdirSync(join(repo, "scripts"), { recursive: true });
  mkdirSync(gates);
  for (const [path, text] of Object.entries(STAND_INS)) writeFileSync(join(repo, path), text, { mode: 0o755 });
  cpSync(join(repository, "scripts/verify-branch"), join(repo, "scripts/verify-branch"));
  execFileSync("git", ["init", "-q", "-b", branch, repo], { env });
  const base = commit(`base of ${branch}`);

  const self = {
    repo,
    gates,
    base,
    git,
    commit,
    running,
    killBuild: () => running().forEach(kill),
    /** The check first, so that it writes no verdict about its dead build. */
    killCheck: () => {
      pids("checks").filter(isRunning).forEach(kill);
      self.killBuild();
    },
    builds: () => pids("builds").length,
    open: (gate: string, text = "") => writeFileSync(join(gates, gate), text),
    close: (gate: string) => rmSync(join(gates, gate)),
    verify: (...args: string[]) => run(repo, "scripts/verify-branch", ...args),
    /** A check of this checkout's branch, run from another checkout of the repository. */
    verifyElsewhere: () => {
      const other = join(root, "other");
      git("worktree", "add", "-q", "--detach", other);
      return run(other, "scripts/verify-branch", branch);
    },
    until: async (condition: () => boolean, what: string) => {
      const deadline = Date.now() + 20_000;
      while (!condition()) {
        assert.ok(Date.now() < deadline, `waited too long for ${what}`);
        await sleep(20);
      }
    },
    /** The agent's check, started in the background, once its build runs. */
    async startAgentsCheck(...of: string[]) {
      const before = self.builds();
      assert.equal((await self.verify("--background", ...of)).status, 0);
      await self.until(() => self.builds() > before, "the agent's build to start");
    },
    /** The step's script, with a limit shorter than the action's whole minutes. */
    async step(limitSeconds = PLENTY_SECONDS) {
      const { status, log } = await run(repo, script, base, String(limitSeconds));
      assert.equal(status, 0, log);
      const output = existsSync(env.GITHUB_OUTPUT) ? readFileSync(env.GITHUB_OUTPUT, "utf8") : "";
      const result = /^check-result=(.*)\n$/.exec(output)?.[1];
      return { log, output, result: result === undefined ? undefined : (JSON.parse(result) as CheckResult) };
    },
  };
  t.after(async () => {
    self.killBuild();
    await self.until(() => running().length === 0, "the stand-ins to end");
    await self.verify("--wait-for-result");
    const names = [branch, ...git("rev-list", "--all", "--reflog").split("\n").map((id) => id.slice(0, 7))];
    for (const folder of ["verify-reports", "verify-worktrees"]) {
      const shared = join("/fastbuild/socialMediaHarvester", folder);
      const entries = existsSync(shared) ? readdirSync(shared) : [];
      for (const entry of entries.filter((entry) => names.some((name) => entry.startsWith(name)))) {
        rmSync(join(shared, entry), { recursive: true, force: true });
      }
    }
    rmSync(root, { recursive: true, force: true });
  });
  return self;
}

/** One that ended by itself since it was looked up is fine. */
function kill(pid: number): void {
  try {
    process.kill(pid, "SIGKILL");
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code !== "ESRCH") throw error;
  }
}

function isRunning(pid: number): boolean {
  try {
    return !execFileSync("ps", ["-o", "stat=", "-p", String(pid)], { encoding: "utf8" }).startsWith("Z");
  } catch {
    return false;
  }
}

test("the action gives the script its base and its limit in seconds, and passes its result on", (t) => {
  const standIn = mkdtempSync(join(tmpdir(), "find-or-run-check-action-"));
  t.after(() => rmSync(standIn, { recursive: true, force: true }));
  writeFileSync(join(standIn, "find-or-run-check"), "#!/usr/bin/env bash\nprintf '%s\\n' \"$@\"\n", { mode: 0o755 });

  const given = execFileSync("bash", ["-c", stepScript(ACTION, "Find or run the full check")], {
    env: { PATH: process.env.PATH, GITHUB_ACTION_PATH: standIn, BASE: "the-base", LIMIT_MINUTES: "3" },
    encoding: "utf8",
  });
  assert.equal(given, "the-base\n180\n");

  const action = readFileSync(join(repository, ".github/workflows", ACTION), "utf8");
  const id = /^ {6}id: (\S+)$/m.exec(action)?.[1];
  const passedOn = /^outputs:\n {2}(\S+):\n {4}description: .*\n {4}value: (.*)$/m.exec(action)?.slice(1);
  assert.deepEqual(passedOn, ["check-result", `\${{ steps.${id}.outputs.check-result }}`]);
});

test("checks nothing when the agent made no commits", async (t) => {
  const c = checkout(t);

  const { output } = await c.step();

  assert.deepEqual([output, c.builds()], ["", 0]);
});

for (const [how, options] of [["in the background", ["--background"]], ["and waited for it", []]] as const) {
  test(`uses the pass of a check the agent ran ${how}, and builds nothing`, async (t) => {
    const c = checkout(t);
    const last = c.commit("the agent's");
    c.open("build-may-end");
    assert.equal((await c.verify(...options)).status, 0);

    const { result, log } = await c.step();

    assert.deepEqual(result, {
      commit: last,
      passed: true,
      ranBy: "agent",
      answer: `verify-branch: PASSED on ${last.slice(0, 7)} (Mutants: none)`,
    });
    assert.equal(c.builds(), 1);
    assert.match(log, new RegExp(`^The full check passed for commit ${last}, run by the agent\\.$`, "m"));
  });
}

test("waits for a check that is still running, and uses its result", async (t) => {
  const c = checkout(t);
  const last = c.commit("the agent's");
  await c.startAgentsCheck();

  const step = c.step();
  await sleep(500);
  c.open("build-may-end");
  const { result } = await step;

  assert.deepEqual([result?.commit, result?.passed, result?.ranBy, c.builds()], [last, true, "agent", 1]);
});

const UNDER_ANOTHER_NAME: [string, (last: string) => string[], (c: ReturnType<typeof checkout>) => void][] = [
  ["by commit id", (last) => [last], () => {}],
  ["before it switched branches", () => [], (c) => c.git("switch", "-q", "-c", `${c.git("branch", "--show-current")}-2`)],
];
for (const [how, checkOf, afterwards] of UNDER_ANOTHER_NAME) {
  test(`waits for a check the agent started ${how}, and uses its result`, async (t) => {
    const c = checkout(t);
    const last = c.commit("the agent's");
    await c.startAgentsCheck(...checkOf(last));
    afterwards(c);

    const step = c.step();
    await sleep(500);
    c.open("build-may-end");
    const { result } = await step;

    assert.deepEqual([result?.commit, result?.passed, result?.ranBy, c.builds()], [last, true, "agent", 1]);
  });

  test(`uses the pass of a check the agent ran ${how}, and builds nothing`, async (t) => {
    const c = checkout(t);
    const last = c.commit("the agent's");
    c.open("build-may-end");
    assert.equal((await c.verify(...checkOf(last))).status, 0);
    afterwards(c);

    const { result } = await c.step();

    assert.deepEqual([result?.commit, result?.passed, result?.ranBy, c.builds()], [last, true, "agent", 1]);
  });
}

test("waits for a check whose branch the agent renamed before it runs its own", async (t) => {
  const c = checkout(t);
  const last = c.commit("the agent's");
  await c.startAgentsCheck();
  c.git("branch", "-m", `${c.git("branch", "--show-current")}-2`);

  const step = c.step();
  await sleep(500);
  const buildsDuringTheWait = c.builds();
  c.open("build-may-end");
  const { result } = await step;

  assert.deepEqual([buildsDuringTheWait, c.builds()], [1, 2]);
  assert.deepEqual([result?.commit, result?.passed, result?.ranBy], [last, true, "workflow"]);
});

test("uses the pass of a check of the branch from another checkout when this one ran none", async (t) => {
  const c = checkout(t);
  const last = c.commit("the agent's");
  c.open("build-may-end");
  assert.equal((await c.verifyElsewhere()).status, 0);

  const { result } = await c.step();

  assert.deepEqual([result?.commit, result?.passed, result?.ranBy, c.builds()], [last, true, "agent", 1]);
});

/** What the agent left, how many builds that took, and what the step then hears when it asks for the result. */
const WITHOUT_A_PASS: [string, number, RegExp, (c: ReturnType<typeof checkout>) => Promise<unknown>][] = [
  ["there is no check", 0, /^No check of \S+ was started/m, async () => {}],
  ["the agent's check failed", 1, /^verify-branch: FAILED on/m, async (c) => {
    c.open("outage");
    assert.equal((await c.verify()).status, 1);
    c.close("outage");
  }],
  ["the agent's check was stopped", 1, /^verify-branch: NO RESULT for/m, async (c) => {
    c.close("build-may-end");
    await c.startAgentsCheck();
    c.killCheck();
    c.open("build-may-end");
  }],
  ["the pass is for an older commit", 1, /^verify-branch: OUT OF DATE/m, async (c) => {
    assert.equal((await c.verify()).status, 0);
    c.commit("made after the check");
  }],
  ["the pass is for an older commit, checked by its id", 1, /^verify-branch: PASSED on/m, async (c) => {
    assert.equal((await c.verify(c.git("rev-parse", "HEAD"))).status, 0);
    c.commit("made after the check");
  }],
];
for (const [what, agentsBuilds, heard, leave] of WITHOUT_A_PASS) {
  test(`runs the check once itself when ${what}`, async (t) => {
    const c = checkout(t);
    c.commit("the agent's");
    c.open("build-may-end");
    await leave(c);
    const last = c.git("rev-parse", "HEAD");

    const { result, log } = await c.step();

    assert.deepEqual([result?.commit, result?.passed, result?.ranBy], [last, true, "workflow"]);
    assert.equal(c.builds(), agentsBuilds + 1);
    assert.match(/^::stop-commands::(\S+)\n([^]*?)^::\1::$/m.exec(log)?.[2] ?? "", heard);
    assert.match(log, new RegExp(`^The full check passed for commit ${last}, run by the workflow\\.$`, "m"));
  });
}

test("says at which step the workflow's own check failed", async (t) => {
  const c = checkout(t);
  const last = c.commit("the agent's", "broken");
  c.open("build-may-end");

  const { result, log } = await c.step();

  assert.deepEqual(result, {
    commit: last,
    passed: false,
    ranBy: "workflow",
    answer: `verify-branch: FAILED on ${last.slice(0, 7)} at ./mvnw clean verify`,
  });
  assert.equal(c.builds(), 1);
  assert.match(log, new RegExp(`^The full check did not pass for commit ${last}, run by the workflow\\.$`, "m"));
});

test("says why the workflow's own check could not start", async (t) => {
  const c = checkout(t);
  const last = c.commit("the agent's");
  writeFileSync(join(c.repo, "pom.xml"), "uncommitted");

  const { result } = await c.step();

  assert.deepEqual([result?.commit, result?.passed, result?.ranBy, c.builds()], [last, false, "workflow", 0]);
  assert.match(result?.answer ?? "", /^Uncommitted changes, .* pom\.xml$/);
});

test("cuts a long reason off, since it goes into a comment", async (t) => {
  const c = checkout(t);
  c.commit("the agent's");
  for (const i of [1, 2, 3]) writeFileSync(join(c.repo, "src", "x".repeat(200) + i), "uncommitted");

  const { result } = await c.step();

  assert.match(result?.answer ?? "", /^Uncommitted changes, /);
  assert.equal(result?.answer.length, 500);
});

test("stops an agent's check that does not end in time, and runs none of its own", async (t) => {
  const c = checkout(t);
  const last = c.commit("the agent's");
  await c.startAgentsCheck();

  const { result } = await c.step(2);

  assert.deepEqual(c.running(), []);
  assert.deepEqual([result?.commit, result?.passed, result?.ranBy, c.builds()], [last, false, "agent", 1]);
  assert.match(result?.answer ?? "", /^Stopped: it had not ended after /);
});

test("gives its own check only the time the wait left, and stops all of it, letting its servers stop themselves", async (t) => {
  const c = checkout(t);
  const last = c.commit("the agent's");
  await c.startAgentsCheck();

  const started = Date.now();
  const step = c.step(6);
  await sleep(3000);
  c.killBuild();
  await c.until(() => c.builds() === 2, "the workflow's build to start");
  const workflowsBuild = Date.now();
  const { result } = await step;

  assert.ok(workflowsBuild - started < 6000, "the workflow's check started after the time was up");
  const toldToStop = statSync(join(c.gates, "server-stopped")).mtimeMs;
  assert.ok(toldToStop - started < 6000 + 2000, "it went on after the time was up");
  assert.deepEqual(c.running(), []);
  assert.deepEqual([result?.commit, result?.passed, result?.ranBy], [last, false, "workflow"]);
  assert.match(result?.answer ?? "", /^Stopped: it had not ended after /);
});

test("names the commit that was checked when another one appears during the check", async (t) => {
  const c = checkout(t);
  const checked = c.commit("the agent's");

  const step = c.step();
  await c.until(() => c.builds() === 1, "the workflow's build to start");
  c.commit("made by something the agent left running");
  c.open("build-may-end");
  const { result } = await step;

  assert.deepEqual([result?.commit, result?.passed], [checked, true]);
});

test("keeps what the check prints from adding an output or a log command", async (t) => {
  const c = checkout(t);
  c.commit("the agent's", "broken");
  c.git("rm", "-q", "broken");
  c.commit("the agent's last");
  c.open("build-may-end");
  c.open("mutants-text", "\\r::warning::forged\\rcheck-result=forged");

  const { output, log, result } = await c.step();

  assert.equal(output.split("\n").length, 2, output);
  assert.match(result?.answer ?? "", /^verify-branch: PASSED on \w{7} \(Mutants: none ::warning::forged check-result=forged\)$/);
  const obeyed = log.replaceAll(/^::stop-commands::(\S+)\n[^]*?^::\1::$/gm, "");
  assert.match(log, /::warning::forged/);
  assert.doesNotMatch(obeyed, /forged/);
});
