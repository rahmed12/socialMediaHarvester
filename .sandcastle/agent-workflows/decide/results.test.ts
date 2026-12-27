import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { afterResults, whyLeftAlone } from "./results.ts";
import {
  CI_URL,
  ciRun,
  cleanMerge,
  factoryRound,
  green,
  HEAD,
  passedReview,
  resultFacts as facts,
  REVIEWED,
} from "./test-facts.ts";


describe("CI failing on the head", () => {
  test("on a factory branch, starts the implementer on the pull request, announcing the label", () => {
    assert.deepEqual(afterResults(facts()), {
      action: "fix-ci",
      round: 1,
      label: "agent:implement",
      marker: "`factory:round ci agent:implement`",
      reason: "Round 1 of 2: CI failed on c0ffee0, so the implementer fixes it on this pull request.",
    });
  });
});

describe("CI failing on the head, continued", () => {
  const ciRound = factoryRound("Round 1 of 2: CI failed on 1111111.", "ci", IMPLEMENT, "2026-12-23T10:30:00Z");
  const reviewRound = factoryRound("Round 2 of 2: the review of 2222222 fixed 1 serious finding.", "review", REVIEW, "2026-12-23T11:00:00Z");

  test("a CI round the factory started counts, so the next one is the second", () => {
    const step = afterResults(facts({ labelsAdded: [ciRound.label], comments: [ciRound.comment] }));

    assert.equal(step.action === "fix-ci" && step.round, 2);
  });

  test("once review and CI rounds together use up the two, stops for a person with a summary of each", () => {
    const step = afterResults(
      facts({ labelsAdded: [ciRound.label, reviewRound.label], comments: [ciRound.comment, reviewRound.comment] }),
    );

    assert.deepEqual(step, {
      action: "stop",
      failingLog: true,
      reason: [
        "The 2 extra rounds are used up, and CI failed again on c0ffee0, so a person takes over. The rounds:",
        "",
        "- Round 1 of 2: CI failed on 1111111.",
        "- Round 2 of 2: the review of 2222222 fixed 1 serious finding.",
        "- This CI run: failed on c0ffee0.",
      ].join("\n"),
    });
  });

  test("a loop label a person adds restarts the count", () => {
    const person = { label: IMPLEMENT, at: "2026-12-23T12:00:00Z" };
    const step = afterResults(
      facts({ labelsAdded: [ciRound.label, reviewRound.label, person], comments: [ciRound.comment, reviewRound.comment] }),
    );

    assert.equal(step.action === "fix-ci" && step.round, 1);
  });

  test("a run that timed out fails too", () => {
    assert.equal(afterResults(facts({ ci: ciRun("timed_out") })).action, "fix-ci");
  });

  test("on a pull request with conflicts, waits for update-branch, since the label would start nothing", () => {
    assert.deepEqual(afterResults(facts({}, { mergeable: "CONFLICTING" })), {
      action: "wait",
      reason: "c0ffee0 conflicts with its base: agent-check-conflicts.yml starts update-branch, and CI on its merge asks again.",
    });
  });
});

describe("pull requests the factory leaves alone", () => {
  test("a person's branch", () => {
    assert.deepEqual(afterResults(facts({}, { headRefName: "fix-login" })), {
      action: "nothing",
      reason: "Its branch does not start `agent/`, so it is a person's.",
    });
  });

  test("a branch from a fork, even one named like the factory's", () => {
    assert.deepEqual(afterResults(facts({}, { isCrossRepository: true })), {
      action: "nothing",
      reason: "Its branch is in another repository, which the factory never pushes to.",
    });
  });

  test("one that has needs-a-human", () => {
    assert.equal(afterResults(facts({}, { labels: [PARKED] })).action, "nothing");
  });

  test("a closed one", () => {
    assert.equal(afterResults(facts({}, { state: "MERGED" })).action, "nothing");
  });
});

describe("whether the pull request is the factory's, asked on its own when gathering the other facts failed", () => {
  test("an open factory pull request is", () => {
    assert.equal(whyLeftAlone(facts().pullRequest), null);
  });

  test("one with agent:merge is left to its own step, so a failed CI run starts no fix behind it", () => {
    assert.deepEqual(afterResults(facts({}, { labels: [MERGE] })), {
      action: "nothing",
      reason: "It has `agent:merge`: merging it is agent-merge.yml's.",
    });
  });

  test("a single ticket's is not acted on, whatever CI says: its own runs start what follows", () => {
    for (const labels of [[], [IN_PROGRESS], [PARKED], [REVIEW]]) {
      assert.deepEqual(afterResults(facts({}, { baseRefName: "main", labels })), {
        action: "nothing",
        reason: "It is a single ticket's: each run on it starts the next, or stops for a person.",
      });
    }
  });

  test("one with needs-a-human is not, nor a closed one", () => {
    assert.equal(
      whyLeftAlone(facts({}, { labels: [PARKED] }).pullRequest),
      "It has `needs-a-human`: a person decides what happens next.",
    );
    assert.equal(whyLeftAlone(facts({}, { state: "CLOSED" }).pullRequest), "The pull request is closed.");
  });
});

describe("waiting for a result", () => {
  test("while an agent's run is going, which asks again when it ends", () => {
    const started = { label: IN_PROGRESS, at: "2026-12-23T11:00:00Z" };
    assert.deepEqual(afterResults(facts({ labelsAdded: [started] }, { labels: [IN_PROGRESS] })), {
      action: "wait",
      reason: "It has `agent:in-progress`: an agent's run on it is going or about to start, and asks again when it ends.",
    });
  });

  test("while a loop label waits for its run to start", () => {
    const added = { label: IMPLEMENT, at: "2026-12-23T11:00:00Z" };
    assert.equal(afterResults(facts({ labelsAdded: [added] }, { labels: [IMPLEMENT] })).action, "wait");
  });

  test("a loop label added after the last agent's run started waits for its own run", () => {
    const step = afterResults(
      facts(
        {
          labelsAdded: [
            { label: IN_PROGRESS, at: "2026-12-23T10:00:00Z" },
            { label: IMPLEMENT, at: "2026-12-23T10:30:00Z" },
          ],
        },
        { labels: [IMPLEMENT] },
      ),
    );

    assert.equal(step.action, "wait");
  });
});

describe("a loop label whose run never started", () => {
  // CI failed on a head GitHub had not yet found conflicting, so the label started nothing;
  // update-branch then ran, and ended.
  const ciRound = factoryRound("Round 1 of 2: CI failed on c0ffee0.", "ci", IMPLEMENT, "2026-12-23T10:30:00Z");
  const updateStarted = { label: IN_PROGRESS, at: "2026-12-23T10:40:00Z" };
  const orphaned = facts(
    { labelsAdded: [ciRound.label, updateStarted], comments: [ciRound.comment] },
    { labels: [IMPLEMENT] },
  );

  test("is put back, announced as the factory's, once another run has started since it went on", () => {
    assert.deepEqual(afterResults(orphaned), {
      action: "retry",
      label: "agent:implement",
      marker: "`factory:round retry agent:implement`",
      reason:
        "`agent:implement` went on before the last agent's run on the pull request started, and is still on, so its own run never started: GitHub starts none on a pull request with conflicts, and drops a waiting run when another queues behind it. It goes on again.",
    });
  });

  test("a review whose waiting run another run in the pull request's group replaced is put back", () => {
    // Review, implement-pr and update-branch share agent-pr-<n>; a run queued there replaces one already waiting.
    const running = { label: IN_PROGRESS, at: "2026-12-23T10:00:00Z" };
    const review = { label: REVIEW, at: "2026-12-23T10:10:00Z" };
    const updateStarted = { label: IN_PROGRESS, at: "2026-12-23T10:30:00Z" };
    const step = afterResults(
      facts({ ci: green, labelsAdded: [running, review, updateStarted] }, { labels: [REVIEW] }),
    );

    assert.equal(step.action === "retry" && step.label, "agent:review");
  });

  test("putting it back is no round, so the CI failure after it is still the second", () => {
    const retry = factoryRound("`agent:implement` goes on again.", "retry", IMPLEMENT, "2026-12-23T10:50:00Z");
    const step = afterResults(
      facts({
        labelsAdded: [ciRound.label, updateStarted, retry.label],
        comments: [ciRound.comment, retry.comment],
      }),
    );

    assert.equal(step.action === "fix-ci" && step.round, 2);
  });

  test("waits while the pull request conflicts with its base, since the label would start nothing", () => {
    assert.equal(afterResults({ ...orphaned, pullRequest: { ...orphaned.pullRequest, mergeable: "CONFLICTING" } }).action, "wait");
  });

  test("waits while another loop label's run is still to start, which asks again when it ends", () => {
    const review = { label: REVIEW, at: "2026-12-23T10:45:00Z" };
    const step = afterResults({
      ...orphaned,
      pullRequest: { ...orphaned.pullRequest, labels: [IMPLEMENT, REVIEW] },
      labelsAdded: [...orphaned.labelsAdded, review],
    });

    assert.equal(step.action, "wait");
  });
});

describe("waiting for a result, continued", () => {
  test("a failure for an older commit does not count for the head", () => {
    assert.deepEqual(afterResults(facts({ ci: ciRun("failure", REVIEWED) })), {
      action: "wait",
      reason: "CI has no result for c0ffee0, the head, yet; its run asks again when it ends.",
    });
  });

  test("while CI runs on the head", () => {
    assert.equal(afterResults(facts({ ci: ciRun(null) })).action, "wait");
  });

});

describe("CI that ended without a result on the head", () => {
  for (const conclusion of ["cancelled", "startup_failure", "action_required", "neutral", "skipped", "stale"]) {
    test(`\`${conclusion}\` stops for a person, who re-runs it`, () => {
      assert.deepEqual(afterResults(facts({ ci: ciRun(conclusion) })), {
        action: "stop",
        failingLog: false,
        reason:
          `[CI](${CI_URL}) on \`c0ffee0\` ended \`${conclusion}\`, which says nothing about the code. ` +
          "Re-run it, then take `needs-a-human` off.",
      });
    });
  }

  test("on an older commit, such as one a newer push cancelled, is ignored", () => {
    assert.equal(afterResults(facts({ ci: ciRun("cancelled", REVIEWED) })).action, "wait");
  });
});

describe("CI green on the head", () => {
  test("with a passing review of the head, marks it ready, recording the commit", () => {
    assert.deepEqual(afterResults(facts({ ci: green, comments: [passedReview(HEAD)] })), {
      action: "mark-ready",
      marker: `\`factory:ready ${HEAD}\``,
      reason: "The review passed and CI is green, both for c0ffee0.",
    });
  });

  test("a passing review of an older commit does not count: new code gets a fresh review, not a round", () => {
    assert.deepEqual(afterResults(facts({ ci: green, comments: [passedReview(REVIEWED)] })), {
      action: "review-again",
      label: "agent:review",
      marker: "`factory:round unreviewed agent:review`",
      reason:
        "CI is green on c0ffee0, but the last passing review was of b0b0000: the commits since are new code, so a fresh review checks them.",
    });
  });

  test("with no passing review at all, gets one", () => {
    assert.equal(afterResults(facts({ ci: green })).action, "review-again");
  });

  test("with conflicts, waits for update-branch even with both results passing, since it cannot merge", () => {
    const step = afterResults(facts({ ci: green, comments: [passedReview(HEAD)] }, { mergeable: "CONFLICTING" }));

    assert.equal(step.action, "wait");
  });

  test("a clean merge of the base keeps the review it merged into", () => {
    assert.deepEqual(
      afterResults(facts({ ci: green, comments: [passedReview(REVIEWED), cleanMerge(HEAD, REVIEWED)] })),
      {
        action: "mark-ready",
        marker: `\`factory:ready ${HEAD}\``,
        reason: "The review passed and CI is green, both for c0ffee0, kept through a clean merge of the base since b0b0000.",
      },
    );
  });

  test("a clean merge into a commit no review passed keeps nothing", () => {
    const other = "dddd000000000000000000000000000000000000";
    const step = afterResults(facts({ ci: green, comments: [passedReview(REVIEWED), cleanMerge(HEAD, other)] }));

    assert.equal(step.action, "review-again");
  });

  test("a review started after the pass, such as one that then stopped for a person, outdates it", () => {
    const later = { label: REVIEW, at: "2026-12-23T10:30:00Z" };
    const step = afterResults(facts({ ci: green, labelsAdded: [later], comments: [passedReview(HEAD)] }));

    assert.deepEqual(step, {
      action: "review-again",
      label: "agent:review",
      marker: "`factory:round unreviewed agent:review`",
      reason:
        "CI is green on c0ffee0, but a review started after the last one that passed, and did not pass, so a fresh review checks it.",
    });
  });

  test("a marker a comment only mentions, rather than ending it with, is no review", () => {
    const mentioned = { body: `See \`factory:reviewed ${HEAD}\` above.`, at: "2026-12-23T10:50:00Z" };

    assert.equal(afterResults(facts({ ci: green, comments: [mentioned] })).action, "review-again");
  });
});
