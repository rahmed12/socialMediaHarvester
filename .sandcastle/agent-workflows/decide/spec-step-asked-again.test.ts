import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { PARKED } from "./factory.ts";
import { nextSpecStep, type PullRequestIntoBranch } from "./spec-step.ts";
import { FIRST_TICKET, PULL_REQUEST, pullRequestFor, SECOND_TICKET, specFacts, ticket } from "./test-facts.ts";

describe("a ticket a person reopened", () => {
  const reopened = ticket(FIRST_TICKET, { lastReopenedAt: "2026-12-23T12:00:00Z" });
  const beforeReopening = pullRequestFor(FIRST_TICKET, {
    number: 890,
    state: "MERGED",
    createdAt: "2026-12-23T10:00:00Z",
    closedAt: "2026-12-23T11:00:00Z",
  });
  const fix = pullRequestFor(FIRST_TICKET, {
    number: PULL_REQUEST,
    state: "MERGED",
    createdAt: "2026-12-23T13:00:00Z",
    closedAt: "2026-12-23T14:00:00Z",
  });

  test("is built again when its newest pull request is older than the reopening", () => {
    const step = nextSpecStep(specFacts({ tickets: [reopened], pullRequestsIntoBranch: [beforeReopening] }));

    assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
  });

  test("is closed, not built again, once a pull request opened after the reopening merged", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [reopened, ticket(SECOND_TICKET)], pullRequestsIntoBranch: [beforeReopening, fix] }),
    );

    assert.deepEqual(step, {
      action: "close",
      ticket: FIRST_TICKET,
      pullRequest: PULL_REQUEST,
      reason: "#101's pull request #900 is merged into agent/spec-100, so it is closed without a rebuild.",
    });
  });
});

describe("a ticket whose pull request a person closed without merging", () => {
  const turnedDown = pullRequestFor(FIRST_TICKET, {
    number: PULL_REQUEST,
    state: "CLOSED",
    createdAt: "2026-12-23T10:00:00Z",
    closedAt: "2026-12-23T12:00:00Z",
  });

  test("is parked before any ticket is built, not built again", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET)], pullRequestsIntoBranch: [turnedDown] }),
    );

    assert.deepEqual(step, {
      action: "park",
      ticket: FIRST_TICKET,
      pullRequest: PULL_REQUEST,
      reason: "#101's pull request #900 was closed without merging, so its ticket waits for a person.",
      todo: "To have it built again, say here what should be different, then take `needs-a-human` off this ticket and put `agent:implement-spec` on the spec if it is off. To go on with #900 instead, reopen it and add `agent:review` to it.",
    });
  });

  test("waits while it is parked, and the next ticket is built", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { labels: [PARKED] }), ticket(SECOND_TICKET)],
        pullRequestsIntoBranch: [turnedDown],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("is built again once the label comes off", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { lastUnparkedAt: "2026-12-23T13:00:00Z" })],
        pullRequestsIntoBranch: [turnedDown],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
  });

  test("is parked though the label came off before, for an earlier stop", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { lastUnparkedAt: "2026-12-23T11:00:00Z" })],
        pullRequestsIntoBranch: [turnedDown],
      }),
    );

    assert.equal(step.action, "park");
  });

  test("is built again when a person reopened the ticket since", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { lastReopenedAt: "2026-12-23T13:00:00Z" })],
        pullRequestsIntoBranch: [turnedDown],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
  });

  test("is parked when the reopening came before the pull request closed", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { lastReopenedAt: "2026-12-23T11:00:00Z" })],
        pullRequestsIntoBranch: [turnedDown],
      }),
    );

    assert.equal(step.action, "park");
  });
});

describe("a ticket with a review's fallback pull request next to its own, of which a person keeps one", () => {
  const own = pullRequestFor(FIRST_TICKET, { number: PULL_REQUEST });
  const fallback = pullRequestFor(FIRST_TICKET, { number: 901, createdAt: "2026-12-23T11:00:00Z" });
  const closed = { state: "CLOSED", closedAt: "2026-12-23T12:00:00Z" } as const;
  const merged = { state: "MERGED", closedAt: "2026-12-23T13:00:00Z" } as const;
  const parked = { labels: [PARKED] };
  const next = (pullRequestsIntoBranch: PullRequestIntoBranch[], first = ticket(FIRST_TICKET)) =>
    nextSpecStep(specFacts({ tickets: [first, ticket(SECOND_TICKET)], pullRequestsIntoBranch }));

  test("is parked while both wait for the person", () => {
    const step = next([{ ...own, ...parked }, { ...fallback, ...parked }]);

    assert.equal(step.action === "park" && step.pullRequest, 901);
  });

  test("is neither parked nor built again once one of the two is closed and the other goes on", () => {
    for (const pair of [[own, { ...fallback, ...closed }], [{ ...own, ...closed }, fallback]]) {
      const step = next(pair);

      assert.equal(step.action, "nothing", step.reason);
    }
  });

  test("is closed once the one that was kept merged", () => {
    for (const pair of [
      [{ ...own, ...merged }, { ...fallback, ...closed }],
      [{ ...own, ...closed }, { ...fallback, ...merged }],
    ]) {
      assert.equal(next(pair).action, "close");
    }
  });

  test("is parked when both are closed", () => {
    assert.equal(next([{ ...own, ...closed }, { ...fallback, ...closed }]).action, "park");
  });

  test("is parked when its rebuild is turned down, though one from before the reopening merged", () => {
    const reopened = ticket(FIRST_TICKET, { lastReopenedAt: "2026-12-23T10:30:00Z" });

    assert.equal(next([{ ...own, ...merged }, { ...fallback, ...closed }], reopened).action, "park");
  });
});
