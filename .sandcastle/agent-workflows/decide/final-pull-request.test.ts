import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, PARKED, REVIEW } from "./factory.ts";
import { finalDescription, reviewScope, type SpecProgress } from "./final-pull-request.ts";
import { resultsAnswer } from "./results.ts";
import {
  branchCommits,
  ciRun,
  cleanMerge,
  draftAgain,
  FIRST_TICKET,
  finalFacts,
  HEAD,
  intoSpecBranch,
  markedReady,
  mergeOfMain,
  passedReview,
  resolvedMerge,
  REVIEWED,
  SECOND_TICKET,
  specProgress,
  squashOf,
} from "./test-facts.ts";

const DRAFT_MARKER = `\`factory:draft ${HEAD}\``;

const ticketReopened = specProgress({
  tickets: [
    { number: FIRST_TICKET, state: "OPEN" },
    { number: SECOND_TICKET, state: "CLOSED" },
  ],
});
/** Every ticket is closed: how a chat session's fix looks, whose branch is outside `agent/`. */
const fixOpen = specProgress({ pullRequests: [intoSpecBranch(), intoSpecBranch({ number: 805, state: "OPEN" })] });

describe("a spec's final pull request goes ready", () => {
  test("on a green CI, with nothing of the spec open and no review", () => {
    assert.deepEqual(resultsAnswer(finalFacts()), {
      action: "mark-ready",
      marker: `\`factory:ready ${HEAD}\``,
      reason: "CI is green on c0ffee0, every ticket of spec #100 is closed, and no pull request into its branch is open.",
      draft: false,
      passed: true,
    });
  });

  test("once per commit, so a draft a person makes stays one", () => {
    const answer = resultsAnswer(finalFacts({ comments: [markedReady(HEAD)] }));

    assert.equal(answer.action, "nothing");
    assert.equal(answer.passed, true);
  });

  test("not for a label the factory declined there, so a draft a person made still stays one", () => {
    const resolvedLater = resolvedMerge(REVIEWED, HEAD, "2026-12-23T11:56:00Z");
    const passedThen = { ...passedReview(REVIEWED), at: "2026-12-23T11:58:00Z" };
    for (const [label, comments] of [
      [IMPLEMENT, []],
      [REVIEW, []],
      // A conflict resolved only after the label went on is not what that label could start a review for.
      [REVIEW, [resolvedLater, passedThen]],
    ] as const) {
      const answer = resultsAnswer(
        finalFacts({ comments: [markedReady(HEAD), ...comments], labelsAdded: [{ label, at: "2026-12-23T11:55:00Z" }] }),
      );

      assert.equal(answer.action, "nothing", label);
    }
  });

  test("again for the same commit after a review of a conflict, which it was a draft for", () => {
    const resolved = resolvedMerge(HEAD, REVIEWED, "2026-12-23T11:55:00Z");
    const passed = { ...passedReview(HEAD), at: "2026-12-23T11:58:00Z" };
    const labelsAdded = [{ label: REVIEW, at: "2026-12-23T11:55:00Z" }];

    assert.equal(resultsAnswer(finalFacts({ comments: [markedReady(HEAD), resolved, passed], labelsAdded })).action, "mark-ready");
  });

  test("again for the same commit after needs-a-human went on and came off", () => {
    const labelsAdded = [{ label: PARKED, at: "2026-12-23T11:55:00Z" }];

    assert.equal(resultsAnswer(finalFacts({ comments: [markedReady(HEAD)], labelsAdded })).action, "mark-ready");
  });

  test("again for the same commit after the factory itself made it a draft, such as a fix closed without merging", () => {
    const comments = [markedReady(HEAD, "2026-12-23T11:00:00Z"), draftAgain(HEAD, "2026-12-23T11:10:00Z")];

    assert.equal(resultsAnswer(finalFacts({ comments })).action, "mark-ready");
  });
});

describe("a spec's final pull request is a draft", () => {
  test("while a ticket is open, though CI is green and it was marked ready", () => {
    assert.deepEqual(resultsAnswer(finalFacts({ spec: ticketReopened, comments: [markedReady(HEAD)] })), {
      action: "wait",
      marker: DRAFT_MARKER,
      reason:
        "Spec #100 still has open: ticket #101. Its final pull request is a draft until nothing of the spec is open and CI is green.",
      draft: true,
      passed: false,
    });
  });

  test("while a pull request into the spec's branch is open with every ticket closed", () => {
    const answer = resultsAnswer(finalFacts({ spec: fixOpen, comments: [markedReady(HEAD)] }));

    assert.equal(answer.draft, true);
    assert.match(answer.reason, /^Spec #100 still has open: pull request #805 into its branch\. /);
  });

  test("naming everything that is open", () => {
    const spec = specProgress({
      tickets: [FIRST_TICKET, SECOND_TICKET].map((number) => ({ number, state: "OPEN" as const })),
      pullRequests: [intoSpecBranch({ number: 805, state: "OPEN" })],
    });

    assert.match(resultsAnswer(finalFacts({ spec })).reason, /open: tickets #101, #102; pull request #805 into its branch\./);
  });

  test("however long a ticket stays open, without calling for a person", () => {
    const answer = resultsAnswer(
      finalFacts({ spec: ticketReopened, ci: null }, { headCommittedAt: "2026-12-01T00:00:00Z" }),
    );

    assert.equal(answer.action, "wait");
  });

  test("while a ticket is open and it carries needs-a-human, which is otherwise the person's", () => {
    assert.equal(resultsAnswer(finalFacts({ spec: ticketReopened }, { labels: [PARKED] })).draft, true);
    assert.equal(resultsAnswer(finalFacts({}, { labels: [PARKED] })).action, "nothing");
  });

  test("while CI has not passed on its head, such as after a merge into the spec's branch", () => {
    for (const ci of [null, ciRun(null), ciRun("success", REVIEWED), ciRun("cancelled"), ciRun("failure")]) {
      const answer = resultsAnswer(finalFacts({ ci, comments: [markedReady(REVIEWED)] }));

      assert.equal(answer.draft, true, answer.reason);
      assert.equal(answer.passed, false);
    }
  });

  test("but not while update-branch works on a head whose CI passed", () => {
    const started = { label: IN_PROGRESS, at: "2026-12-23T11:55:00Z" };
    const answer = resultsAnswer(
      finalFacts({ labelsAdded: [started], comments: [markedReady(HEAD)] }, { labels: [IN_PROGRESS] }),
    );

    assert.deepEqual([answer.action, answer.draft], ["wait", false]);
  });

  test("never once it merged or closed", () => {
    for (const state of ["MERGED", "CLOSED"] as const) {
      const answer = resultsAnswer(finalFacts({ spec: ticketReopened }, { state }));

      assert.deepEqual([answer.action, answer.draft], ["nothing", false]);
    }
  });
});

describe("a conflict with main an agent resolved on the final pull request", () => {
  const resolved = resolvedMerge(HEAD, REVIEWED);

  test("needs a review of it, which a green CI asks for when none is on its way", () => {
    const answer = resultsAnswer(finalFacts({ comments: [resolved] }));

    assert.equal(answer.action === "review-again" && answer.label, "agent:review");
    assert.equal(answer.draft, true);
    assert.match(answer.reason, /^CI is green on c0ffee0, but no review has passed yet of the conflict with the base an agent resolved in c0ffee0/);
  });

  test("keeps it a draft while that review is on its way, though CI is green", () => {
    const review = { label: REVIEW, at: "2026-12-23T11:00:00Z" };
    const answer = resultsAnswer(finalFacts({ comments: [resolved], labelsAdded: [review] }, { labels: [REVIEW] }));

    assert.deepEqual([answer.action, answer.draft], ["wait", true]);
  });

  test("holds it up no longer once a review after it passed, also when later small pull requests moved the head", () => {
    const pass = { ...passedReview(REVIEWED), at: "2026-12-23T11:00:00Z" };

    assert.equal(resultsAnswer(finalFacts({ comments: [resolved, pass] })).action, "mark-ready");
  });

  test("is not covered by a review that passed before it", () => {
    assert.equal(resultsAnswer(finalFacts({ comments: [passedReview(REVIEWED), resolved] })).action, "review-again");
  });
});

describe("a merge of main on the final pull request that no comment records, since update-branch's run broke after its push", () => {
  const MERGE = "1111111111111111111111111111111111111111";
  const merged = (commit = mergeOfMain(squashOf(801), MERGE)) =>
    specProgress(branchCommits(squashOf(801), commit, squashOf(802)));
  const recordOf = (merge: string, startedFrom: string) =>
    `\`factory:round unreviewed agent:review\`\n\`factory:resolved ${merge} ${startedFrom}\``;

  test("is recorded and reviewed before the pull request goes ready", () => {
    const answer = finalOn(merged());

    assert.equal(answer.action === "review-again" && answer.marker, recordOf(MERGE, squashOf(801)));
    assert.equal(answer.draft, true);
    assert.match(answer.reason, /no review has passed yet of the conflict with the base an agent resolved in 1111111/);
  });

  test("holds it up no longer once recorded and reviewed", () => {
    const comments = [resolvedMerge(MERGE, squashOf(801)), { ...passedReview(squashOf(802)), at: "2026-12-23T11:00:00Z" }];

    assert.equal(finalOn(merged(), comments).action, "mark-ready");
  });

  test("nor once a review a person asked for passed on it or on a later commit", () => {
    for (const commit of [MERGE, squashOf(802)]) {
      assert.equal(finalOn(merged(), [passedReview(commit)]).action, "mark-ready");
    }
  });

  test("never waits for a review when a person made it, such as in a chat session", () => {
    assert.equal(finalOn(merged(mergeOfMain(squashOf(801), MERGE, "maintainer"))).action, "mark-ready");
  });

  test("is no longer missing once recorded as clean", () => {
    assert.equal(finalOn(merged(), [cleanMerge(MERGE, squashOf(801))]).action, "mark-ready");
  });

  test("is not looked for among the commits of a recorded merge the agent made in two", () => {
    const spec = specProgress(branchCommits(squashOf(801), mergeOfMain(squashOf(801), MERGE), squashOf(802)));
    const pass = { ...passedReview(REVIEWED), at: "2026-12-23T11:00:00Z" };

    assert.equal(finalOn(spec, [resolvedMerge(squashOf(802), squashOf(801)), pass]).action, "mark-ready");
  });

  test("two of them are recorded as one stretch of the branch", () => {
    const second = "2222222222222222222222222222222222222222";
    const spec = specProgress(branchCommits(squashOf(801), mergeOfMain(squashOf(801), MERGE), mergeOfMain(MERGE, second), squashOf(802)));
    const answer = finalOn(spec);

    assert.equal(answer.action === "review-again" && answer.marker, recordOf(second, squashOf(801)));
  });

  test("keeps it a draft while an agent is on it, though CI is green", () => {
    const labelsAdded = [{ label: IN_PROGRESS, at: "2026-12-23T11:55:00Z" }];
    const answer = resultsAnswer(
      finalFacts({ ci: ciRun("success", squashOf(802)), spec: merged(), labelsAdded }, { head: squashOf(802), labels: [IN_PROGRESS] }),
    );

    assert.deepEqual([answer.action, answer.draft], ["wait", true]);
  });

  /** The answer with CI green on the tip, #802's squash. */
  function finalOn(spec: SpecProgress, comments: { body: string; at: string }[] = []) {
    return resultsAnswer(finalFacts({ ci: ciRun("success", squashOf(802)), spec, comments }, { head: squashOf(802) }));
  }
});

describe("what a review covers", () => {
  const FIRST_MERGE = "1111111111111111111111111111111111111111";
  const comments = [
    { ...resolvedMerge(FIRST_MERGE, HEAD), at: "2026-12-23T09:00:00Z" },
    { ...passedReview(FIRST_MERGE), at: "2026-12-23T09:30:00Z" },
  ];

  test("is everything, on a pull request with no conflict left to review", () => {
    assert.deepEqual(reviewScope({ comments }), { resolved: [] });
  });

  test("is only the merges an agent resolved since a review last passed", () => {
    assert.deepEqual(reviewScope({ comments: [...comments, resolvedMerge(HEAD, REVIEWED)] }), {
      resolved: [{ merge: HEAD, startedFrom: REVIEWED }],
    });
  });
});

describe("the final pull request's description", () => {
  const merged = [
    { number: 802, title: "Second ticket" },
    { number: 801, title: "First ticket" },
  ];
  const describeIt = (description: string | null, pullRequests = merged) =>
    finalDescription({ spec: 100, description, merged: pullRequests });

  const FRESH = [
    "Closes #100.",
    "",
    "Every ticket of the spec, built by the factory on `agent/spec-100`, each in a small pull request of its own that was reviewed and tested before it merged there.",
    "",
    "## Pull requests",
    "",
    "- [ ] #801 First ticket",
    "- [ ] #802 Second ticket",
    "",
  ].join("\n");

  test("closes the spec, and lists every small pull request with a box", () => {
    assert.deepEqual(describeIt(null), { description: FRESH, changed: true });
  });

  test("is left alone when it lists them all", () => {
    assert.deepEqual(describeIt(FRESH), { description: FRESH, changed: false });
  });

  test("gets a later fix's pull request added, every tick and everything a person wrote kept", () => {
    const edited =
      FRESH.replace("- [ ] #801", "- [x] #801").replace("- [ ] #802", "- [X] #802").replaceAll("\n", "\r\n") +
      "\r\nMy note.\r\n";

    assert.deepEqual(describeIt(edited, [...merged, { number: 805, title: "A fix" }]), {
      description: edited.replace("#802 Second ticket\r\n", "#802 Second ticket\r\n- [ ] #805 A fix\n"),
      changed: true,
    });
  });

  test("does not take a longer number, or a mention outside the list, for one listed", () => {
    const { description } = describeIt(`${FRESH}\nSee #80.\n`, [...merged, { number: 80, title: "Early" }]);

    assert.match(description, /^- \[ \] #80 Early$/m);
  });

  test("gets the list back when a person took it out", () => {
    assert.deepEqual(describeIt("Closes #100.").description, "Closes #100.\n\n## Pull requests\n\n- [ ] #801 First ticket\n- [ ] #802 Second ticket\n");
  });
});
