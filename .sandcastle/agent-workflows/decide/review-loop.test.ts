import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { PARKED, REVIEW } from "./factory.ts";
import { withFindingsLeft, type Finding, type ReviewResult, type VerdictFinding } from "./review-loop.ts";
import { afterReviewRun, type ReviewRunFacts } from "./review-run.ts";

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

/** A person's pull request, right after this review: what the review says decides, with no wait for CI. */
function facts(overrides: Partial<ReviewRunFacts> = {}): ReviewRunFacts {
  return {
    review: review(),
    jobs: { claim: "success", review: "success", push: "success" },
    push: { decision: "push", reason: "No file is protected.", fallback: false, fallbackUrl: "" },
    branch: "fix-login",
    fallbackBranch: "fix-login-99",
    labelsAdded: [{ label: REVIEW, at: "2026-12-23T10:00:00Z" }],
    comments: [],
    pullRequest: {
      state: "OPEN",
      head: REVIEWED,
      headRefName: "fix-login",
      baseRefName: "main",
      isCrossRepository: false,
      mergeable: "MERGEABLE",
      labels: [],
    },
    waited: null,
    ...overrides,
  };
}

/** How the comment of a pass ends. */
const GOES_READY = "\n\nNot a factory branch, so it goes ready; the merge is yours.";

/** How every stop's comment ends. */
const GO_ON =
  "\n\nAnswer in a comment or settle it, then add `agent:implement` to have it changed, or `agent:review` for a fresh review. " +
  "The tries start again.";

describe("a review that passes", () => {
  test("with no findings, passes", () => {
    assert.deepEqual(afterReviewRun(facts()), {
      action: "ready",
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: low. One message changes.\n" +
        "Door: two-way. Reverting the commit restores the old message." + GOES_READY,
    });
  });

  test("with only minor findings it fixed, passes for the head after its own fixes", () => {
    const step = afterReviewRun(
      facts({
        review: review({
          head: "f00dfeed00000000000000000000000000000000",
          findings: [minor("A test name says how, not what"), minor("A comment repeats the code")],
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "ready",
      reason:
        "The review of a1b2c3d found nothing serious: 2 minor findings, all fixed.\n\n" +
        "Risk: low. One message changes.\n" +
        "Door: two-way. Reverting the commit restores the old message." + GOES_READY,
    });
  });
});

describe("the risk and the door a passing review states", () => {
  test("are in the comment, each with its reason", () => {
    const step = afterReviewRun(
      facts({
        review: review({
          risk: { value: "high", reason: "It changes who may see a post." },
          door: { value: "one-way", reason: "A migration rewrites every row." },
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "ready",
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: high. It changes who may see a post.\n" +
        "Door: one-way. A migration rewrites every row." +
        GOES_READY,
    });
  });

  test("a risk or door the review did not state, or stated as something else, counts as neither low risk nor a two-way door", () => {
    const step = afterReviewRun(
      facts({
        review: review({
          risk: null,
          door: { value: "two-way door:two-way -->" as "two-way", reason: "Revertible." },
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "ready",
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: not stated, so the review cannot count as low risk.\n" +
        "Door: not stated, so the review cannot count as a two-way door." +
        GOES_READY,
    });
  });
});

describe("a serious finding the review fixed", () => {
  test("starts a fresh review in a new run", () => {
    const step = afterReviewRun(
      facts({
        review: review({
          head: FIXED_HEAD,
          findings: [serious("An unknown id answers 500, not 404"), minor("A test name says how", { fixed: true })],
        }),
      }),
    );

    assert.deepEqual(step, {
      action: "review",
      reason:
        "Try 2 of 3: the review of a1b2c3d fixed 1 serious finding, so a fresh review checks f00dfee. Fixed: An unknown id answers 500, not 404.",
    });
  });
});

describe("a finding the review left for the implementer, which only a ticket's pull request starts by itself", () => {
  test("stops for a person with each finding and the option the factory would take, and starts nothing", () => {
    const findings = [
      minor("Which code for a gone post.", { fixed: false, answer: "Answer 404." }),
      serious("An empty title is stored", { fixed: false, answer: "Refuse it with 400." }),
      serious("A null id throws"),
    ];

    assert.deepEqual(afterReviewRun(facts({ review: review({ findings }) })), {
      action: "stop",
      reason:
        "The review of a1b2c3d left 2 findings, and no implementer starts by itself on this pull request:\n\n" +
        "- Which code for a gone post. The factory would take: Answer 404.\n" +
        "- An empty title is stored. The factory would take: Refuse it with 400." + GO_ON,
    });
  });

  test("a question left has one mark at its end, not two", () => {
    const findings = [minor("Which order for equal posts?", { fixed: false, answer: "By id." })];

    assert.match(afterReviewRun(facts({ review: review({ findings }) })).reason, /\n- Which order for equal posts\? The factory would take: By id\.\n\n/);
  });

  test("a serious finding the review fixed still gets a fresh review", () => {
    const step = afterReviewRun(facts({ review: review({ findings: [serious("A null id throws")] }) }));

    assert.equal(step.action, "review");
  });
});

describe("a finding the review left for a person", () => {
  test("stops for a person with its stop reason, even beside a serious finding it fixed", () => {
    const step = afterReviewRun(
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
        "The review of a1b2c3d left 1 finding for a person:\n\n- The new column needs a migration (a one-way door). The review named no option." + GO_ON,
    });
  });

  test("names each stop reason, a file the factory may not change included", () => {
    const step = afterReviewRun(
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
        "- CI skips the new tests (a file the factory may not change). The review named no option." + GO_ON,
    });
  });
});

describe("a minor finding the review left", () => {
  test("with a stop reason, stops for a person all the same", () => {
    const step = afterReviewRun(
      facts({ review: review({ findings: [minor("The setting's new name breaks old configs", { fixed: false, stop: "one-way-door", answer: "Read the old name too." })] }) }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review of a1b2c3d left 1 finding for a person:\n\n- The setting's new name breaks old configs (a one-way door). The factory would take: Read the old name too." + GO_ON,
    });
  });

  test("with a stop reason beside serious findings it fixed, stops rather than reviewing again", () => {
    const step = afterReviewRun(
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

describe("tries", () => {
  const sent = (at: string) => ({ label: REVIEW, at });
  const tried = (body: string, at: string) => ({ body: `${body}\n\n[Logs](https://example.test).`, at });
  const first = tried("Try 2 of 3: the review of 1111111 fixed 1 serious finding.", "2026-12-23T10:30:00Z");
  const second = tried("Try 3 of 3: the review of 2222222 fixed 2 serious findings.", "2026-12-23T11:00:00Z");
  const fixedAgain = review({ head: FIXED_HEAD, findings: [serious("A null post id throws")] });

  test("each time it was sent to review counts, so the next one is the third", () => {
    const step = afterReviewRun(facts({ review: fixedAgain, labelsAdded: [sent("2026-12-23T10:00:00Z"), sent("2026-12-23T10:30:00Z")] }));

    assert.match(step.reason, /^Try 3 of 3: /);
  });

  test("after three, another serious fix stops for a person with a summary of each", () => {
    const step = afterReviewRun(
      facts({
        review: fixedAgain,
        labelsAdded: ["2026-12-23T10:00:00Z", "2026-12-23T10:30:00Z", "2026-12-23T11:00:00Z"].map(sent),
        comments: [first, second],
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "All 3 tries are used up, and the review of a1b2c3d fixed 1 serious finding, so a person takes over.\n\n" +
        "- Try 2 of 3: the review of 1111111 fixed 1 serious finding.\n" +
        "- Try 3 of 3: the review of 2222222 fixed 2 serious findings." +
        GO_ON,
    });
  });

  test("a stop starts the count again", () => {
    const labelsAdded = [
      ...["2026-12-23T10:00:00Z", "2026-12-23T10:30:00Z", "2026-12-23T11:00:00Z"].map(sent),
      { label: PARKED, at: "2026-12-23T11:30:00Z" },
      sent("2026-12-23T12:00:00Z"),
    ];

    assert.match(afterReviewRun(facts({ review: fixedAgain, labelsAdded })).reason, /^Try 2 of 3: /);
  });
});

describe("a review that gave no answer", () => {
  test("with no result, stops for a person and never passes", () => {
    assert.deepEqual(afterReviewRun(facts({ review: null })), {
      action: "stop",
      reason: "The review produced no result, so nothing says it passed." + GO_ON,
    });
  });
});
