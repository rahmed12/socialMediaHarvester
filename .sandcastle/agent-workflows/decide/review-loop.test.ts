import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { nextLoopStep, type Finding, type LoopFacts, type ReviewResult } from "./review-loop.ts";

const REVIEWED = "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678";

function review(overrides: Partial<ReviewResult> = {}): ReviewResult {
  return {
    reviewedCommit: REVIEWED,
    head: REVIEWED,
    findings: [],
    risk: { value: "low", reason: "One message changes." },
    door: { value: "two-way", reason: "Reverting the commit restores the old message." },
    ...overrides,
  };
}

function minor(summary: string, overrides: Partial<Finding> = {}): Finding {
  return { summary, severity: "minor", fixed: false, stop: null, ...overrides };
}

function serious(summary: string, overrides: Partial<Finding> = {}): Finding {
  return { summary, severity: "serious", fixed: true, stop: null, ...overrides };
}

/** The comment the factory posts for a round, and the label it adds a few seconds later. */
function factoryRound(summary: string, at: string) {
  const labelled = new Date(Date.parse(at) + 5_000).toISOString();
  return {
    comment: {
      body: `${summary}\n\n[Logs](https://example.test).\n<!-- factory:status --><!-- factory:round review agent:review -->`,
      at,
    },
    label: { label: "agent:review", at: labelled },
  };
}

const FIXED_HEAD = "f00dfeed00000000000000000000000000000000";

function facts(overrides: Partial<LoopFacts> = {}): LoopFacts {
  return {
    review: review(),
    labelsAdded: [{ label: "agent:review", at: "2026-12-23T10:00:00Z" }],
    comments: [],
    ...overrides,
  };
}

describe("a review that passes", () => {
  test("with no findings, passes", () => {
    assert.deepEqual(nextLoopStep(facts()), {
      action: "pass",
      marker: `<!-- factory:reviewed ${REVIEWED} risk:low door:two-way -->`,
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: low. One message changes.\n" +
        "Door: two-way. Reverting the commit restores the old message.",
    });
  });

  test("with only minor findings, fixed or left, passes for the head after its own fixes", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          head: "f00dfeed00000000000000000000000000000000",
          findings: [minor("A test name says how, not what", { fixed: true }), minor("A comment repeats the code")],
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "pass",
      marker: "<!-- factory:reviewed f00dfeed00000000000000000000000000000000 risk:low door:two-way -->",
      reason:
        "The review of a1b2c3d found nothing serious: 2 minor findings, 1 fixed.\n\n" +
        "Risk: low. One message changes.\n" +
        "Door: two-way. Reverting the commit restores the old message.",
    });
  });
});

describe("the risk and the door a passing review states", () => {
  test("are recorded with the commit the result is for, each with its reason", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          risk: { value: "high", reason: "It changes who may see a post." },
          door: { value: "one-way", reason: "A migration rewrites every row." },
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "pass",
      marker: `<!-- factory:reviewed ${REVIEWED} risk:high door:one-way -->`,
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: high. It changes who may see a post.\n" +
        "Door: one-way. A migration rewrites every row.",
    });
  });

  test("a risk or door the review did not state, or stated as something else, is recorded as none", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          risk: null,
          door: { value: "two-way door:two-way -->" as "two-way", reason: "Revertible." },
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "pass",
      marker: `<!-- factory:reviewed ${REVIEWED} risk:none door:none -->`,
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: not stated, so the review cannot count as low risk.\n" +
        "Door: not stated, so the review cannot count as a two-way door.",
    });
  });
});

describe("a serious finding the review fixed", () => {
  test("starts a fresh review in a new run, announcing the label it adds", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          head: FIXED_HEAD,
          findings: [serious("An unknown id answers 500, not 404"), minor("A test name says how", { fixed: true })],
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "review-again",
      round: 1,
      label: "agent:review",
      marker: "<!-- factory:round review agent:review -->",
      reason:
        "Round 1 of 2: the review of a1b2c3d fixed 1 serious finding, so a fresh review checks f00dfee. Fixed: An unknown id answers 500, not 404.",
    });
  });
});

describe("a serious finding the review left", () => {
  test("stops for a person with its stop reason, even beside a serious finding it fixed", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          head: FIXED_HEAD,
          findings: [
            serious("An unknown id answers 500, not 404"),
            serious("The new column needs a migration", { fixed: false, stop: "one-way-door" }),
            minor("A comment repeats the code"),
          ],
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review of a1b2c3d left 1 serious finding for a person: The new column needs a migration (a one-way door).",
    });
  });

  test("names each stop reason, including a fix the review may not make", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          findings: [
            serious("Who may delete a post is not settled", { fixed: false, stop: "security-or-data-loss" }),
            serious("CI skips the new tests", { fixed: false, stop: "protected-file" }),
          ],
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review of a1b2c3d left 2 serious findings for a person: Who may delete a post is not settled (a security or data-loss decision); " +
        "CI skips the new tests (its fix is in .github/ or .sandcastle/, which the review may not change).",
    });
  });
});

describe("rounds", () => {
  const personLabel = { label: "agent:review", at: "2026-12-23T10:00:00Z" };
  const first = factoryRound("Round 1 of 2: the review of 1111111 fixed 1 serious finding.", "2026-12-23T10:30:00Z");
  const second = factoryRound("Round 2 of 2: the review of 2222222 fixed 2 serious findings.", "2026-12-23T11:00:00Z");
  const fixedAgain = review({ head: FIXED_HEAD, findings: [serious("A null post id throws")] });

  test("a round the factory started counts, so the next one is the second", () => {
    const step = nextLoopStep(
      facts({ review: fixedAgain, labelsAdded: [personLabel, first.label], comments: [first.comment] }),
    );

    assert.equal(step.action === "review-again" && step.round, 2);
  });

  test("after two extra rounds, a third serious fix stops for a person with a summary of each round", () => {
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, second.label],
        comments: [first.comment, second.comment],
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason: [
        "The 2 extra rounds are used up, and the review of a1b2c3d fixed 1 serious finding again, so a person takes over. The rounds:",
        "",
        "- Round 1 of 2: the review of 1111111 fixed 1 serious finding.",
        "- Round 2 of 2: the review of 2222222 fixed 2 serious findings.",
        "- This review: fixed A null post id throws, now at f00dfee.",
      ].join("\n"),
    });
  });

  test("a CI fix the factory started is a round too, counted with the reviews", () => {
    const ciFix = {
      body: "Round 2 of 2: CI failed on 3333333.\n\n[Logs](https://example.test).\n<!-- factory:round ci agent:implement -->",
      at: "2026-12-23T11:00:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: "agent:implement", at: "2026-12-23T11:00:05Z" }],
        comments: [first.comment, ciFix],
      }),
    );

    assert.equal(step.action, "stop");
    assert.match(step.reason, /- Round 2 of 2: CI failed on 3333333\.\n/);
  });

  test("a review of commits no passing review is for, which CI's check starts, is not a round", () => {
    const unreviewed = {
      body: "CI is green on 3333333, but no review of it has passed.\n\n<!-- factory:status --><!-- factory:round unreviewed agent:review -->",
      at: "2026-12-23T11:00:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: "agent:review", at: "2026-12-23T11:00:05Z" }],
        comments: [first.comment, unreviewed],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 2);
  });

  test("a loop label a person adds restarts the count", () => {
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, second.label, { label: "agent:review", at: "2026-12-23T12:00:00Z" }],
        comments: [first.comment, second.comment],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 1);
  });

  test("any other label a person adds leaves the count as it is", () => {
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: "bug", at: "2026-12-23T10:45:00Z" }],
        comments: [first.comment],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 2);
  });

  test("an announcement whose label never came does not make a person's later label the factory's", () => {
    const lost = factoryRound("Round 2 of 2: the review of 2222222 fixed 1 serious finding.", "2026-12-23T11:00:00Z");
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: "agent:review", at: "2026-12-23T12:00:00Z" }],
        comments: [first.comment, lost.comment],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 1);
  });

  test("a marker quoted inside a comment, rather than ending it, is not a round", () => {
    const quoted = {
      body: "Review stopped: `<!-- factory:round review agent:review -->` in a summary.\n<!-- factory:status -->",
      at: "2026-12-23T11:00:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: "agent:review", at: "2026-12-23T11:00:05Z" }],
        comments: [first.comment, quoted],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 1);
  });
  test("a review update-branch starts after resolving conflicts is the factory's, and is not a round", () => {
    const update = {
      body: "The agent resolved conflicts.\n\n<!-- factory:status -->\n<!-- factory:round update agent:review -->\n",
      at: "2026-12-23T10:45:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: "agent:review", at: "2026-12-23T10:46:30Z" }],
        comments: [first.comment, update],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 2);
  });
});

describe("a review that gave no answer", () => {
  test("with no result, stops for a person and never passes", () => {
    assert.deepEqual(nextLoopStep(facts({ review: null })), {
      action: "stop",
      reason: "The review produced no result, so nothing says it passed.",
    });
  });

  test("a serious finding left with no reason still stops", () => {
    const step = nextLoopStep(
      facts({ review: review({ findings: [serious("A null post id throws", { fixed: false })] }) }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason: "The review of a1b2c3d left 1 serious finding for a person: A null post id throws (no reason given).",
    });
  });
});
