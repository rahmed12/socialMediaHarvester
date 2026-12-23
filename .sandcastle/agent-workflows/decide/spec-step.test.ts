import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { nextSpecStep, SUB_ISSUE_LIMIT } from "./spec-step.ts";
import { spec, specFacts, ticket } from "./test-facts.ts";

describe("a spec the factory works", () => {
  test("is left alone once closed, though a chain or a dispatched run names it", () => {
    const step = nextSpecStep(
      specFacts({ spec: { ...spec(206), state: "CLOSED" }, tickets: [ticket(219)] }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Spec #206 is closed, so the factory leaves it alone.",
    });
  });

  test("is left alone once a person takes agent:implement-spec off", () => {
    const step = nextSpecStep(
      specFacts({ spec: { number: 206, state: "OPEN", labels: [] }, tickets: [ticket(219)] }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Spec #206 no longer carries agent:implement-spec, so the factory leaves it alone.",
    });
  });

  test("is left alone unlabelled even when it has no tickets yet", () => {
    const step = nextSpecStep(specFacts({ spec: { number: 206, state: "OPEN", labels: [] } }));

    assert.equal(step.action, "nothing");
  });
});

describe("a spec with more sub-issues than the factory reads", () => {
  const read = Array.from({ length: SUB_ISSUE_LIMIT }, (_, i) => ticket(300 + i));
  const reason = `Spec #206 has ${SUB_ISSUE_LIMIT + 1} sub-issues, more than the ${SUB_ISSUE_LIMIT} the factory reads, so none of them is built.`;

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
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(219, { state: "CLOSED" }),
          ticket(221, { blockedBy: [{ number: 220, state: "OPEN" }] }),
          ticket(223, { blockedBy: [{ number: 219, state: "CLOSED" }] }),
          ticket(220),
        ],
      }),
    );

    assert.deepEqual(step, {
      action: "build",
      ticket: 223,
      reason: "#223 is the first open ticket with no open blocker.",
    });
  });

  test("an open blocker outside the spec holds its ticket back", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(219, { blockedBy: [{ number: 150, state: "OPEN" }] }), ticket(220)],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, 220);
  });

  test("skips a ticket parked with needs-a-human after a failed build", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(219, { labels: ["needs-a-human"] }), ticket(220)] }),
    );

    assert.equal(step.action === "build" && step.ticket, 220);
  });

  test("skips a ticket labelled ready-for-human, which is left for the person", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(219, { labels: ["ready-for-human"] }), ticket(220)] }),
    );

    assert.equal(step.action === "build" && step.ticket, 220);
  });
});

describe("writing a spec's tickets", () => {
  test("a spec with no sub-issues gets its tickets created", () => {
    const step = nextSpecStep(specFacts({ tickets: [] }));

    assert.deepEqual(step, {
      action: "create-tickets",
      reason: "Spec #206 has no sub-issues yet, so its tickets are written first.",
    });
  });

  test("builds nothing from an unfinished set, while agent:creating-tickets is on", () => {
    const step = nextSpecStep(
      specFacts({
        spec: spec(206, ["agent:creating-tickets"]),
        tickets: [ticket(230), ticket(231, { blockedBy: [{ number: 230, state: "OPEN" }] })],
      }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason:
        "Spec #206's tickets are still being written: agent:creating-tickets is on. If that run failed, its comment says what was created.",
    });
  });

  test("writes no second set while a crashed run's label is still on, even with no sub-issues", () => {
    const step = nextSpecStep(
      specFacts({ spec: spec(206, ["agent:creating-tickets"]), tickets: [] }),
    );

    assert.equal(step.action, "nothing");
  });
});

describe("a stalled spec", () => {
  const stalled = [
    ticket(219, { labels: ["needs-a-human"] }),
    ticket(220, { blockedBy: [{ number: 219, state: "OPEN" }] }),
  ];
  const stalledReason =
    "Spec #206 has 2 open tickets and none can be built: #219 is parked with needs-a-human; #220 is blocked by #219.";
  const stalledTodo =
    "The chain waits here until one of them can be built: take `needs-a-human` off a ticket to rebuild it, or settle what holds it back.";

  test("stops for a person when open tickets remain and none can be built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [...stalled, ticket(221, { state: "CLOSED" })] }),
    );

    assert.deepEqual(step, { action: "stop", reason: stalledReason, todo: stalledTodo });
  });

  test("a ready-for-human ticket the rest wait on stalls the spec, and the stop says so", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(219, { labels: ["ready-for-human"] }),
          ticket(220, { blockedBy: [{ number: 219, state: "OPEN" }] }),
        ],
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "Spec #206 has 2 open tickets and none can be built: #219 is labelled ready-for-human; #220 is blocked by #219.",
      todo: stalledTodo,
    });
  });

  test("one open ticket is counted in the singular", () => {
    const step = nextSpecStep(specFacts({ tickets: [ticket(219, { labels: ["needs-a-human"] })] }));

    assert.deepEqual(step, {
      action: "stop",
      reason: "Spec #206 has 1 open ticket and none can be built: #219 is parked with needs-a-human.",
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
          "Spec #206 has 1 open ticket and none can be built: #220 is blocked by #150.\n\n<!-- factory:status --><!-- factory:spec-stalled -->",
      }),
    );

    assert.deepEqual(step, { action: "stop", reason: stalledReason, todo: stalledTodo });
  });
});

describe("a spec being built by hand", () => {
  test("leaves a spec carrying agent:in-progress to the local /implement-spec", () => {
    const step = nextSpecStep(
      specFacts({ spec: spec(206, ["agent:in-progress"]), tickets: [ticket(219)] }),
    );

    assert.deepEqual(step, {
      action: "built-by-hand",
      reason:
        "Spec #206 carries agent:in-progress: something is working on it, such as a hand build with /implement-spec, so the factory leaves it alone.",
    });
  });

  test("leaves it alone with every ticket closed too, so the hand build finishes it", () => {
    const step = nextSpecStep(
      specFacts({
        spec: spec(206, ["agent:in-progress"]),
        tickets: [ticket(219, { state: "CLOSED" })],
      }),
    );

    assert.equal(step.action, "built-by-hand");
  });
});

describe("a finished spec", () => {
  const finished = [ticket(219, { state: "CLOSED" }), ticket(220, { state: "CLOSED" })];

  test("opens the spec's pull request once every ticket is closed", () => {
    const step = nextSpecStep(specFacts({ tickets: finished }));

    assert.deepEqual(step, { action: "open-pr", reason: "Every ticket of spec #206 is closed." });
  });

  test("a finished spec whose pull request is open changes nothing on a rerun", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: 230, state: "OPEN" } }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #206 is closed, and its pull request #230 is open.",
    });
  });

  test("a finished spec whose pull request merged changes nothing", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: 230, state: "MERGED" } }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #206 is closed, and its pull request #230 is merged.",
    });
  });

  const closedPr = "Every ticket of spec #206 is closed, and its pull request #230 was closed without merging.";

  test("a finished spec whose pull request was closed unmerged says so on the spec", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: 230, state: "CLOSED" } }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason: closedPr,
      todo: "Reopen #230, or remove `agent:implement-spec` from the spec.",
    });
  });

  test("a closed pull request is said once", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: finished,
        newestPullRequest: { number: 230, state: "CLOSED" },
        lastStopNoticeBody: `${closedPr}\n\nReopen #230. <!-- factory:status --><!-- factory:spec-stalled -->`,
      }),
    );

    assert.deepEqual(step, { action: "nothing", reason: `${closedPr} The spec already says so.` });
  });

  const noCommits =
    "Every ticket of spec #206 is closed, and agent/spec-206 has no commits to open a pull request with.";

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
        tickets: [ticket(219, { state: "CLOSED" }), ticket(220), ticket(221)],
        ticketsOnBranch: [219, 220],
      }),
    );

    assert.deepEqual(step, {
      action: "close",
      ticket: 220,
      reason: "#220's commits are on agent/spec-206 already, so it is closed without a rebuild.",
    });
  });

  test("parked, it waits for its label to come off like any parked ticket, and is not closed", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(220, { labels: ["needs-a-human"] }), ticket(221)],
        ticketsOnBranch: [220],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, 221);
  });
});

describe("a ticket a person reopened after the factory built it", () => {
  test("is built again, not closed again, though its commits are on the branch", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(220, { closedBefore: true })], ticketsOnBranch: [220] }),
    );

    assert.deepEqual(step, {
      action: "build",
      ticket: 220,
      reason: "#220 is the first open ticket with no open blocker.",
    });
  });
});
