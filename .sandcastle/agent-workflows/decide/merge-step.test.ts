import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { CI_LIMIT, CI_START_LIMIT, MERGEABLE_LIMIT } from "./ci-wait.ts";
import { afterMergeRun, type MergeRunFacts, type MergeStepFacts, nextMergeStep } from "./merge-step.ts";
import { added, after, CI_URL, ciRun, FIRST_TICKET, HEAD, NOW, pullRequestFor, specFacts, ticket } from "./test-facts.ts";

const EARLIER_COMMIT = "1111111000000000000000000000000000000000";

/** A factory pull request into main with `agent:merge`, its head there for a minute and CI green on it. */
function facts(overrides: Partial<MergeStepFacts> = {}, pullRequest: Partial<MergeStepFacts["pullRequest"]> = {}): MergeStepFacts {
  return {
    now: NOW,
    headSince: after(NOW, -60_000),
    unknownSince: null,
    approved: null,
    refused: 0,
    labelsAdded: added(MERGE),
    defaultBranch: "main",
    spec: null,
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

describe("an agent on the pull request", () => {
  test("takes agent:merge off, whatever else holds, and asks for it again afterwards", () => {
    for (const label of [IN_PROGRESS, REVIEW, IMPLEMENT]) {
      for (const labels of [[MERGE, label], [MERGE, label, PARKED]]) {
        for (const mergeable of ["MERGEABLE", "CONFLICTING"] as const) {
          assert.deepEqual(nextMergeStep(facts({ labelsAdded: added(MERGE, PARKED) }, { labels, mergeable })), {
            action: "decline",
            reason: `\`agent:merge\` came off and nothing was merged. It has \`${label}\`, so something is still working on it. Add \`agent:merge\` again when it has finished.`,
          });
        }
      }
    }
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

  test("counts before CI or a conflict does", () => {
    const step = nextMergeStep(facts({ ...stopped, ci: null }, { labels: [MERGE, PARKED], mergeable: "CONFLICTING" }));

    assert.match(step.reason, /^`needs-a-human` went on after/);
  });

  test("in the same second counts as after it: GitHub's times can't tell, and not merging can be undone", () => {
    const labelsAdded = [PARKED, MERGE].map((label) => ({ label, at: NOW }));

    assert.equal(action({ labelsAdded }, { labels: [MERGE, PARKED] }), "stop");
  });

  test("still counts once another run has taken it off", () => {
    assert.equal(action(stopped, { labels: [MERGE] }), "stop");
  });

  test("counts when it is on but GitHub does not list when it went on", () => {
    assert.equal(action({ labelsAdded: added(MERGE) }, { labels: [MERGE, PARKED] }), "stop");
  });
});

describe("whose pull request it is", () => {
  test("a person's, or one from a fork, is declined", () => {
    assert.match(nextMergeStep(facts({}, { headRefName: "fix-login" })).reason, /does not start `agent\/`/);
    assert.equal(action({}, { headRefName: "fix-login" }), "decline");
    assert.equal(action({}, { isCrossRepository: true }), "decline");
  });

  test("one into a spec's branch is merged, and one into any other branch declined", () => {
    assert.equal(action({}, { baseRefName: "agent/spec-100" }), "merge");
    const step = nextMergeStep(facts({}, { baseRefName: "release" }));
    assert.equal(step.action, "decline");
    assert.match(step.reason, /goes into `release`/);
  });

  test("one into a spec's branch that is called off stops, so the spec does not wait for it in silence", () => {
    const labels = (...on: string[]) => action({}, { baseRefName: "agent/spec-100", labels: on });
    assert.equal(labels(), "stop");
    for (const on of [PARKED, IN_PROGRESS, REVIEW, IMPLEMENT]) assert.equal(labels(on), "nothing", on);
    // The spec's tickets never wait for a person's.
    assert.equal(action({}, { headRefName: "fix-login", baseRefName: "agent/spec-100", labels: [] }), "nothing");
  });

  test("one that had stopped for a person before the maintainer's `agent:merge` has needs-a-human taken off first, whatever CI says", () => {
    const labels = [MERGE, PARKED];
    // Stopped, approved, stopped again, approved again.
    for (const labelsAdded of [added(PARKED, MERGE), added(PARKED, MERGE, PARKED, MERGE)]) {
      for (const ci of [null, ciRun(null), ciRun("success"), ciRun("failure")]) assert.equal(action({ labelsAdded, ci }, { labels }), "unpark");
      assert.equal(action({ labelsAdded }, { labels: [MERGE] }), "merge");
    }
  });

  test("one closed or merged meanwhile, or whose label came off, is left alone", () => {
    assert.equal(action({}, { state: "MERGED" }), "nothing");
    assert.equal(action({}, { state: "CLOSED" }), "nothing");
    assert.equal(action({}, { labels: [] }), "nothing");
  });
});

describe("a spec's final pull request", () => {
  const FINAL = { headRefName: "agent/spec-100" };
  const spec = specFacts({ tickets: [ticket(FIRST_TICKET, { state: "CLOSED" })], pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { state: "MERGED" })] });

  test("merges once CI passed and nothing of the spec is open", () => {
    assert.equal(action({ spec }, FINAL), "merge");
  });

  test("with something of the spec open is turned away, whoever added the label and whatever CI says", () => {
    const open = [
      specFacts({ tickets: [ticket(FIRST_TICKET)] }),
      specFacts({ tickets: spec.tickets, pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { headRefName: "someone:my-fix" })] }),
    ];
    for (const approved of [null, HEAD]) {
      for (const ci of [null, ciRun("success")]) for (const one of open) assert.equal(action({ approved, ci, spec: one }, FINAL), "decline");
    }
    assert.match(nextMergeStep(facts({ spec: open[0] }, FINAL)).reason, /still has open: ticket #101\..*Add `agent:merge` again/);
    assert.match(nextMergeStep(facts({ spec: open[1] }, FINAL)).reason, /still has open: pull request #900 into its branch\./);
  });

  test("a commit pushed after the factory asked for the merge stops it, without advice to have it reviewed", () => {
    const step = nextMergeStep(facts({ approved: EARLIER_COMMIT, spec }, FINAL));

    assert.equal(step.action, "stop");
    assert.match(step.reason, /c0ffee0 was pushed after CI passed on 1111111/);
    assert.doesNotMatch(step.reason, /agent:review/);
  });

  test("with agent:merge added after a stop and taken off again is called off, and starts nothing", () => {
    assert.equal(action({ labelsAdded: added(PARKED, MERGE), spec }, { ...FINAL, labels: [] }), "nothing");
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

describe("a merge the review asked for", () => {
  test("merges the commit it approved", () => {
    assert.equal(action({ approved: HEAD }), "merge");
  });

  test("never merges a commit pushed since, though CI passed on it: nobody reviewed it", () => {
    const step = nextMergeStep(facts({ approved: EARLIER_COMMIT }));

    assert.equal(step.action, "stop");
    assert.match(step.reason, /c0ffee0 was pushed after the review of 1111111.*Add `agent:review` for a fresh review/);
  });

  test("the maintainer's own label merges such a commit on CI alone", () => {
    assert.equal(action({ approved: null }), "merge");
  });

  test("stops for needs-a-human that went on just before agent:merge, which the maintainer's own label answers", () => {
    const stopped = { labelsAdded: added(PARKED, MERGE) };
    const labels = [PARKED, MERGE];

    assert.equal(action({ ...stopped, approved: HEAD }, { labels }), "stop");
    assert.equal(action({ ...stopped, approved: null }, { labels }), "unpark");
  });
});
