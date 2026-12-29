import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS } from "./factory.ts";
import { holdSpec } from "./hold-spec.ts";
import { nextSpecStep, type SpecFacts } from "./spec-step.ts";
import { added, FIRST_TICKET, HEAD, PULL_REQUEST, SECOND_TICKET, SPEC, spec, specFacts, ticket } from "./test-facts.ts";

/** Ticket 101 was merged and closed, and has just been reopened. */
const reopened = ticket(FIRST_TICKET, { lastReopenedAt: "2026-12-23T11:59:00Z" });
const hold = (overrides: Partial<SpecFacts>) => holdSpec(specFacts({ tickets: [reopened], ...overrides }));
const unlabelled: SpecFacts["spec"] = { number: SPEC, state: "OPEN", labels: [], labelsAdded: [] };

describe("a reopened ticket holds its spec", () => {
  test("while another ticket is being built: that one finishes, and nothing starts after it", () => {
    const tickets = [reopened, ticket(SECOND_TICKET, { labels: [IN_PROGRESS], labelsAdded: added(IMPLEMENT, IN_PROGRESS) })];
    const answer = hold({ tickets });

    assert.deepEqual(answer, {
      action: "hold",
      pullRequest: null,
      reason:
        "Spec #100 is on hold, since this ticket was reopened: `agent:implement-spec` is off it, no ticket starts, and nothing of it merges into the default branch. " +
        "A ticket that is being built already is still finished and merged into the spec's branch.\n\n" +
        "Take your time, and say here what should be different. When you are ready, put `agent:implement-spec` on #100. " +
        "The factory then builds this ticket from its description and comments as they are at that moment, in a small pull request of its own. " +
        "If it carries `needs-a-human`, take that off too. If you reopened it by mistake, close it before you put the label on.",
    });
    assert.equal(nextSpecStep(specFacts({ tickets, spec: unlabelled })).action, "nothing");
  });

  test("when the final pull request is ready, which becomes a draft, also with the spec's label off since the factory finished", () => {
    const newestPullRequest = { number: PULL_REQUEST, state: "OPEN" } as const;
    for (const held of [unlabelled, spec(SPEC)]) {
      const answer = hold({ spec: held, newestPullRequest });

      assert.equal(answer.action === "hold" && answer.pullRequest, PULL_REQUEST);
      assert.match(answer.reason, /its pull request #900 is a draft again/);
    }
  });

  test("before its branch is cut, as long as the factory was asked to build it", () => {
    assert.equal(hold({ branchExists: false }).action, "hold");
  });

  test("and labelling the spec again builds it", () => {
    const step = nextSpecStep(specFacts({ tickets: [reopened], newestPullRequest: { number: PULL_REQUEST, state: "OPEN" } }));
    assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
  });
});

test("reopening changes nothing when the spec has merged, is built by hand, or was never started", () => {
  // The final merge deletes the branch, and closes the spec unless a person reopened it.
  const merged = { newestPullRequest: { number: PULL_REQUEST, state: "MERGED", head: HEAD, mergedAt: "2026-12-23T10:00:00Z" }, branchExists: false, branchTip: null } as const;
  for (const none of [
    { spec: { ...spec(SPEC), state: "CLOSED" as const } },
    { spec: unlabelled, ...merged },
    { spec: spec(SPEC, [IN_PROGRESS]) },
    // Never started, or `/implement-spec` has finished: its branch is `spec/100`.
    { spec: unlabelled, branchExists: false },
  ]) {
    assert.equal(hold(none).action, "nothing", JSON.stringify(none));
  }
});
