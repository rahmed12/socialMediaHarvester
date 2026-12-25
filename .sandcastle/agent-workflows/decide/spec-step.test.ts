import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IN_PROGRESS, PARKED } from "./factory.ts";
import { CREATING_TICKETS, FOR_A_PERSON, nextSpecStep, SUB_ISSUE_LIMIT } from "./spec-step.ts";
import {
  FIRST_TICKET,
  PULL_REQUEST,
  pullRequestFor,
  SECOND_TICKET,
  SPEC,
  spec,
  specFacts,
  THIRD_TICKET,
  ticket,
  TICKET_OUTSIDE_THE_SPEC,
} from "./test-facts.ts";

const stalledTodo =
  "The chain waits here until one of them can be built: take `needs-a-human` off a ticket to rebuild it, or off its open pull request to go on with that, or settle what holds it back.";

describe("a spec the factory works", () => {
  test("is left alone once closed, though a chain or a dispatched run names it", () => {
    const step = nextSpecStep(
      specFacts({ spec: { ...spec(SPEC), state: "CLOSED" }, tickets: [ticket(FIRST_TICKET)] }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Spec #100 is closed, so the factory leaves it alone.",
    });
  });

  test("is left alone once a person takes agent:implement-spec off", () => {
    const step = nextSpecStep(
      specFacts({ spec: { number: SPEC, state: "OPEN", labels: [] }, tickets: [ticket(FIRST_TICKET)] }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Spec #100 no longer carries agent:implement-spec, so the factory leaves it alone.",
    });
  });

  test("is left alone unlabelled even when it has no tickets yet", () => {
    const step = nextSpecStep(specFacts({ spec: { number: SPEC, state: "OPEN", labels: [] } }));

    assert.equal(step.action, "nothing");
  });
});

describe("a spec with more sub-issues than the factory reads", () => {
  const read = Array.from({ length: SUB_ISSUE_LIMIT }, (_, i) => ticket(FIRST_TICKET + i));
  const reason = `Spec #100 has ${SUB_ISSUE_LIMIT + 1} sub-issues, more than the ${SUB_ISSUE_LIMIT} the factory reads, so none of them is built.`;

  test("stalls, saying why, instead of building part of its set", () => {
    const step = nextSpecStep(specFacts({ tickets: read, subIssueCount: SUB_ISSUE_LIMIT + 1 }));

    assert.deepEqual(step, {
      action: "stop",
      reason,
      todo: `Split it into specs of at most ${SUB_ISSUE_LIMIT} tickets, or remove \`agent:implement-spec\` and build it by hand.`,
    });
  });

  test("stalls with every ticket it read closed too, so no pull request opens early", () => {
    const closed = read.map((t) => ({ ...t, state: "CLOSED" as const }));
    const step = nextSpecStep(specFacts({ tickets: closed, subIssueCount: SUB_ISSUE_LIMIT + 1 }));

    assert.equal(step.action, "stop");
  });

  test("says so once", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: read,
        subIssueCount: SUB_ISSUE_LIMIT + 1,
        lastStopNoticeBody: `${reason}\n\nSplit it.\n\n\`factory:status\`\n\`factory:spec-stalled\``,
      }),
    );

    assert.deepEqual(step, { action: "nothing", reason: `${reason} The spec already says so.` });
  });
});

describe("the next ticket", () => {
  test("builds the first open ticket in sub-issue order whose blockers are all closed", () => {
    const CLOSED_TICKET = 101;
    const BLOCKED_TICKET = 103;
    const UNBLOCKED_TICKET = 104;
    // Lower than the ticket built, so building by number instead of by order fails here.
    const LAST_TICKET = 102;
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(CLOSED_TICKET, { state: "CLOSED" }),
          ticket(BLOCKED_TICKET, { blockedBy: [{ number: LAST_TICKET, state: "OPEN" }] }),
          ticket(UNBLOCKED_TICKET, { blockedBy: [{ number: CLOSED_TICKET, state: "CLOSED" }] }),
          ticket(LAST_TICKET),
        ],
      }),
    );

    assert.deepEqual(step, {
      action: "build",
      ticket: UNBLOCKED_TICKET,
      reason: "#104 is the first open ticket with no open blocker or pull request.",
    });
  });

  test("an open blocker outside the spec holds its ticket back", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { blockedBy: [{ number: TICKET_OUTSIDE_THE_SPEC, state: "OPEN" }] }), ticket(SECOND_TICKET)],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("skips a ticket parked with needs-a-human after a failed build", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] }), ticket(SECOND_TICKET)] }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("skips a ticket labelled ready-for-human, which is left for the person", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [FOR_A_PERSON] }), ticket(SECOND_TICKET)] }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });
});

describe("writing a spec's tickets", () => {
  test("a spec with no sub-issues gets its tickets created", () => {
    const step = nextSpecStep(specFacts({ tickets: [] }));

    assert.deepEqual(step, {
      action: "create-tickets",
      reason: "Spec #100 has no sub-issues yet, so its tickets are written first.",
    });
  });

  test("builds nothing from an unfinished set, while agent:creating-tickets is on", () => {
    const step = nextSpecStep(
      specFacts({
        spec: spec(SPEC, [CREATING_TICKETS]),
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] })],
      }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason:
        "Spec #100's tickets are still being written: agent:creating-tickets is on. If that run failed, its comment says what was created.",
    });
  });

  test("writes no second set while a crashed run's label is still on, even with no sub-issues", () => {
    const step = nextSpecStep(
      specFacts({ spec: spec(SPEC, [CREATING_TICKETS]), tickets: [] }),
    );

    assert.equal(step.action, "nothing");
  });
});

describe("a stalled spec", () => {
  const stalled = [
    ticket(FIRST_TICKET, { labels: [PARKED] }),
    ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] }),
  ];
  const stalledReason =
    "Spec #100 has 2 open tickets and none can be built: #101 is parked with needs-a-human; #102 is blocked by #101.";

  test("stops for a person when open tickets remain and none can be built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [...stalled, ticket(THIRD_TICKET, { state: "CLOSED" })] }),
    );

    assert.deepEqual(step, { action: "stop", reason: stalledReason, todo: stalledTodo });
  });

  test("a ready-for-human ticket the rest wait on stalls the spec, and the stop says so", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(FIRST_TICKET, { labels: [FOR_A_PERSON] }),
          ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] }),
        ],
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "Spec #100 has 2 open tickets and none can be built: #101 is labelled ready-for-human; #102 is blocked by #101.",
      todo: stalledTodo,
    });
  });

  test("one open ticket is counted in the singular", () => {
    const step = nextSpecStep(specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] })] }));

    assert.deepEqual(step, {
      action: "stop",
      reason: "Spec #100 has 1 open ticket and none can be built: #101 is parked with needs-a-human.",
      todo: stalledTodo,
    });
  });

  test("a stall the spec's last notice already describes is not posted again", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: stalled,
        lastStopNoticeBody: `${stalledReason}\n\nThe chain waits here until one of them can be built. [Logs](https://example.test).\n\n\`factory:status\`\n\`factory:spec-stalled\``,
      }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: `${stalledReason} The spec already says so.`,
    });
  });

  test("a stall that differs from the last notice is posted", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: stalled,
        lastStopNoticeBody:
          "Spec #100 has 1 open ticket and none can be built: #102 is blocked by #500.\n\n`factory:status`\n`factory:spec-stalled`",
      }),
    );

    assert.deepEqual(step, { action: "stop", reason: stalledReason, todo: stalledTodo });
  });
});

describe("a spec being built by hand", () => {
  test("leaves a spec carrying agent:in-progress to the local /implement-spec", () => {
    const step = nextSpecStep(
      specFacts({ spec: spec(SPEC, [IN_PROGRESS]), tickets: [ticket(FIRST_TICKET)] }),
    );

    assert.deepEqual(step, {
      action: "built-by-hand",
      reason:
        "Spec #100 carries agent:in-progress: something is working on it, such as a hand build with /implement-spec, so the factory leaves it alone.",
    });
  });

  test("leaves it alone with every ticket closed too, so the hand build finishes it", () => {
    const step = nextSpecStep(
      specFacts({
        spec: spec(SPEC, [IN_PROGRESS]),
        tickets: [ticket(FIRST_TICKET, { state: "CLOSED" })],
      }),
    );

    assert.equal(step.action, "built-by-hand");
  });
});

describe("a finished spec", () => {
  const finished = [ticket(FIRST_TICKET, { state: "CLOSED" }), ticket(SECOND_TICKET, { state: "CLOSED" })];

  test("opens the spec's pull request once every ticket is closed", () => {
    const step = nextSpecStep(specFacts({ tickets: finished }));

    assert.deepEqual(step, { action: "open-pr", reason: "Every ticket of spec #100 is closed." });
  });

  test("a finished spec whose pull request is open changes nothing on a rerun", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: PULL_REQUEST, state: "OPEN" } }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #100 is closed, and its pull request #900 is open.",
    });
  });

  test("a finished spec whose pull request merged changes nothing", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: PULL_REQUEST, state: "MERGED" } }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #100 is closed, and its pull request #900 is merged.",
    });
  });

  test("waits with the spec's pull request while one into its branch is open, such as a fix made in a chat session", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { number: 805 })] }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #100 is closed, but the spec's pull request waits for open ones into agent/spec-100: #805.",
    });
  });

  test("says so on the spec when the open one is left to a person, since nothing else moves it", () => {
    const fallback = { ...pullRequestFor(FIRST_TICKET, { number: 805, labels: [PARKED] }), body: "Fixes from a review." };
    const step = nextSpecStep(specFacts({ tickets: finished, pullRequestsIntoBranch: [fallback] }));

    assert.deepEqual(step, {
      action: "stop",
      reason: "Every ticket of spec #100 is closed, but the spec's pull request waits for open ones into agent/spec-100: #805.",
      todo: "Merge or close each: with `needs-a-human` on, the factory leaves them to you.",
    });
  });

  const closedPr = "Every ticket of spec #100 is closed, and its pull request #900 was closed without merging.";

  test("a finished spec whose pull request was closed unmerged says so on the spec", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: PULL_REQUEST, state: "CLOSED" } }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason: closedPr,
      todo: "Reopen #900, or remove `agent:implement-spec` from the spec.",
    });
  });

  test("a closed pull request is said once", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: finished,
        newestPullRequest: { number: PULL_REQUEST, state: "CLOSED" },
        lastStopNoticeBody: `${closedPr}\n\nReopen #900.\n\n\`factory:status\`\n\`factory:spec-stalled\``,
      }),
    );

    assert.deepEqual(step, { action: "nothing", reason: `${closedPr} The spec already says so.` });
  });

  const noCommits =
    "Every ticket of spec #100 is closed, and agent/spec-100 has no commits to open a pull request with.";

  test("a finished spec with nothing on its branch opens no pull request, and says so", () => {
    const step = nextSpecStep(specFacts({ tickets: finished, commitsAheadOfDefault: 0 }));

    assert.deepEqual(step, {
      action: "stop",
      reason: noCommits,
      todo: "Reopen the tickets still to be built, or, if they were built elsewhere, remove `agent:implement-spec` from the spec.",
    });
  });

  test("an empty branch is said once", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: finished,
        commitsAheadOfDefault: 0,
        lastStopNoticeBody: `${noCommits}\n\nReopen them.\n\n\`factory:status\`\n\`factory:spec-stalled\``,
      }),
    );

    assert.deepEqual(step, { action: "nothing", reason: `${noCommits} The spec already says so.` });
  });
});

describe("a ticket whose pull request into the spec's branch is open", () => {
  const inReview = pullRequestFor(FIRST_TICKET, { number: PULL_REQUEST });

  test("is skipped, and the next unblocked ticket is built meanwhile", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET)], pullRequestsIntoBranch: [inReview] }),
    );

    assert.deepEqual(step, {
      action: "build",
      ticket: SECOND_TICKET,
      reason: "#102 is the first open ticket with no open blocker or pull request.",
    });
  });

  test("holds back the ticket it blocks, and the spec waits without calling for a person", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] })],
        pullRequestsIntoBranch: [inReview],
      }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason:
        "Spec #100 waits for its open pull requests: #101's pull request #900 is open; #102 is blocked by #101.",
    });
  });

  test("lets the ticket it blocked be built once it merged and its ticket closed", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(FIRST_TICKET, { state: "CLOSED" }),
          ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "CLOSED" }] }),
        ],
        pullRequestsIntoBranch: [{ ...inReview, state: "MERGED" }],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("is not built when a person reopened it and its fix is in review", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { lastReopenedAt: "2026-12-23T09:00:00Z" })],
        pullRequestsIntoBranch: [
          { ...inReview, number: 890, state: "MERGED", createdAt: "2026-12-23T08:00:00Z", closedAt: "2026-12-23T08:30:00Z" },
          inReview,
        ],
      }),
    );

    assert.equal(step.action, "nothing");
  });

  test("a pull request that names no ticket, or another, holds nothing back", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET)],
        pullRequestsIntoBranch: [
          { ...inReview, body: "Fixes from a review of #101." },
          pullRequestFor(THIRD_TICKET, { number: 901 }),
        ],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
  });
});

describe("a ticket whose pull request cannot pass", () => {
  const stuck = pullRequestFor(FIRST_TICKET, { number: PULL_REQUEST, labels: [PARKED] });

  test("is parked before any ticket is built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET)], pullRequestsIntoBranch: [stuck] }),
    );

    assert.deepEqual(step, {
      action: "park",
      ticket: FIRST_TICKET,
      pullRequest: PULL_REQUEST,
      reason: "#101's pull request #900 carries needs-a-human, so its ticket waits for a person too.",
      todo: "Settle it there and take `needs-a-human` off the pull request; this ticket closes when that merges.",
    });
  });

  test("once parked, holds up only the tickets that depend on it", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(FIRST_TICKET, { labels: [PARKED] }),
          ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] }),
          ticket(THIRD_TICKET),
        ],
        pullRequestsIntoBranch: [stuck],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, THIRD_TICKET);
  });

  test("stalls the spec when nothing else can be built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] })], pullRequestsIntoBranch: [stuck] }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "Spec #100 has 1 open ticket and none can be built: #101's pull request #900 is parked with needs-a-human.",
      todo: stalledTodo,
    });
  });

  test("is waited for again once a person takes the label off the pull request", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { labels: [PARKED] })],
        pullRequestsIntoBranch: [{ ...stuck, labels: [] }],
      }),
    );

    assert.equal(step.action, "nothing");
  });
});

describe("an open ticket whose pull request merged", () => {
  const merged = pullRequestFor(SECOND_TICKET, { number: PULL_REQUEST, state: "MERGED" });

  test("is closed before any ticket is built, not built again", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET), ticket(THIRD_TICKET)],
        pullRequestsIntoBranch: [merged],
      }),
    );

    assert.deepEqual(step, {
      action: "close",
      ticket: SECOND_TICKET,
      pullRequest: PULL_REQUEST,
      reason: "#102's pull request #900 is merged into agent/spec-100, so it is closed without a rebuild.",
    });
  });

  test("is closed though it was parked: a person merged the pull request that could not pass", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(SECOND_TICKET, { labels: [PARKED] }), ticket(THIRD_TICKET)],
        pullRequestsIntoBranch: [merged],
      }),
    );

    assert.equal(step.action === "close" && step.ticket, SECOND_TICKET);
  });

  test("is read from its newest pull request, in whatever order they come", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(SECOND_TICKET)],
        pullRequestsIntoBranch: [{ ...merged, number: 890, state: "CLOSED" }, merged, { ...merged, number: 880, state: "CLOSED" }],
      }),
    );

    assert.equal(step.action, "close");
  });
});
