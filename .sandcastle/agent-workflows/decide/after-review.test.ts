// Each row of #281's table of what follows a review. What leaves one that passed to the maintainer: merge-criteria.test.ts.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { afterReview } from "./after-review.ts";
import { CI_LIMIT, CI_START_LIMIT, MERGEABLE_LIMIT } from "./ci-wait.ts";
import { IMPLEMENT, IN_PROGRESS, PARKED, REVIEW } from "./factory.ts";
import type { Finding } from "./review-loop.ts";
import { added, after, afterReviewFacts, CI_URL, ciAttempt, HEAD, NOW } from "./test-facts.ts";

const OTHER = "0ddba11000000000000000000000000000000000";
const next = (...given: Parameters<typeof afterReviewFacts>) => afterReview(afterReviewFacts(...given));

/** On a commit whose CI was rerun already, so that a failure is real: rerun-ci.test.ts has the first one. */
const ci = (conclusion: string | null, commit = HEAD) => ciAttempt(2, conclusion, commit);

/** The review's result with these findings. */
const found = (...findings: Partial<Finding>[]) => ({
  ...afterReviewFacts().review!,
  findings: findings.map((finding) => ({ summary: "a race", severity: "serious" as const, fixed: true, stop: null, answer: null, ...finding })),
});

describe("nothing left to do and CI green", () => {
  test("small and safe merges exactly the commit both passed for, with what the review judged", () => {
    const step = next();

    assert.equal(step.action === "merge" && step.commit, HEAD);
    assert.match(step.reason, /both passed for c0ffee0\. It is small and safe, so `agent:merge` goes on and merges it\. If it has not merged in a few minutes, press Merge on GitHub/);
    assert.match(step.reason, /Risk: low\. A message\.\nDoor: two-way\. A revert\.$/);
  });

  test("anything else is ready for the maintainer, saying why", () => {
    const step = next({}, { labels: ["points:5", IN_PROGRESS] });

    assert.equal(step.action, "ready");
    assert.match(step.reason, /yours to merge, since\n\n- it is 5 points; only 1 or 2 merge themselves\.\n\nPress Merge on GitHub, or ask Claude in a chat session\./);
  });

  test("a minor finding the review fixed holds nothing up", () => {
    assert.equal(next({ review: found({ severity: "minor" }) }).action, "merge");
  });
});

describe("waiting for CI on the commit the review left", () => {
  test("not registered yet, or still running, is waited for", () => {
    assert.equal(next({ ci: null }).action, "wait");
    assert.equal(next({ ci: ci("success", OTHER) }).action, "wait");
    assert.equal(next({ ci: ci(null) }).action, "wait");
  });

  test("CI that never starts or never ends stops, each with its own reason", () => {
    const neverStarts = next({ ci: null, headSince: after(NOW, -CI_START_LIMIT - 1000) });
    const neverEnds = next({ ci: { ...ci(null), startedAt: after(NOW, -CI_LIMIT - 1000) } });

    assert.equal(neverStarts.action, "stop");
    assert.match(neverStarts.reason, /CI has not started on c0ffee0 in 15 minutes, so nothing was started/);
    assert.equal(neverEnds.action, "stop");
    assert.match(neverEnds.reason, /has not finished on c0ffee0 in 2 hours/);
  });

  test("CI that ended without a result stops", () => {
    assert.equal(next({ ci: ci("cancelled") }).action, "stop");
  });

  test("mergeability GitHub has not worked out is waited for, then stops", () => {
    assert.equal(next({ unknownSince: NOW }, { mergeable: "UNKNOWN" }).action, "wait");
    assert.equal(next({ unknownSince: after(NOW, -MERGEABLE_LIMIT - 1000) }, { mergeable: "UNKNOWN" }).action, "stop");
  });
});

describe("another try", () => {
  test("CI failed: the implementer, with that run's log, saying which try it is and why", () => {
    for (const conclusion of ["failure", "timed_out"]) {
      assert.deepEqual(next({ ci: ci(conclusion) }), {
        action: "implement",
        failedRun: 7,
        reason: `Try 2 of 3: [CI](${CI_URL}) failed on c0ffee0, so the implementer fixes it, then a fresh review checks the result.`,
      });
    }
  });

  test("serious findings the review fixed: a fresh review", () => {
    assert.deepEqual(next({ review: found({}) }), {
      action: "review",
      reason: "Try 2 of 3: the review of c0ffee0 fixed 1 serious finding, so a fresh review checks c0ffee0. Fixed: a race.",
    });
  });

  test("an easy question the review answered, or a finding it left: the implementer, whatever the severity", () => {
    const review = found({ summary: "which code for a gone post", fixed: false, answer: "Answer 404." }, { severity: "minor", summary: "a slow query.", fixed: false });

    assert.deepEqual(next({ review }), {
      action: "implement",
      reason:
        "Try 2 of 3: the review of c0ffee0 left 2 findings for the implementer: which code for a gone post; a slow query, so the " +
        "implementer builds its answers, then a fresh review checks the result.",
    });
  });

  test("findings left and CI failed is one try, with the log", () => {
    const step = next({ review: found({ fixed: false, answer: "Lock it." }), ci: ci("failure") });

    assert.equal(step.action === "implement" && step.failedRun, 7);
    assert.match(step.reason, /^Try 2 of 3: \[CI\]\(.*\) failed on c0ffee0, and the review of c0ffee0 left 1 finding for the implementer: a race, so the implementer/);
  });

  test("a finding left goes before those the review fixed: the implementer, whose work is reviewed again anyway", () => {
    assert.equal(next({ review: found({}, { fixed: false, answer: "Lock it." }) }).action, "implement");
  });

  test("serious findings the review fixed, but CI failed: the implementer first", () => {
    assert.equal(next({ review: found({}), ci: ci("failure") }).action, "implement");
  });

  test("a commit pushed after the review is not reviewed: a fresh review, though CI passed on it", () => {
    const step = next({ ci: ci("success", OTHER) }, { head: OTHER });

    assert.equal(step.action, "review");
    assert.match(step.reason, /^Try 2 of 3: 0ddba11 was pushed after the review of c0ffee0/);
  });

  test("the review's own push that GitHub does not show yet is not one", () => {
    const review = { ...afterReviewFacts().review!, reviewedCommit: OTHER };

    assert.equal(next({ review }, { head: OTHER }).action, "wait");
  });
});

describe("the limit of tries", () => {
  const thrice = added(REVIEW, IMPLEMENT, REVIEW, REVIEW, IN_PROGRESS);

  test("reviews and failed CI count together, and the third is the last", () => {
    const step = next({ labelsAdded: thrice, ci: ci("failure") });

    assert.deepEqual(step, {
      action: "stop",
      usedUp: true,
      failedRun: 7,
      reason: `All 3 tries are used up, and [CI](${CI_URL}) failed on c0ffee0, so a person takes over.`,
    });
    assert.equal(next({ labelsAdded: thrice, review: found({}) }).action, "stop");
    assert.deepEqual(next({ labelsAdded: thrice, review: found({ fixed: false, answer: "Lock it." }) }), {
      action: "stop",
      usedUp: true,
      reason: "All 3 tries are used up, and the review of c0ffee0 left 1 finding for the implementer: a race, so a person takes over.",
    });
    assert.equal(next({ labelsAdded: thrice }, { head: OTHER }).action, "stop");
  });

  test("the second still gets another", () => {
    assert.match(next({ labelsAdded: added(REVIEW, IMPLEMENT, REVIEW, IN_PROGRESS), ci: ci("failure") }).reason, /^Try 3 of 3: /);
  });

  test("a label GitHub logged twice within seconds is one try, since the second run does nothing", () => {
    const twice = [
      { label: REVIEW, at: after(NOW, -600_000) },
      { label: REVIEW, at: after(NOW, -599_000) },
      { label: IN_PROGRESS, at: after(NOW, -580_000) },
    ];

    assert.match(next({ labelsAdded: twice, ci: ci("failure") }).reason, /^Try 2 of 3: /);
  });

  test("a third that passes merges", () => {
    assert.equal(next({ labelsAdded: thrice }).action, "merge");
  });

  test("the count starts again after needs-a-human", () => {
    const labelsAdded = added(REVIEW, REVIEW, REVIEW, PARKED, IMPLEMENT, REVIEW, IN_PROGRESS);

    assert.match(next({ labelsAdded, ci: ci("failure") }).reason, /^Try 2 of 3: /);
    assert.match(next({ labelsAdded, review: found({ fixed: false, answer: "Lock it." }) }).reason, /^Try 2 of 3: /);
  });
});

describe("what stops it", () => {
  test("a stop reason, before CI is waited for", () => {
    const step = next({ review: found({ severity: "minor", fixed: false, summary: "a race.", stop: "one-way-door", answer: "Add a nullable column." }, { fixed: false, answer: "Lock it." }), ci: null });

    assert.equal(step.action, "stop");
    assert.match(step.reason, /left 1 finding for a person:\n\n- a race \(a one-way door\)\. The factory would take: Add a nullable column\.$/);
  });

  test("a review with no result", () => {
    assert.equal(next({ review: null }).action, "stop");
  });

  test("a conflict with the base, on which GitHub starts no CI and no label's run", () => {
    for (const facts of [{ ci: null }, { ci: ci("failure") }, { review: found({}) }]) {
      const step = next(facts, { mergeable: "CONFLICTING" });

      assert.equal(step.action, "stop");
      assert.match(step.reason, /c0ffee0 conflicts with `main`/);
    }
  });

  test("a conflict stops it too when a label is waiting, whose run would never start", () => {
    const labelsAdded = added(REVIEW, IN_PROGRESS, IMPLEMENT);

    assert.equal(next({ labelsAdded }, { mergeable: "CONFLICTING", labels: [IN_PROGRESS, IMPLEMENT] }).action, "stop");
  });
});

describe("what others do while it waits", () => {
  test("needs-a-human is left to the person who added it", () => {
    const step = next({ labelsAdded: added(REVIEW, IN_PROGRESS, PARKED) }, { labels: [IN_PROGRESS, PARKED] });

    assert.equal(step.action, "nothing");
    assert.match(step.reason, /`needs-a-human` went on during this run/);
  });

  test("a label a person added to a pull request that was still running stops it, so it is neither merged nor forgotten", () => {
    for (const label of [IMPLEMENT, REVIEW]) {
      for (const labelsAdded of [added(REVIEW, IN_PROGRESS, label), added(label, REVIEW, IN_PROGRESS)]) {
        const step = next({ labelsAdded }, { labels: [IN_PROGRESS, label] });

        assert.equal(step.action, "stop", label);
        assert.match(step.reason, new RegExp(`\`${label}\` went on while a run was on this pull request`));
      }
    }
  });

  test("closed or merged by hand ends it", () => {
    assert.equal(next({ review: null }, { state: "MERGED" }).action, "nothing");
  });
});

describe("a pass on a pull request into a spec's branch", () => {
  test("merges it whatever its size, risk, files and the switch", () => {
    const { review } = afterReviewFacts();
    const answer = next(
      { review: { ...review!, risk: { value: "high", reason: "Money." } }, mergeSwitch: "false", files: [{ path: "pom.xml", previousPath: null }] },
      { baseRefName: "agent/spec-100", labels: ["points:13", IN_PROGRESS] },
    );

    assert.equal(answer.action, "merge");
    assert.equal(answer.action === "merge" && answer.commit, HEAD);
  });

  test("merges a fix of the spec's final one the same way, which has no points", () => {
    assert.equal(next({}, { headRefName: "agent/fix-100-7", baseRefName: "agent/spec-100", labels: [IN_PROGRESS] }).action, "merge");
  });

  test("starts the same tries as a single ticket's when CI fails or it conflicts", () => {
    const base = { baseRefName: "agent/spec-100" };
    assert.equal(next({ ci: ci("failure") }, base).action, "implement");
    assert.equal(next({}, { ...base, mergeable: "CONFLICTING" }).action, "stop");
  });
});
