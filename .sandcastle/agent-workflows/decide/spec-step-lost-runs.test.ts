import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { RUN_LIMIT, START_LIMIT } from "./run-state.ts";
import { nextSpecStep, type Ticket } from "./spec-step.ts";
import { after, FIRST_TICKET, NOW, PULL_REQUEST, pullRequestFor, SECOND_TICKET, specFacts, ticket } from "./test-facts.ts";

/** Each label added this long before NOW. */
const ago = (ms: number, ...labels: string[]) => labels.map((label) => ({ label, at: after(NOW, -ms) }));
const MINUTE = 60_000;

describe("a ticket the implementer is on, or about to be", () => {
  const stepWith = (labels: string[], ms: number, history = ago(ms, IMPLEMENT, ...labels), labelsRemoved: Ticket["labelsRemoved"] = []) =>
    nextSpecStep(specFacts({ tickets: [ticket(FIRST_TICKET, { labels, labelsAdded: history, labelsRemoved }), ticket(SECOND_TICKET)] }));

  test("holds back every other ticket", () => {
    assert.equal(stepWith([IMPLEMENT], START_LIMIT).action, "nothing");
    assert.equal(stepWith([IN_PROGRESS], RUN_LIMIT).action, "nothing");
  });

  test("is built again once its run was lost", () => {
    for (const step of [stepWith([IMPLEMENT], START_LIMIT + MINUTE), stepWith([IN_PROGRESS], RUN_LIMIT + MINUTE)]) {
      assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
      assert.match(step.reason, /its run was lost/);
    }
  });

  test("is left to a person once that happened three times, counted from the last stop", () => {
    const starts = [3, 2, 1].flatMap((n) => ago(n * 2 * RUN_LIMIT, IMPLEMENT, IN_PROGRESS));
    const step = stepWith([IN_PROGRESS], 0, starts);

    assert.equal(step.action === "park" && step.pullRequest, null);
    assert.equal(stepWith([IN_PROGRESS], 0, [starts[0], ...ago(5 * RUN_LIMIT, PARKED), ...starts.slice(2)]).action, "build");
  });

  test("is next in line again once its label was declined or withdrawn, or the stop after it was taken off", () => {
    for (const history of [ago(MINUTE, IMPLEMENT), ago(MINUTE, IMPLEMENT, PARKED)]) {
      const step = stepWith([], 0, history);
      assert.equal(step.action === "build" && step.ticket, FIRST_TICKET);
    }
  });

  test("still holds back every other one when a stop is put on it, whenever that lands", () => {
    const started = [...ago(10 * MINUTE, IMPLEMENT), ...ago(9 * MINUTE, IN_PROGRESS)];
    const taken = ago(9 * MINUTE - 1000, IMPLEMENT);
    // After the build started, in the same second, and between the run's look for a stop and its label.
    for (const at of [5 * MINUTE, 9 * MINUTE, 9 * MINUTE + 1000]) {
      assert.equal(stepWith([IN_PROGRESS, PARKED], 0, [...started, ...ago(at, PARKED)], taken).action, "nothing", String(at));
      assert.equal(stepWith([IN_PROGRESS], 0, [...started, ...ago(at, PARKED)], taken).action, "nothing", `${at}, and taken off again`);
    }
  });

  test("is not built again after a stop when its run was lost, and holds back no other then", () => {
    const history = [...ago(RUN_LIMIT + MINUTE, IMPLEMENT, IN_PROGRESS), ...ago(MINUTE, PARKED)];
    const step = stepWith([IN_PROGRESS, PARKED], 0, history, ago(RUN_LIMIT, IMPLEMENT));

    assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
  });

  test("counts as a person's work when agent:implement was not on as agent:in-progress went on, and holds back no other", () => {
    for (const [history, removed] of [
      [ago(MINUTE, IN_PROGRESS), []],
      // Declined, or withdrawn after a stop, before the person started: also when that is longer ago than any run lasts.
      [[...ago(2 * RUN_LIMIT, IMPLEMENT), ...ago(RUN_LIMIT + MINUTE, IN_PROGRESS)], ago(2 * RUN_LIMIT - MINUTE, IMPLEMENT)],
      [[...ago(2 * RUN_LIMIT, IMPLEMENT, PARKED), ...ago(MINUTE, IN_PROGRESS)], ago(2 * RUN_LIMIT - MINUTE, IMPLEMENT)],
      // The person was on it first.
      [[...ago(2 * MINUTE, IN_PROGRESS), ...ago(MINUTE, IMPLEMENT)], []],
    ]) {
      const step = stepWith([IN_PROGRESS], 0, history, removed);
      assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
    }
  });

  test("is the factory's build when the label came off in the second it started, or off and on again in one before", () => {
    assert.equal(stepWith([IN_PROGRESS], MINUTE, undefined, ago(MINUTE, IMPLEMENT)).action, "nothing");

    const history = [...ago(2 * RUN_LIMIT, IMPLEMENT), ...ago(2 * MINUTE, IMPLEMENT), ...ago(MINUTE, IN_PROGRESS)];

    assert.equal(stepWith([IN_PROGRESS], 0, history, ago(2 * MINUTE, IMPLEMENT)).action, "nothing");
  });

  test("is the factory's build when the label came off and went on again just as it started", () => {
    // The timer took a label that waited too long off, and put it on again while its run started after all.
    const history = [...ago(60 * MINUTE, IMPLEMENT), ...ago(9 * MINUTE, IN_PROGRESS), ...ago(9 * MINUTE - 1000, IMPLEMENT)];

    assert.equal(stepWith([IN_PROGRESS], 0, history, [...ago(9 * MINUTE + 1000, IMPLEMENT), ...ago(8 * MINUTE, IMPLEMENT)]).action, "nothing");
  });

  test("goes on through its pull request when the run was lost after opening that", () => {
    const step = nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET, { labels: [IN_PROGRESS], labelsAdded: ago(RUN_LIMIT + MINUTE, IMPLEMENT, IN_PROGRESS) })],
        pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { labels: [], labelsAdded: [], createdAt: after(NOW, -RUN_LIMIT) })],
      }),
    );

    assert.equal(step.action === "resume" && step.pullRequest, PULL_REQUEST);
  });
});

describe("a pull request of the factory's into the spec's branch", () => {
  const stepWith = (labels: string[], labelsAdded: { label: string; at: string }[], createdAt = after(NOW, -9 * RUN_LIMIT)) =>
    nextSpecStep(
      specFacts({
        tickets: [ticket(FIRST_TICKET), ticket(SECOND_TICKET)],
        pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { labels, labelsAdded, createdAt })],
      }),
    );

  test("is waited for while a run is on it, its next one is due, or it has just opened", () => {
    for (const label of [IN_PROGRESS, MERGE]) assert.equal(stepWith([label], ago(RUN_LIMIT, label)).action, "nothing", label);
    for (const label of [REVIEW, IMPLEMENT]) assert.equal(stepWith([label], ago(START_LIMIT, label)).action, "nothing", label);
    assert.equal(stepWith([], ago(START_LIMIT, IN_PROGRESS)).action, "nothing");
    assert.equal(stepWith([], [], after(NOW, -START_LIMIT)).action, "nothing");
  });

  test("is reviewed afresh once its review, implementer or merge run was lost", () => {
    for (const label of [IN_PROGRESS, MERGE]) assert.equal(stepWith([label], ago(RUN_LIMIT + MINUTE, label)).action, "resume", label);
    for (const label of [REVIEW, IMPLEMENT]) assert.equal(stepWith([label], ago(START_LIMIT + MINUTE, label)).action, "resume", label);
    assert.equal(stepWith([], ago(START_LIMIT + MINUTE, IN_PROGRESS)).action, "resume");
  });

  test("is said to have waited too long, not for hours, when its review never started", () => {
    const { reason } = stepWith([], [], after(NOW, -START_LIMIT - MINUTE));

    assert.match(reason, /has no label that says what comes next, for longer than a run would leave it so/);
  });

  test("is left to a person when the tries are used up, so a run that is always lost ends", () => {
    const reviews = [3, 2, 1].flatMap((n) => ago(n * 2 * RUN_LIMIT, REVIEW, IN_PROGRESS));

    assert.equal(stepWith([IN_PROGRESS], reviews).action, "give-up");
  });

  test("stops for a person instead of a fresh review when a stop is on its ticket, whatever label its lost run left", () => {
    for (const [labels, labelsAdded] of [
      // The build's run was lost before it handed the pull request over, so the stop on the ticket never reached it.
      [[], []],
      ...[IN_PROGRESS, MERGE, REVIEW, IMPLEMENT].map((label) => [[label], ago(RUN_LIMIT + MINUTE, label)] as const),
    ] as const) {
      const step = nextSpecStep(
        specFacts({
          tickets: [ticket(FIRST_TICKET, { labels: [PARKED] }), ticket(SECOND_TICKET)],
          pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { labels: [...labels], labelsAdded: [...labelsAdded] })],
        }),
      );

      assert.equal(step.action === "give-up" && step.pullRequest, PULL_REQUEST, labels.join());
      assert.match(step.reason, /its ticket, #101, has `needs-a-human`/);
    }
  });

  test("is never started again after a stop", () => {
    const step = stepWith([PARKED], [...ago(9 * RUN_LIMIT, REVIEW), ...ago(8 * RUN_LIMIT, PARKED)]);

    assert.equal(step.action, "park");
  });

  test("is waited for and picked up though it belongs to no ticket, such as a fix of the whole", () => {
    const fix = (ms: number) =>
      nextSpecStep(
        specFacts({
          tickets: [ticket(FIRST_TICKET, { state: "CLOSED" })],
          newestPullRequest: { number: 950, state: "OPEN" },
          pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { headRefName: "agent/fix-100-1", body: "Part of #100.", labelsAdded: ago(ms, REVIEW) })],
        }),
      ).action;

    assert.equal(fix(MINUTE), "nothing");
    assert.equal(fix(START_LIMIT + MINUTE), "resume");
  });
});
