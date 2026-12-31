// The maintainer's label rules, by their numbers in docs/agents/software-factory.md, "The labels, and who adds them",
// where one takes more than one question to hold.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { afterReview } from "./after-review.ts";
import { IMPLEMENT, IN_PROGRESS, MERGE, PARKED, REVIEW } from "./factory.ts";
import { mayImplementPullRequest, mayImplementTicket, mayReview } from "./may-start.ts";
import { nextMergeStep } from "./merge-step.ts";
import { afterReviewRun } from "./review-run.ts";
import { START_LIMIT } from "./run-state.ts";
import { nextSpecStep, type PullRequestIntoBranch, type Ticket } from "./spec-step.ts";
import { added, after, afterReviewFacts, FIRST_TICKET, HEAD, NOW, PULL_REQUEST, pullRequestFor, SECOND_TICKET, specFacts, ticket } from "./test-facts.ts";

const blockedByTheFirst = ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] });
/** A spec whose first ticket stopped, with its pull request now as given, and whose second needs the first. */
const specWith = (pullRequest: Partial<PullRequestIntoBranch>, first: Partial<Ticket> = {}, second = blockedByTheFirst) =>
  nextSpecStep(specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED], ...first }), second], pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, pullRequest)] }));

describe("rule 2: a step label answers needs-a-human", () => {
  test("a spec whose stopped ticket now waits for its merge keeps its label, and goes on after it", () => {
    const waiting = specWith({ labels: [MERGE], labelsAdded: added(PARKED, MERGE) });
    assert.deepEqual(waiting, {
      action: "nothing",
      reason: "Spec #100 builds one ticket at a time and waits for #101: its pull request #900 has `agent:merge`.",
    });

    assert.equal(specWith({ state: "MERGED", labels: [], labelsAdded: added(PARKED, MERGE) }).action, "close");
    const next = specWith({ state: "MERGED", labels: [] }, { state: "CLOSED", labels: [] }, ticket(SECOND_TICKET));
    assert.equal(next.action === "build" && next.ticket, SECOND_TICKET);
  });

  test("so it does in the seconds before the answered step's run takes needs-a-human off, and builds no other ticket", () => {
    for (const label of [MERGE, IMPLEMENT, REVIEW]) {
      for (const labels of [[PARKED], []]) {
        const step = specWith({ labels: [PARKED, label], labelsAdded: added(PARKED, label) }, { labels }, ticket(SECOND_TICKET));
        assert.equal(step.action, "nothing", `${label}: ${step.reason}`);
      }
    }
  });

  test("a stop that came after the label, or a label that started no run, as on a conflict, still counts as stopped", () => {
    const later = specWith({ labels: [PARKED, MERGE], labelsAdded: added(MERGE, PARKED) });
    const labelsAdded = [PARKED, MERGE].map((label, i) => ({ label, at: after(NOW, -START_LIMIT - 60_000 + i * 1000) }));

    assert.equal(later.action, "stop");
    assert.equal(specWith({ labels: [PARKED, MERGE], labelsAdded }).action, "stop");
  });

  test("agent:implement on a stopped ticket without an open pull request builds it, when it is its turn", () => {
    const asked = { labels: [PARKED, IMPLEMENT], labelsAdded: added(PARKED, IMPLEMENT) };
    const turnedDown = pullRequestFor(FIRST_TICKET, { state: "CLOSED", closedAt: after(NOW, -60_000) });
    for (const pullRequestsIntoBranch of [[], [turnedDown]]) {
      const spec = specFacts({ tickets: [ticket(FIRST_TICKET, asked), blockedByTheFirst], pullRequestsIntoBranch });
      assert.equal(mayImplementTicket({ ...asked, ticket: FIRST_TICKET, spec }).action, "start");
    }
    const other = { labels: [IMPLEMENT], labelsAdded: added(IMPLEMENT) };
    const spec = specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [PARKED] }), { ...blockedByTheFirst, ...other }] });
    assert.equal(mayImplementTicket({ ...other, ticket: SECOND_TICKET, spec }).action, "decline");
  });
});

const PERSONS = "fix-login";
const mergeStep = (headRefName: string, baseRefName: string, labels: string[]) =>
  nextMergeStep({
    now: NOW, headSince: NOW, unknownSince: null, approved: null, refused: 0, spec: null, defaultBranch: "main", labelsAdded: added(...labels),
    ci: { commit: HEAD, conclusion: "success", startedAt: NOW, url: "https://github.test/runs/1" },
    pullRequest: { state: "OPEN", head: HEAD, headRefName, baseRefName, isCrossRepository: false, mergeable: "MERGEABLE", labels },
  }).action;

test("rule 3: agent:merge taken off a spec's small one stops it, and the spec's run then leaves it alone", () => {
  assert.equal(mergeStep("agent/issue-101-1", "agent/spec-100", []), "stop");
  const step = specWith({ labels: [PARKED], labelsAdded: added(MERGE, PARKED) });
  assert.equal(step.action, "stop");
});

test("rule 4: a person's own pull request is reviewed and changed when they ask, and never merged", () => {
  const asked = (label: string) => ({ headRefName: PERSONS, labels: [label], labelsAdded: added(label) });
  assert.equal(mayReview(asked(REVIEW)).action, "start");
  assert.equal(mayImplementPullRequest(asked(IMPLEMENT)).action, "start");
  for (const base of ["main", "agent/spec-100"]) {
    for (const labels of [[MERGE], [PARKED, MERGE]]) assert.equal(mergeStep(PERSONS, base, labels), "decline");
    assert.equal(mergeStep(PERSONS, base, []), "nothing");
  }

  // As small and safe as one the factory merges by itself.
  const { review, labelsAdded, pullRequest } = afterReviewFacts({}, { headRefName: PERSONS });
  const passed = afterReviewRun({
    jobs: { claim: "success", review: "success", push: "success" },
    push: { decision: "push", reason: "", fallback: false, fallbackUrl: "" },
    branch: PERSONS, fallbackBranch: `${PERSONS}-1`, review, labelsAdded, comments: [],
    pullRequest: { ...pullRequest, isCrossRepository: false }, waited: null,
  });
  assert.equal(passed.action, "ready");
});

test("rule 5: into main the factory merges only a small, safe change by itself", () => {
  assert.equal(afterReview(afterReviewFacts()).action, "merge");
  assert.equal(afterReview(afterReviewFacts({}, { labels: ["points:3", IN_PROGRESS] })).action, "ready");
  assert.equal(afterReview(afterReviewFacts({ mergeSwitch: "false" })).action, "ready");
  // Nor does a label of the maintainer's.
  assert.equal(mergeStep("agent/issue-101-1", "main", [MERGE]), "decline");
});

test("rule 6: a spec that stops names each ticket, and the label to add where", () => {
  const stopped = specFacts({
    tickets: [ticket(FIRST_TICKET, { labels: [PARKED] }), blockedByTheFirst, ticket(103, { labels: [PARKED] })],
    pullRequestsIntoBranch: [pullRequestFor(FIRST_TICKET, { number: PULL_REQUEST, labels: [PARKED] })],
  });
  assert.deepEqual(nextSpecStep(stopped), {
    action: "stop",
    reason:
      "Spec #100 has 3 open tickets and none can be built: #101 stopped, with `needs-a-human` on its pull request #900; " +
      "#102 is blocked by #101; #103 stopped, with `needs-a-human` on it.",
    todo:
      "Add `agent:merge` to #900 after a merge problem, or `agent:implement` or `agent:review` after a review problem. " +
      "Take `needs-a-human` off #103 to have it built again.",
    stopped: [{ kind: "pr", number: 900 }, { kind: "issue", number: 103 }],
  });
});
