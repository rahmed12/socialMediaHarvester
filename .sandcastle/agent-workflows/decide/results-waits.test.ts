import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { IMPLEMENT, IN_PROGRESS, PARKED, REVIEW } from "./factory.ts";
import {
  afterResults,
  factoryPullRequests,
  resultsAnswer,
  WAIT_LIMIT,
  type ResultFacts,
  type ResultStep,
} from "./results.ts";
import {
  after,
  CI_URL,
  ciRun,
  green,
  HEAD,
  markedReady,
  NOW,
  passedReview,
  resultFacts as facts,
  REVIEWED,
} from "./test-facts.ts";

// Waits, how long they may last, and what asks again: agent-ci-result.yml's hourly run.

describe("mergeability GitHub has not worked out yet", () => {
  const unknown = { mergeable: "UNKNOWN" as const };

  test("is no pass, though both results pass", () => {
    assert.equal(afterResults(facts({ ci: green, comments: [passedReview(HEAD)] }, unknown)).action, "wait");
  });

  test("starts no CI fix, which a conflict would leave unstarted", () => {
    assert.equal(afterResults(facts({}, unknown)).action, "wait");
  });

  test("starts no fresh review", () => {
    assert.equal(afterResults(facts({ ci: green }, unknown)).action, "wait");
  });

  test("puts no lost label back", () => {
    const lost = { label: IMPLEMENT, at: "2026-12-23T10:30:00Z" };
    const updateStarted = { label: IN_PROGRESS, at: "2026-12-23T10:40:00Z" };
    const step = afterResults(
      facts({ labelsAdded: [lost, updateStarted] }, { ...unknown, labels: [IMPLEMENT] }),
    );

    assert.deepEqual(step, {
      action: "wait",
      reason: "GitHub has not worked out yet whether c0ffee0 merges with its base, so nothing acts on it; the hourly run asks again.",
    });
  });
});

describe("a wait that lasts too long stops for a person", () => {
  const SINCE = "2026-12-23T14:02:00Z";
  const nowAfter = (ms: number) => after(SINCE, ms);
  const reasons: { waitingFor: string; facts: (now: string) => ResultFacts; stop: string }[] = [
    {
      waitingFor: "the run that put agent:in-progress on, from when it went on",
      facts: (now) =>
        facts({ now, labelsAdded: [{ label: IN_PROGRESS, at: SINCE }] }, { labels: [IN_PROGRESS] }),
      stop:
        "Waited since 14:02 UTC on 2026-12-23 for the run or session that put `agent:in-progress` on to end. " +
        "If nothing is working on it any more, take `agent:in-progress` off, then take `needs-a-human` off.",
    },
    {
      waitingFor: "a loop label's run, from when the label went on",
      facts: (now) => facts({ now, labelsAdded: [{ label: REVIEW, at: SINCE }] }, { labels: [REVIEW] }),
      stop:
        "Waited since 14:02 UTC on 2026-12-23 for `agent:review`'s run, which has not started. " +
        "Take the label off and put it on again to try again, then take `needs-a-human` off.",
    },
    {
      waitingFor: "update-branch on a conflict, from when the base last moved",
      facts: (now) =>
        facts({ now }, { mergeable: "CONFLICTING", headCommittedAt: "2026-12-23T10:00:00Z", baseCommittedAt: SINCE }),
      stop:
        "Waited since 14:02 UTC on 2026-12-23 for update-branch to merge the base into c0ffee0, which conflicts with it. " +
        "Start it by hand, `gh workflow run agent-update-branch.yml --ref main -f pr=900`, then take `needs-a-human` off.",
    },
    {
      waitingFor: "update-branch on a conflict, from when the pull request opened on older commits",
      facts: (now) =>
        facts(
          { now, ci: null },
          {
            mergeable: "CONFLICTING",
            createdAt: SINCE,
            headCommittedAt: "2026-12-20T10:00:00Z",
            baseCommittedAt: "2026-12-20T09:00:00Z",
          },
        ),
      stop:
        "Waited since 14:02 UTC on 2026-12-23 for update-branch to merge the base into c0ffee0, which conflicts with it. " +
        "Start it by hand, `gh workflow run agent-update-branch.yml --ref main -f pr=900`, then take `needs-a-human` off.",
    },
    {
      waitingFor: "CI to start on the head, from when the pull request opened on an older commit",
      facts: (now) => facts({ now, ci: null }, { createdAt: SINCE, headCommittedAt: "2026-12-20T10:00:00Z" }),
      stop:
        "Waited since 14:02 UTC on 2026-12-23 for CI to start on c0ffee0. " +
        "Start it, by pushing to the branch or closing and reopening the pull request, then take `needs-a-human` off.",
    },
    {
      waitingFor: "GitHub's word on whether it merges, from when the head last moved",
      facts: (now) =>
        facts({ now, ci: green }, { mergeable: "UNKNOWN", headCommittedAt: SINCE, baseCommittedAt: "2026-12-23T09:00:00Z" }),
      stop:
        "Waited since 14:02 UTC on 2026-12-23 for GitHub to work out whether c0ffee0 merges with its base. " +
        "Take `needs-a-human` off to ask again.",
    },
    {
      waitingFor: "CI to start on the head, from when its commit was made",
      facts: (now) => facts({ now, ci: null }, { headCommittedAt: SINCE }),
      stop:
        "Waited since 14:02 UTC on 2026-12-23 for CI to start on c0ffee0. " +
        "Start it, by pushing to the branch or closing and reopening the pull request, then take `needs-a-human` off.",
    },
    {
      waitingFor: "CI's run on the head, from when it started",
      facts: (now) => facts({ now, ci: { ...ciRun(null), startedAt: SINCE } }),
      stop:
        `Waited since 14:02 UTC on 2026-12-23 for [CI's run](${CI_URL}) on c0ffee0, which has not finished. ` +
        "Cancel it and re-run it, then take `needs-a-human` off.",
    },
  ];

  for (const { waitingFor, facts: at, stop } of reasons) {
    test(`waiting for ${waitingFor}: waits just under the limit`, () => {
      assert.equal(afterResults(at(nowAfter(WAIT_LIMIT - 60_000))).action, "wait");
    });

    test(`waiting for ${waitingFor}: stops just over it, saying what it waited for and since when`, () => {
      assert.deepEqual(afterResults(at(nowAfter(WAIT_LIMIT + 60_000))), { action: "stop", failingLog: false, reason: stop });
    });
  }

  test("the limit is longer than a run on a pull request can take, its jobs' timeouts together", () => {
    for (const workflow of ["agent-review.yml", "agent-implement-pr.yml", "agent-update-branch.yml"]) {
      const text = readFileSync(new URL(`../../../.github/workflows/${workflow}`, import.meta.url), "utf8");
      // Review's wait for CI is on single tickets' pull requests only, which this limit is not for.
      const onASpecs = text.replace(/^  ci:\n[\s\S]*?(?=^  finish:$)/m, "");
      const minutes = [...onASpecs.matchAll(/^\s+timeout-minutes: (\d+)$/gm)].reduce((sum, [, n]) => sum + Number(n), 0);

      assert.ok(minutes > 0 && minutes * 60 * 1000 < WAIT_LIMIT, `${workflow}: ${minutes} minutes`);
    }
  });
});

describe("a small pull request that conflicts with its spec's branch", () => {
  const TOO_LONG_AGO = after(NOW, -WAIT_LIMIT - 60_000);
  const conflicting = (baseCommittedAt: string) =>
    afterResults(
      facts(
        { ci: green, comments: [passedReview(HEAD)] },
        // The head is older than the limit, so only the spec's branch moving explains a wait.
        { baseRefName: "agent/spec-100", mergeable: "CONFLICTING", headCommittedAt: TOO_LONG_AGO, baseCommittedAt },
      ),
    );

  test("waits for update-branch, timed from when the spec's branch moved", () => {
    const step = conflicting("2026-12-23T11:00:00Z");

    assert.equal(step.action, "wait");
    assert.match(step.reason, /agent-check-conflicts\.yml starts update-branch/);
  });

  test("stops for a person once update-branch has not come for too long", () => {
    assert.equal(conflicting(TOO_LONG_AGO).action, "stop");
  });
});

describe("making the pull request a draft again", () => {
  const lost = facts(
    {
      labelsAdded: [
        { label: IMPLEMENT, at: "2026-12-23T10:30:00Z" },
        { label: IN_PROGRESS, at: "2026-12-23T10:40:00Z" },
      ],
    },
    { labels: [IMPLEMENT] },
  );
  const answers: [ResultStep["action"], ResultFacts, boolean][] = [
    ["fix-ci", facts(), true],
    ["review-again", facts({ ci: green }), true],
    ["stop", facts({ ci: ciRun("cancelled") }), true],
    ["wait", facts({ ci: ciRun(null) }), false],
    ["retry", lost, false],
    ["mark-ready", facts({ ci: green, comments: [passedReview(HEAD)] }), false],
    ["nothing", facts({}, { headRefName: "fix-login" }), false],
  ];

  for (const [action, at, draft] of answers) {
    test(`${action}: ${draft ? "does" : "does not, so a wait leaves a person's ready alone"}`, () => {
      const answer = resultsAnswer(at);

      assert.deepEqual(answer, { ...afterResults(at), draft, passed: action === "mark-ready" });
      assert.equal(answer.action, action);
    });
  }
});

describe("marking a commit ready once", () => {
  const passing = (comments: ResultFacts["comments"], labelsAdded: ResultFacts["labelsAdded"] = []) =>
    facts({ ci: green, comments: [passedReview(HEAD), ...comments], labelsAdded });

  test("a later pass for a commit the factory marked ready leaves ready alone, so a person's draft stays one", () => {
    assert.deepEqual(resultsAnswer(passing([markedReady(HEAD)])), {
      action: "nothing",
      markedReady: true,
      reason:
        "The review passed and CI is green, both for c0ffee0. The factory marked it ready already, so a draft since is a person's.",
      draft: false,
      // Still passed, so the merge is decided again: one GitHub refused before is tried again.
      passed: true,
    });
  });

  test("an older commit marked ready does not count for the head", () => {
    assert.equal(afterResults(passing([markedReady(REVIEWED)])).action, "mark-ready");
  });

  for (const label of [IMPLEMENT, REVIEW, PARKED]) {
    test(`\`${label}\` going on since, as each answer that makes it a draft again does, marks it ready again`, () => {
      const since = { label, at: "2026-12-23T11:55:00Z" };
      const passedAgain = { ...passedReview(HEAD), at: "2026-12-23T11:58:00Z" };

      assert.equal(afterResults(passing([markedReady(HEAD), passedAgain], [since])).action, "mark-ready");
    });
  }

  test("a ready marker quoted inside a comment, not ending it, does not count", () => {
    const quoted = { body: `${markedReady(HEAD).body}\n\nQuoted above.`, at: "2026-12-23T11:50:00Z" };

    assert.equal(afterResults(passing([quoted])).action, "mark-ready");
  });
});

describe("the hourly run", () => {
  test("asks about every open factory pull request, a running one included, and no other", () => {
    const pr = (number: number, overrides: Partial<Parameters<typeof factoryPullRequests>[0][number]> = {}) => ({
      number,
      state: "OPEN" as const,
      headRefName: `agent/issue-${number}-1`,
      baseRefName: "agent/spec-100",
      isCrossRepository: false,
      labels: [],
      ...overrides,
    });

    assert.deepEqual(
      factoryPullRequests([
        pr(1),
        pr(2, { labels: [IN_PROGRESS] }),
        pr(3, { headRefName: "fix-login" }),
        pr(4, { isCrossRepository: true }),
        pr(5, { labels: [PARKED] }),
        pr(6, { baseRefName: "main" }),
      ]),
      [1, 2],
    );
  });
});
