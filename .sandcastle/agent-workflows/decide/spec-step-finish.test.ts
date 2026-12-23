import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { nextSpecStep, type Ticket } from "./spec-step.ts";

function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], blockedBy: [], ...overrides };
}

const spec = { number: 206, labels: ["agent:implement-spec"] };

describe("a spec that skips tickets, stalls or finishes", () => {
  test("skips a ticket labelled ready-for-human, which is left for the person", () => {
    const step = nextSpecStep({
      spec,
      tickets: [ticket(219, { labels: ["ready-for-human"] }), ticket(220)],
    });

    assert.equal(step.action === "build" && step.ticket, 220);
  });

  test("a ready-for-human ticket the rest wait on stalls the spec, and the stop says so", () => {
    const step = nextSpecStep({
      spec,
      tickets: [
        ticket(219, { labels: ["ready-for-human"] }),
        ticket(220, { blockedBy: [{ number: 219, state: "OPEN" }] }),
      ],
    });

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "Spec #206 has 2 open tickets and none can be built: #219 is labelled ready-for-human; #220 is blocked by #219.",
    });
  });

  const stalled = [
    ticket(219, { labels: ["needs-a-human"] }),
    ticket(220, { blockedBy: [{ number: 219, state: "OPEN" }] }),
  ];
  const stalledReason =
    "Spec #206 has 2 open tickets and none can be built: #219 is parked with needs-a-human; #220 is blocked by #219.";

  test("a stall the spec's last notice already describes is not posted again", () => {
    const step = nextSpecStep({
      spec,
      tickets: stalled,
      stallNotice: `${stalledReason}\n\nTake a look. <!-- factory:status spec-stalled -->`,
    });

    assert.deepEqual(step, {
      action: "nothing",
      reason: `${stalledReason} The spec already says so.`,
    });
  });

  test("a stall that differs from the last notice is posted", () => {
    const step = nextSpecStep({
      spec,
      tickets: stalled,
      stallNotice:
        "Spec #206 has 1 open tickets and none can be built: #220 is blocked by #150. <!-- factory:status spec-stalled -->",
    });

    assert.deepEqual(step, { action: "stop", reason: stalledReason });
  });

  const finished = [ticket(219, { state: "CLOSED" }), ticket(220, { state: "CLOSED" })];

  test("a finished spec whose pull request is open changes nothing on a rerun", () => {
    const step = nextSpecStep({
      spec,
      tickets: finished,
      pullRequest: { number: 230, state: "OPEN" },
    });

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #206 is closed, and its pull request #230 is open.",
    });
  });

  test("a finished spec whose pull request merged changes nothing", () => {
    const step = nextSpecStep({
      spec,
      tickets: finished,
      pullRequest: { number: 230, state: "MERGED" },
    });

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #206 is closed, and its pull request #230 is merged.",
    });
  });

  test("a finished spec with nothing on its branch opens no pull request", () => {
    const step = nextSpecStep({ spec, tickets: finished, branchCommits: 0 });

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Every ticket of spec #206 is closed, and agent/spec-206 has no commits to open a pull request with.",
    });
  });
});
