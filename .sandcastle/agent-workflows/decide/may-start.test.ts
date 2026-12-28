import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { mayImplementPullRequest, mayImplementTicket, mayReview } from "./may-start.ts";
import type { SpecFacts, Ticket } from "./spec-step.ts";
import { added, FIRST_TICKET, HEAD, passedReview, pullRequestFor, resolvedMerge, REVIEWED, SECOND_TICKET, SPEC, specFacts, ticket } from "./test-facts.ts";

const FINAL = "agent/spec-100";
/** Factory branches that are not a spec's own: a ticket's, a CI fix's, and a review's fallback from a spec's. */
const OTHERS = ["agent/issue-101-7", "agent/fix-100-7", "agent/spec-100-7", "fix-the-login"];

/** The label that started the run is on, and nothing went on after it. */
const asked = (label: string) => ({ labels: [label], labelsAdded: added(label) });

describe("agent:implement and agent:review", () => {
  const steps: [string, string, (facts: { labels: string[]; labelsAdded: ReturnType<typeof added> }) => { action: string; reason: string; labels?: string[] }][] = [
    ["a ticket's build", "agent:implement", (facts) => mayImplementTicket({ ...facts, ticket: FIRST_TICKET, spec: null })],
    ["work on a pull request", "agent:implement", (facts) => mayImplementPullRequest({ ...facts, headRefName: "agent/issue-101-7" })],
    ["a review", "agent:review", (facts) => mayReview({ ...facts, headRefName: "agent/issue-101-7", comments: [] })],
    // One that would be declined with a comment: the first run did that already.
    ["a review of a spec's final one", "agent:review", (facts) => mayReview({ ...facts, headRefName: FINAL, comments: [] })],
  ];

  for (const [what, label, may] of steps) {
    test(`${what}: nothing once the label is off, as when it was logged twice and the first run took it`, () => {
      const labelsAdded = added(label, label, "agent:in-progress", "needs-a-human");

      for (const labels of [[], ["needs-a-human"], ["agent:in-progress"]]) {
        const answer = may({ labels, labelsAdded });

        assert.equal(answer.action, "nothing");
        assert.match(answer.reason, new RegExp(`^\`${label}\` is off`));
      }
    });

    test(`${what}: its label comes off when needs-a-human went on after it, though that is off again`, () => {
      for (const labels of [[label, "needs-a-human"], [label]]) {
        const answer = may({ labels, labelsAdded: added(label, "needs-a-human") });

        assert.equal(answer.action, "withdraw");
        assert.deepEqual(answer.labels, [label]);
        assert.match(answer.reason, new RegExp(`^\`needs-a-human\` went on after \`${label}\``));
      }
    });

    test(`${what}: the other label comes off too when the stop came after both, since GitHub dropped its run, and not one added since`, () => {
      const other = label === "agent:review" ? "agent:implement" : "agent:review";
      const labels = [other, label, "needs-a-human"];

      assert.deepEqual(may({ labels, labelsAdded: added(other, label, "needs-a-human") }).labels, ["agent:review", "agent:implement"]);
      assert.deepEqual(may({ labels, labelsAdded: added(label, "needs-a-human", other) }).labels, [label]);
    });
  }

  test("a needs-a-human that was there first is answered by the label", () => {
    for (const [what, label, may] of steps.slice(0, 3)) {
      assert.equal(may({ labels: ["needs-a-human", label], labelsAdded: added("needs-a-human", label) }).action, "start", what);
      assert.equal(may({ labels: [label], labelsAdded: added(label, "needs-a-human", label) }).action, "start", what);
    }
  });
});

describe("agent:implement on a pull request", () => {
  test("is declined on a spec's final one, saying how to ask for a change", () => {
    assert.deepEqual(mayImplementPullRequest({ ...asked("agent:implement"), headRefName: FINAL }), {
      action: "decline",
      reason:
        "`agent:implement` came off and nothing was started: this pull request's branch is spec #100's own, which changes only " +
        "through small pull requests, never by a direct push.\n\n" +
        "To have something changed, reopen its ticket, which holds the spec, comment there what is wrong, and once the factory has said there that the spec is on hold, put `agent:implement-spec` on the spec, or tell Claude in a " +
        "chat session. The change arrives as a small pull request of its own.",
    });
  });

  test("starts on any other", () => {
    for (const headRefName of OTHERS) assert.equal(mayImplementPullRequest({ ...asked("agent:implement"), headRefName }).action, "start", headRefName);
  });
});

describe("agent:review on a pull request", () => {
  test("is declined on a spec's final one, whose parts were each reviewed", () => {
    const answer = mayReview({ ...asked("agent:review"), headRefName: FINAL, comments: [] });

    assert.equal(answer.action, "decline");
    assert.match(answer.reason, /^`agent:review` came off and nothing was started: .* no agent reviews the whole/);
    assert.match(answer.reason, /reopen its ticket, which holds the spec, .* put `agent:implement-spec` on the spec, or tell Claude in a chat session/);
  });

  test("starts on a final one while a conflict an agent resolved waits for its review, and not once that passed", () => {
    const resolved = resolvedMerge(HEAD, REVIEWED);
    const passed = { ...passedReview(HEAD), at: "2026-12-23T11:00:00Z" };

    assert.equal(mayReview({ ...asked("agent:review"), headRefName: FINAL, comments: [resolved] }).action, "start");
    assert.equal(mayReview({ ...asked("agent:review"), headRefName: FINAL, comments: [resolved, passed] }).action, "decline");
  });

  test("starts on any other", () => {
    for (const headRefName of OTHERS) assert.equal(mayReview({ ...asked("agent:review"), headRefName, comments: [] }).action, "start", headRefName);
  });
});

describe("agent:implement on a ticket", () => {
  const onTicket = (number: number, facts: SpecFacts | null) => mayImplementTicket({ ...asked("agent:implement"), ticket: number, spec: facts });
  const waiting = (number: number, overrides: Partial<Ticket> = {}) =>
    ticket(number, { labels: ["agent:implement"], labelsAdded: added("agent:implement"), ...overrides });
  const withLabels = (labels: string[], overrides: Partial<SpecFacts> = {}) =>
    specFacts({ tickets: [waiting(FIRST_TICKET)], ...overrides, spec: { number: SPEC, state: "OPEN", labels } });

  test("starts from and into its spec's branch when it is the spec's next", () => {
    const answer = onTicket(FIRST_TICKET, specFacts({ tickets: [waiting(FIRST_TICKET), ticket(SECOND_TICKET)] }));

    assert.deepEqual(answer, {
      action: "start",
      spec: SPEC,
      branch: "agent/spec-100",
      reason: "#101 is the first open ticket with no open blocker or pull request.",
    });
  });

  test("is declined out of turn: another is built, though a stop is on it, in review, or first in line, or it is blocked", () => {
    const building = ticket(FIRST_TICKET, { labels: ["agent:in-progress"], labelsAdded: added("agent:implement", "agent:in-progress") });
    const stopped = { ...building, labels: ["agent:in-progress", "needs-a-human"], labelsAdded: added("agent:implement", "agent:in-progress", "needs-a-human") };
    const blocked = waiting(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] });
    for (const facts of [
      specFacts({ tickets: [building, waiting(SECOND_TICKET)] }),
      specFacts({ tickets: [stopped, waiting(SECOND_TICKET)] }),
      specFacts({ tickets: [ticket(FIRST_TICKET), waiting(SECOND_TICKET)], pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET)] }),
      specFacts({ tickets: [ticket(FIRST_TICKET), waiting(SECOND_TICKET)] }),
      specFacts({ tickets: [ticket(FIRST_TICKET, { labels: ["needs-a-human"] }), blocked] }),
    ]) {
      const answer = onTicket(SECOND_TICKET, facts);
      assert.equal(answer.action, "decline");
      assert.match(answer.reason, /one ticket at a time, and it is not this one's turn\. .*\n\nIt gets its turn by itself/);
    }
  });

  test("on two tickets at once, starts exactly one of them", () => {
    const facts = specFacts({ tickets: [waiting(FIRST_TICKET), waiting(SECOND_TICKET)] });

    assert.deepEqual([FIRST_TICKET, SECOND_TICKET].map((number) => onTicket(number, facts).action), ["start", "decline"]);
  });

  test("is not built a second time while its own pull request is open or has merged", () => {
    for (const state of ["OPEN", "MERGED"] as const) {
      const facts = specFacts({ tickets: [waiting(FIRST_TICKET)], pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { state })] });
      assert.equal(onTicket(FIRST_TICKET, facts).action, "decline", state);
    }
  });

  test("is declined while its spec is built by hand, also when the factory was asked for it too", () => {
    for (const labels of [["agent:in-progress"], ["agent:implement-spec", "agent:in-progress"]]) {
      const answer = onTicket(FIRST_TICKET, withLabels(labels));

      assert.equal(answer.action, "decline");
      assert.match(answer.reason, /#100, carries `agent:in-progress`/);
    }
  });

  test("never goes into the default branch while its spec has a branch, though the spec's label came off or the spec was closed", () => {
    for (const state of ["OPEN", "CLOSED"] as const) {
      for (const labels of [[], ["agent:implement-spec"], ["agent:in-progress"], ["agent:implement-spec", "agent:in-progress"]]) {
        const answer = onTicket(FIRST_TICKET, specFacts({ tickets: [waiting(FIRST_TICKET)], spec: { number: SPEC, state, labels } }));

        const intoItsBranch = answer.action === "start" && "branch" in answer && answer.branch === "agent/spec-100";
        assert.ok(answer.action === "decline" || intoItsBranch, `${state}, ${labels.join(" and ")}`);
      }
    }
    const closed = specFacts({ tickets: [waiting(FIRST_TICKET)], spec: { number: SPEC, state: "CLOSED", labels: ["agent:implement-spec"] } });
    assert.match(onTicket(FIRST_TICKET, closed).reason, /Reopen this ticket if it is closed, then #100, and put `agent:implement-spec` on that/);
  });

  test("is declined while its open spec lacks the label, with or without a branch, and the comment names the label and where it goes", () => {
    for (const branchExists of [true, false]) {
      assert.deepEqual(onTicket(FIRST_TICKET, withLabels(["points:5"], { branchExists })), {
        action: "decline",
        reason:
          "`agent:implement` came off and nothing was started: its spec, #100, is open but does not carry `agent:implement-spec`, so the factory is not building it. " +
          "Built here, the ticket would go into the default branch, without the code of the spec's other tickets.\n\n" +
          "If Claude built the spec in a chat session, ask there. Otherwise reopen this ticket if it is closed and wait a minute, then put `agent:implement-spec` on #100, " +
          "and the factory builds this ticket when it is its turn. If it carries `needs-a-human`, take that off too. " +
          "If #100 is not a spec, take this ticket out of it and add `agent:implement` again.",
      });
    }
  });

  test("starts on one with no spec, or whose spec is closed and has no branch any more", () => {
    const closed = specFacts({ tickets: [waiting(FIRST_TICKET)], branchExists: false, spec: { number: SPEC, state: "CLOSED", labels: ["agent:implement-spec"] } });
    for (const facts of [null, closed]) {
      assert.equal(onTicket(FIRST_TICKET, facts).action, "start");
    }
  });
});
