import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { nextSpecStep } from "./spec-step.ts";

describe("a spec being built by hand", () => {
  test("leaves a spec carrying agent:in-progress to the local /implement-spec", () => {
    const step = nextSpecStep({
      spec: { number: 206, labels: ["agent:implement-spec", "agent:in-progress"] },
      tickets: [{ number: 219, state: "OPEN", labels: [], blockedBy: [] }],
    });

    assert.deepEqual(step, {
      action: "built-by-hand",
      reason:
        "Spec #206 carries agent:in-progress: it is being built by hand with /implement-spec, so the factory leaves it alone.",
    });
  });

  test("leaves it alone with every ticket closed too, so the hand build finishes it", () => {
    const step = nextSpecStep({
      spec: { number: 206, labels: ["agent:implement-spec", "agent:in-progress"] },
      tickets: [{ number: 219, state: "CLOSED", labels: [], blockedBy: [] }],
    });

    assert.equal(step.action, "built-by-hand");
  });
});
