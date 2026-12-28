import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { IMPLEMENT, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { afterResults, whyLeftAlone, whyNotActedOn } from "./results.ts";
import {
  CI_URL,
  ciRun,
  green,
  HEAD,
  finalFacts as facts,
  REVIEWED,
} from "./test-facts.ts";

// What a failed CI run starts: fix-spec.test.ts. What keeps it a draft, or ready: final-pull-request.test.ts.

const DRAFT_MARKER = `\`factory:draft ${HEAD}\``;

describe("CI failing on the head", () => {
  const failing = (conclusion: string, pullRequest = {}) => afterResults(facts({ ci: ciRun(conclusion) }, pullRequest));

  test("a run that timed out fails too", () => {
    for (const conclusion of ["failure", "timed_out"]) assert.equal(failing(conclusion).action, "fix-spec", conclusion);
  });

  test("on a pull request with conflicts, waits for update-branch, whose merge gets its own CI", () => {
    assert.deepEqual(failing("failure", { mergeable: "CONFLICTING" }), {
      action: "wait",
      marker: DRAFT_MARKER,
      reason: "c0ffee0 conflicts with its base: agent-check-conflicts.yml starts update-branch, and CI on its merge asks again.",
    });
  });
});

describe("pull requests the factory leaves alone", () => {
  test("a person's branch", () => {
    assert.deepEqual(afterResults(facts({}, { headRefName: "fix-login" })), {
      action: "nothing",
      reason: "Its branch does not start `agent/`, so it is a person's.",
    });
  });

  test("a branch from a fork, even one named like the factory's", () => {
    assert.deepEqual(afterResults(facts({}, { isCrossRepository: true })), {
      action: "nothing",
      reason: "Its branch is in another repository, which the factory never pushes to.",
    });
  });

  test("one whose spec was not read, since it is no final one", () => {
    assert.deepEqual(afterResults(facts({ spec: null })), { action: "nothing", reason: "It is not a spec's final pull request." });
  });

  test("one that has needs-a-human", () => {
    assert.equal(afterResults(facts({}, { labels: [PARKED] })).action, "nothing");
  });

  test("a closed one", () => {
    assert.equal(afterResults(facts({}, { state: "MERGED" })).action, "nothing");
  });
});

describe("whether the pull request is the factory's, asked on its own when gathering the other facts failed", () => {
  test("a spec's final one is not, whatever its labels: its spec's own run waits for its CI", () => {
    for (const labels of [[], [IN_PROGRESS], [PARKED], [MERGE]]) {
      assert.match(whyNotActedOn(facts({}, { labels }).pullRequest) ?? "", /^It is a spec's final one/);
    }
  });

  test("one with agent:merge is left to its own step, so a failed CI run starts no fix behind it", () => {
    assert.deepEqual(afterResults(facts({}, { labels: [MERGE] })), {
      action: "nothing",
      reason: "It has `agent:merge`: merging it is agent-merge.yml's.",
    });
  });

  test("a ticket's is not acted on, a spec's or a single one, whatever CI says: its own runs start what follows", () => {
    for (const baseRefName of ["main", "agent/spec-100"]) {
      for (const labels of [[], [IN_PROGRESS], [PARKED], [REVIEW]]) {
        for (const ci of [green, ciRun("failure"), null]) {
          assert.deepEqual(afterResults(facts({ ci, spec: null }, { headRefName: "agent/issue-101-1", baseRefName, labels })), {
            action: "nothing",
            reason: "It is a ticket's: each run on it starts the next, or stops for a person.",
          });
        }
      }
    }
  });

  test("one with needs-a-human is not, nor a closed one", () => {
    assert.equal(
      whyLeftAlone(facts({}, { labels: [PARKED] }).pullRequest),
      "It has `needs-a-human`: a person decides what happens next.",
    );
    assert.equal(whyLeftAlone(facts({}, { state: "CLOSED" }).pullRequest), "The pull request is closed.");
  });
});

describe("waiting for a result", () => {
  test("while an agent's run is going, which asks again when it ends", () => {
    const started = { label: IN_PROGRESS, at: "2026-12-23T11:00:00Z" };
    assert.deepEqual(afterResults(facts({ labelsAdded: [started] }, { labels: [IN_PROGRESS] })), {
      action: "wait",
      reason: "It has `agent:in-progress`: an agent's run on it is going or about to start, and asks again when it ends.",
    });
  });

  test("while a loop label waits for its run to start", () => {
    const added = { label: IMPLEMENT, at: "2026-12-23T11:00:00Z" };
    assert.equal(afterResults(facts({ labelsAdded: [added] }, { labels: [IMPLEMENT] })).action, "wait");
  });

  test("a loop label added after the last agent's run started waits for its own run", () => {
    const step = afterResults(
      facts(
        {
          labelsAdded: [
            { label: IN_PROGRESS, at: "2026-12-23T10:00:00Z" },
            { label: IMPLEMENT, at: "2026-12-23T10:30:00Z" },
          ],
        },
        { labels: [IMPLEMENT] },
      ),
    );

    assert.equal(step.action, "wait");
  });
});

describe("a loop label whose run never started", () => {
  // It went on while the pull request conflicted, so it started nothing; update-branch then ran, and ended.
  const lost = { label: IMPLEMENT, at: "2026-12-23T10:30:00Z" };
  const updateStarted = { label: IN_PROGRESS, at: "2026-12-23T10:40:00Z" };
  const orphaned = facts(
    { labelsAdded: [lost, updateStarted] },
    { labels: [IMPLEMENT] },
  );

  test("is put back, announced as the factory's, once another run has started since it went on", () => {
    assert.deepEqual(afterResults(orphaned), {
      action: "retry",
      label: "agent:implement",
      marker: "`factory:round retry agent:implement`",
      reason:
        "`agent:implement` went on before the last agent's run on the pull request started, and is still on, so its own run never started: GitHub starts none on a pull request with conflicts, and drops a waiting run when another queues behind it. It goes on again.",
    });
  });

  test("a review whose waiting run another run in the pull request's group replaced is put back", () => {
    // Review, implement-pr and update-branch share agent-pr-<n>; a run queued there replaces one already waiting.
    const running = { label: IN_PROGRESS, at: "2026-12-23T10:00:00Z" };
    const review = { label: REVIEW, at: "2026-12-23T10:10:00Z" };
    const updateStarted = { label: IN_PROGRESS, at: "2026-12-23T10:30:00Z" };
    const step = afterResults(
      facts({ labelsAdded: [running, review, updateStarted] }, { labels: [REVIEW] }),
    );

    assert.equal(step.action === "retry" && step.label, "agent:review");
  });

  test("waits while the pull request conflicts with its base, since the label would start nothing", () => {
    assert.equal(afterResults({ ...orphaned, pullRequest: { ...orphaned.pullRequest, mergeable: "CONFLICTING" } }).action, "wait");
  });

  test("waits while another loop label's run is still to start, which asks again when it ends", () => {
    const review = { label: REVIEW, at: "2026-12-23T10:45:00Z" };
    const step = afterResults({
      ...orphaned,
      pullRequest: { ...orphaned.pullRequest, labels: [IMPLEMENT, REVIEW] },
      labelsAdded: [...orphaned.labelsAdded, review],
    });

    assert.equal(step.action, "wait");
  });
});

describe("waiting for a result, continued", () => {
  test("a failure for an older commit does not count for the head", () => {
    assert.deepEqual(afterResults(facts({ ci: ciRun("failure", REVIEWED) })), {
      action: "wait",
      marker: DRAFT_MARKER,
      reason: "CI has no result for c0ffee0, the head, yet; its run asks again when it ends.",
    });
  });

  test("while CI runs on the head", () => {
    assert.equal(afterResults(facts({ ci: ciRun(null) })).action, "wait");
  });
});

describe("CI that ended without a result on the head", () => {
  for (const conclusion of ["cancelled", "startup_failure", "action_required", "neutral", "skipped", "stale"]) {
    test(`\`${conclusion}\` stops for a person, who re-runs it`, () => {
      assert.deepEqual(afterResults(facts({ ci: ciRun(conclusion) })), {
        action: "stop",
        failingLog: false,
        reason:
          `[CI](${CI_URL}) on \`c0ffee0\` ended \`${conclusion}\`, which says nothing about the code. ` +
          "Re-run it, then take `needs-a-human` off.",
      });
    });
  }

  test("on an older commit, such as one a newer push cancelled, is ignored", () => {
    assert.equal(afterResults(facts({ ci: ciRun("cancelled", REVIEWED) })).action, "wait");
  });
});

describe("CI green on the head", () => {
  test("with conflicts, waits for update-branch, since it cannot merge", () => {
    assert.equal(afterResults(facts({}, { mergeable: "CONFLICTING" })).action, "wait");
  });
});
