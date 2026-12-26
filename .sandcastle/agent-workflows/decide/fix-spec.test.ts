import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { mayFixSpec } from "./fix-spec.ts";
import { mergeOrLeave } from "./merge.ts";
import { resultsAnswer, WAIT_LIMIT } from "./results.ts";
import {
  after,
  askedForFix,
  CI_URL,
  ciRun,
  finalFacts,
  fixPullRequest,
  HEAD,
  intoSpecBranch,
  markedReady,
  passedReview,
  resultFacts,
  specProgress,
} from "./test-facts.ts";
import { IMPLEMENT, IN_PROGRESS, PARKED } from "./factory.ts";

const OLDEST = "1111111111111111111111111111111111111111";
const OLDER = "2222222222222222222222222222222222222222";
const EARLIEST = "2026-12-23T09:30:00Z";
const EARLIER = "2026-12-23T10:30:00Z";
const ASKED = "2026-12-23T07:00:00Z";
const PAST_THE_LIMIT = after(ASKED, WAIT_LIMIT + 60_000);

const failed = ciRun("failure");
/** Its fix's pull request, opened after EARLIER and merged before CI's run on the head. */
const withFix = (overrides: Parameters<typeof fixPullRequest>[0]) =>
  specProgress({ pullRequests: [intoSpecBranch(), fixPullRequest({ closedAt: "2026-12-23T11:20:00Z", ...overrides })] });

describe("CI failing on a spec's final pull request", () => {
  test("asks for a small pull request that fixes it, and makes the final one a draft", () => {
    assert.deepEqual(resultsAnswer(finalFacts({ ci: failed })), {
      action: "fix-spec",
      round: 1,
      marker: `\`factory:fix ${HEAD}\`\n\`factory:draft ${HEAD}\``,
      reason:
        "Round 1 of 2: CI failed on c0ffee0, so a small pull request into spec #100's branch, which belongs to no ticket, fixes it.",
      draft: true,
      passed: false,
    });
  });

  test("never asks for the implementer on the final one, whatever the round", () => {
    const rounds = [[], [askedForFix(1, OLDER, EARLIER)], [askedForFix(1, OLDEST, EARLIEST), askedForFix(2, OLDER, EARLIER)]];
    for (const comments of rounds) {
      const answer = resultsAnswer(finalFacts({ ci: failed, comments, spec: withFix({ state: "MERGED" }) }));

      assert.notEqual(answer.action, "fix-ci");
      assert.ok(!JSON.stringify(answer).includes(IMPLEMENT), answer.reason);
    }
  });

  test("waits for update-branch while it conflicts with main, whose merge gets its own CI", () => {
    assert.equal(resultsAnswer(finalFacts({ ci: failed }, { mergeable: "CONFLICTING" })).action, "wait");
  });
});

describe("only one fix is asked for at a time", () => {
  const asked = askedForFix(1, HEAD, "2026-12-23T11:35:00Z");

  test("while the run that makes it has not started, a draft", () => {
    const answer = resultsAnswer(finalFacts({ ci: failed, comments: [asked] }));

    assert.deepEqual([answer.action, answer.draft], ["wait", true]);
    assert.match(answer.reason, /^The fix for c0ffee0 was asked for/);
  });

  test("nor when CI fails on a newer head before that run starts", () => {
    assert.equal(resultsAnswer(finalFacts({ ci: failed, comments: [{ ...asked, ...askedForFix(1, OLDER, asked.at) }] })).action, "wait");
  });

  test("while that run is going", () => {
    const started = { label: IN_PROGRESS, at: "2026-12-23T11:40:00Z" };
    const answer = resultsAnswer(finalFacts({ ci: failed, comments: [asked], labelsAdded: [started] }, { labels: [IN_PROGRESS] }));

    assert.deepEqual([answer.action, answer.draft], ["wait", true]);
  });

  test("while its pull request is open, however long, a draft", () => {
    const comments = [askedForFix(1, HEAD, "2026-12-20T11:35:00Z")];
    const answer = resultsAnswer(finalFacts({ ci: failed, comments, spec: withFix({ state: "OPEN", closedAt: null }) }));

    assert.deepEqual([answer.action, answer.draft], ["wait", true]);
    assert.match(answer.reason, /open: pull request #805/);
  });

  test("when it merged, but GitHub still gives the head from before the merge", () => {
    const answer = resultsAnswer(
      finalFacts({
        now: after(PAST_THE_LIMIT, 60_000),
        ci: failed,
        comments: [askedForFix(1, HEAD, ASKED)],
        spec: withFix({ createdAt: after(ASKED, 60_000), closedAt: PAST_THE_LIMIT }),
      }),
    );

    assert.equal(answer.action, "wait");
  });

  test("and a run that never opened one stops for a person after the limit", () => {
    const answer = resultsAnswer(finalFacts({ now: PAST_THE_LIMIT, ci: failed, comments: [askedForFix(1, HEAD, ASKED)] }));

    assert.deepEqual([answer.action, answer.draft], ["stop", true]);
    assert.match(answer.reason, /^Waited since 07:00 UTC on 2026-12-23 for the run that fixes c0ffee0, which opened no pull request\. /);
  });
});

describe("once a fix merged", () => {
  const asked = askedForFix(1, OLDER, EARLIER);
  const spec = withFix({ state: "MERGED" });

  test("the final pull request goes ready when its own CI is green, not before", () => {
    assert.equal(resultsAnswer(finalFacts({ ci: null, comments: [asked], spec })).draft, true);
    assert.equal(resultsAnswer(finalFacts({ comments: [asked], spec })).action, "mark-ready");
  });

  test("goes ready for a commit marked ready before, whose CI failed and then passed when run again", () => {
    const again = { ...askedForFix(1, HEAD, "2026-12-23T11:35:00Z") };

    assert.equal(resultsAnswer(finalFacts({ comments: [markedReady(HEAD, "2026-12-23T11:00:00Z"), again] })).action, "mark-ready");
  });

  test("CI failing again asks for the second fix", () => {
    const answer = resultsAnswer(finalFacts({ ci: failed, comments: [asked], spec }));

    assert.equal(answer.action === "fix-spec" && answer.round, 2);
  });

  test("once the rounds are used up, stops for a person with each round and the failing log", () => {
    const comments = [askedForFix(1, OLDEST, EARLIEST), askedForFix(2, OLDER, EARLIER)];

    assert.deepEqual(resultsAnswer(finalFacts({ ci: failed, comments, spec })), {
      action: "stop",
      failingLog: true,
      reason: [
        "The 2 extra rounds are used up, and CI failed again on c0ffee0, so a person takes over. The rounds:",
        "",
        "- Round 1 of 2: CI failed on 1111111.",
        "- Round 2 of 2: CI failed on 2222222.",
        "- This CI run: failed on c0ffee0.",
      ].join("\n"),
      todo:
        "Fix it in a pull request into the spec's branch, then take `needs-a-human` off this one. " +
        "Taken off with CI still failing, the factory tries again, with the rounds counted from the start.",
      draft: true,
      passed: false,
    });
  });

  test("a person who takes needs-a-human off starts the count again", () => {
    const comments = [askedForFix(1, OLDEST, EARLIEST), askedForFix(2, OLDER, EARLIER)];
    const answer = resultsAnswer(finalFacts({ ci: failed, comments, spec, labelsAdded: [{ label: PARKED, at: "2026-12-23T11:32:00Z" }] }));

    assert.equal(answer.action === "fix-spec" && answer.round, 1);
  });
});

describe("a fix a person closes without merging", () => {
  const asked = askedForFix(1, HEAD, EARLIER);
  const spec = withFix({ state: "CLOSED" });

  test("is not made again: the final pull request waits for them", () => {
    const answer = resultsAnswer(finalFacts({ ci: failed, comments: [asked], spec }));

    assert.deepEqual([answer.action, answer.draft], ["stop", true]);
    assert.match(answer.reason, /^The fix for the failed CI, #805, was closed without merging, so a person decides\. /);
  });

  test("until they take needs-a-human off", () => {
    const labelsAdded = [{ label: PARKED, at: "2026-12-23T11:32:00Z" }];

    assert.equal(resultsAnswer(finalFacts({ ci: failed, comments: [asked], spec, labelsAdded })).action, "fix-spec");
  });

  test("does not hold up a green CI", () => {
    assert.equal(resultsAnswer(finalFacts({ comments: [asked], spec })).action, "mark-ready");
  });
});

describe("a pull request that is not the fix", () => {
  test("is not taken for it: a ticket's, a review's fallback branch, or an older fix", () => {
    const comments = [askedForFix(1, HEAD, "2026-12-23T11:35:00Z")];
    const others = [
      intoSpecBranch({ number: 806, state: "CLOSED", createdAt: "2026-12-23T11:40:00Z" }),
      fixPullRequest({ number: 807, state: "CLOSED", headRefName: "agent/fix-100-7-8", createdAt: "2026-12-23T11:40:00Z" }),
      fixPullRequest({ state: "CLOSED", createdAt: "2026-12-23T08:00:00Z" }),
    ];
    for (const other of others) {
      const spec = specProgress({ pullRequests: [other] });

      assert.equal(resultsAnswer(finalFacts({ ci: failed, comments, spec })).action, "wait", other.headRefName);
    }
  });
});

describe("a run that makes a fix", () => {
  const run = (pullRequest = {}, open: { number: number; headRefName: string }[] = []) =>
    mayFixSpec({
      pullRequest: { state: "OPEN", headRefName: "agent/spec-100", isCrossRepository: false, labels: [], ...pullRequest },
      open,
      runId: "7",
    });

  test("makes it on a branch of its own, for the spec's branch", () => {
    assert.deepEqual(run(), {
      action: "fix",
      spec: 100,
      base: "agent/spec-100",
      branch: "agent/fix-100-7",
      reason: "CI failed on spec #100's final pull request, and no fix for it is open.",
    });
  });

  test("on a branch the next answers know for a fix", () => {
    const answer = run();
    const headRefName = answer.action === "fix" ? answer.branch : "";
    const comments = [askedForFix(1, HEAD, EARLIER)];
    const spec = specProgress({ pullRequests: [fixPullRequest({ state: "CLOSED", headRefName })] });

    assert.match(resultsAnswer(finalFacts({ ci: failed, comments, spec })).reason, /#805, was closed without merging/);
  });

  test("makes none while another is open, though one for a ticket is no reason", () => {
    const ticketsOwn = { number: 806, headRefName: "agent/issue-101-1" };

    assert.equal(run({}, [ticketsOwn]).action, "fix");
    assert.deepEqual(run({}, [ticketsOwn, { number: 805, headRefName: "agent/fix-100-6" }]), {
      action: "refuse",
      reason: "#805 already fixes the failed CI and is open.",
    });
  });

  test("makes none for a pull request that is closed, a person's, stopped, or not a spec's final one", () => {
    for (const pullRequest of [
      { state: "MERGED" },
      { headRefName: "spec/100" },
      { labels: [PARKED] },
      { headRefName: "agent/issue-101-1" },
      { isCrossRepository: true },
    ]) {
      assert.equal(run(pullRequest).action, "refuse", JSON.stringify(pullRequest));
    }
  });
});

test("a fix's pull request merges on a passing review and a green CI, and closes no ticket its text goes on to name", () => {
  const facts = resultFacts({ ci: ciRun("success"), comments: [passedReview(HEAD)] }, { headRefName: "agent/fix-100-7", baseRefName: "agent/spec-100" });
  const body = "Fixes #100 as a whole, not one of its tickets: CI failed on its final pull request, #900.\n\n---\n\nFixes #101's test.";
  const answer = mergeOrLeave({ ...facts, files: [], changedFiles: 0, mergeSwitch: "", isDraft: true, body, specWork: null, finalPullRequest: null });

  assert.deepEqual(answer.action === "merge" && answer.intoSpec, { spec: 100, ticket: null });
});
