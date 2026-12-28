// Follows each kind of pull request from label to label, as its workflows' runs do, with reviews that never pass: the
// factory's own labels always end at `needs-a-human`, and a label a person adds then starts the count again.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { afterReview } from "./after-review.ts";
import { isSingleTickets, sendToReview } from "./chain.ts";
import { IMPLEMENT, IN_PROGRESS, LOOP_LABELS, PARKED, REVIEW } from "./factory.ts";
import { mayImplementPullRequest, mayReview } from "./may-start.ts";
import { resultsAnswer, whyLeftAlone } from "./results.ts";
import type { Finding } from "./review-loop.ts";
import { afterReviewRun } from "./review-run.ts";
import { after, afterReviewFacts, branchCommits, ciRun, HEAD, mergeOfMain, NOW, resolvedMerge, resultFacts, REVIEWED, specProgress, squashOf } from "./test-facts.ts";

const FINDING: Finding = { summary: "Which code for a gone post", severity: "minor", fixed: false, stop: null, answer: "Answer 404." };
const LEFT = [FINDING];
const FIXED: Finding[] = [{ summary: "A null id throws", severity: "serious", fixed: true, stop: null, answer: null }];

const SINGLE = { headRefName: "agent/issue-101-1", baseRefName: "main" };
const INTO_SPEC = { headRefName: "agent/issue-101-1", baseRefName: "agent/spec-100" };
const PERSONS = { headRefName: "my-feature", baseRefName: "main" };
const PERSONS_INTO_SPEC = { headRefName: "my-feature", baseRefName: "agent/spec-100" };
const FINAL = { headRefName: "agent/spec-100", baseRefName: "main" };

/** More runs than any count allows: past it, the pull request goes round without end. */
const ENDLESS = 20;

/** A pull request whose nth review says `review(n)` and whose CI always ends as `conclusion`. */
function pullRequest(branches: typeof SINGLE, review: (n: number) => Finding[], conclusion = "success") {
  const single = isSingleTickets({ ...branches, isCrossRepository: false });
  let now = NOW;
  let reviews = 0;
  let labels: string[] = [];
  const labelsAdded: { label: string; at: string }[] = [];
  const comments = branches === FINAL ? [resolvedMerge(HEAD, REVIEWED)] : [];
  const later = (ms: number) => (now = after(now, ms));
  const add = (label: string) => {
    labels = [...labels.filter((on) => on !== label), label];
    labelsAdded.push({ label, at: later(5_000) });
  };
  const remove = (...off: string[]) => (labels = labels.filter((on) => !off.includes(on)));
  const say = (body: string) => comments.push({ body, at: later(60_000) });
  const live = () => ({ ...branches, state: "OPEN" as const, head: HEAD, isCrossRepository: false, mergeable: "MERGEABLE" as const, labels });
  const history = () => ({ labels, labelsAdded, comments });

  const act = (step: { action: string; reason: string; label?: string; marker?: string }) => {
    say([step.reason, step.marker].filter(Boolean).join("\n\n"));
    if (step.action === "stop") {
      remove(...LOOP_LABELS);
      add(PARKED);
    } else if (step.label) add(step.label);
    else if (step.action === "implement") add(IMPLEMENT);
    else if (step.action === "review" || step.action === "send") add(REVIEW);
  };
  const ciResult = () => {
    if (whyLeftAlone(live()) !== null) return;
    const spec = branches === FINAL ? specProgress(branchCommits(squashOf(801), squashOf(802), mergeOfMain(REVIEWED))) : null;
    const facts = resultFacts({ now, ci: ciRun(conclusion), spec, labelsAdded, comments }, live());
    act(resultsAnswer(facts));
  };
  const reviewRun = () => {
    const result = { ...afterReviewFacts().review!, findings: review(++reviews) };
    const ci = { ...ciRun(conclusion), id: 7 };
    const waited = single ? afterReview(afterReviewFacts({ now, review: result, labelsAdded, ci }, live())) : null;
    const jobs = { claim: "success", review: "success", push: "success" } as const;
    const push = { decision: "nothing", reason: "", fallback: false, fallbackUrl: "" } as const;
    act(afterReviewRun({ jobs, push, branch: branches.headRefName, fallbackBranch: "", review: result, labelsAdded, comments, pullRequest: live(), waited }));
    remove(IN_PROGRESS);
    if (!single) ciResult();
  };
  const implementRun = () => {
    if (branches.baseRefName === "main") act(sendToReview({ now, unknownSince: null, labelsAdded, pullRequest: live() }));
    remove(IN_PROGRESS);
    if (branches.baseRefName !== "main") ciResult();
  };

  return {
    /** The agent runs that follow when a person adds `label`. */
    personAdds(label: string): string[] {
      const runs: string[] = [];
      later(3_600_000);
      add(label);
      for (let next: string | undefined = label; next && runs.length < ENDLESS; next = LOOP_LABELS.find((on) => labels.includes(on))) {
        const may = next === REVIEW ? mayReview : mayImplementPullRequest;
        const { action, reason } = may({ ...history(), headRefName: branches.headRefName });
        if (action !== "start") {
          say(reason);
          remove(next);
          continue;
        }
        runs.push(next);
        add(IN_PROGRESS);
        remove(next, PARKED);
        (next === REVIEW ? reviewRun : implementRun)();
      }
      return runs;
    },
    get stopped() {
      return labels.includes(PARKED);
    },
    get lastComment() {
      return comments.at(-1)!.body;
    },
  };
}

describe("a pull request whose reviews never pass", () => {
  const ALL = { SINGLE, INTO_SPEC, PERSONS, PERSONS_INTO_SPEC, FINAL };
  const REVIEWS = {
    "leave a finding": () => LEFT,
    "fix a serious one": () => FIXED,
    "do either in turn": (n: number) => (n % 2 ? LEFT : FIXED),
  };

  for (const [name, branches] of Object.entries(ALL)) {
    for (const [how, review] of Object.entries(REVIEWS)) {
      test(`${name}: reviews that ${how} end at needs-a-human, again after each label a person adds`, () => {
        for (const conclusion of ["success", "failure"]) {
          const pr = pullRequest(branches, review, conclusion);
          for (const label of [REVIEW, REVIEW, IMPLEMENT, REVIEW]) {
            const runs = pr.personAdds(label);
            assert.ok(runs.length <= 6, `${conclusion}, ${label}: ${runs.length} runs`);
            if (runs.includes(REVIEW)) assert.ok(pr.stopped, `${conclusion}, ${label}: it stopped`);
          }
        }
      });
    }
  }
});

describe("findings left again and again", () => {
  const THREE_REVIEWS = [REVIEW, IMPLEMENT, REVIEW, IMPLEMENT, REVIEW];

  for (const [name, branches] of Object.entries({ SINGLE, INTO_SPEC })) {
    test(`${name}: two extra rounds with the implementer, and as many again after a person's label`, () => {
      const pr = pullRequest(branches, () => LEFT);

      assert.deepEqual(pr.personAdds(REVIEW), THREE_REVIEWS);
      assert.deepEqual(pr.personAdds(REVIEW), THREE_REVIEWS);
      assert.deepEqual(pr.personAdds(IMPLEMENT), [IMPLEMENT, ...THREE_REVIEWS]);
      assert.ok(pr.stopped);
    });
  }

  test("PERSONS: the first stops, and starts no implementer; one the person starts is reviewed once", () => {
    const pr = pullRequest(PERSONS, () => LEFT);

    assert.deepEqual(pr.personAdds(REVIEW), [REVIEW]);
    assert.ok(pr.stopped);
    assert.deepEqual(pr.personAdds(IMPLEMENT), [IMPLEMENT, REVIEW]);
    assert.ok(pr.stopped);
  });

  test("FINAL: the first stops, and no further review is asked for", () => {
    const pr = pullRequest(FINAL, () => LEFT);

    assert.deepEqual(pr.personAdds(REVIEW), [REVIEW]);
    assert.ok(pr.stopped);
  });
});
