import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { REVIEW } from "./factory.ts";
import { type MergedPullRequest, mergeOrLeave, type MergeFacts } from "./merge.ts";
import {
  branchCommits,
  cleanMerge,
  finalFacts,
  green,
  HEAD,
  intoSpecBranch,
  markedReady,
  mergeOfMain,
  passedReview,
  resolvedMerge,
  REVIEWED,
  smallPullRequest,
  specProgress,
  specWork,
  squashOf,
} from "./test-facts.ts";

/** Spec #100's final pull request, ready, built from #801 and #802, both small and safe; each test changes one fact. */
function final(overrides: Partial<MergeFacts> = {}, pullRequest: Partial<MergeFacts["pullRequest"]> = {}): MergeFacts {
  return {
    ...finalFacts({}, pullRequest),
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    mergeSwitch: "true",
    isDraft: true,
    body: "Closes #100.",
    specWork: specWork(),
    finalPullRequest: null,
    ...overrides,
  };
}

/** final(), with #802 as given. */
const withSecond = (overrides: Partial<MergedPullRequest>) =>
  final({ specWork: specWork([smallPullRequest(801), smallPullRequest(802, overrides)]) });

const withCommits = (...commits: Parameters<typeof branchCommits>) => final({ spec: specProgress(branchCommits(...commits)) });

/** The reasons it is left to a person, one a line; it fails when it would merge. */
function reasons(facts: MergeFacts): string[] {
  const answer = mergeOrLeave(facts);
  assert.equal(answer.action, "leave");
  return answer.action === "leave" ? (answer.reason.match(/^- .*$/gm) ?? []) : [];
}

const SWITCH_OFF =
  "- merging small, safe pull requests is switched off: the repository variable `FACTORY_MERGES_SMALL_SAFE_PRS` is `false`.";

describe("a factory-built spec's final pull request", () => {
  test("merges itself when every small pull request was small and safe, saying why", () => {
    assert.deepEqual(mergeOrLeave(final()), {
      action: "merge",
      commit: HEAD,
      merged: {
        reason:
          "This pull request merged itself: CI is green on c0ffee0 and nothing of spec #100 is open. Every pull request " +
          "merged into its branch (#801, #802) is 1 or 2 points, was judged low risk and a two-way door by its review, and " +
          "changes no file only a person merges. The switch for merging small, safe pull requests is on " +
          "(`FACTORY_MERGES_SMALL_SAFE_PRS`).",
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

  test("merges itself however many small pull requests a ticket or a chain of blocked tickets took", () => {
    const numbers = [801, 802, 803, 804];
    const facts = final({ specWork: specWork(numbers.map((number) => smallPullRequest(number))) });
    facts.spec = specProgress({
      pullRequests: numbers.map((number) => intoSpecBranch({ number })),
      ...branchCommits(...numbers.map(squashOf)),
    });

    assert.equal(mergeOrLeave(facts).action, "merge");
  });

  test("ignores a small pull request closed without merging", () => {
    const facts = final();
    facts.spec = specProgress({
      pullRequests: [
        intoSpecBranch({ number: 800, state: "CLOSED" }),
        intoSpecBranch({ number: 801 }),
        intoSpecBranch({ number: 802 }),
      ],
    });

    assert.equal(mergeOrLeave(facts).action, "merge");
  });

  test("counts a small one's review kept through a clean merge of the spec's branch", () => {
    const { head } = smallPullRequest(802);

    assert.equal(mergeOrLeave(withSecond({ comments: [passedReview(REVIEWED), cleanMerge(head, REVIEWED)] })).action, "merge");
  });

  test("merges itself with a clean merge of main on the spec's branch", () => {
    const spec = specProgress(branchCommits(squashOf(801), squashOf(802), mergeOfMain(squashOf(802))));

    assert.equal(mergeOrLeave(final({ spec, comments: [cleanMerge(HEAD, squashOf(802))] })).action, "merge");
  });

  test("marked ready already merges once the switch is on, and says a leave of the same commit once", () => {
    const recorded = { body: `Left to a person: …\n\n\`factory:merge leave ${HEAD}\``, at: "2026-12-23T11:51:00Z" };
    const facts = { isDraft: false, comments: [markedReady(HEAD), recorded] };
    const off = mergeOrLeave(final({ ...facts, mergeSwitch: "false" }));

    assert.equal(mergeOrLeave(final(facts)).action, "merge");
    assert.equal(off.action === "leave" && off.alreadyOnRecord, true);
  });
});

describe("each single reason that leaves a spec's final pull request to a person", () => {
  test("the switch is off, said with what passed", () => {
    assert.deepEqual(mergeOrLeave(final({ mergeSwitch: "false" })), {
      action: "leave",
      reason: `Left to a person: CI is green on c0ffee0 and nothing of spec #100 is open, but\n\n${SWITCH_OFF}`,
      marker: `\`factory:merge leave ${HEAD}\``,
      alreadyOnRecord: false,
    });
  });

  const small = smallPullRequest(802);
  const ofOneSmall: [string, Partial<MergedPullRequest>, string][] = [
    ["3 points", { labels: ["points:3"] }, "it is 3 points; only 1 or 2 merge themselves."],
    ["no points, as a fix of the final pull request's CI has none", { labels: [] }, "it has no `points:` label, so its size is unknown."],
    ["high risk", { comments: [passedReview(small.head, "high")] }, "the review judged it high risk."],
    ["a one-way door", { comments: [passedReview(small.head, "low", "one-way")] }, "the review judged it a one-way door."],
    ["no risk stated", { comments: [passedReview(small.head, "none")] }, "the review stated no risk, low or high."],
    [
      "a protected file",
      { files: [{ path: "docs/old.xml", previousPath: "pom.xml" }] },
      "it changes files only a person merges: `pom.xml` (a dependency or build plugin).",
    ],
    ["a list of files GitHub cut short", { changedFiles: 2 }, "GitHub listed 1 of its 2 files, so the rest are unchecked."],
    ["no factory review", { comments: [], labelsAdded: [] }, "no factory review of 802aaaa, the commit that merged, passed."],
    [
      "a review of an older commit than the one that merged",
      { comments: [passedReview(REVIEWED)] },
      "no factory review of 802aaaa, the commit that merged, passed.",
    ],
    [
      "a later review that did not pass",
      { labelsAdded: [{ label: REVIEW, at: "2026-12-23T10:30:00Z" }] },
      "a factory review started after the last one that passed, and did not pass.",
    ],
    [
      "one made in a chat session",
      { headRefName: "spec-100/102-change-1" },
      "its branch does not start `agent/`, so it is a person's.",
    ],
    ["one the factory stopped on", { labels: ["points:2", "needs-a-human"] }, "it has `needs-a-human`: a person decides what happens next."],
  ];
  for (const [what, overrides, reason] of ofOneSmall) {
    test(`one small pull request with ${what}`, () => {
      assert.deepEqual(reasons(withSecond(overrides)), [`- #802: ${reason}`]);
    });
  }

  test("a small pull request whose facts are missing", () => {
    const facts = final({ specWork: specWork([smallPullRequest(801)]) });

    assert.deepEqual(reasons(facts), [
      "- #802: it could not be read.",
      "- it has commits that are neither a small pull request's squash nor a clean merge of its base: 802cccc.",
    ]);
  });

  test("a count of a small one's files that is missing", () => {
    // The workflow's JSON is not type-checked, so a fact it forgets arrives as undefined.
    assert.equal(reasons(withSecond({ changedFiles: undefined as unknown as number })).length, 1);
  });

  test("nothing read of what it is built from", () => {
    assert.deepEqual(reasons(final({ specWork: null })), ["- what it is built from could not be read."]);
  });

  test("no small pull request at all", () => {
    const facts = final({ specWork: specWork([]) });
    facts.spec = specProgress({ pullRequests: [], ...branchCommits() });

    assert.deepEqual(reasons(facts), ["- no pull request merged into its branch, so nothing says how big or safe it is."]);
  });

  test("an agent resolved a conflict with main, reviewed or not", () => {
    const comments = [resolvedMerge(HEAD, squashOf(802)), { ...passedReview(HEAD), at: "2026-12-23T11:00:00Z" }];
    const spec = specProgress(branchCommits(squashOf(801), squashOf(802), mergeOfMain(squashOf(802))));

    assert.deepEqual(reasons(final({ spec, comments })), [
      "- an agent resolved a conflict with its base in c0ffee0.",
    ]);
  });

  test("a commit pushed straight onto the spec's branch", () => {
    assert.deepEqual(reasons(withCommits(squashOf(801), REVIEWED, squashOf(802))), [
      "- it has commits that are neither a small pull request's squash nor a clean merge of its base: b0b0000.",
    ]);
  });

  test("a list of commits GitHub cut short", () => {
    assert.deepEqual(reasons(final({ spec: specProgress({ commitCount: 300 }) })), ["- GitHub listed 2 of its 300 commits, so the rest are unchecked."]);
  });

  test("a draft again after the factory marked it ready: a person's", () => {
    assert.deepEqual(reasons(final({ isDraft: true, comments: [markedReady(HEAD)] })), [
      "- it is a draft: a person made it one after the factory marked it ready.",
    ]);
  });
});

test("every reason is listed, each small pull request's under its number", () => {
  const work = specWork([smallPullRequest(801, { labels: ["points:5"] }), smallPullRequest(802, { labels: [], comments: [] })]);

  assert.deepEqual(reasons(final({ mergeSwitch: "false", specWork: work })), [
    "- #801: it is 5 points; only 1 or 2 merge themselves.",
    "- #802: no factory review of 802aaaa, the commit that merged, passed.",
    "- #802: it has no `points:` label, so its size is unknown.",
    SWITCH_OFF,
  ]);
});

describe("a final pull request that is not the factory's to merge", () => {
  test("a spec's built with /implement-spec, from spec/100", () => {
    const answer = mergeOrLeave(final({ spec: null, specWork: null }, { headRefName: "spec/100" }));

    assert.match(answer.action === "leave" ? answer.reason : "", /Its branch does not start `agent\/`, so it is a person's\.$/);
  });

  test("one with a ticket or a small pull request still open, or CI not green on its head", () => {
    const cases: Partial<MergeFacts>[] = [
      { spec: specProgress({ tickets: [{ number: 101, state: "OPEN" }] }) },
      { spec: specProgress({ pullRequests: [intoSpecBranch(), intoSpecBranch({ number: 803, state: "OPEN" })] }) },
      { ci: null },
      { ci: { ...green, conclusion: "failure" } },
      { ci: { ...green, commit: REVIEWED } },
    ];

    for (const facts of cases) {
      const answer = mergeOrLeave(final(facts));
      assert.match(answer.action === "leave" ? answer.reason : "", /^Left to a person: review and CI have not both passed for c0ffee0\./);
    }
  });
});
