// Every order of the labels on a spec's ticket and its pull request, with the spec's label off, the spec closed or its
// run lost: none builds two tickets at once, builds into the default branch, or loses a stop. What changes while a run
// starts is in ../label-orders.test.ts.
import { test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IMPLEMENT_SPEC, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { mayImplementTicket, type StartAnswer } from "./may-start.ts";
import { RUN_LIMIT } from "./run-state.ts";
import { nextSpecStep, type SpecFacts } from "./spec-step.ts";
import { after, FIRST_TICKET, NOW, pullRequestFor, SECOND_TICKET, specFacts, ticket } from "./test-facts.ts";

const orders = (all: string[]): string[][] =>
  all.length === 0 ? [[]] : all.flatMap((one) => orders(all.filter((other) => other !== one)).map((rest) => [one, ...rest]));
const choices = (all: string[]): string[][] => all.reduce<string[][]>((sets, one) => [...sets, ...sets.map((set) => [...set, one])], [[]]);

const SPECS: [string, SpecFacts["spec"]["state"], string[]][] = [
  ["being built", "OPEN", [IMPLEMENT_SPEC]],
  ["its label off", "OPEN", []],
  ["built by hand", "OPEN", [IN_PROGRESS]],
  ["closed", "CLOSED", [IMPLEMENT_SPEC]],
  ["closed, its label off", "CLOSED", []],
];
const PULL_REQUESTS: (string[] | null)[] = [null, [], ...[REVIEW, IMPLEMENT, IN_PROGRESS, MERGE, PARKED].map((label) => [label])];

test("no order of a ticket's labels builds two at once, builds into the default branch, or loses a stop", () => {
  let checked = 0;
  for (const [what, state, labels] of SPECS) {
    for (const lost of [false, true]) {
      for (const on of choices([IMPLEMENT, IN_PROGRESS, PARKED])) {
        for (const order of orders(on)) {
          for (const onPullRequest of PULL_REQUESTS) {
            // A second apart, just now or longer ago than any run lasts.
            const at = (i: number) => after(NOW, (lost ? -2 * RUN_LIMIT : -60_000) + i * 1000);
            const first = ticket(FIRST_TICKET, { labels: on, labelsAdded: order.map((label, i) => ({ label, at: at(i) })) });
            const asked = { labels: [IMPLEMENT], labelsAdded: [{ label: IMPLEMENT, at: after(NOW, -1000) }] };
            const facts = (second: object) =>
              specFacts({
                spec: { number: 100, state, labels, labelsAdded: [] },
                tickets: [first, ticket(SECOND_TICKET, second)],
                pullRequestsIntoBranch: onPullRequest
                  ? [pullRequestFor(FIRST_TICKET, { labels: onPullRequest, labelsAdded: onPullRequest.map((label) => ({ label, at: at(5) })), createdAt: at(4) })]
                  : [],
              });
            const step = nextSpecStep(facts({}));
            const starts: StartAnswer[] = [
              mayImplementTicket({ ...first, ticket: FIRST_TICKET, spec: facts(asked) }),
              mayImplementTicket({ ...asked, ticket: SECOND_TICKET, spec: facts(asked) }),
            ];
            const started = starts.filter(({ action }) => action === "start");
            const where = `spec ${what}; ticket: ${order.join(", then ") || "none"}; pull request: ${onPullRequest?.join() ?? "none"}; ${lost ? "lost" : "just now"}; ${step.reason}`;
            const does = (action: string, number = FIRST_TICKET) => step.action === action && (!("ticket" in step) || step.ticket === number);

            for (const answer of started) assert.ok("branch" in answer && answer.branch === "agent/spec-100", `into the spec's branch: ${where}`);
            assert.ok(started.length <= 1, `one at a time: ${where}`);
            if (what !== "being built") {
              assert.equal(started.length, 0, where);
              assert.ok(["nothing", "built-by-hand"].includes(step.action), where);
            }
            if (on.includes(PARKED) || onPullRequest?.includes(PARKED)) {
              assert.ok(!does("build") && step.action !== "resume", `the stop holds: ${where}`);
              // The label answers a stop that was there first.
              const answered = !onPullRequest?.includes(PARKED) && order.indexOf(IMPLEMENT) > order.indexOf(PARKED);
              assert.ok(answered || starts[0].action !== "start", `the stop holds: ${where}`);
            }
            const building = on.includes(IN_PROGRESS) && order.indexOf(IMPLEMENT) >= 0 && order.indexOf(IMPLEMENT) < order.indexOf(IN_PROGRESS);
            const onItsWay = onPullRequest !== null && !onPullRequest.includes(PARKED);
            if ((building && !lost) || onItsWay) {
              assert.equal(started.length, 0, `it is under way: ${where}`);
              assert.ok(step.action !== "build", `it is under way: ${where}`);
            }
            checked += 1;
          }
        }
      }
    }
  }
  assert.equal(checked, 5 * 2 * 16 * 7);
});
