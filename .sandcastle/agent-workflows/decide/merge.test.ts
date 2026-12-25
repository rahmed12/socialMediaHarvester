import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { mergeOrLeave, type MergeFacts } from "./merge.ts";
import { cleanMerge, finalFacts, green, HEAD, markedReady, passedReview, resultFacts, REVIEWED } from "./test-facts.ts";

/** A factory pull request that merges itself; each test changes the one fact it is about. */
function eligible(overrides: Partial<MergeFacts> = {}, pullRequest: Partial<MergeFacts["pullRequest"]> = {}): MergeFacts {
  return {
    ...resultFacts(
      { ci: green, comments: [passedReview(HEAD)] },
      { headRefName: "agent/issue-101-1", labels: ["points:2"], ...pullRequest },
    ),
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    mergeSwitch: "true",
    isDraft: true,
    body: "What was built.\n\n---\n\nCloses #101. Built unattended.",
    ...overrides,
  };
}

/** Why the pull request is left to a person; it fails when it would merge. */
function leftBecause(facts: MergeFacts): string {
  const answer = mergeOrLeave(facts);
  assert.equal(answer.action, "leave");
  return answer.action === "leave" ? answer.reason : "";
}

/** The one reason a pull request that differs from eligible() in one fact is left to a person. */
function onlyReason(facts: MergeFacts): string {
  const reason = leftBecause(facts);
  assert.equal(reason.match(/^- /gm)?.length, 1, reason);
  return reason;
}

describe("a pull request that meets every condition", () => {
  test("merges itself: exactly the commit review and CI passed, saying why once it merged", () => {
    assert.deepEqual(mergeOrLeave(eligible()), {
      action: "merge",
      commit: HEAD,
      merged: {
        reason:
          "This pull request merged itself: the review passed and CI is green, both for c0ffee0. " +
          "It is 2 points, the review judged it low risk and a two-way door, it changes no file only a person " +
          "merges, and the switch for merging small, safe pull requests is on (`FACTORY_MERGES_SMALL_SAFE_PRS`).",
        marker: `\`factory:merge merge ${HEAD}\``,
        alreadyOnRecord: false,
      },
      refused: {
        reason:
          "GitHub refused to merge c0ffee0, which passed everything that lets a pull request merge itself; the logs " +
          "say why. A new head gets its own CI and review, which decide again; otherwise a person merges it.",
        marker: `\`factory:merge refused ${HEAD}\``,
        alreadyOnRecord: false,
      },
    });
  });

  test("of 1 point merges too, saying 1 point", () => {
    const answer = mergeOrLeave(eligible({}, { labels: ["points:1"] }));

    assert.match(answer.action === "merge" ? answer.merged.reason : "", /It is 1 point, /);
  });

  test("whose review was of an earlier commit, kept through a clean merge of the base, names both commits", () => {
    const answer = mergeOrLeave(eligible({ comments: [passedReview(REVIEWED), cleanMerge(HEAD, REVIEWED)] }));

    assert.equal(answer.action, "merge");
    assert.match(
      answer.action === "merge" ? answer.merged.reason : "",
      /^This pull request merged itself: CI passed on c0ffee0; the review passed on b0b0000, and the commits since only merge the base cleanly\. It is 2 points, /,
    );
  });

  test("marked ready already and still ready merges", () => {
    assert.equal(mergeOrLeave(eligible({ isDraft: false, comments: [passedReview(HEAD), markedReady(HEAD)] })).action, "merge");
  });

  test("however many files it changes", () => {
    const files = Array.from({ length: 400 }, (_, i) => ({ path: `src/main/java/C${i}.java`, previousPath: null }));

    assert.equal(mergeOrLeave(eligible({ files, changedFiles: 400 })).action, "merge");
  });
});

/** eligible(), but into spec #100's branch. */
const intoSpec = (overrides: Partial<MergeFacts> = {}, pullRequest: Partial<MergeFacts["pullRequest"]> = {}) =>
  eligible(overrides, { baseRefName: "agent/spec-100", ...pullRequest });

describe("a small pull request into a spec's branch", () => {
  test("merges there on a passing review and a green CI for the head, then closes its ticket and goes on with the spec", () => {
    assert.deepEqual(mergeOrLeave(intoSpec()), {
      action: "merge",
      commit: HEAD,
      merged: {
        reason:
          "This pull request merged itself into spec #100's branch, `agent/spec-100`: the review passed and CI is " +
          "green, both for c0ffee0.",
        marker: `\`factory:merge merge ${HEAD}\``,
        alreadyOnRecord: false,
      },
      refused: {
        reason:
          "GitHub refused to merge c0ffee0, which passed everything that lets a pull request merge itself; the logs " +
          "say why. A new head gets its own CI and review, which decide again; otherwise a person merges it.",
        marker: `\`factory:merge refused ${HEAD}\``,
        alreadyOnRecord: false,
      },
      intoSpec: { spec: 100, ticket: 101 },
    });
  });

  test("merges whatever its points, risk, door, files and the switch", () => {
    const cases: MergeFacts[] = [
      intoSpec({}, { labels: [] }),
      intoSpec({}, { labels: ["points:13"] }),
      intoSpec({ comments: [passedReview(HEAD, "high", "one-way")] }),
      intoSpec({ comments: [passedReview(HEAD, "none", "none")] }),
      intoSpec({ files: [{ path: "pom.xml", previousPath: null }] }),
      intoSpec({ changedFiles: 5000 }),
      intoSpec({ mergeSwitch: "" }),
    ];

    for (const facts of cases) assert.equal(mergeOrLeave(facts).action, "merge");
  });

  test("waits without a passing review, or a green CI, for the head", () => {
    const cases: MergeFacts[] = [
      intoSpec({ comments: [] }),
      intoSpec({ comments: [passedReview(REVIEWED)] }),
      intoSpec({ ci: null }),
      intoSpec({ ci: { ...green, conclusion: null } }),
      intoSpec({ ci: { ...green, conclusion: "failure" } }),
      intoSpec({ ci: { ...green, commit: REVIEWED } }),
    ];

    for (const facts of cases) assert.match(leftBecause(facts), /^Left to a person: review and CI have not both passed for c0ffee0\./);
  });

  test("that a person made a draft after it went ready is left to them", () => {
    assert.match(
      onlyReason(intoSpec({ isDraft: true, comments: [passedReview(HEAD), markedReady(HEAD)] })),
      /- it is a draft: a person made it one after the factory marked it ready\.$/,
    );
  });

  test("that names no ticket merges, and closes none", () => {
    const answer = mergeOrLeave(intoSpec({ body: "Part of #100. Repairs what #101 and #102 break together." }));

    assert.deepEqual(answer.action === "merge" && answer.intoSpec, { spec: 100, ticket: null });
  });

  test("that names the spec closes no ticket: the final pull request closes the spec", () => {
    const answer = mergeOrLeave(intoSpec({ body: "Closes #100." }));

    assert.deepEqual(answer.action === "merge" && answer.intoSpec, { spec: 100, ticket: null });
  });

  test("into a branch that only starts like a spec's keeps the rules for main", () => {
    for (const baseRefName of ["agent/spec-100-12345", "agent/spec-", "spec-100"]) {
      assert.match(onlyReason(intoSpec({ mergeSwitch: "" }, { baseRefName })), /the switch .* is off/);
    }
  });
});

describe("each single reason that leaves the merge to a person", () => {
  test("the switch is off: the variable is not set", () => {
    assert.deepEqual(mergeOrLeave(eligible({ mergeSwitch: "" })), {
      action: "leave",
      reason:
        "Left to a person: the review passed and CI is green, both for c0ffee0, but\n\n" +
        "- the switch for merging small, safe pull requests is off: the repository variable `FACTORY_MERGES_SMALL_SAFE_PRS` is not `true`.",
      marker: `\`factory:merge leave ${HEAD}\``,
      alreadyOnRecord: false,
    });
  });

  test("the switch is off: the variable says anything but true", () => {
    for (const mergeSwitch of ["false", "off", "TRUE ", "yes"]) {
      assert.match(onlyReason(eligible({ mergeSwitch })), /the switch for merging small, safe pull requests is off/);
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

  test("a review that stated no risk or door", () => {
    assert.match(leftBecause(eligible({ comments: [passedReview(HEAD, "none", "none")] })), /- the review stated no risk, low or high\.\n- the review stated no door, two-way or one-way\.$/);
  });

  test("a risk or door the review recorded as anything but low or two-way, such as one hand-typed", () => {
    assert.match(
      leftBecause(eligible({ comments: [passedReview(HEAD, "medium", "maybe")] })),
      /- the review stated no risk, low or high\.\n- the review stated no door, two-way or one-way\.$/,
    );
  });

  test("a whole spec's pull request, whose results are CI's and the spec's, not a review's", () => {
    const answer = mergeOrLeave({ ...eligible(), ...finalFacts() });

    assert.equal(
      answer.action === "leave" && answer.reason,
      "Left to a person: CI is green on c0ffee0, every ticket of spec #100 is closed, and no pull request into its " +
        "branch is open. It is a whole spec's pull request (`agent/spec-100`).",
    );
  });

  test("a pull request from a branch named after a spec's, such as a review's fallback", () => {
    assert.match(
      onlyReason(eligible({}, { headRefName: "agent/spec-100-12345" })),
      /- it is a whole spec's pull request \(`agent\/spec-100-12345`\)\.$/,
    );
  });

  test("a draft again after the factory marked it ready: a person's", () => {
    assert.match(
      onlyReason(eligible({ isDraft: true, comments: [passedReview(HEAD), markedReady(HEAD)] })),
      /- it is a draft: a person made it one after the factory marked it ready\.$/,
    );
  });

  test("a list of files GitHub cut short", () => {
    assert.match(onlyReason(eligible({ changedFiles: 2 })), /- GitHub listed 1 of its 2 files, so the rest are unchecked\.$/);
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
        onlyReason(eligible({ files: [{ path, previousPath: null }, { path: "README.md", previousPath: null }], changedFiles: 2 })),
        new RegExp(`- it changes files only a person merges: \`${path.replaceAll(".", "\\.")}\` \\(${what}\\)\\.$`),
      );
    });
  }

  test("a file renamed out of a protected path counts", () => {
    assert.match(
      onlyReason(eligible({ files: [{ path: "docs/old-pom.xml", previousPath: "pom.xml" }] })),
      /`pom\.xml` \(a dependency or build plugin\)/,
    );
  });

  test("a file renamed into a protected path counts", () => {
    assert.match(
      onlyReason(eligible({ files: [{ path: "src/main/resources/db/migration/V27__posts.sql", previousPath: "docs/posts.sql" }] })),
      /`src\/main\/resources\/db\/migration\/V27__posts\.sql` \(a migration\)\.$/,
    );
  });

  test("a deleted protected file counts", () => {
    // GitHub lists a deleted file by its path, with no previous one.
    assert.match(
      onlyReason(eligible({ files: [{ path: "scripts/verify-branch", previousPath: null }] })),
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

    assert.equal(mergeOrLeave(eligible({ files, changedFiles: 4 })).action, "merge");
  });
});

describe("every reason at once", () => {
  test("lists each, so the comment says all that a person would change", () => {
    const reason = leftBecause(
      eligible(
        { mergeSwitch: "", comments: [passedReview(HEAD, "high", "one-way")], files: [{ path: "pom.xml", previousPath: null }] },
        { labels: [] },
      ),
    );

    assert.equal(
      reason,
      "Left to a person: the review passed and CI is green, both for c0ffee0, but\n\n" +
        "- it has no `points:` label, so its size is unknown.\n" +
        "- the review judged it high risk.\n" +
        "- the review judged it a one-way door.\n" +
        "- it changes files only a person merges: `pom.xml` (a dependency or build plugin).\n" +
        "- the switch for merging small, safe pull requests is off: the repository variable `FACTORY_MERGES_SMALL_SAFE_PRS` is not `true`.",
    );
  });
});

describe("a pull request whose review and CI have not both passed for the head", () => {
  test("a person's pull request never merges itself", () => {
    const answer = mergeOrLeave(eligible({}, { headRefName: "fix-typo" }));

    assert.deepEqual(answer, {
      action: "leave",
      reason:
        "Left to a person: review and CI have not both passed for c0ffee0. " +
        "Its branch does not start `agent/`, so it is a person's.",
      marker: `\`factory:merge leave ${HEAD}\``,
      alreadyOnRecord: false,
    });
  });

  test("a branch named agent/ in another repository never merges itself", () => {
    assert.match(
      leftBecause(eligible({}, { isCrossRepository: true })),
      /^Left to a person: .*Its branch is in another repository/,
    );
  });

  test("a passing review of an older commit leaves it", () => {
    const older = "b0b0000000000000000000000000000000000000";

    assert.equal(mergeOrLeave(eligible({ comments: [passedReview(older)] })).action, "leave");
  });

  test("CI red on the head leaves it", () => {
    assert.equal(
      mergeOrLeave(eligible({ ci: { ...green, conclusion: "failure" } })).action,
      "leave",
    );
  });

  test("CI green on an older commit leaves it", () => {
    const older = "b0b0000000000000000000000000000000000000";

    assert.equal(
      mergeOrLeave(eligible({ ci: { ...green, commit: older } })).action,
      "leave",
    );
  });
});

describe("a decision already on record", () => {
  test("leaving the same commit again is not commented twice", () => {
    const recorded = {
      body: `Left to a person: …\n\n\`factory:status\`\n\`factory:merge leave ${HEAD}\``,
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ mergeSwitch: "", comments: [passedReview(HEAD), recorded] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, true);
  });

  test("a refused merge of the same commit is tried again, but not commented twice", () => {
    const refused = {
      body: `GitHub refused to merge c0ffee0 …\n\n\`factory:status\`\n\`factory:merge refused ${HEAD}\``,
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ comments: [passedReview(HEAD), refused] }));

    assert.equal(answer.action, "merge");
    assert.equal(answer.action === "merge" && answer.refused.alreadyOnRecord, true);
  });

  test("a head marked ready already, whose merge GitHub refused, is tried again, as the hourly run asks", () => {
    const refused = {
      body: `GitHub refused to merge c0ffee0 …\n\n\`factory:status\`\n\`factory:merge refused ${HEAD}\``,
      at: "2026-12-23T11:51:00Z",
    };
    const answer = mergeOrLeave(eligible({ isDraft: false, comments: [passedReview(HEAD), markedReady(HEAD), refused] }));

    assert.equal(answer.action, "merge");
    assert.equal(answer.action === "merge" && answer.refused.alreadyOnRecord, true);
  });

  test("a decision on an older commit is not this one's", () => {
    const recorded = {
      body: "Left to a person: …\n\n\`factory:status\`\n\`factory:merge leave b0b0000000000000000000000000000000000000\`",
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ mergeSwitch: "", comments: [passedReview(HEAD), recorded] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, false);
  });

  test("a draft a person made is left, and said once per commit", () => {
    const recorded = {
      body: `Left to a person: … a draft …\n\n\`factory:status\`\n\`factory:merge leave ${HEAD}\``,
      at: "2026-12-23T11:55:00Z",
    };
    const answer = mergeOrLeave(eligible({ isDraft: true, comments: [passedReview(HEAD), markedReady(HEAD), recorded] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, true);
  });

  test("a marker quoted inside a comment is not on record", () => {
    const quoted = {
      body: `A person quotes \`factory:merge leave ${HEAD}\` here.`,
      at: "2026-12-23T10:30:00Z",
    };
    const answer = mergeOrLeave(eligible({ mergeSwitch: "", comments: [passedReview(HEAD), quoted] }));

    assert.equal(answer.action, "leave");
    assert.equal(answer.action === "leave" && answer.alreadyOnRecord, false);
  });
});
