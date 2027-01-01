// Runs push-agent-commits' own step on throwaway repositories, with the real decision module: a local `origin` stands
// in for GitHub, and the hand-over is the one the agent's job would have uploaded.
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { stepScript } from "../workflow-step.ts";

const repository = fileURLToPath(new URL("../../../", import.meta.url));
const step = stepScript("../actions/push-agent-commits/action.yml", "Check and push the commits");
const gitEnv = {
  PATH: process.env.PATH,
  GIT_CONFIG_NOSYSTEM: "1",
  GIT_CONFIG_GLOBAL: "/dev/null",
  GIT_AUTHOR_NAME: "test",
  GIT_AUTHOR_EMAIL: "test@example.com",
  GIT_COMMITTER_NAME: "test",
  GIT_COMMITTER_EMAIL: "test@example.com",
};
const git = (repo: string, ...args: string[]) =>
  execFileSync("git", ["-C", repo, ...args], { env: gitEnv, encoding: "utf8" }).trim();

/** What a push job does with one commit of an agent's, or none: its decision, and whether the commit reached origin. */
function push(
  t: { after: (fn: () => void) => void },
  { checkResult = () => "", commits = 1 }: { checkResult?: (commits: { base: string; last: string }) => string; commits?: 0 | 1 } = {},
) {
  const root = mkdtempSync(join(tmpdir(), "push-commits-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const origin = join(root, "origin");
  const agent = join(root, "agent");
  execFileSync("git", ["init", "-q", "-b", "main", origin], { env: gitEnv });
  // GitHub serves any commit of the repository by its id; a local repository only when asked to.
  git(origin, "config", "uploadpack.allowAnySHA1InWant", "true");
  git(origin, "commit", "-q", "--allow-empty", "-m", "base");
  const base = git(origin, "rev-parse", "HEAD");
  execFileSync("git", ["clone", "-q", origin, agent], { env: gitEnv });
  git(agent, "commit", "-q", "--allow-empty", "-m", "the agent's");
  const last = git(agent, "rev-parse", "HEAD");
  mkdirSync(join(root, "handover"));
  // As hand-over-commits does, which writes no bundle without commits.
  if (commits > 0) git(agent, "bundle", "create", "-q", join(root, "handover/commits.bundle"), "HEAD", `^${base}`);

  const run = spawnSync("bash", ["-c", step], {
    encoding: "utf8",
    env: {
      ...gitEnv,
      GIT_CONFIG_COUNT: "1",
      GIT_CONFIG_KEY_0: `url.file://${origin}.insteadOf`,
      GIT_CONFIG_VALUE_0: "https://github.com/o/r.git",
      RUNNER_TEMP: root,
      GITHUB_OUTPUT: join(root, "output"),
      GITHUB_REPOSITORY: "o/r",
      BASE: base,
      BRANCH: "agent/issue-1-1",
      FALLBACK_BRANCH: "",
      RESULTS: "",
      CHECK_RESULT: checkResult({ base, last }),
      TOKEN: "pat",
      ACTION_PATH: join(repository, ".github/actions/push-agent-commits"),
      DECIDE: join(repository, ".sandcastle/agent-workflows/decide/cli.ts"),
    },
  });
  assert.equal(run.status, 0, run.stderr);
  const output = readFileSync(join(root, "output"), "utf8");
  return {
    last,
    decision: /^decision=(.*)$/m.exec(output)?.[1],
    output,
    pushed: git(origin, "for-each-ref", "--format=%(objectname)", "refs/heads/agent/issue-1-1"),
  };
}

const passFor = (commit: string) =>
  JSON.stringify({ commit, passed: true, ranBy: "agent", answer: `verify-branch: PASSED on ${commit.slice(0, 7)}` });

test("pushes commits with a pass for the last one", (t) => {
  const { decision, pushed, last } = push(t, { checkResult: ({ last }) => passFor(last) });

  assert.deepEqual([decision, pushed], ["push", last]);
});

test("pushes nothing when the pass is for another commit than the last one it was handed", (t) => {
  const { decision, pushed, output, last } = push(t, { checkResult: ({ base }) => passFor(base) });

  assert.deepEqual([decision, pushed], ["refuse", ""]);
  assert.match(output, new RegExp(`the agent's last commit is ${last}\\.`));
});

test("pushes nothing without a result", (t) => {
  const { decision, pushed } = push(t);

  assert.deepEqual([decision, pushed], ["refuse", ""]);
});

test("needs no result when the agent made no commits", (t) => {
  const { decision, pushed } = push(t, { commits: 0 });

  assert.deepEqual([decision, pushed], ["nothing", ""]);
});
