import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { nextSpecStep, type Ticket } from "./spec-step.ts";

function ticket(number: number, overrides: Partial<Ticket> = {}): Ticket {
  return { number, state: "OPEN", labels: [], blockedBy: [], ...overrides };
}

test("builds the first open ticket in sub-issue order whose blockers are all closed", () => {
  const step = nextSpecStep({
    spec: { number: 206, labels: ["agent:implement-spec"] },
    tickets: [
      ticket(219, { state: "CLOSED" }),
      ticket(221, { blockedBy: [{ number: 220, state: "OPEN" }] }),
      ticket(220, { blockedBy: [{ number: 219, state: "CLOSED" }] }),
      ticket(222),
    ],
  });

  assert.equal(step.action, "build");
  assert.equal(step.action === "build" && step.ticket, 220);
  assert.match(step.reason, /#220/);
});

test("an open blocker outside the spec holds its ticket back", () => {
  const step = nextSpecStep({
    spec: { number: 206, labels: ["agent:implement-spec"] },
    tickets: [
      ticket(219, { blockedBy: [{ number: 150, state: "OPEN" }] }),
      ticket(220),
    ],
  });

  assert.deepEqual(step, {
    action: "build",
    ticket: 220,
    reason: "#220 is the first open ticket with no open blocker.",
  });
});

test("opens the spec's pull request once every ticket is closed", () => {
  const step = nextSpecStep({
    spec: { number: 206, labels: ["agent:implement-spec"] },
    tickets: [ticket(219, { state: "CLOSED" }), ticket(220, { state: "CLOSED" })],
  });

  assert.deepEqual(step, {
    action: "open-pr",
    reason: "Every ticket of spec #206 is closed.",
  });
});

test("skips a ticket parked with needs-a-human after a failed build", () => {
  const step = nextSpecStep({
    spec: { number: 206, labels: ["agent:implement-spec"] },
    tickets: [ticket(219, { labels: ["needs-a-human"] }), ticket(220)],
  });

  assert.equal(step.action === "build" && step.ticket, 220);
});

test("stops for a person when open tickets remain and none can be built", () => {
  const step = nextSpecStep({
    spec: { number: 206, labels: ["agent:implement-spec"] },
    tickets: [
      ticket(219, { labels: ["needs-a-human"] }),
      ticket(220, { blockedBy: [{ number: 219, state: "OPEN" }] }),
      ticket(221, { state: "CLOSED" }),
    ],
  });

  assert.deepEqual(step, {
    action: "stop",
    reason:
      "Spec #206 has 2 open tickets and none can be built: #219 is parked with needs-a-human; #220 is blocked by #219.",
  });
});

describe("writing a spec's tickets", () => {
  test("a spec with no sub-issues gets its tickets created", () => {
    const step = nextSpecStep({
      spec: { number: 206, labels: ["agent:implement-spec"] },
      tickets: [],
    });

    assert.deepEqual(step, {
      action: "create-tickets",
      reason: "Spec #206 has no sub-issues yet, so its tickets are written first.",
    });
  });

  test("builds nothing from an unfinished set, while agent:creating-tickets is on", () => {
    const step = nextSpecStep({
      spec: { number: 206, labels: ["agent:implement-spec", "agent:creating-tickets"] },
      tickets: [ticket(230), ticket(231, { blockedBy: [{ number: 230, state: "OPEN" }] })],
    });

    assert.deepEqual(step, {
      action: "nothing",
      reason:
        "Spec #206's tickets are still being written: agent:creating-tickets is on. If that run failed, its comment says what was created.",
    });
  });

  test("writes no second set while a crashed run's label is still on, even with no sub-issues", () => {
    const step = nextSpecStep({
      spec: { number: 206, labels: ["agent:implement-spec", "agent:creating-tickets"] },
      tickets: [],
    });

    assert.equal(step.action, "nothing");
  });
});
