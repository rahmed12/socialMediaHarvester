import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { REVIEW } from "./factory.ts";
import { afterReviewRun, type ReviewRunFacts } from "./review-run.ts";

function run(overrides: Partial<ReviewRunFacts> = {}): ReviewRunFacts {
  return {
    jobs: { claim: "success", review: "success", push: "success" },
    push: { decision: "push", reason: "No file is protected.", fallback: false, fallbackUrl: "" },
    branch: "agent/issue-101-1",
    fallbackBranch: "agent/issue-101-1-99",
    review: { reviewedCommit: "a1b2c3d4e5", head: "a1b2c3d4e5", findings: [], risk: null, door: null },
    labelsAdded: [{ label: REVIEW, at: "2026-12-23T10:00:00Z" }],
    comments: [],
    ...overrides,
  };
}

describe("a run that did not get as far as the review's outcome", () => {
  test("a refused push stops for a person, saying why", () => {
    const step = afterReviewRun(
      run({
        jobs: { claim: "success", review: "success", push: "failure" },
        push: { decision: "refuse", reason: "The commits change `.github/ci.yml`.", fallback: false, fallbackUrl: "" },
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The push job refused this review's fixes, so nothing was pushed. The commits change `.github/ci.yml`. " +
        "The verdict lists what the review found. If it names files only a person changes, make those changes yourself, " +
        "then re-add `agent:review` to review again.",
    });
  });

  test("a claim job that failed or was cancelled stops: no review ran", () => {
    const step = afterReviewRun(
      run({
        jobs: { claim: "failure", review: "skipped", push: "skipped" },
        push: { decision: null, reason: "", fallback: false, fallbackUrl: "" },
        review: null,
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "Claiming the pull request or reading its ticket failed or was cancelled, so no review ran. " +
        "Re-add `agent:review` to retry.",
    });
  });

  test("a review job that failed stops: nothing was pushed or posted", () => {
    const step = afterReviewRun(
      run({
        jobs: { claim: "success", review: "failure", push: "skipped" },
        push: { decision: null, reason: "", fallback: false, fallbackUrl: "" },
        review: null,
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review's job failed before it handed its verdict and fixes over, so nothing was pushed or posted. " +
        "Re-add `agent:review` to retry.",
    });
  });

  test("a push job that failed before it decided stops: nothing was pushed", () => {
    const step = afterReviewRun(
      run({
        jobs: { claim: "success", review: "success", push: "failure" },
        push: { decision: null, reason: "", fallback: false, fallbackUrl: "" },
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason: "The push job failed before the review's fixes were pushed. Re-add `agent:review` to retry.",
    });
  });

  test("a push job that failed after pushing stops: the posting failed", () => {
    const step = afterReviewRun(run({ jobs: { claim: "success", review: "success", push: "failure" } }));

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review's fixes, if any, were pushed, but posting the verdict or the inline comments failed. See the logs.",
    });
  });

  test("fixes that went to the fallback branch stop: a person keeps one of the two pull requests", () => {
    const step = afterReviewRun(
      run({
        push: { decision: "push", reason: "", fallback: true, fallbackUrl: "https://github.test/pull/7" },
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "`agent/issue-101-1` moved during the run, so the review's fixes went to `agent/issue-101-1-99`, opened as " +
        "https://github.test/pull/7. Keep one of the two pull requests and close the other.",
    });
  });

  test("a cancelled run stops for a person, since its fixes and verdict may be half posted", () => {
    const step = afterReviewRun(
      run({ jobs: { claim: "success", review: "cancelled", push: "skipped" }, push: { decision: null, reason: "", fallback: false, fallbackUrl: "" } }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The run was cancelled, so the review's fixes and verdict may not all have reached the pull request; the " +
        "logs say how far it got. Re-add `agent:review` to retry.",
    });
  });
});

describe("a run that got as far as the review's outcome", () => {
  test("a pass on a factory branch leaves marking it ready to CI's result", () => {
    assert.deepEqual(afterReviewRun(run()), {
      action: "pass",
      marker: "`factory:reviewed a1b2c3d4e5 risk:none door:none`",
      ready: false,
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: not stated, so the review cannot count as low risk.\n" +
        "Door: not stated, so the review cannot count as a two-way door.\n\n" +
        "CI on this commit decides what comes next.",
    });
  });

  test("a pass on a person's pull request marks it ready, since agent-ci-result.yml leaves it alone", () => {
    const step = afterReviewRun(run({ branch: "fix-login", fallbackBranch: "fix-login-99" }));

    assert.deepEqual(step, {
      action: "pass",
      marker: "`factory:reviewed a1b2c3d4e5 risk:none door:none`",
      ready: true,
      reason:
        "The review of a1b2c3d found nothing.\n\n" +
        "Risk: not stated, so the review cannot count as low risk.\n" +
        "Door: not stated, so the review cannot count as a two-way door.\n\n" +
        "Not a factory branch, so it goes ready; the merge is yours.",
    });
  });

  test("a person's pull request with a finding left for a person does not go ready", () => {
    const step = afterReviewRun(
      run({
        branch: "fix-login",
        review: {
          reviewedCommit: "a1b2c3d4e5",
          head: "a1b2c3d4e5",
          findings: [{ summary: "The new column needs a migration", severity: "minor", fixed: false, stop: "one-way-door" }],
          risk: null,
          door: null,
        },
      }),
    );

    assert.equal(step.action, "stop");
  });

  test("a stop for a serious finding says how to start again", () => {
    const step = afterReviewRun(
      run({
        review: {
          reviewedCommit: "a1b2c3d4e5",
          head: "a1b2c3d4e5",
          findings: [{ summary: "A null id throws", severity: "serious", fixed: false, stop: "contradiction" }],
          risk: null,
          door: null,
        },
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review of a1b2c3d left 1 finding for a person: A null id throws (a contradiction in the ticket or spec).\n\n" +
        "Settle it, then re-add `agent:review`: a label you add starts the round count again.",
    });
  });
});
