import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { nextSpecStep, RUN_LIMIT, START_LIMIT } from "./spec-step.ts";
import { after, FIRST_TICKET, NOW, PULL_REQUEST, pullRequestFor, SECOND_TICKET, specFacts, ticket } from "./test-facts.ts";

/** Each label added this long before NOW. */
const ago = (ms: number, ...labels: string[]) => labels.map((label) => ({ label, at: after(NOW, -ms) }));
const MINUTE = 60_000;

describe("a ticket the implementer is on, or about to be", () => {
  const stepWith = (labels: string[], ms: number, history = ago(ms, IMPLEMENT, ...labels)) =>
    nextSpecStep(specFacts({ tickets: [ticket(FIRST_TICKET, { labels, labelsAdded: history }), ticket(SECOND_TICKET)] }));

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

  test("counts as a person's work when no agent:implement went on since the last stop, and holds back no other", () => {
    for (const history of [ago(MINUTE, IN_PROGRESS), [...ago(2 * RUN_LIMIT, IMPLEMENT, PARKED), ...ago(MINUTE, IN_PROGRESS)]]) {
      const step = stepWith([IN_PROGRESS], 0, history);
      assert.equal(step.action === "build" && step.ticket, SECOND_TICKET);
    }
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
