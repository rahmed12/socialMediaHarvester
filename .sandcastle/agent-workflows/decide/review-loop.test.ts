import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, REVIEW } from "./factory.ts";
import { nextLoopStep, withFindingsLeft, type Finding, type LoopFacts, type ReviewResult, type VerdictFinding } from "./review-loop.ts";
import { factoryRound } from "./test-facts.ts";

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
  return { summary, severity: "minor", fixed: true, stop: null, answer: null, ...overrides };
}

function serious(summary: string, overrides: Partial<Finding> = {}): Finding {
  return { summary, severity: "serious", fixed: true, stop: null, answer: null, ...overrides };
}

const FIXED_HEAD = "f00dfeed00000000000000000000000000000000";

function facts(overrides: Partial<LoopFacts> = {}): LoopFacts {
  return {
    review: review(),
    labelsAdded: [{ label: REVIEW, at: "2026-12-23T10:00:00Z" }],
    comments: [],
    implementerFollows: true,
    ...overrides,
  };
}

describe("a review that passes", () => {
  test("with no findings, passes", () => {
    assert.deepEqual(nextLoopStep(facts()), {
      action: "pass",
      marker: `\`factory:reviewed ${REVIEWED} risk:low door:two-way\``,
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: low. One message changes.\n" +
        "Door: two-way. Reverting the commit restores the old message.",
    });
  });

  test("with only minor findings it fixed, passes for the head after its own fixes", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          head: "f00dfeed00000000000000000000000000000000",
          findings: [minor("A test name says how, not what"), minor("A comment repeats the code")],
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "pass",
      marker: "`factory:reviewed f00dfeed00000000000000000000000000000000 risk:low door:two-way`",
      reason:
        "The review of a1b2c3d found nothing serious: 2 minor findings, all fixed.\n\n" +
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
      marker: `\`factory:reviewed ${REVIEWED} risk:high door:one-way\``,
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
      marker: `\`factory:reviewed ${REVIEWED} risk:none door:none\``,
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
      marker: "`factory:round review agent:review`",
      reason:
        "Round 1 of 2: the review of a1b2c3d fixed 1 serious finding, so a fresh review checks f00dfee. Fixed: An unknown id answers 500, not 404.",
    });
  });
});

describe("a finding the review left for the implementer", () => {
  test("is a round that starts the implementer, whose work gets a fresh review", () => {
    const step = nextLoopStep(facts({ review: review({ findings: [minor("Which code for a gone post", { fixed: false, answer: "Answer 404." })] }) }));

    assert.deepEqual(step, {
      action: "review-again",
      round: 1,
      label: "agent:implement",
      marker: "`factory:round review agent:implement`",
      reason:
        "Round 1 of 2: the review of a1b2c3d left 1 finding for the implementer: Which code for a gone post, so the implementer " +
        "builds its answers, then a fresh review checks the result.",
    });
  });
});

describe("a finding left where no implementer follows", () => {
  test("stops for a person with each finding and the option the factory would take, and starts nothing", () => {
    const findings = [
      minor("Which code for a gone post.", { fixed: false, answer: "Answer 404." }),
      serious("An empty title is stored", { fixed: false, answer: "Refuse it with 400." }),
      serious("A null id throws"),
    ];

    assert.deepEqual(nextLoopStep(facts({ implementerFollows: false, review: review({ findings }) })), {
      action: "stop",
      reason:
        "The review of a1b2c3d left 2 findings, and no implementer starts by itself on this pull request:\n\n" +
        "- Which code for a gone post. The factory would take: Answer 404.\n" +
        "- An empty title is stored. The factory would take: Refuse it with 400.",
    });
  });

  test("a question left has one mark at its end, not two", () => {
    const findings = [minor("Which order for equal posts?", { fixed: false, answer: "By id." })];
    const reason = (overrides: Partial<LoopFacts>) => nextLoopStep(facts({ review: review({ findings }), ...overrides })).reason;

    assert.match(reason({ implementerFollows: false }), /\n- Which order for equal posts\? The factory would take: By id\.$/);
    assert.match(reason({}), /for the implementer: Which order for equal posts, so the implementer/);
  });

  test("a serious finding the review fixed still gets a fresh review", () => {
    const step = nextLoopStep(facts({ implementerFollows: false, review: review({ findings: [serious("A null id throws")] }) }));

    assert.equal(step.action === "review-again" && step.label, REVIEW);
  });
});

describe("a finding the review left for a person", () => {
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
        "The review of a1b2c3d left 1 finding for a person:\n\n- The new column needs a migration (a one-way door). The review named no option.",
    });
  });

  test("names each stop reason, a file the factory may not change included", () => {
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
        "The review of a1b2c3d left 2 findings for a person:\n\n- Who may delete a post is not settled (a security or data-loss decision). The review named no option.\n" +
        "- CI skips the new tests (a file the factory may not change). The review named no option.",
    });
  });
});

describe("a minor finding the review left", () => {
  test("with a stop reason, stops for a person all the same", () => {
    const step = nextLoopStep(
      facts({ review: review({ findings: [minor("The setting's new name breaks old configs", { fixed: false, stop: "one-way-door", answer: "Read the old name too." })] }) }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review of a1b2c3d left 1 finding for a person:\n\n- The setting's new name breaks old configs (a one-way door). The factory would take: Read the old name too.",
    });
  });

  test("with a stop reason beside serious findings it fixed, stops rather than reviewing again", () => {
    const step = nextLoopStep(
      facts({
        review: review({
          findings: [serious("An unknown id answers 500, not 404"), minor("CI skips the new tests", { fixed: false, stop: "protected-file" })],
        }),
      }),
    );

    assert.equal(step.action, "stop");
  });
});

describe("what the verdict says of the findings left", () => {
  const left = (summary: string, overrides: Partial<VerdictFinding> = {}): VerdictFinding => ({
    summary, severity: "minor", fixed: false, stop: null, answer: null, path: null, line: null, body: null, ...overrides,
  });
  const findings = [
    left("The new column needs a migration", {
      stop: "one-way-door",
      answer: "Add a nullable column.",
      path: "src/main/resources/db/migration/V9__posts.sql",
      line: 3,
      body: "A migration is forever.\nThe ticket names no default.",
    }),
    left("The ticket asks for both 404 and 410", { severity: "serious", stop: "contradiction" }),
    left("Which order for posts of the same second?", { answer: "By id, newest first.", path: "Posts.java", line: 7, body: "The spec is silent." }),
    left("A test name says how", { fixed: true }),
  ];
  const sections = [
    "## For the implementer",
    "",
    "- Which order for posts of the same second? `Posts.java:7`",
    "",
    "  The spec is silent.",
    "",
    "  **Answer:** By id, newest first.",
    "",
    "## Stops",
    "",
    "- The new column needs a migration (a one-way door) `src/main/resources/db/migration/V9__posts.sql:3`",
    "",
    "  A migration is forever.",
    "  The ticket names no default.",
    "",
    "  **The factory would take:** Add a nullable column.",
    "- The ticket asks for both 404 and 410 (a contradiction in the ticket or spec)",
    "",
    "  The review named no option.",
    "",
  ].join("\n");
  const RETRO = "## Rules this review wanted and could not find\n\nNone.\n";

  test("each question with its answer for the implementer, and each stop with its option, before the retro's list", () => {
    assert.equal(withFindingsLeft(`## Assumptions\n\nNone.\n\n${RETRO}`, findings), `## Assumptions\n\nNone.\n\n${sections}\n${RETRO}`);
  });

  test("replaces sections the agent wrote", () => {
    const verdict = `## Spec: PASS\n\nFine.\n\n## For the implementer\n\n- Mine.\n\n## Stops\n\nNone.\n\n${RETRO}`;

    assert.equal(withFindingsLeft(verdict, findings), `## Spec: PASS\n\nFine.\n\n${sections}\n${RETRO}`);
  });

  test("goes at the end without a retro's list, and says None when nothing is left", () => {
    assert.equal(withFindingsLeft("## Stops\n\n- Who may delete a post?\n", []), "## For the implementer\n\nNone.\n\n## Stops\n\nNone.\n");
    assert.equal(withFindingsLeft("## Assumptions\n\nNone.\n", findings), `## Assumptions\n\nNone.\n\n${sections}`);
  });
});

describe("rounds", () => {
  const personLabel = { label: REVIEW, at: "2026-12-23T10:00:00Z" };
  const first = factoryRound("Round 1 of 2: the review of 1111111 fixed 1 serious finding.", "review", REVIEW, "2026-12-23T10:30:00Z");
  const second = factoryRound("Round 2 of 2: the review of 2222222 fixed 2 serious findings.", "review", REVIEW, "2026-12-23T11:00:00Z");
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

  test("after two extra rounds, a finding left stops the same way, in a sentence that still reads", () => {
    const findings = [minor("Which order for equal posts?", { fixed: false, answer: "By id." })];
    const { action, reason } = nextLoopStep(
      facts({ review: review({ findings }), labelsAdded: [personLabel, first.label, second.label], comments: [first.comment, second.comment] }),
    );

    assert.equal(action, "stop");
    assert.match(
      reason,
      /^The 2 extra rounds are used up, and the review of a1b2c3d left 1 finding for the implementer: Which order for equal posts, so a person takes over\./,
    );
  });

  test("a CI fix the factory started is a round too, counted with the reviews", () => {
    const ciFix = {
      body: "Round 2 of 2: CI failed on 3333333.\n\n[Logs](https://example.test).\n\n`factory:round ci agent:implement`",
      at: "2026-12-23T11:00:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: IMPLEMENT, at: "2026-12-23T11:00:05Z" }],
        comments: [first.comment, ciFix],
      }),
    );

    assert.equal(step.action, "stop");
    assert.match(step.reason, /- Round 2 of 2: CI failed on 3333333\.\n/);
  });

  test("a review of commits no passing review is for, which CI's check starts, is not a round", () => {
    const unreviewed = {
      body: "CI is green on 3333333, but no review of it has passed.\n\n`factory:status`\n`factory:round unreviewed agent:review`",
      at: "2026-12-23T11:00:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: REVIEW, at: "2026-12-23T11:00:05Z" }],
        comments: [first.comment, unreviewed],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 2);
  });

  test("a loop label a person adds restarts the count", () => {
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, second.label, { label: REVIEW, at: "2026-12-23T12:00:00Z" }],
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
    const lost = factoryRound("Round 2 of 2: the review of 2222222 fixed 1 serious finding.", "review", REVIEW, "2026-12-23T11:00:00Z");
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: REVIEW, at: "2026-12-23T12:00:00Z" }],
        comments: [first.comment, lost.comment],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 1);
  });

  test("a marker a comment quotes, even on its last line, is not a round", () => {
    const quoted = {
      body: "As the round's comment said:\n\n> `factory:round review agent:review`",
      at: "2026-12-23T11:00:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: REVIEW, at: "2026-12-23T11:00:05Z" }],
        comments: [first.comment, quoted],
      }),
    );

    assert.equal(step.action === "review-again" && step.round, 1);
  });
  test("a review update-branch starts after resolving conflicts is the factory's, and is not a round", () => {
    const update = {
      body: "The agent resolved conflicts.\n\n`factory:status`\n`factory:round update agent:review`\n",
      at: "2026-12-23T10:45:00Z",
    };
    const step = nextLoopStep(
      facts({
        review: fixedAgain,
        labelsAdded: [personLabel, first.label, { label: REVIEW, at: "2026-12-23T10:46:30Z" }],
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
});
