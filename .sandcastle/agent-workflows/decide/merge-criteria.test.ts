// What leaves a single ticket's pull request to the maintainer once its review and CI passed.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { afterReview } from "./after-review.ts";
import type { ReviewResult } from "./review-loop.ts";
import { afterReviewFacts } from "./test-facts.ts";

/** The listed reasons it is left ready for the maintainer; it fails when it would merge. */
function leftBecause(...given: Parameters<typeof afterReviewFacts>): string {
  const answer = afterReview(afterReviewFacts(...given));
  assert.equal(answer.action, "ready");
  return answer.reason.split("\n\n")[1];
}

/** The one reason, when it differs from one that merges in one fact. */
function onlyReason(...given: Parameters<typeof afterReviewFacts>): string {
  const reason = leftBecause(...given);
  assert.equal(reason.match(/^- /gm)?.length, 1, reason);
  return reason;
}

/** A review that found nothing, with this risk and door: any text, since the agent's job writes them. */
const judged = (risk: string, door: string) =>
  ({
    ...afterReviewFacts().review,
    risk: { value: risk, reason: "A message." },
    door: { value: door, reason: "A revert." },
  }) as ReviewResult;

test("with no variable set, one that meets every criterion merges", () => {
  assert.equal(afterReview(afterReviewFacts()).action, "merge");
  assert.equal(afterReview(afterReviewFacts({ mergeSwitch: "true" }, { labels: ["points:1"] })).action, "merge");
});

describe("each single reason that leaves the merge to a person", () => {
  test("the switch is off: the variable is set to anything but true", () => {
    for (const mergeSwitch of ["false", "False", "off", "no"]) {
      assert.match(
        onlyReason({ mergeSwitch }),
        new RegExp(`- merging small, safe pull requests is switched off: the repository variable \`FACTORY_MERGES_SMALL_SAFE_PRS\` is \`${mergeSwitch}\`\.$`),
      );
    }
  });

  test("a base other than the default branch", () => {
    assert.match(onlyReason({}, { baseRefName: "redesign" }), /- it goes into `redesign`, not `main`\.$/);
  });

  test("no points label", () => {
    assert.match(onlyReason({}, { labels: [] }), /- it has no `points:` label, so its size is unknown\.$/);
  });

  test("3 points or more", () => {
    for (const points of ["3", "5", "13"]) {
      assert.match(
        onlyReason({}, { labels: [`points:${points}`] }),
        new RegExp(`- it is ${points} points; only 1 or 2 merge themselves\\.$`),
      );
    }
  });

  test("more than one points label", () => {
    assert.match(
      onlyReason({}, { labels: ["points:1", "points:2"] }),
      /- it has more than one points label \(`points:1`, `points:2`\), so its size is unclear\.$/,
    );
  });

  test("a points label that is no number of points", () => {
    assert.match(onlyReason({}, { labels: ["points:small"] }), /no `points:` label/);
  });

  test("high risk", () => {
    assert.match(onlyReason({ review: judged("high", "two-way") }), /- the review judged it high risk\.$/);
  });

  test("a one-way door", () => {
    assert.match(
      onlyReason({ review: judged("low", "one-way") }),
      /- the review judged it a one-way door\.$/,
    );
  });

  test("a review that stated no risk or door", () => {
    assert.match(leftBecause({ review: { ...(afterReviewFacts().review as ReviewResult), risk: null, door: null } }), /- the review stated no risk, low or high\.\n- the review stated no door, two-way or one-way\.$/);
  });

  test("a risk or door the review recorded as anything but low or two-way, such as one hand-typed", () => {
    assert.match(
      leftBecause({ review: judged("medium", "maybe") }),
      /- the review stated no risk, low or high\.\n- the review stated no door, two-way or one-way\.$/,
    );
  });

  test("a pull request from a branch named after a spec's, such as a review's fallback", () => {
    assert.match(
      onlyReason({}, { headRefName: "agent/spec-100-12345" }),
      /- its branch, `agent\/spec-100-12345`, is named after a spec's, as a review's fallback is, so it can hold the whole spec's work\.$/,
    );
  });

  test("a list of files GitHub cut short", () => {
    assert.match(onlyReason({ changedFiles: 2 }), /- GitHub listed 1 of its 2 files, so the rest are unchecked\.$/);
  });
});

describe("protected files, whatever the reviewer says", () => {
  const cases: [string, string][] = [
    [".github/workflows/ci.yml", "a workflow or an agent script"],
    [".github/actions/prepare-build/action.yml", "a workflow or an agent script"],
    [".sandcastle/agent-workflows/review/prompt.md", "a workflow or an agent script"],
    ["scripts/verify-branch", "a script the agents or CI run"],
    ["scripts/mutation-test", "a script the agents or CI run"],
    ["scripts/mutation_test_verdicts_runs.py", "a script the agents or CI run"],
    ["scripts/git-hooks/pre-commit", "a script the agents or CI run"],
    [".agents/skills/tdd/SKILL.md", "a skill or Claude Code setting"],
    [".claude/settings.json", "a skill or Claude Code setting"],
    ["skills-lock.json", "a skill or Claude Code setting"],
    ["AGENTS.md", "agent instructions"],
    ["CLAUDE.md", "agent instructions"],
    ["frontend/AGENTS.md", "agent instructions"],
    ["docs/agents/issue-tracker.md", "agent instructions"],
    ["CODING_STANDARDS.md", "a standard the review judges by"],
    ["BACKEND_CODING_STANDARDS.md", "a standard the review judges by"],
    ["FRONTEND_CODING_STANDARDS.md", "a standard the review judges by"],
    ["docs/adr/0012-posts.md", "a standard the review judges by"],
    ["pom.xml", "a dependency or build plugin"],
    ["build-tools/patched-pitest-entry/grouper-plugin.diff", "a dependency or build plugin"],
    ["build-tools/install", "a dependency or build plugin"],
    ["frontend/package.json", "a dependency or build plugin"],
    ["smoke/package-lock.json", "a dependency or build plugin"],
    ["mvnw", "a dependency or build plugin"],
    ["mvnw.cmd", "a dependency or build plugin"],
    [".mvn/wrapper/maven-wrapper.properties", "a dependency or build plugin"],
    ["Dockerfile", "a dependency or build plugin"],
    ["src/main/resources/db/migration/V26__posts.sql", "a migration"],
  ];

  for (const [path, what] of cases) {
    test(`${path} is ${what}`, () => {
      assert.match(
        onlyReason({ files: [{ path, previousPath: null }, { path: "README.md", previousPath: null }], changedFiles: 2 }),
        new RegExp(`- it changes files only a person merges: \`${path.replaceAll(".", "\\.")}\` \\(${what}\\)\\.$`),
      );
    });
  }

  test("a file renamed out of a protected path counts", () => {
    assert.match(
      onlyReason({ files: [{ path: "docs/old-pom.xml", previousPath: "pom.xml" }] }),
      /`pom\.xml` \(a dependency or build plugin\)/,
    );
  });

  test("a file renamed into a protected path counts", () => {
    assert.match(
      onlyReason({ files: [{ path: "src/main/resources/db/migration/V27__posts.sql", previousPath: "docs/posts.sql" }] }),
      /`src\/main\/resources\/db\/migration\/V27__posts\.sql` \(a migration\)\.$/,
    );
  });

  test("a deleted protected file counts", () => {
    // GitHub lists a deleted file by its path, with no previous one.
    assert.match(
      onlyReason({ files: [{ path: "scripts/verify-branch", previousPath: null }] }),
      /`scripts\/verify-branch` \(a script the agents or CI run\)\.$/,
    );
  });

  test("a file that only looks like one is not", () => {
    const files = [
      "docs/agents-guide.md",
      "docs/CODING_STANDARDS.md",
      "src/main/java/PomXml.java",
      "src/main/resources/db/seed.sql",
    ].map((path) => ({
      path,
      previousPath: null,
    }));

    assert.equal(afterReview(afterReviewFacts({ files, changedFiles: 4 })).action, "merge");
  });
});

describe("every reason at once", () => {
  test("lists each, so the comment says all that a person would change", () => {
    const reason = leftBecause(
        { mergeSwitch: "false", review: judged("high", "one-way"), files: [{ path: "pom.xml", previousPath: null }] },
        { labels: [] },
    );

    assert.equal(
      reason,
      "- it has no `points:` label, so its size is unknown.\n" +
        "- the review judged it high risk.\n" +
        "- the review judged it a one-way door.\n" +
        "- it changes files only a person merges: `pom.xml` (a dependency or build plugin).\n" +
        "- merging small, safe pull requests is switched off: the repository variable `FACTORY_MERGES_SMALL_SAFE_PRS` is `false`.",
    );
  });
});
