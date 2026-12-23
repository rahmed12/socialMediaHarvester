import { test } from "node:test";
import assert from "node:assert/strict";
import { specTicketsSchema } from "./tickets-schema.ts";

test("the agent's answer is refused by the decision module's rules, which it is told", () => {
  const result = specTicketsSchema.safeParse({
    tickets: [{ title: "Show the last run", body: " ", points: 1, blocked_by: [0] }],
    assumptions: [],
  });

  assert.deepEqual(
    result.error?.issues.map((issue) => issue.message),
    ["Ticket 0 has no body.", "Ticket 0 is blocked by 0, which is not an earlier ticket."],
  );
});
