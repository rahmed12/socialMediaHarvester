import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { AGENT_LIMIT, CI_LIMIT, CI_START_LIMIT, LABEL_START_LIMIT, MERGEABLE_LIMIT, afterMergeRun, type MergeRunFacts, type MergeStepFacts, nextMergeStep } from "./merge-step.ts";
import { after, CI_URL, ciRun, HEAD, NOW } from "./test-facts.ts";

const EARLIER_COMMIT = "1111111000000000000000000000000000000000";

/** A factory pull request into main with `agent:merge`, its head there for a minute and CI green on it. */
function facts(overrides: Partial<MergeStepFacts> = {}, pullRequest: Partial<MergeStepFacts["pullRequest"]> = {}): MergeStepFacts {
  return {
    now: NOW,
    headSince: after(NOW, -60_000),
    labelsSince: after(NOW, -60_000),
    unknownSince: null,
    refused: 0,
    labelsAdded: [],
    defaultBranch: "main",
    pullRequest: {
      state: "OPEN",
      head: HEAD,
      headRefName: "agent/issue-101-1",
      baseRefName: "main",
      isCrossRepository: false,
      mergeable: "MERGEABLE",
      labels: [MERGE, "points:8"],
      ...pullRequest,
    },
    ci: ciRun("success"),
    ...overrides,
  };
}

/** These labels added in this order, a minute apart. */
const added = (...labels: string[]) => labels.map((label, i) => ({ label, at: after(NOW, (i - labels.length) * 60_000) }));

const action = (...given: Parameters<typeof facts>) => nextMergeStep(facts(...given)).action;

describe("CI on the head", () => {
  test("green merges exactly that commit, whatever the points", () => {
    assert.deepEqual(nextMergeStep(facts()), {
      action: "merge",
      commit: HEAD,
      reason: `Merged at c0ffee0, the commit [CI](${CI_URL}) passed on, because of \`agent:merge\`.`,
    });
  });

  test("still running is waited for", () => {
    assert.equal(action({ ci: ciRun(null) }), "wait");
  });

  test("not registered yet is waited for, not read as passed or failed", () => {
    assert.equal(action({ ci: null }), "wait");
  });

  test("a green run for an earlier commit does not merge a commit pushed since", () => {
    assert.equal(action({ ci: ciRun("success", EARLIER_COMMIT) }), "wait");
  });

  test("a run a push cancelled on an earlier commit does not stop the wait", () => {
    assert.equal(action({ ci: ciRun("cancelled", EARLIER_COMMIT) }), "wait");
  });

  test("failed or timed out stops", () => {
    for (const conclusion of ["failure", "timed_out"]) {
      assert.deepEqual(nextMergeStep(facts({ ci: ciRun(conclusion) })), {
        action: "stop",
        reason: `[CI](${CI_URL}) failed on c0ffee0, so nothing was merged.`,
      });
    }
  });

  test("ended without a result stops, saying so", () => {
    const step = nextMergeStep(facts({ ci: ciRun("cancelled") }));

    assert.equal(step.action, "stop");
    assert.match(step.reason, /ended `cancelled` on c0ffee0, which says nothing about the code/);
  });

  test("that never starts stops once its limit has passed since the head appeared", () => {
    const waited = (ms: number) => facts({ ci: null, headSince: after(NOW, -ms) });

    assert.equal(nextMergeStep(waited(CI_START_LIMIT)).action, "wait");
    const step = nextMergeStep(waited(CI_START_LIMIT + 1000));
    assert.equal(step.action, "stop");
    assert.match(step.reason, /^CI has not started on c0ffee0 in 15 minutes/);
  });

  test("that never ends stops once its limit has passed since it started", () => {
    const running = (ms: number) => facts({ ci: { ...ciRun(null), startedAt: after(NOW, -ms) } });

    assert.equal(nextMergeStep(running(CI_LIMIT)).action, "wait");
    const step = nextMergeStep(running(CI_LIMIT + 1000));
    assert.equal(step.action, "stop");
    assert.match(step.reason, /has not finished on c0ffee0 in 2 hours/);
  });
});

describe("a conflict with the base", () => {
  test("stops at once, whatever CI says, since GitHub starts no CI on one", () => {
    for (const ci of [null, ciRun(null), ciRun("success"), ciRun("failure")]) {
      const step = nextMergeStep(facts({ ci }, { mergeable: "CONFLICTING" }));

      assert.equal(step.action, "stop");
      assert.match(step.reason, /^c0ffee0 conflicts with `main`/);
    }
  });

  test("not worked out yet is waited for, never merged, however long the head has been there", () => {
    const unknown = { headSince: after(NOW, -CI_LIMIT), unknownSince: after(NOW, -MERGEABLE_LIMIT) };

    assert.equal(action(unknown, { mergeable: "UNKNOWN" }), "wait");
  });

  test("not worked out in the end stops with its own reason", () => {
    const step = nextMergeStep(facts({ unknownSince: after(NOW, -MERGEABLE_LIMIT - 1000) }, { mergeable: "UNKNOWN" }));

    assert.equal(step.action, "stop");
    assert.match(step.reason, /^GitHub has not worked out in 15 minutes whether c0ffee0 merges with `main`/);
  });
});

describe("something else at work on the pull request", () => {
  test("a run or a person's session is waited for, green CI or a conflict notwithstanding", () => {
    for (const mergeable of ["MERGEABLE", "CONFLICTING"] as const) {
      const step = nextMergeStep(facts({}, { labels: [MERGE, IN_PROGRESS], mergeable }));

      assert.equal(step.action, "wait");
      assert.match(step.reason, /`agent:in-progress`/);
    }
  });

  test("a review or a fix about to start is waited for", () => {
    for (const label of [REVIEW, IMPLEMENT]) assert.equal(action({}, { labels: [MERGE, label] }), "wait");
  });

  test("that never ends stops once its limit has passed, naming the label", () => {
    const busy = (ms: number) => facts({ labelsSince: after(NOW, -ms) }, { labels: [MERGE, IN_PROGRESS] });

    assert.equal(nextMergeStep(busy(AGENT_LIMIT)).action, "wait");
    const step = nextMergeStep(busy(AGENT_LIMIT + 1000));
    assert.equal(step.action, "stop");
    assert.match(step.reason, /^`agent:in-progress` has been on for 3 hours, so nothing was merged/);
  });

  test("a label whose run never starts stops once its limit has passed, naming it", () => {
    const lost = (ms: number) => facts({ labelsSince: after(NOW, -ms) }, { labels: [MERGE, REVIEW] });

    assert.equal(nextMergeStep(lost(LABEL_START_LIMIT)).action, "wait");
    const step = nextMergeStep(lost(LABEL_START_LIMIT + 1000));
    assert.equal(step.action, "stop");
    assert.match(step.reason, /^`agent:review` has been on for 15 minutes and its run has not started, so nothing was merged/);
  });

  test("a conflict stops at once although a label waits, since GitHub starts no run for it", () => {
    assert.equal(action({}, { labels: [MERGE, REVIEW], mergeable: "CONFLICTING" }), "stop");
  });
});

describe("a merge GitHub refused", () => {
  test("is tried again, then stops", () => {
    assert.equal(action({ refused: 2 }), "merge");
    const step = nextMergeStep(facts({ refused: 3 }));
    assert.equal(step.action, "stop");
    assert.match(step.reason, /^GitHub refused to merge c0ffee0 3 times/);
  });
});

describe("a stop for a person after `agent:merge` went on", () => {
  const stopped = { labelsAdded: added(PARKED, MERGE, PARKED) };

  test("merges nothing although CI is green, and says why", () => {
    assert.deepEqual(nextMergeStep(facts(stopped, { labels: [MERGE, PARKED] })), {
      action: "stop",
      reason: "`needs-a-human` went on after `agent:merge`, so nothing was merged. If a run of the factory added it, that run's comment says why.",
    });
  });

  test("counts at once, whatever else the merge would wait or stop for", () => {
    for (const label of [IN_PROGRESS, REVIEW]) {
      const step = nextMergeStep(facts({ ...stopped, ci: null }, { labels: [MERGE, PARKED, label], mergeable: "CONFLICTING" }));

      assert.equal(step.action, "stop");
      assert.match(step.reason, /^`needs-a-human` went on after/);
    }
  });

  test("in the same second counts as after it: GitHub's times can't tell, and not merging can be undone", () => {
    const labelsAdded = [PARKED, MERGE].map((label) => ({ label, at: NOW }));

    assert.equal(action({ labelsAdded }, { labels: [MERGE, PARKED] }), "stop");
  });

  test("taken off again by the next run no longer counts", () => {
    assert.equal(action(stopped, { labels: [MERGE] }), "merge");
  });
});

describe("whose pull request it is", () => {
  test("a person's, or one from a fork, is declined", () => {
    assert.match(nextMergeStep(facts({}, { headRefName: "fix-login" })).reason, /does not start `agent\/`/);
    assert.equal(action({}, { headRefName: "fix-login" }), "decline");
    assert.equal(action({}, { isCrossRepository: true }), "decline");
  });

  test("one into a spec's branch is declined", () => {
    const step = nextMergeStep(facts({}, { baseRefName: "agent/spec-100" }));

    assert.equal(step.action, "decline");
    assert.match(step.reason, /goes into `agent\/spec-100`/);
  });

  test("one that had stopped for a person before `agent:merge` went on is merged, since that label is the approval", () => {
    assert.equal(action({ labelsAdded: added(PARKED, MERGE) }, { labels: [MERGE, PARKED] }), "merge");
    // Stopped, approved, stopped again, approved again.
    assert.equal(action({ labelsAdded: added(PARKED, MERGE, PARKED, MERGE) }, { labels: [MERGE, PARKED] }), "merge");
  });

  test("one closed or merged meanwhile, or whose label came off, is left alone", () => {
    assert.equal(action({}, { state: "MERGED" }), "nothing");
    assert.equal(action({}, { state: "CLOSED" }), "nothing");
    assert.equal(action({}, { labels: [] }), "nothing");
  });
});

describe("what the run comes to once its merge job has ended", () => {
  const run = (overrides: Partial<MergeRunFacts> = {}) =>
    afterMergeRun({ state: "OPEN", job: "success", answer: null, ...overrides });

  test("a merge or a declined label is reported, and asks no one for anything", () => {
    assert.deepEqual(run({ state: "MERGED", answer: { action: "merge", reason: "Merged." } }), { action: "report", reason: "Merged." });
    assert.deepEqual(run({ answer: { action: "decline", reason: "Not it." } }), { action: "report", reason: "Not it." });
  });

  test("a stop goes to a person, with how to go on", () => {
    assert.deepEqual(run({ answer: { action: "stop", reason: "CI failed." } }), {
      action: "stop",
      reason: "CI failed.\n\nSettle it, then add `agent:merge` again.",
    });
  });

  test("a stop decided just before someone merged or closed it asks no one for anything", () => {
    for (const state of ["MERGED", "CLOSED"] as const) {
      assert.equal(run({ state, answer: { action: "stop", reason: "CI failed." } }).action, "nothing");
      assert.equal(run({ state, job: "cancelled" }).action, "nothing");
    }
  });

  test("a merge called off needs no comment", () => {
    assert.equal(run({ answer: { action: "nothing", reason: "Closed." } }).action, "nothing");
  });

  test("a run that ended without an answer goes to a person, naming the step that stopped", () => {
    assert.match(run({ job: "failure" }).reason, /^Waiting for CI and merging failed/);
    const cancelled = run({ job: "cancelled" });
    assert.equal(cancelled.action, "stop");
    assert.match(cancelled.reason, /^Waiting for CI and merging was cancelled or ran out of time/);
  });
});
