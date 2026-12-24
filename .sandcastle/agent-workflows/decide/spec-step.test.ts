import { describe, test } from "node:test";
import assert from "node:assert/strict";
import {
  CREATING_TICKETS,
  FOR_A_PERSON_LABEL,
  IN_PROGRESS,
  nextSpecStep,
  PARKED_LABEL,
  SUB_ISSUE_LIMIT,
} from "./spec-step.ts";
import {
  FIRST_TICKET,
  PULL_REQUEST,
  SECOND_TICKET,
  SPEC,
  spec,
  specFacts,
  THIRD_TICKET,
  ticket,
  TICKET_OUTSIDE_THE_SPEC,
} from "./test-facts.ts";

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
        lastStopNoticeBody: `${reason}\n\nSplit it. <!-- factory:status --><!-- factory:spec-stalled -->`,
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
      reason: "#104 is the first open ticket with no open blocker.",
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
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED_LABEL] }), ticket(SECOND_TICKET)] }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("skips a ticket labelled ready-for-human, which is left for the person", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [FOR_A_PERSON_LABEL] }), ticket(SECOND_TICKET)] }),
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
    ticket(FIRST_TICKET, { labels: [PARKED_LABEL] }),
    ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] }),
  ];
  const stalledReason =
    "Spec #100 has 2 open tickets and none can be built: #101 is parked with needs-a-human; #102 is blocked by #101.";
  const stalledTodo =
    "The chain waits here until one of them can be built: take `needs-a-human` off a ticket to rebuild it, or settle what holds it back.";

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
          ticket(FIRST_TICKET, { labels: [FOR_A_PERSON_LABEL] }),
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
    const step = nextSpecStep(specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED_LABEL] })] }));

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
        lastStopNoticeBody: `${stalledReason}\n\nThe chain waits here until one of them can be built. [Logs](https://example.test).\n<!-- factory:status --><!-- factory:spec-stalled -->`,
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
          "Spec #100 has 1 open ticket and none can be built: #102 is blocked by #500.\n\n<!-- factory:status --><!-- factory:spec-stalled -->",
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
        lastStopNoticeBody: `${closedPr}\n\nReopen #900. <!-- factory:status --><!-- factory:spec-stalled -->`,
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
        lastStopNoticeBody: `${noCommits}\n\nReopen them. <!-- factory:status --><!-- factory:spec-stalled -->`,
      }),
    );

    assert.deepEqual(step, { action: "nothing", reason: `${noCommits} The spec already says so.` });
  });
});

describe("a ticket whose commits reached the branch but which never closed", () => {
  test("is closed before any ticket is built, not built again", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { state: "CLOSED" }), ticket(SECOND_TICKET), ticket(THIRD_TICKET)],
        ticketsOnBranch: [FIRST_TICKET, SECOND_TICKET],
      }),
    );

    assert.deepEqual(step, {
      action: "close",
      ticket: SECOND_TICKET,
      reason: "#102's commits are on agent/spec-100 already, so it is closed without a rebuild.",
    });
  });

  test("parked, it waits for its label to come off like any parked ticket, and is not closed", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(SECOND_TICKET, { labels: [PARKED_LABEL] }), ticket(THIRD_TICKET)],
        ticketsOnBranch: [SECOND_TICKET],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, THIRD_TICKET);
  });
});

describe("a ticket a person reopened after the factory built it", () => {
  test("is built again, not closed again, though its commits are on the branch", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(SECOND_TICKET, { closedBefore: true })], ticketsOnBranch: [SECOND_TICKET] }),
    );

    assert.deepEqual(step, {
      action: "build",
      ticket: SECOND_TICKET,
      reason: "#102 is the first open ticket with no open blocker.",
    });
  });
});
