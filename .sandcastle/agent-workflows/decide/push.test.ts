import { test } from "node:test";
import assert from "node:assert/strict";
import { type PushFacts, pushOrRefuse } from "./push.ts";

const appChange: PushFacts = {
  resultNames: ["pr-body.md"],
  expectedResults: ["pr-body.md", "evidence"],
  commitCount: 1,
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
  const answer = pushOrRefuse({ ...appChange, commitCount: 0, changedFiles: [] });

  assert.deepEqual(answer, { action: "nothing", reason: "The agent made no commits, so there is nothing to push." });
});

test("refuses a hand-over carrying a result the run does not take, even with no commits", () => {
  const answer = pushOrRefuse({ ...appChange, resultNames: ["pr-body.md", ".gitconfig", "x\ny"], commitCount: 0 });

  assert.deepEqual(answer, {
    action: "refuse",
    reason: "The agent's job handed over results this run does not take: `.gitconfig`, `x\ny`.",
  });
});
