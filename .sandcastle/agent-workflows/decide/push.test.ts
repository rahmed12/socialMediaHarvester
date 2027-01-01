import { test } from "node:test";
import assert from "node:assert/strict";
import { type CheckResult, type PushFacts, pushOrRefuse } from "./push.ts";

const LAST_COMMIT = "c0ffee0000000000000000000000000000000000";
const OLDER_COMMIT = "0dd0000000000000000000000000000000000000";

const passed: CheckResult = {
  commit: LAST_COMMIT,
  passed: true,
  ranBy: "agent",
  answer: "verify-branch: PASSED on c0ffee0 (Mutants: none)",
};

const appChange: PushFacts = {
  resultNames: ["pr-body.md"],
  expectedResults: ["pr-body.md", "evidence"],
  commitCount: 1,
  lastCommit: LAST_COMMIT,
  requireCheck: true,
  checkResult: passed,
  changedFiles: [
    "src/main/java/com/example/HomeController.java",
    "src/test/java/com/example/HomeControllerTest.java",
    "docs/agents/software-factory.md",
  ],
};

const changing = (...changedFiles: string[]): PushFacts => ({ ...appChange, changedFiles });

test("pushes commits that change only the app, its tests and its docs", () => {
  assert.equal(pushOrRefuse(appChange).action, "push");
});

test("refuses commits that change a workflow or an agent script, naming only those files", () => {
  const answer = pushOrRefuse(
    changing(
      "src/main/java/com/example/HomeController.java",
      ".github/workflows/agent-implement.yml",
      ".sandcastle/agent-workflows/implement/prompt.md",
    ),
  );

  assert.deepEqual(answer, {
    action: "refuse",
    reason:
      "The commits change files only a person changes, which steer the factory's agents or run in its jobs: " +
      "`.github/workflows/agent-implement.yml`, `.sandcastle/agent-workflows/implement/prompt.md`.",
  });
});

for (const file of [
  "scripts/git-hooks/pre-commit",
  ".agents/skills/tdd/SKILL.md",
  ".claude/settings.json",
  "AGENTS.md",
  "CLAUDE.md",
  "src/AGENTS.md",
  "frontend/src/CLAUDE.md",
  "src/claude.md",
  ".Claude/settings.json",
]) {
  test(`refuses commits that change ${file}`, () => {
    const answer = pushOrRefuse(changing("README.md", file));

    assert.equal(answer.action, "refuse");
    assert.match(answer.reason, new RegExp(`: \`${file.replace(/[.]/g, "\\.")}\`\\.$`));
  });
}

test("pushes a file that only shares a refused name's start or a refused folder's name", () => {
  const answer = pushOrRefuse(
    changing("docs/AGENTS.md.bak", "docs/NOT_CLAUDE.md", "src/.github/notes.md", "scripts/git-hooks-notes.md"),
  );

  assert.equal(answer.action, "push");
});

test("answers nothing when the agent made no commits", () => {
  const answer = pushOrRefuse({ ...appChange, commitCount: 0, lastCommit: null, checkResult: null, changedFiles: [] });

  assert.deepEqual(answer, { action: "nothing", reason: "The agent made no commits, so there is nothing to push." });
});

test("refuses a hand-over carrying a result the run does not take, even with no commits", () => {
  const answer = pushOrRefuse({ ...appChange, resultNames: ["pr-body.md", ".gitconfig", "x\ny"], commitCount: 0 });

  assert.deepEqual(answer, {
    action: "refuse",
    reason: "The agent's job handed over results this run does not take: `.gitconfig`, `x\ny`.",
  });
});

test("pushes commits whose last one passed the full check, whoever ran it", () => {
  for (const ranBy of ["agent", "workflow"] as const) {
    assert.equal(pushOrRefuse({ ...appChange, checkResult: { ...passed, ranBy } }).action, "push");
  }
});

test("refuses commits whose full check did not pass, naming the commit, who ran it and what it answered", () => {
  const checkResult: CheckResult = {
    commit: LAST_COMMIT,
    passed: false,
    ranBy: "workflow",
    answer: "verify-branch: FAILED on c0ffee0 at ./mvnw clean verify",
  };

  assert.deepEqual(pushOrRefuse({ ...appChange, checkResult }), {
    action: "refuse",
    reason:
      `The full check, \`scripts/verify-branch\`, did not pass for commit ${LAST_COMMIT}, run by the workflow: ` +
      "`verify-branch: FAILED on c0ffee0 at ./mvnw clean verify`.",
  });
});

test("refuses commits when the pass is for another commit than the last one", () => {
  const answer = pushOrRefuse({ ...appChange, checkResult: { ...passed, commit: OLDER_COMMIT } });

  assert.deepEqual(answer, {
    action: "refuse",
    reason:
      `The full check, \`scripts/verify-branch\`, passed for commit ${OLDER_COMMIT}, but the agent's last commit is ` +
      `${LAST_COMMIT}.`,
  });
});

test("refuses commits that came without a result of the full check", () => {
  assert.deepEqual(pushOrRefuse({ ...appChange, checkResult: null }), {
    action: "refuse",
    reason:
      "The agent's job handed over no result of the full check, `scripts/verify-branch`, for the agent's last commit, " +
      `${LAST_COMMIT}.`,
  });
});

test("pushes without a result for a caller that does not ask for the check", () => {
  assert.equal(pushOrRefuse({ ...appChange, requireCheck: false, checkResult: null }).action, "push");
});

test("names the files only a person changes also when the check did not pass", () => {
  const answer = pushOrRefuse({ ...changing("AGENTS.md"), checkResult: { ...passed, passed: false } });

  assert.match(answer.reason, /`AGENTS\.md`/);
});
