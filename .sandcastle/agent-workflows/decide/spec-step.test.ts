import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { nextSpecStep } from "./spec-step.ts";
import { spec, specFacts, ticket } from "./test-facts.ts";

describe("the next ticket", () => {
  test("builds the first open ticket in sub-issue order whose blockers are all closed", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(219, { state: "CLOSED" }),
          ticket(221, { blockedBy: [{ number: 220, state: "OPEN" }] }),
          ticket(220, { blockedBy: [{ number: 219, state: "CLOSED" }] }),
          ticket(222),
        ],
      }),
    );

    assert.deepEqual(step, {
      action: "build",
      ticket: 220,
      reason: "#220 is the first open ticket with no open blocker.",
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

  test("stops for a person when open tickets remain and none can be built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [...stalled, ticket(221, { state: "CLOSED" })] }),
    );

    assert.deepEqual(step, { action: "stop", reason: stalledReason });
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
    });
  });

  test("one open ticket is counted in the singular", () => {
    const step = nextSpecStep(specFacts({ tickets: [ticket(219, { labels: ["needs-a-human"] })] }));

    assert.deepEqual(step, {
      action: "stop",
      reason: "Spec #206 has 1 open ticket and none can be built: #219 is parked with needs-a-human.",
    });
  });

  test("a stall the spec's last notice already describes is not posted again", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: stalled,
        stallNotice: `${stalledReason}\n\nThe chain waits here until one of them can be built. [Logs](https://example.test).\n<!-- factory:status --><!-- factory:spec-stalled -->`,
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
        stallNotice:
          "Spec #206 has 1 open ticket and none can be built: #220 is blocked by #150.\n\n<!-- factory:status --><!-- factory:spec-stalled -->",
      }),
    );

    assert.deepEqual(step, { action: "stop", reason: stalledReason });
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
        "Spec #206 carries agent:in-progress: it is being built by hand with /implement-spec, so the factory leaves it alone.",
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
      specFacts({ tickets: finished, pullRequest: { number: 230, state: "OPEN" } }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #206 is closed, and its pull request #230 is open.",
    });
  });

  test("a finished spec whose pull request merged changes nothing", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, pullRequest: { number: 230, state: "MERGED" } }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #206 is closed, and its pull request #230 is merged.",
    });
  });

  test("a finished spec with nothing on its branch opens no pull request", () => {
    const step = nextSpecStep(specFacts({ tickets: finished, branchCommits: 0 }));

    assert.deepEqual(step, {
      action: "nothing",
      reason:
        "Every ticket of spec #206 is closed, and agent/spec-206 has no commits to open a pull request with.",
    });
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

  test("is closed even when a lost run left it parked", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(220, { labels: ["needs-a-human"] })], ticketsOnBranch: [220] }),
    );

    assert.equal(step.action === "close" && step.ticket, 220);
  });
});
