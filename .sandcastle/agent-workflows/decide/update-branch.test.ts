import { test } from "node:test";
import assert from "node:assert/strict";
import { IN_PROGRESS, MERGE as MERGE_LABEL, PARKED, REVIEW } from "./factory.ts";
import { afterUpdate, checkConflicts, mayUpdate, type OpenPullRequest, type UpdatedFacts } from "./update-branch.ts";

const STARTED_FROM = "5a5a000000000000000000000000000000000000";
const MERGE = "3e3e000000000000000000000000000000000000";

/** A clean merge pushed onto a person's pull request, each test overriding what it is about. */
function updated(overrides: Partial<UpdatedFacts> = {}): UpdatedFacts {
  return { headRefName: "my-feature", decision: "push", agentChangedFiles: [], labels: [], startedFrom: STARTED_FROM, head: MERGE, ...overrides };
}

/** The final pull request of spec #<number>. */
function pullRequest(number: number, overrides: Partial<OpenPullRequest> = {}): OpenPullRequest {
  return {
    number,
    headRefName: `agent/spec-${number}`,
    baseRefName: "main",
    isCrossRepository: false,
    mergeable: "MERGEABLE",
    labels: [],
    ...overrides,
  };
}

const FINAL = { headRefName: "agent/spec-100", baseRefName: "main" };

const numbers = (entries: { number: number }[]) => entries.map(({ number }) => number);

test("updates each spec's final pull request that conflicts with its base, and leaves the mergeable ones", () => {
  const check = checkConflicts([
    pullRequest(301, { mergeable: "CONFLICTING" }),
    pullRequest(302),
    pullRequest(303, { mergeable: "CONFLICTING" }),
  ]);

  assert.deepEqual(numbers(check.update), [301, 303]);
  assert.deepEqual(numbers(check.leave), [302]);
  assert.deepEqual(check.recheck, []);
});

test("asks again about a pull request whose mergeability GitHub has not worked out yet", () => {
  const check = checkConflicts([pullRequest(304, { mergeable: "UNKNOWN" })]);

  assert.deepEqual(numbers(check.recheck), [304]);
  assert.deepEqual(check.update, []);
  assert.deepEqual(check.leave, []);
});

test("never updates a person's pull request, nor one from another repository, whatever its mergeability", () => {
  const check = checkConflicts([
    pullRequest(305, { headRefName: "fix-login", mergeable: "CONFLICTING" }),
    pullRequest(306, { headRefName: "try-new-charts", mergeable: "UNKNOWN" }),
    pullRequest(307, { isCrossRepository: true, mergeable: "CONFLICTING" }),
  ]);

  assert.deepEqual(check.update, []);
  assert.deepEqual(check.recheck, []);
  assert.deepEqual(check.leave, [
    { number: 305, reason: "Its branch does not start `agent/`, so it is a person's." },
    { number: 306, reason: "Its branch does not start `agent/`, so it is a person's." },
    { number: 307, reason: "Its branch is in another repository, which the factory never pushes to." },
  ]);
});

test("leaves a conflicting pull request the factory stopped on, or that an agent is working on", () => {
  const check = checkConflicts([
    pullRequest(308, { mergeable: "CONFLICTING", labels: [PARKED] }),
    pullRequest(309, { mergeable: "CONFLICTING", labels: [IN_PROGRESS] }),
  ]);

  assert.deepEqual(check.update, []);
  assert.deepEqual(check.leave, [
    {
      number: 308,
      reason:
        "It has `needs-a-human`: a person decides what happens next.",
    },
    { number: 309, reason: "An agent is working on it now; the next check looks again." },
  ]);
});

test("leaves a conflicting pull request with agent:merge to its own step", () => {
  const check = checkConflicts([
    pullRequest(310, { mergeable: "CONFLICTING", labels: [MERGE_LABEL] }),
    pullRequest(311, { mergeable: "UNKNOWN", labels: [MERGE_LABEL] }),
  ]);

  assert.deepEqual([check.update, check.recheck, numbers(check.leave)], [[], [], [310, 311]]);
});

test("a run started for an open pull request whose branch is in this repository updates it", () => {
  for (const branches of [FINAL, { ...FINAL, headRefName: "my-feature" }]) {
    assert.equal(mayUpdate({ ...branches, state: "OPEN", isCrossRepository: false }).action, "update");
  }
});

test("a run started for a closed or merged pull request, or one from another repository, refuses it", () => {
  assert.deepEqual(mayUpdate({ ...FINAL, state: "CLOSED", isCrossRepository: false }), {
    action: "refuse",
    reason: "The pull request is closed, so there is nothing to bring up to date.",
  });
  assert.deepEqual(mayUpdate({ ...FINAL, state: "MERGED", isCrossRepository: false }), {
    action: "refuse",
    reason: "The pull request is merged, so there is nothing to bring up to date.",
  });
  assert.deepEqual(mayUpdate({ ...FINAL, state: "OPEN", isCrossRepository: true }), {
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
