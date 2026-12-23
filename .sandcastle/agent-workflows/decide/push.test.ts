import { test } from "node:test";
import assert from "node:assert/strict";
import { pushOrRefuse } from "./push.ts";

test("pushes commits that change only the app, its tests and its docs", () => {
  const answer = pushOrRefuse({
    changedFiles: [
      "src/main/java/com/harvester/socialmediaharvester/web/HomeController.java",
      "src/test/java/com/harvester/socialmediaharvester/web/HomeControllerTest.java",
      "docs/agents/software-factory.md",
    ],
  });

  assert.equal(answer.action, "push");
});

test("refuses commits that change a workflow or an agent script, naming only those files", () => {
  const answer = pushOrRefuse({
    changedFiles: [
      "src/main/java/com/harvester/socialmediaharvester/web/HomeController.java",
      ".github/workflows/agent-implement.yml",
      ".sandcastle/agent-workflows/implement/prompt.md",
    ],
  });

  assert.deepEqual(answer, {
    action: "refuse",
    files: [".github/workflows/agent-implement.yml", ".sandcastle/agent-workflows/implement/prompt.md"],
    reason:
      "The commits change the factory's own workflows or agent scripts, which only a person changes: " +
      "`.github/workflows/agent-implement.yml`, `.sandcastle/agent-workflows/implement/prompt.md`.",
  });
});
