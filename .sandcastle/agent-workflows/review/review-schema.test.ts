import { test } from "node:test";
import assert from "node:assert/strict";
import { reviewSchema } from "./review-schema.ts";

const accepts = (finding: { fixed: boolean; stop: string | null; answer: string | null }) =>
  reviewSchema.safeParse({
    findings: [{ summary: "Which code for a gone post", severity: "minor", path: null, line: null, body: null, ...finding }],
    risk: { value: "low", reason: "A message." },
    door: { value: "two-way", reason: "A revert." },
  });

test("a finding the review left needs an answer, for the implementer and for a person alike; a fixed one needs none", () => {
  for (const stop of [null, "one-way-door"]) {
    const left = accepts({ fixed: false, stop, answer: null });

    assert.equal(left.success, false);
    // What the agent is told when it is asked again.
    assert.match(left.error!.message, /answer.*left/s);
    assert.ok(accepts({ fixed: false, stop, answer: "Answer 404." }).success);
  }
  assert.ok(accepts({ fixed: true, stop: null, answer: null }).success);
});
