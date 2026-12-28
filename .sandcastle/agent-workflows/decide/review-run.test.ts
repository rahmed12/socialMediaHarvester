import { describe, test } from "node:test";
import assert from "node:assert/strict";
import type { AfterReview } from "./after-review.ts";
import { IMPLEMENT, IN_PROGRESS, PARKED, REVIEW } from "./factory.ts";
import type { Finding } from "./review-loop.ts";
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
    pullRequest: {
      state: "OPEN",
      headRefName: overrides.branch ?? "agent/issue-101-1",
      baseRefName: "agent/spec-100",
      isCrossRepository: false,
      labels: [],
      head: "a1b2c3d4e5",
      mergeable: "MERGEABLE",
    },
    waited: null,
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
        "Read the log before a retry: the same error twice means its cause has to be fixed first. " +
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
  test("a pass on a spec's final pull request leaves marking it ready to CI's result", () => {
    assert.deepEqual(afterReviewRun(run({ branch: "agent/spec-100" })), {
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
          findings: [{ summary: "The new column needs a migration", severity: "minor", fixed: false, stop: "one-way-door", answer: null }],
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
        branch: "fix-login",
        review: {
          reviewedCommit: "a1b2c3d4e5",
          head: "a1b2c3d4e5",
          findings: [{ summary: "A null id throws", severity: "serious", fixed: false, stop: "contradiction", answer: null }],
          risk: null,
          door: null,
        },
      }),
    );

    assert.deepEqual(step, {
      action: "stop",
      reason:
        "The review of a1b2c3d left 1 finding for a person:\n\n- A null id throws (a contradiction in the ticket or spec). The review named no option.\n\n" +
        "Answer in a comment or settle it, then add `agent:implement` to have it changed, or `agent:review` for a fresh " +
        "review. A label you add starts the round count again.",
    });
  });

  test("a stop on a spec's final pull request offers no agent:implement, which would be declined", () => {
    const review = {
      reviewedCommit: "a1b2c3d4e5",
      head: "a1b2c3d4e5",
      findings: [{ summary: "Main's new check is lost", severity: "serious" as const, fixed: false, stop: null, answer: "Keep both checks." }],
      risk: null,
      door: null,
    };

    assert.match(afterReviewRun(run({ branch: "agent/spec-100", review })).reason, /Keep both checks\.\n\nSettle it, then re-add `agent:review`: a label/);
  });
});

describe("a label added while a review runs", () => {
  const minor = { severity: "minor" as const, fixed: false, stop: null, answer: "By id." };
  const FIXED: Finding = { ...minor, summary: "A null id throws", severity: "serious", fixed: true, answer: null };
  const LEFT: Finding = { ...minor, summary: "Which order for equal posts?" };
  const REVIEWS: Record<string, { findings: Finding[]; waited: AfterReview }> = {
    "leaves a finding, for the implementer": { findings: [LEFT], waited: { action: "implement", reason: "Try 2 of 3." } },
    "fixed a serious one, for a fresh review": { findings: [FIXED], waited: { action: "review", reason: "Try 2 of 3." } },
    "does both": { findings: [LEFT, FIXED], waited: { action: "implement", reason: "Try 2 of 3." } },
    "passes": { findings: [], waited: { action: "merge", commit: "a1b2c3d4e5", reason: "Both passed." } },
  };
  const at = (label: string, minute: number) => ({ label, at: `2026-12-23T10:0${minute}:00Z` });
  const claimed = [at(REVIEW, 0), at(IN_PROGRESS, 1)];
  const TICKETS = "agent/issue-101-1";
  const FINAL = "agent/spec-100";

  /** What a review with these findings comes to on a pull request from `branch`, with these labels on besides the run's own. */
  function after(branch: string, { findings, waited }: (typeof REVIEWS)[string], labels: string[], labelsAdded: ReviewRunFacts["labelsAdded"]) {
    const facts = run({ branch, labelsAdded, waited: branch === TICKETS ? waited : null, review: { ...run().review!, findings } });
    return afterReviewRun({ ...facts, pullRequest: { ...facts.pullRequest, labels: [IN_PROGRESS, ...labels] } });
  }

  for (const [name, review] of Object.entries(REVIEWS)) {
    const left = review.findings.some(({ fixed }) => !fixed);
    for (const branch of [TICKETS, "fix-login", FINAL]) {
      // Those with a finding left stop all the same, which keeps the label on.
      const stops = branch !== TICKETS && left;

      test(`needs-a-human: a review that ${name}, starts nothing on ${branch}`, () => {
        const step = after(branch, review, [PARKED], [...claimed, at(PARKED, 2)]);

        if (branch === FINAL && name === "passes") {
          assert.equal(step.action === "pass" && step.ready, false, "it is recorded, and marks nothing ready");
          return;
        }
        assert.equal(step.action, stops ? "stop" : "nothing");
        if (!stops) assert.match(step.reason, /`needs-a-human` went on during this run, so it started nothing/);
      });

      if (branch === TICKETS || name === "fixed a serious one, for a fresh review") {
        test(`agent:implement or agent:review: a review that ${name}, leaves ${branch} to that label's own run`, () => {
          for (const label of [IMPLEMENT, REVIEW]) {
            assert.deepEqual(after(branch, review, [label], [...claimed, at(label, 2)]), {
              action: "nothing",
              reason: `\`${label}\` went on during this run, so its own run comes next, and this one started nothing.`,
            });
          }
        });
      }
    }
  }

  test("one that went on before the run started, whose own run this one replaced, holds nothing back", () => {
    const fixed = REVIEWS["fixed a serious one, for a fresh review"];

    assert.equal(after("fix-login", fixed, [IMPLEMENT], [at(IMPLEMENT, 0), at(REVIEW, 0), at(IN_PROGRESS, 1)]).action, "review-again");
  });

  test("a stop on a ticket's says what the review left and how to go on, where the maintainer looks for it", () => {
    const { reason } = after(TICKETS, REVIEWS["leaves a finding, for the implementer"], [PARKED], [...claimed, at(PARKED, 2)]);

    assert.match(reason, /left 1 finding for the implementer: Which order for equal posts\. `agent:implement` has its answers built\.\n\nAnswer in a comment/);
  });
});

describe("a ticket's pull request", () => {
  const PULL_REQUEST: ReviewRunFacts["pullRequest"] = {
    state: "OPEN",
    headRefName: "agent/issue-101-1",
    baseRefName: "main",
    isCrossRepository: false,
    labels: [IN_PROGRESS],
    head: "a1b2c3d4e5",
    mergeable: "MERGEABLE",
  };
  const merge: AfterReview = { action: "merge", commit: "a1b2c3d4e5", reason: "Both passed." };
  const at = (time: string) => `2026-12-23T${time}:00Z`;
  const claimed = [{ label: REVIEW, at: at("10:00") }, { label: IN_PROGRESS, at: at("10:01") }];
  const single = (overrides: Partial<ReviewRunFacts> = {}, labels = PULL_REQUEST.labels) =>
    afterReviewRun(run({ pullRequest: { ...PULL_REQUEST, labels }, labelsAdded: claimed, waited: merge, ...overrides }));

  test("goes on as the wait for CI ended", () => {
    assert.deepEqual(single(), merge);
  });

  test("a wait that was cancelled, failed or ran out of time stops, since nothing would start the next step", () => {
    const step = single({ waited: null });

    assert.equal(step.action, "stop");
    assert.match(step.reason, /waiting for CI after it failed, was cancelled or ran out of time.*Re-add `agent:review`/);
  });

  test("a run that did not get as far as a review stops, whatever its result says", () => {
    assert.equal(single({ jobs: { claim: "success", review: "cancelled", push: "skipped" }, waited: null }).action, "stop");
    assert.equal(single({ push: { decision: "push", reason: "", fallback: true, fallbackUrl: "" }, waited: null }).action, "stop");
  });

  test("needs-a-human added since the wait's last look keeps the merge from starting", () => {
    const step = single({ labelsAdded: [...claimed, { label: PARKED, at: at("11:00") }] }, [IN_PROGRESS, PARKED]);

    assert.equal(step.action, "nothing");
  });

  const GOING_ON: AfterReview[] = [
    merge,
    { action: "ready", reason: "Yours." },
    { action: "review", reason: "Try 2 of 3." },
    { action: "implement", reason: "Try 2 of 3.", failedRun: 7 },
  ];

  test("a conflict that appeared since the wait's last look stops, since a label would start nothing on it", () => {
    for (const waited of GOING_ON) {
      const step = single({ waited, pullRequest: { ...PULL_REQUEST, mergeable: "CONFLICTING" } });

      assert.equal(step.action, "stop", waited.action);
      assert.match(step.reason, /^a1b2c3d conflicts with `main`/);
    }
  });

  test("a stop for a conflict, CI or a lost wait names the findings the review left, once", () => {
    const review = {
      ...run().review!,
      findings: [{ summary: "Which order for equal posts?", severity: "serious" as const, fixed: false, stop: null, answer: "By id." }],
    };
    const left = "review of a1b2c3d left 1 finding for the implementer: Which order for equal posts";
    const stops: Record<string, Partial<ReviewRunFacts>> = {
      "a conflict the wait met": { waited: { action: "stop", reason: "A conflict." } },
      "a conflict since": { waited: GOING_ON[3], pullRequest: { ...PULL_REQUEST, mergeable: "CONFLICTING" } },
      "no wait": { waited: null },
      "tries used up, which names them already": { waited: { action: "stop", usedUp: true, reason: `All 3 tries are used up, and the ${left}, so a person takes over.` } },
    };
    for (const [name, facts] of Object.entries(stops)) {
      const step = single({ review, ...facts });

      assert.equal(step.action, "stop", name);
      assert.equal(step.reason.split(left).length - 1, 1, `${name}: ${step.reason}`);
      assert.match(step.reason, /add `agent:implement`|`agent:implement` has its answers built/, name);
    }
    assert.doesNotMatch(single({ waited: { action: "stop", reason: "A conflict." } }).reason, /finding/);
  });

  test("a run cut short names them too, and offers agent:implement only when the verdict it reads was posted", () => {
    const review = { ...run().review!, findings: [{ summary: "A race", severity: "minor" as const, fixed: false, stop: null, answer: "Lock it." }] };
    const push = (decision: ReviewRunFacts["push"]["decision"]) => ({ decision, reason: "", fallback: false, fallbackUrl: "" });
    const failed = { claim: "success", review: "success", push: "failure" } as const;
    const cancelled = { ...failed, push: "cancelled" } as const;
    const reasons = (facts: Partial<ReviewRunFacts>) => single({ review, waited: null, ...facts }).reason;

    assert.match(reasons({ jobs: failed, push: push("refuse") }), /: A race\. `agent:implement` has its answers built\.$/);
    for (const facts of [{ jobs: failed, push: push("push") }, { jobs: failed, push: push(null) }, { jobs: cancelled, push: push(null) }]) {
      assert.match(reasons(facts), /: A race\. Its verdict may not have reached the pull request, so add `agent:review`, not `agent:implement`\.$/);
    }
  });

  test("a label does not go on while GitHub can't say whether there is a conflict; what needs none goes on", () => {
    const actions = GOING_ON.map((waited) => single({ waited, pullRequest: { ...PULL_REQUEST, mergeable: "UNKNOWN" } }).action);

    assert.deepEqual(actions, ["merge", "ready", "stop", "stop"]);
  });

  test("a commit pushed since the wait's last look goes to a fresh review, not ready or merged", () => {
    const pushed = { ...PULL_REQUEST, head: "0ddba11000" };
    for (const waited of GOING_ON.slice(0, 2)) {
      assert.deepEqual(single({ waited, pullRequest: pushed }), {
        action: "review",
        reason: "Try 2 of 3: 0ddba11 was pushed after the review of a1b2c3d, so a fresh review checks it.",
      });
    }
    assert.deepEqual(single({ waited: GOING_ON[3], pullRequest: pushed }), GOING_ON[3]);
  });

  test("merged or closed by hand meanwhile, nothing follows, even a stop", () => {
    const merged = { ...PULL_REQUEST, state: "MERGED" as const };

    assert.equal(single({ pullRequest: merged, waited: { action: "stop", reason: "CI." } }).action, "nothing");
    assert.equal(single({ pullRequest: merged, waited: null }).action, "nothing");
  });

  test("the stop once the tries are used up lists what each try was for, since the last stop only", () => {
    const step = single({
      waited: { action: "stop", usedUp: true, reason: "All 3 tries are used up." },
      labelsAdded: [{ label: PARKED, at: at("09:00") }, ...claimed],
      comments: [
        { body: "Try 2 of 3: from before.\n\nLogs", at: at("08:00") },
        { body: "Try 2 of 3: CI failed.\n\nThe log", at: at("10:10") },
        { body: "A person's comment.", at: at("10:20") },
        { body: "Try 3 of 3: a push.\n\nLogs", at: at("10:30") },
      ],
    });

    assert.match(step.reason, /^All 3 tries are used up\.\n\n- Try 2 of 3: CI failed\.\n- Try 3 of 3: a push\.\n\nAnswer in a comment/);
  });
});
