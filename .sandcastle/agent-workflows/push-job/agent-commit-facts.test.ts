// Runs push-agent-commits' agent-commit-facts on throwaway repositories in a
// temp folder: `origin` stands in for GitHub, `agent` for the agent's checkout,
// and `push` for the push job's repository, filled the way the action fills it.
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync, spawnSync } from "node:child_process";
import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const script = fileURLToPath(
  new URL("../../../.github/actions/push-agent-commits/agent-commit-facts", import.meta.url),
);

const env = {
  ...process.env,
  GIT_CONFIG_NOSYSTEM: "1",
  GIT_CONFIG_GLOBAL: "/dev/null",
  GIT_AUTHOR_NAME: "test",
  GIT_AUTHOR_EMAIL: "test@example.com",
  GIT_COMMITTER_NAME: "test",
  GIT_COMMITTER_EMAIL: "test@example.com",
};

interface CommitFacts {
  lastCommit: string | null;
  changedFiles: string[];
}

function workspace(t: { after: (fn: () => void) => void }) {
  const root = mkdtempSync(join(tmpdir(), "agent-commit-facts-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const origin = join(root, "origin");
  const agent = join(root, "agent");
  const push = join(root, "push");
  const bundle = join(root, "commits.bundle");

  const git = (repo: string, ...args: string[]) =>
    execFileSync("git", ["-C", repo, ...args], { env, encoding: "utf8" }).trim();
  const write = (repo: string, files: Record<string, string>) => {
    for (const [path, content] of Object.entries(files)) {
      mkdirSync(dirname(join(repo, path)), { recursive: true });
      writeFileSync(join(repo, path), content);
    }
  };
  const commit = (repo: string, files: Record<string, string>, message = "change") => {
    write(repo, files);
    git(repo, "add", "-A");
    git(repo, "commit", "-q", "-m", message);
    return git(repo, "rev-parse", "HEAD");
  };

  execFileSync("git", ["init", "-q", "-b", "main", origin], { env });
  // GitHub serves any commit of the repository by its id; a local repository only when asked to.
  git(origin, "config", "uploadpack.allowAnySHA1InWant", "true");
  commit(origin, {
    "README.md": "readme\n",
    ".github/workflows/ci.yml": "ci: 1\n",
    ".github/other.yml": "other: 1\n",
    "src/a.txt": "a\n",
  });

  return {
    origin,
    agent,
    git,
    write,
    commit,
    cloneAgent(branch = "main") {
      execFileSync("git", ["clone", "-q", "-b", branch, origin, agent], { env });
      return git(agent, "rev-parse", "HEAD");
    },
    /** The push job's half: the bundle the agent's job hands over, then the script on a new repository. */
    run(base: string, { without = [`^${base}`] }: { without?: string[] } = {}) {
      git(agent, "bundle", "create", "-q", bundle, "HEAD", ...without);
      execFileSync("git", ["init", "-q", push], { env });
      git(push, "fetch", "-q", "--no-tags", "--depth=1", `file://${origin}`, base);
      return spawnSync(script, [push, bundle, base], { env, encoding: "utf8" });
    },
  };
}

function facts(result: ReturnType<typeof spawnSync>): CommitFacts {
  assert.equal(result.status, 0, String(result.stderr));
  return JSON.parse(String(result.stdout)) as CommitFacts;
}

test("names both paths of a rename, and every file of every commit", (t) => {
  const w = workspace(t);
  const base = w.cloneAgent();
  mkdirSync(join(w.agent, "docs"));
  w.git(w.agent, "mv", ".github/workflows/ci.yml", "docs/ci.yml");
  w.git(w.agent, "commit", "-q", "-m", "move");
  w.commit(w.agent, { "src/b.txt": "b\n" });

  assert.deepEqual(facts(w.run(base)).changedFiles, [".github/workflows/ci.yml", "docs/ci.yml", "src/b.txt"]);
});

test("names the agent's last commit", (t) => {
  const w = workspace(t);
  const base = w.cloneAgent();
  w.commit(w.agent, { "src/b.txt": "b\n" });
  const last = w.commit(w.agent, { "src/c.txt": "c\n" });

  assert.equal(facts(w.run(base)).lastCommit, last);
});

test("names no last commit when the bundle holds none after base", (t) => {
  const w = workspace(t);
  const base = w.cloneAgent();

  assert.deepEqual(facts(w.run(base, { without: [] })), { lastCommit: null, changedFiles: [] });
});

test("rejects a bundle that does not build on base", (t) => {
  const w = workspace(t);
  const base = w.cloneAgent();
  w.git(w.agent, "checkout", "-q", "--orphan", "elsewhere");
  w.commit(w.agent, { "src/b.txt": "b\n" });

  const result = w.run(base);

  assert.notEqual(result.status, 0);
  assert.match(String(result.stderr), new RegExp(`do not start from ${base}`));
});

test("rejects a bundle built on a commit that is not base", (t) => {
  const w = workspace(t);
  const base = w.cloneAgent();
  const onlyTheAgentsCommit = w.commit(w.agent, { "src/b.txt": "b\n" });
  w.commit(w.agent, { "src/c.txt": "c\n" });

  const result = w.run(base, { without: [`^${onlyTheAgentsCommit}`] });

  assert.notEqual(result.status, 0);
  assert.match(String(result.stderr), /prerequisite/);
});

test("judges a root commit the agent merged in by every file in it", (t) => {
  const w = workspace(t);
  const base = w.cloneAgent();
  w.git(w.agent, "checkout", "-q", "--orphan", "side");
  w.git(w.agent, "rm", "-rqf", ".");
  w.commit(w.agent, { ".github/workflows/side.yml": "side\n" });
  w.git(w.agent, "checkout", "-q", "main");
  w.git(w.agent, "merge", "-q", "--allow-unrelated-histories", "--no-edit", "side");

  assert.deepEqual(facts(w.run(base)).changedFiles, [".github/workflows/side.yml"]);
});

test("judges a branch the agent merged in as the agent's own commits", (t) => {
  const w = workspace(t);
  const base = w.cloneAgent();
  w.git(w.agent, "checkout", "-q", "-b", "side");
  w.commit(w.agent, { ".github/workflows/side.yml": "side\n" });
  w.git(w.agent, "checkout", "-q", "main");
  w.git(w.agent, "merge", "-q", "--no-edit", "--no-ff", "side");

  assert.deepEqual(facts(w.run(base)).changedFiles, [".github/workflows/side.yml"]);
});
