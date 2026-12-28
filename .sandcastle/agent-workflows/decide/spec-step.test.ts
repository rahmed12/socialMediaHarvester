import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IN_PROGRESS, PARKED } from "./factory.ts";
import { CREATING_TICKETS, FOR_A_PERSON, nextSpecStep, SUB_ISSUE_LIMIT } from "./spec-step.ts";
import {
  FIRST_TICKET,
  PULL_REQUEST,
  pullRequestFor,
  SECOND_TICKET,
  SPEC,
  spec,
  specFacts,
  THIRD_TICKET,
  ticket,
  TICKET_OUTSIDE_THE_SPEC,
} from "./test-facts.ts";

/** How the stop of a spec ends whose only stopped ticket is #101, without a pull request. */
const stalledOnTheFirst = { todo: "Take `needs-a-human` off #101 to have it built again.", stopped: [{ kind: "issue", number: FIRST_TICKET }] };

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
      todo: `Split it into specs of at most ${SUB_ISSUE_LIMIT} tickets.`,
    });
  });

  test("stalls with every ticket it read closed too, so no pull request opens early", () => {
    const closed = read.map((t) => ({ ...t, state: "CLOSED" as const }));
    const step = nextSpecStep(specFacts({ tickets: closed, subIssueCount: SUB_ISSUE_LIMIT + 1 }));

    assert.equal(step.action, "stop");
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
      reason: "#104 is the first open ticket with no open blocker or pull request.",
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
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] }), ticket(SECOND_TICKET)] }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("skips a ticket labelled ready-for-human, which is left for the person", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [FOR_A_PERSON] }), ticket(SECOND_TICKET)] }),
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

  test("builds nothing from a set whose run was lost, and says so", () => {
    const step = nextSpecStep(
      specFacts({
        spec: spec(SPEC, [CREATING_TICKETS]),
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] })],
      }),
    );

    assert.equal(step.action, "stop");
    assert.match(step.reason, /ended without finishing: agent:creating-tickets is still on/);
  });

  test("writes no second set while a crashed run's label is still on, even with no sub-issues", () => {
    const step = nextSpecStep(
      specFacts({ spec: spec(SPEC, [CREATING_TICKETS]), tickets: [] }),
    );

    assert.equal(step.action, "stop");
  });
});

describe("a stalled spec", () => {
  const stalled = [
    ticket(FIRST_TICKET, { labels: [PARKED] }),
    ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] }),
  ];
  const stalledReason =
    "Spec #100 has 2 open tickets and none can be built: #101 stopped, with `needs-a-human` on it; #102 is blocked by #101.";

  test("stops for a person when open tickets remain and none can be built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [...stalled, ticket(THIRD_TICKET, { state: "CLOSED" })] }),
    );

    assert.deepEqual(step, { action: "stop", reason: stalledReason, ...stalledOnTheFirst });
  });

  test("a ready-for-human ticket the rest wait on stalls the spec, and the stop says so", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(FIRST_TICKET, { labels: [FOR_A_PERSON] }),
          ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] }),
        ],
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "Spec #100 has 2 open tickets and none can be built: #101 is labelled ready-for-human; #102 is blocked by #101.",
      todo: "Settle what holds them back.",
      stopped: [],
    });
  });

  test("one open ticket is counted in the singular", () => {
    const step = nextSpecStep(specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] })] }));

    assert.deepEqual(step, {
      action: "stop",
      reason: "Spec #100 has 1 open ticket and none can be built: #101 stopped, with `needs-a-human` on it.",
      ...stalledOnTheFirst,
    });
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

  test("says so once, since its label stays on and the timer asks again", () => {
    const facts = specFacts({ spec: spec(SPEC, [IN_PROGRESS]), tickets: [ticket(FIRST_TICKET)] });
    const { reason } = nextSpecStep(facts);
    const lastBuiltByHandNoticeBody = `${reason}\n\nIf nothing is working on it, take \`agent:in-progress\` off.\n\n\`factory:status\`\n\`factory:built-by-hand\``;

    assert.deepEqual(nextSpecStep({ ...facts, lastBuiltByHandNoticeBody }), { action: "nothing", reason: `${reason} The spec already says so.` });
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

  test("a finished spec whose pull request is open goes on with that one", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: PULL_REQUEST, state: "OPEN" } }),
    );

    assert.deepEqual(step, {
      action: "finish",
      pullRequest: PULL_REQUEST,
      reason: "Every ticket of spec #100 is closed, and its pull request #900 is open.",
    });
  });

  test("a closed ticket a chat session put needs-a-human on holds nothing up: neither the final pull request nor one it blocks", () => {
    const givenUp = ticket(FIRST_TICKET, { state: "CLOSED", labels: [PARKED] });
    const blocked = ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "CLOSED" }] });

    assert.equal(nextSpecStep(specFacts({ tickets: [givenUp, finished[1]] })).action, "open-pr");
    assert.equal(nextSpecStep(specFacts({ tickets: [givenUp, finished[1]], newestPullRequest: { number: PULL_REQUEST, state: "OPEN" } })).action, "finish");
    assert.equal(nextSpecStep(specFacts({ tickets: [givenUp, blocked] })).action, "build");
  });

  test("one opened already waits for a person's pull request into the spec's branch too, a fork's included", () => {
    for (const headRefName of ["my-fix", "someone:my-fix"]) {
      const step = nextSpecStep(
        specFacts({
          tickets: finished,
          newestPullRequest: { number: PULL_REQUEST, state: "OPEN" },
          pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { number: 805, headRefName, body: "", labels: [] })],
        }),
      );

      assert.equal(step.action, "stop");
      assert.match(step.reason, /waits for open ones into agent\/spec-100: #805/);
    }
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

  test("waits with the spec's pull request while one of the factory's into its branch is on its way", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { number: 805 })] }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Spec #100 builds one ticket at a time and waits for #101: its pull request #805 has `agent:review`.",
    });
  });

  test("says so on the spec when the open one is left to a person, since nothing else moves it", () => {
    const stopped = { ...pullRequestFor(FIRST_TICKET, { number: 805, labels: [PARKED] }), body: "Fixes from a review." };
    for (const left of [stopped, { ...stopped, labels: [], headRefName: "a-persons" }]) {
      assert.deepEqual(nextSpecStep(specFacts({ tickets: finished, pullRequestsIntoBranch: [left] })), {
        action: "stop",
        reason: "Every ticket of spec #100 is closed, but the spec's pull request waits for open ones into agent/spec-100: #805.",
        todo: "Merge or close each: they are left to you.",
      });
    }
  });

  const closedPr = "Every ticket of spec #100 is closed, and its pull request #900 was closed without merging.";

  test("a finished spec whose pull request was closed unmerged says so on the spec", () => {
    const step = nextSpecStep(
      specFacts({ tickets: finished, newestPullRequest: { number: PULL_REQUEST, state: "CLOSED" } }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason: closedPr,
      todo: "Reopen #900 if you still want it.",
    });
  });

  const noCommits =
    "Every ticket of spec #100 is closed, and agent/spec-100 has no commits to open a pull request with.";

  test("a finished spec with nothing on its branch opens no pull request, and says so", () => {
    const step = nextSpecStep(specFacts({ tickets: finished, commitsAheadOfDefault: 0 }));

    assert.deepEqual(step, {
      action: "stop",
      reason: noCommits,
      todo: "Reopen the tickets still to be built, and wait a minute, since reopening takes the label off. If they were built elsewhere, close the spec.",
    });
  });
});

describe("a ticket whose pull request into the spec's branch is open", () => {
  const inReview = pullRequestFor(FIRST_TICKET, { number: PULL_REQUEST });

  test("holds back every other ticket, since they are built strictly one at a time", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET)], pullRequestsIntoBranch: [inReview] }),
    );

    assert.deepEqual(step, {
      action: "nothing",
      reason: "Spec #100 builds one ticket at a time and waits for #101: its pull request #900 has `agent:review`.",
    });
  });

  test("holds back nothing when it is a person's, who may take days to merge it", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET)],
        pullRequestsIntoBranch: [{ ...inReview, headRefName: "spec-100/101", labels: [] }],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("holds back the ticket it blocks, and the spec waits without calling for a person", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] })],
        pullRequestsIntoBranch: [inReview],
      }),
    );

    assert.equal(step.action, "nothing");
  });

  test("lets the ticket it blocked be built once it merged and its ticket closed", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(FIRST_TICKET, { state: "CLOSED" }),
          ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "CLOSED" }] }),
        ],
        pullRequestsIntoBranch: [{ ...inReview, state: "MERGED" }],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("is not built when a person reopened it and its fix is in review", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { lastReopenedAt: "2026-12-23T09:00:00Z" })],
        pullRequestsIntoBranch: [
          { ...inReview, number: 890, state: "MERGED", createdAt: "2026-12-23T08:00:00Z", closedAt: "2026-12-23T08:30:00Z" },
          inReview,
        ],
      }),
    );

    assert.equal(step.action, "nothing");
  });

  test("one of a person's that names no ticket, or another, holds nothing back", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET)],
        pullRequestsIntoBranch: [
          { ...inReview, headRefName: "a-fix", body: "Fixes from a review of #101." },
          pullRequestFor(THIRD_TICKET, { number: 901, headRefName: "another" }),
        ],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
  });
});

describe("a ticket whose pull request cannot pass", () => {
  const stuck = pullRequestFor(FIRST_TICKET, { number: PULL_REQUEST, labels: [PARKED] });

  test("is parked before any ticket is built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET)], pullRequestsIntoBranch: [stuck] }),
    );

    assert.deepEqual(step, {
      action: "park",
      ticket: FIRST_TICKET,
      pullRequest: PULL_REQUEST,
      reason: "#101's pull request #900 carries needs-a-human, so its ticket waits for a person too.",
      todo: "Add `agent:merge` to #900 after a merge problem, or `agent:implement` or `agent:review` after a review problem. This ticket closes when that merges.",
    });
  });

  test("once parked, holds up only the tickets that depend on it", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [
          ticket(FIRST_TICKET, { labels: [PARKED] }),
          ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] }),
          ticket(THIRD_TICKET),
        ],
        pullRequestsIntoBranch: [stuck],
      }),
    );

    assert.equal(step.action === "build" && step.ticket, THIRD_TICKET);
  });

  test("stalls the spec when nothing else can be built", () => {
    const step = nextSpecStep(
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] })], pullRequestsIntoBranch: [stuck] }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "Spec #100 has 1 open ticket and none can be built: #101 stopped, with `needs-a-human` on its pull request #900.",
      todo: "Add `agent:merge` to #900 after a merge problem, or `agent:implement` or `agent:review` after a review problem.",
      stopped: [{ kind: "pr", number: PULL_REQUEST }],
    });
  });
});

describe("an open ticket whose pull request merged", () => {
  const merged = pullRequestFor(SECOND_TICKET, { number: PULL_REQUEST, state: "MERGED" });

  test("is closed before any ticket is built, not built again", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET), ticket(THIRD_TICKET)],
        pullRequestsIntoBranch: [merged],
      }),
    );

    assert.deepEqual(step, {
      action: "close",
      ticket: SECOND_TICKET,
      pullRequest: PULL_REQUEST,
      reason: "#102's pull request #900 is merged into agent/spec-100, so it is closed without a rebuild.",
    });
  });

  test("is closed though it was parked: a person merged the pull request that could not pass", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(SECOND_TICKET, { labels: [PARKED] }), ticket(THIRD_TICKET)],
        pullRequestsIntoBranch: [merged],
      }),
    );

    assert.equal(step.action === "close" && step.ticket, SECOND_TICKET);
  });

  test("is read from its newest pull request, in whatever order they come", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(SECOND_TICKET)],
        pullRequestsIntoBranch: [{ ...merged, number: 890, state: "CLOSED" }, merged, { ...merged, number: 880, state: "CLOSED" }],
      }),
    );

    assert.equal(step.action, "close");
  });
});
