import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { CI_LIMIT, CI_START_LIMIT, MERGEABLE_LIMIT } from "./ci-wait.ts";
import { type FinalMergeFacts, type FinalStepFacts, finalMerge, finalStep, GITHUB_TOKEN_ACCOUNT } from "./final-step.ts";
import { MERGE, PARKED } from "./factory.ts";
import { after, CI_URL, ciAttempt, FIRST_TICKET, HEAD, NOW, PULL_REQUEST, pullRequestFor, SECOND_TICKET, spec, SPEC, specFacts, squashOf, ticket } from "./test-facts.ts";

const closed = [ticket(FIRST_TICKET, { state: "CLOSED" }), ticket(SECOND_TICKET, { state: "CLOSED" })];
/** On a commit whose CI was rerun already, so that a failure is real: rerun-ci.test.ts has the first one. */
const ci = (conclusion: string | null) => ciAttempt(2, conclusion);

/** Spec #100's final pull request, its head there for a minute, CI green on it and nothing of the spec open. */
function waiting(overrides: Partial<FinalStepFacts> = {}, pullRequest: Partial<FinalStepFacts["pullRequest"]> = {}): FinalStepFacts {
  return {
    now: NOW,
    headSince: after(NOW, -60_000),
    unknownSince: null,
    pullRequest: { state: "OPEN", head: HEAD, baseRefName: "main", mergeable: "MERGEABLE", labels: [], ...pullRequest },
    ci: ci("success"),
    rerun: null,
    spec: specFacts({ tickets: closed, newestPullRequest: { number: PULL_REQUEST, state: "OPEN" } }),
    ...overrides,
  };
}

const step = (...given: Parameters<typeof waiting>) => finalStep(waiting(...given));

describe("a spec's final pull request, while the spec's run waits on it", () => {
  test("is ready once CI passed on its newest commit and nothing of the spec is open", () => {
    assert.deepEqual(step(), {
      action: "ready",
      commit: HEAD,
      reason: `[CI](${CI_URL}) passed on c0ffee0. Every ticket of spec #100 is closed, and no pull request into its branch is open.`,
    });
  });

  test("waits while CI has not registered, runs, or was for an earlier commit, and while GitHub works out a conflict", () => {
    assert.equal(step({ ci: null }).action, "wait");
    assert.equal(step({ ci: ci(null) }).action, "wait");
    assert.equal(step({ ci: { ...ci("success"), commit: squashOf(801) } }).action, "wait");
    assert.equal(step({ unknownSince: NOW }, { mergeable: "UNKNOWN" }).action, "wait");
  });

  test("stops when CI failed, with its log, and says that no agent fixes it and which label to add where", () => {
    const stopped = step({ ci: ci("failure") });

    assert.equal(stopped.action, "stop");
    assert.equal(stopped.action === "stop" && stopped.failedRun, 7);
    assert.match(stopped.reason, /failed on c0ffee0[^]*Say what is wrong on the ticket it belongs to, reopen that and wait for the factory's comment there, or write a new ticket in the spec\. If the code is right, re-run CI\. Then add `agent:implement-spec` to #100/);
    assert.doesNotMatch(stopped.reason, /agent:merge/);
  });

  test("stops at once on a conflict with main, on which GitHub starts no CI", () => {
    const stopped = step({ ci: null }, { mergeable: "CONFLICTING" });

    assert.equal(stopped.action, "stop");
    assert.match(stopped.reason, /c0ffee0 conflicts with `main`[^]*Merge `main` into `agent\/spec-100`[^]*then add `agent:implement-spec` to #100/i);
    assert.doesNotMatch(stopped.reason, /agent:merge/);
  });

  test("stops when CI never starts, never ends, ends without a result, or GitHub never works out a conflict", () => {
    for (const never of [
      step({ ci: null, headSince: after(NOW, -CI_START_LIMIT - 1000) }),
      step({ ci: { ...ci(null), startedAt: after(NOW, -CI_LIMIT - 1000) } }),
      step({ ci: ci("cancelled") }),
      step({ unknownSince: after(NOW, -MERGEABLE_LIMIT - 1000) }, { mergeable: "UNKNOWN" }),
    ]) {
      assert.equal(never.action, "stop");
      assert.match(never.reason, /Then add `agent:implement-spec` to #100/);
      assert.doesNotMatch(never.reason, /agent:merge/);
    }
  });

  test("goes back to the spec when something of it opened meanwhile, its label came off, or it was closed", () => {
    const open = { tickets: closed, newestPullRequest: { number: PULL_REQUEST, state: "OPEN" as const } };
    for (const changed of [
      specFacts({ ...open, tickets: [closed[0], ticket(SECOND_TICKET)] }),
      specFacts({ ...open, pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET)] }),
      specFacts({ ...open, spec: { ...spec(SPEC), labels: [] } }),
      specFacts({ ...open, spec: { ...spec(SPEC), state: "CLOSED" } }),
      specFacts({ ...open, newestPullRequest: { number: PULL_REQUEST, state: "CLOSED" } }),
    ]) {
      assert.equal(step({ spec: changed }).action, "go-on");
    }
  });

  test("is left alone once it merged or stopped for a person", () => {
    assert.equal(step({}, { state: "MERGED" }).action, "nothing");
    assert.equal(step({}, { labels: [PARKED] }).action, "nothing");
  });

  test("waits until the maintainer's agent:merge was turned away, or that run could take off the label the factory adds; a stop doesn't wait", () => {
    const labels = [MERGE];
    assert.equal(step({}, { labels }).action, "wait");
    assert.equal(step({ ci: ci("failure") }, { labels }).action, "stop");
    assert.equal(step({ ci: null }, { labels, mergeable: "CONFLICTING" }).action, "stop");
  });
});

const small = (number: number, named: number, overrides: Partial<FinalMergeFacts["intoBranch"][number]> = {}) => ({
  number, state: "MERGED" as const, body: `Closes #${named}.`, labelsAdded: [], mergeAskedBy: GITHUB_TOKEN_ACCOUNT, mergeCommit: squashOf(number), ...overrides,
});

/** A spec of two small tickets, each merged by the factory after its review. Each test changes the one fact it is about. */
function easy(overrides: Partial<FinalMergeFacts> = {}, final: Partial<FinalMergeFacts["pullRequest"]> = {}): FinalMergeFacts {
  return {
    tickets: closed.map((t) => ({ ...t, labels: ["points:2"] })),
    pullRequest: {
      labelsAdded: [],
      files: [{ path: "src/main/java/App.java", previousPath: null }],
      changedFiles: 1,
      commits: [squashOf(801), squashOf(802)],
      commitCount: 2,
      ...final,
    },
    intoBranch: [small(801, FIRST_TICKET), small(802, SECOND_TICKET)],
    mergeSwitch: "",
    ...overrides,
  };
}

/** Left to the maintainer for this one reason. */
function leftBecause(facts: FinalMergeFacts, reason: RegExp) {
  const answer = finalMerge(facts);
  assert.equal(answer.action, "leave");
  assert.match(answer.reason, reason);
  assert.equal(answer.reason.match(/^- /gm)?.length, 1, answer.reason);
  assert.match(answer.reason, /Press Merge on GitHub, or ask Claude in a chat session\.$/);
}

describe("whether the factory merges a spec's final pull request that is ready", () => {
  test("it does when every ticket is small and none ever needed a person", () => {
    const answer = finalMerge(easy());
    assert.equal(answer.action, "merge");
    assert.match(answer.reason, /If it has not merged in a few minutes, press Merge on GitHub/);
  });

  test("a ticket over 2 points, or without one size, leaves it to the maintainer", () => {
    const labelled = (...labels: string[]) => easy({ tickets: [{ ...closed[0], labels }, { ...closed[1], labels: ["points:1"] }] });

    leftBecause(labelled("points:3"), /#101: it is 3 points/);
    leftBecause(labelled(), /#101: it has no `points:` label/);
    leftBecause(labelled("points:1", "points:2"), /#101: it has more than one points label/);
  });

  test("a file only a person merges leaves it, a renamed one's old path too, and so does a list GitHub cut short", () => {
    leftBecause(easy({}, { files: [{ path: ".github/workflows/ci.yml", previousPath: null }] }), /only a person merges: `\.github\/workflows\/ci\.yml`/);
    leftBecause(easy({}, { files: [{ path: "App.java", previousPath: "scripts/run" }] }), /`scripts\/run`/);
    leftBecause(easy({}, { changedFiles: 2 }), /1 of its 2 files/);
  });

  test("a ticket that ever had needs-a-human leaves it, whether or not it is still on", () => {
    leftBecause(easy({ tickets: easy().tickets.map((t, i) => (i ? t : { ...t, labelsAdded: [{ label: PARKED, at: NOW }] })) }), /#101 had `needs-a-human`/);
  });

  test("a pull request of a ticket that ever had it does too, one closed without merging included", () => {
    const labelsAdded = [{ label: PARKED, at: NOW }];
    leftBecause(easy({ intoBranch: [small(801, FIRST_TICKET, { labelsAdded }), small(802, SECOND_TICKET)] }), /#801 had `needs-a-human`/);
    leftBecause(easy({ intoBranch: [...easy().intoBranch, small(803, SECOND_TICKET, { state: "CLOSED", labelsAdded })] }), /#803 had `needs-a-human`/);
  });

  test("a stop on the final one itself does, so agent:merge added after it and taken off again leaves it waiting", () => {
    const labelsAdded = [PARKED, MERGE].map((label) => ({ label, at: NOW }));
    leftBecause(easy({}, { labelsAdded }), /it stopped for a person before/);
  });

  test("a pull request into the spec's branch that belongs to none of its tickets leaves it", () => {
    for (const body of ["Part of #100.", "Closes #500.", ""]) {
      leftBecause(easy({ intoBranch: [...easy().intoBranch, small(803, 0, { body })] }), /#803 belongs to none of the spec's tickets/);
    }
  });

  test("a commit no reviewed small pull request brought leaves it: pushed onto the branch, or merged by a person", () => {
    leftBecause(easy({}, { commits: [squashOf(801), HEAD, squashOf(802)], commitCount: 3 }), /without the factory's review of a small pull request: c0ffee0/);
    leftBecause(easy({}, { commitCount: 3 }), /2 of its 3 commits/);
    // Merged with the button, and with a label of the maintainer's own, which merges any commit CI passes on.
    for (const mergeAskedBy of [null, "someone"]) {
      leftBecause(easy({ intoBranch: [small(801, FIRST_TICKET, { mergeAskedBy }), small(802, SECOND_TICKET)] }), /: 801cccc/);
    }
  });

  test("the switch turned off leaves it", () => {
    leftBecause(easy({ mergeSwitch: "false" }), /switched off/);
    assert.equal(finalMerge(easy({ mergeSwitch: "true" })).action, "merge");
  });

  test("everything that leaves it is named", () => {
    const answer = finalMerge(easy({ mergeSwitch: "false" }, { changedFiles: 2 }));
    assert.equal(answer.reason.match(/^- /gm)?.length, 2);
  });
});
