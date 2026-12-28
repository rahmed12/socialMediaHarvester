import { test } from "node:test";
import assert from "node:assert/strict";
import { PARKED, REVIEW } from "./factory.ts";
import { afterUpdate, checkConflicts, mayUpdate, type OpenPullRequest, type UpdatedFacts } from "./update-branch.ts";

const STARTED_FROM = "5a5a000000000000000000000000000000000000";
const MERGE = "3e3e000000000000000000000000000000000000";

/** A clean merge pushed onto a person's pull request, each test overriding what it is about. */
function updated(overrides: Partial<UpdatedFacts> = {}): UpdatedFacts {
  return { headRefName: "my-feature", decision: "push", agentChangedFiles: [], labels: [], startedFrom: STARTED_FROM, head: MERGE, ...overrides };
}

/** The conflicting final pull request of spec #<number>. */
function pullRequest(number: number, overrides: Partial<OpenPullRequest> = {}): OpenPullRequest {
  return {
    number,
    headRefName: `agent/spec-${number}`,
    baseRefName: "main",
    isCrossRepository: false,
    mergeable: "CONFLICTING",
    labels: [],
    ...overrides,
  };
}

const PERSONS = { headRefName: "my-feature", baseRefName: "main" };

test("the check for conflicts leaves every pull request alone: a spec's final one is settled by a person", () => {
  const check = checkConflicts([
    pullRequest(301),
    pullRequest(302, { mergeable: "UNKNOWN" }),
    pullRequest(303, { labels: [PARKED] }),
    pullRequest(305, { headRefName: "fix-login" }),
    pullRequest(307, { isCrossRepository: true }),
  ]);

  assert.deepEqual([check.update, check.recheck], [[], []]);
  assert.deepEqual(check.leave.map(({ number }) => number), [301, 302, 303, 305, 307]);
  assert.match(check.leave[0].reason, /^It is a spec's final one/);
});

test("a run started for an open pull request whose branch is in this repository updates it", () => {
  assert.equal(mayUpdate({ ...PERSONS, state: "OPEN", isCrossRepository: false }).action, "update");
});

test("a run started for a spec's final pull request refuses it, and says how to settle the conflict", () => {
  const { action, reason } = mayUpdate({ ...pullRequest(100), state: "OPEN" });

  assert.equal(action, "refuse");
  assert.match(reason, /do it on the branch, then add `agent:merge`/);
});

test("a run started for a closed or merged pull request, or one from another repository, refuses it", () => {
  assert.deepEqual(mayUpdate({ ...PERSONS, state: "CLOSED", isCrossRepository: false }), {
    action: "refuse",
    reason: "The pull request is closed, so there is nothing to bring up to date.",
  });
  assert.deepEqual(mayUpdate({ ...PERSONS, state: "MERGED", isCrossRepository: false }), {
    action: "refuse",
    reason: "The pull request is merged, so there is nothing to bring up to date.",
  });
  assert.deepEqual(mayUpdate({ ...PERSONS, state: "OPEN", isCrossRepository: true }), {
    action: "refuse",
    reason:
      "The pull request's branch is in another repository. The run checks out the branch's code and runs it with this repository's secrets, so it never runs on one.",
  });
});

test("a conflict the agent resolved is followed by a fresh review", () => {
  const answer = afterUpdate(updated({ agentChangedFiles: ["src/main/java/App.java"] }));

  assert.equal(answer.action, "review");
});

test("the review it starts is announced as the factory's, so the review loop neither restarts nor counts a round", () => {
  const answer = afterUpdate(updated({ agentChangedFiles: ["src/main/java/App.java"] }));

  assert.equal(answer.action === "review" && answer.marker, "`factory:round update agent:review`");
});

test("on a spec's final pull request the report also records the merge, since that is all the review covers", () => {
  const answer = afterUpdate(updated({ headRefName: "agent/spec-100", agentChangedFiles: ["src/main/java/App.java"] }));

  assert.equal(
    answer.action === "review" && answer.marker,
    `\`factory:round update agent:review\`\n\`factory:resolved ${MERGE} ${STARTED_FROM}\``,
  );
});

test("a clean merge into a spec's final pull request records no conflict to review", () => {
  const answer = afterUpdate(updated({ headRefName: "agent/spec-100" }));

  assert.deepEqual([answer.action, answer.marker], ["nothing", `\`factory:clean-merge ${MERGE} ${STARTED_FROM}\``]);
});

test("a clean merge is followed by no review, and keeps the review of the head it merged into", () => {
  const answer = afterUpdate(updated());

  assert.deepEqual(answer, {
    action: "nothing",
    reason: "A clean merge: nobody's code changed, so the review of the head it merged into still counts, and CI on the push is its check.",
    marker: `\`factory:clean-merge ${MERGE} ${STARTED_FROM}\``,
  });
});

test("a refused merge is followed by nothing, since nothing reached the pull request", () => {
  const answer = afterUpdate(
    updated({ decision: "refuse", agentChangedFiles: [".github/workflows/ci.yml"], labels: [REVIEW] }),
  );

  assert.deepEqual(answer, { action: "nothing", reason: "Nothing was pushed, so nothing on the pull request changed." });
});

test("a clean merge starts the review the pull request was waiting for, which its conflict kept from starting", () => {
  const answer = afterUpdate(updated({ labels: [REVIEW, "bug"] }));

  assert.deepEqual(answer, {
    action: "review",
    reason:
      "Its `agent:review` never started while it had conflicts; with them gone, it starts now.",
    marker: "`factory:round update agent:review`",
  });
});

test("a ticket's conflicting pull request is left to its own runs, whoever asks and wherever it goes", () => {
  for (const baseRefName of ["main", "agent/spec-100"]) {
    const tickets = pullRequest(1, { headRefName: "agent/issue-101-1", baseRefName, mergeable: "CONFLICTING" });

    assert.deepEqual(checkConflicts([tickets]).update, []);
    assert.equal(mayUpdate({ ...tickets, state: "OPEN" }).action, "refuse");
  }
});
