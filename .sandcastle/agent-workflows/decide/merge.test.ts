import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { mergeOrLeave, type MergeFacts } from "./merge.ts";

const HEAD = "c0ffee0000000000000000000000000000000000";

/** Review's finish job's comment on a passing review, with the risk and the door it stated. */
const passedReview = (commit: string, risk = "low", door = "two-way") => ({
  body:
    `The review of ${commit.slice(0, 7)} found nothing.\n\nRisk: ${risk}. A message.\nDoor: ${door}. A revert.\n` +
    `<!-- factory:status --><!-- factory:reviewed ${commit} risk:${risk} door:${door} -->`,
  at: "2026-12-23T10:20:00Z",
});

/** A factory pull request that merges itself; each test changes the one fact it is about. */
function eligible(overrides: Partial<MergeFacts> = {}, pullRequest: Partial<MergeFacts["pullRequest"]> = {}): MergeFacts {
  return {
    pullRequest: {
      state: "OPEN",
      head: HEAD,
      headRefName: "agent/issue-228-1",
      isCrossRepository: false,
      mergeable: "MERGEABLE",
      labels: ["points:2"],
      ...pullRequest,
    },
    ci: { commit: HEAD, conclusion: "success", url: "https://github.test/runs/1" },
    labelsAdded: [{ label: "agent:review", at: "2026-12-23T10:00:00Z" }],
    comments: [passedReview(HEAD)],
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    autoMerge: "true",
    ...overrides,
  };
}

/** The one reason a pull request that differs from eligible() in one fact is left to a person. */
function onlyReason(facts: MergeFacts): string {
  const answer = mergeOrLeave(facts);
  assert.equal(answer.action, "leave");
  assert.equal(answer.reason.match(/^- /gm)?.length, 1, answer.reason);
  return answer.reason;
}

describe("a pull request that meets every condition", () => {
  test("merges itself: exactly the commit review and CI passed, with the reason on record", () => {
    assert.deepEqual(mergeOrLeave(eligible()), {
      action: "merge",
      commit: HEAD,
      marker: `<!-- factory:merge merge ${HEAD} -->`,
      reason:
        "This pull request merges itself. The review passed and CI is green, both for c0ffee0. " +
        "It is 2 points, the review judged it low risk and a two-way door, it changes no file only a person " +
        "merges, and auto-merge is on (`FACTORY_AUTO_MERGE`).",
    });
  });

  test("of 1 point merges too", () => {
    assert.equal(mergeOrLeave(eligible({}, { labels: ["points:1"] })).action, "merge");
  });

  test("however many files it changes", () => {
    const files = Array.from({ length: 400 }, (_, i) => ({ path: `src/main/java/C${i}.java`, previousPath: null }));

    assert.equal(mergeOrLeave(eligible({ files, changedFiles: 400 })).action, "merge");
  });
});

describe("each single reason that leaves the merge to a person", () => {
  test("the switch is off: the variable is not set", () => {
    assert.deepEqual(mergeOrLeave(eligible({ autoMerge: "" })), {
      action: "leave",
      marker: `<!-- factory:merge leave ${HEAD} -->`,
      alreadyOnRecord: false,
      reason:
        "Left to a person: the review passed and CI is green, both for c0ffee0, but\n\n" +
        "- auto-merge is off: the repository variable `FACTORY_AUTO_MERGE` is not `true`.",
    });
  });

  test("the switch is off: the variable says anything but true", () => {
    for (const autoMerge of ["false", "off", "TRUE ", "yes"]) {
      assert.match(onlyReason(eligible({ autoMerge })), /auto-merge is off/);
    }
  });

  test("no points label", () => {
    assert.match(onlyReason(eligible({}, { labels: [] })), /- it has no `points:` label, so its size is unknown\.$/);
  });

  test("3 points or more", () => {
    for (const points of ["3", "5", "13"]) {
      assert.match(
        onlyReason(eligible({}, { labels: [`points:${points}`] })),
        new RegExp(`- it is ${points} points; only 1 or 2 merge themselves\\.$`),
      );
    }
  });

  test("more than one points label", () => {
    assert.match(
      onlyReason(eligible({}, { labels: ["points:1", "points:2"] })),
      /- it has more than one points label \(`points:1`, `points:2`\), so its size is unclear\.$/,
    );
  });

  test("a points label that is no number of points", () => {
    assert.match(onlyReason(eligible({}, { labels: ["points:small"] })), /no `points:` label/);
  });

  test("high risk", () => {
    assert.match(onlyReason(eligible({ comments: [passedReview(HEAD, "high")] })), /- the review judged it high risk\.$/);
  });

  test("a one-way door", () => {
    assert.match(
      onlyReason(eligible({ comments: [passedReview(HEAD, "low", "one-way")] })),
      /- the review judged it a one-way door\.$/,
    );
  });

  test("a review that stated no risk or door, such as one from before they were asked for", () => {
    const old = { body: `Passed.\n<!-- factory:status --><!-- factory:reviewed ${HEAD} -->`, at: "2026-12-23T10:20:00Z" };

    assert.match(mergeOrLeave(eligible({ comments: [old] })).reason, /- the review stated no risk\.\n- the review stated no door\.$/);
  });

  test("a whole spec's pull request", () => {
    assert.match(
      onlyReason(eligible({}, { headRefName: "agent/spec-206" })),
      /- it is a whole spec's pull request \(`agent\/spec-206`\)\.$/,
    );
  });

  test("a list of files GitHub cut short", () => {
    assert.match(onlyReason(eligible({ changedFiles: 2 })), /- GitHub listed 1 of its 2 files, so the rest are unchecked\.$/);
  });
});

describe("protected files, whatever the reviewer says", () => {
  const cases: [string, string][] = [
    [".github/workflows/ci.yml", "a workflow"],
    [".github/actions/prepare-build/action.yml", "a workflow"],
    [".sandcastle/agent-workflows/review/prompt.md", "an agent script"],
    ["scripts/git-hooks/pre-commit", "an agent script"],
    [".agents/skills/tdd/SKILL.md", "a skill"],
    [".claude/settings.json", "a skill"],
    ["skills-lock.json", "a skill"],
    ["AGENTS.md", "agent instructions"],
    ["CLAUDE.md", "agent instructions"],
    ["frontend/AGENTS.md", "agent instructions"],
    ["docs/agents/issue-tracker.md", "agent instructions"],
    ["pom.xml", "a dependency"],
    ["build-tools/grouping/pom.xml", "a dependency"],
    ["frontend/package.json", "a dependency"],
    ["smoke/package-lock.json", "a dependency"],
    ["mvnw", "a dependency"],
    ["mvnw.cmd", "a dependency"],
    [".mvn/wrapper/maven-wrapper.properties", "a dependency"],
    ["Dockerfile", "a dependency"],
    ["src/main/resources/db/migration/V26__posts.sql", "a migration"],
  ];

  for (const [path, what] of cases) {
    test(`${path} is ${what}`, () => {
      assert.match(
        onlyReason(eligible({ files: [{ path, previousPath: null }, { path: "README.md", previousPath: null }], changedFiles: 2 })),
        new RegExp(`- it changes files only a person merges: \`${path.replaceAll(".", "\\.")}\` \\(${what}\\)\\.$`),
      );
    });
  }

  test("a file renamed out of a protected path counts", () => {
    assert.match(
      onlyReason(eligible({ files: [{ path: "docs/old-pom.xml", previousPath: "pom.xml" }] })),
      /`pom\.xml` \(a dependency\)/,
    );
  });

  test("a file that only looks like one is not", () => {
    const files = ["docs/agents-guide.md", "src/main/java/PomXml.java", "src/main/resources/db/seed.sql"].map((path) => ({
      path,
      previousPath: null,
    }));

    assert.equal(mergeOrLeave(eligible({ files, changedFiles: 3 })).action, "merge");
  });
});

describe("every reason at once", () => {
  test("lists each, so the comment says all that a person would change", () => {
    const answer = mergeOrLeave(
      eligible(
        { autoMerge: "", comments: [passedReview(HEAD, "high", "one-way")], files: [{ path: "pom.xml", previousPath: null }] },
        { labels: [] },
      ),
    );

    assert.equal(
      answer.reason,
      "Left to a person: the review passed and CI is green, both for c0ffee0, but\n\n" +
        "- it has no `points:` label, so its size is unknown.\n" +
        "- the review judged it high risk.\n" +
        "- the review judged it a one-way door.\n" +
        "- it changes files only a person merges: `pom.xml` (a dependency).\n" +
        "- auto-merge is off: the repository variable `FACTORY_AUTO_MERGE` is not `true`.",
    );
  });
});

describe("a pull request whose review and CI have not both passed for the head", () => {
  test("a person's pull request never merges itself", () => {
    const answer = mergeOrLeave(eligible({}, { headRefName: "fix-typo" }));

    assert.deepEqual(answer, {
      action: "leave",
      marker: `<!-- factory:merge leave ${HEAD} -->`,
      alreadyOnRecord: false,
      reason:
        "Left to a person: review and CI have not both passed for c0ffee0. " +
        "Not a factory branch: the factory never fixes a person's pull request for them.",
    });
  });

  test("a fork's pull request never merges itself", () => {
    assert.equal(mergeOrLeave(eligible({}, { isCrossRepository: true })).action, "leave");
  });

  test("a passing review of an older commit leaves it", () => {
    const older = "b0b0000000000000000000000000000000000000";

    assert.equal(mergeOrLeave(eligible({ comments: [passedReview(older)] })).action, "leave");
  });

  test("CI red on the head leaves it", () => {
    assert.equal(
      mergeOrLeave(eligible({ ci: { commit: HEAD, conclusion: "failure", url: "https://github.test/runs/1" } })).action,
      "leave",
    );
  });

  test("CI green on an older commit leaves it", () => {
    const older = "b0b0000000000000000000000000000000000000";

    assert.equal(
      mergeOrLeave(eligible({ ci: { commit: older, conclusion: "success", url: "https://github.test/runs/1" } })).action,
      "leave",
    );
  });
});

describe("a decision already on record", () => {
  test("leaving the same commit again is not commented twice", () => {
    const recorded = {
      body: `Left to a person: …\n<!-- factory:status --><!-- factory:merge leave ${HEAD} -->`,
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ autoMerge: "", comments: [passedReview(HEAD), recorded] }));

    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, true);
  });

  test("a decision on an older commit is not this one's", () => {
    const recorded = {
      body: "Left to a person: …\n<!-- factory:status --><!-- factory:merge leave b0b0000000000000000000000000000000000000 -->",
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ autoMerge: "", comments: [passedReview(HEAD), recorded] }));

    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, false);
  });
});
