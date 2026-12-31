// #326: failed CI is rerun once on the same commit before it counts, on a ticket's pull request and on a spec's final one.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { afterReview } from "./after-review.ts";
import { CI_LIMIT, CI_START_LIMIT, type RerunFacts } from "./ci-wait.ts";
import { IMPLEMENT, IN_PROGRESS, REVIEW } from "./factory.ts";
import { finalStep } from "./final-step.ts";
import { added, after, afterReviewFacts, CI_URL, ciRun, FIRST_TICKET, HEAD, NOW, PULL_REQUEST, specFacts, ticket } from "./test-facts.ts";

type Given = Partial<Pick<RerunFacts, "ci" | "rerun">> & Pick<Partial<Parameters<typeof afterReview>[0]>, "labelsAdded">;

/** CI on the head: its first attempt, and one after which it had another. */
const first = (conclusion: string | null) => ({ ...ciRun(conclusion), id: 7, rerunBefore: false });
const second = (conclusion: string | null) => ({ ...first(conclusion), rerunBefore: true });
const asked = (ago: number, refused = false) => ({ commit: HEAD, at: after(NOW, -ago), refused });

const ticketStep = (given: Given) => afterReview(afterReviewFacts(given));
const finalPullRequestStep = (given: Given) =>
  finalStep({
    ...afterReviewFacts({}, { labels: [] }),
    spec: specFacts({ tickets: [ticket(FIRST_TICKET, { state: "CLOSED" })], newestPullRequest: { number: PULL_REQUEST, state: "OPEN" } }),
    ...given,
  });

for (const [name, step, passed, failed] of [
  ["a ticket's pull request", ticketStep, "merge", "implement"],
  ["a spec's final pull request", finalPullRequestStep, "ready", "stop"],
] as const) {
  describe(`${name}, when CI failed`, () => {
    test("the first failure on a commit is rerun, saying so with a link to the run", () => {
      for (const conclusion of ["failure", "timed_out"]) {
        assert.deepEqual(step({ ci: first(conclusion) }), {
          action: "rerun",
          run: 7,
          commit: HEAD,
          reason: `[CI](${CI_URL}) failed on c0ffee0. Its failed jobs run once more on the same commit, in case the cause was outside the code. A second failure counts as real.`,
        });
      }
    });

    test("a commit whose CI has had a second attempt, whoever started it, is not rerun again", () => {
      const next = step({ ci: second("failure") });

      assert.equal(next.action, failed);
      assert.equal("failedRun" in next && next.failedRun, 7);
    });

    test("asked again before GitHub shows the rerun, it waits: no second rerun, and the old failure does not count", () => {
      assert.equal(step({ ci: first("failure"), rerun: asked(30_000) }).action, "wait");
      // Queued already, but still with the first attempt's number and start.
      const queued = { ...first(null), startedAt: after(NOW, -CI_LIMIT - 1000) };
      assert.equal(step({ ci: queued, rerun: asked(30_000) }).action, "wait");
    });

    test("a rerun that GitHub never starts stops, counted from the rerun", () => {
      const next = step({ ci: first("failure"), rerun: asked(CI_START_LIMIT + 1000) });

      assert.equal(next.action, "stop");
      assert.match(next.reason, /The rerun of \[CI\]\(.*\) has not started on c0ffee0 in 15 minutes, so/);
    });

    test("a rerun under way is waited for from its own start, and one that never ends stops", () => {
      const running = (ago: number) => step({ ci: { ...second(null), startedAt: after(NOW, -ago) }, rerun: asked(CI_LIMIT + 5000) });

      assert.equal(running(CI_LIMIT - 1000).action, "wait");
      assert.equal(running(CI_LIMIT + 1000).action, "stop");
    });

    test("a rerun that passed goes on as if CI had passed the first time", () => {
      const next = step({ ci: second("success"), rerun: asked(300_000) });

      assert.equal(next.action, passed);
      assert.deepEqual(next, step({ ci: first("success") }));
    });

    test("a rerun that failed too counts as real", () => {
      assert.equal(step({ ci: second("failure"), rerun: asked(300_000) }).action, failed);
    });

    test("a rerun GitHub refused leaves the failure real, and the comment says so", () => {
      const next = step({ ci: first("failure"), rerun: asked(30_000, true) });

      assert.equal(next.action, failed);
      assert.match(next.reason, /failed on c0ffee0, and GitHub refused to rerun it, so/);
    });

    test("a rerun somebody else started just before GitHub refused the factory's is waited for", () => {
      const next = step({ ci: { ...second(null), startedAt: NOW }, rerun: asked(30_000, true) });

      assert.equal(next.action, "wait");
    });

    test("a rerun of an earlier commit takes none from a new one", () => {
      const earlier = { ...asked(30_000), commit: "0ddba11000000000000000000000000000000000" };

      assert.equal(step({ ci: first("failure"), rerun: earlier }).action, "rerun");
    });
  });
}

test("the rerun comes before the tries are looked at, so it uses none up", () => {
  const labelsAdded = added(REVIEW, IMPLEMENT, REVIEW, REVIEW, IN_PROGRESS);

  assert.equal(ticketStep({ ci: first("failure"), labelsAdded }).action, "rerun");
  assert.equal(ticketStep({ ci: second("failure"), labelsAdded }).action, "stop");
});
