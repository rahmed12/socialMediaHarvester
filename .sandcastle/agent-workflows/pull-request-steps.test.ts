// Runs steps of the workflows that agent:review and agent:implement start, in bash with a stand-in `gh` and the
// real decision module: what the fallback pull request says of its ticket, and what refused commits and a declined
// label leave behind.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { ticketNamedIn } from "./decide/spec-step.ts";
import { added, HEAD } from "./decide/test-facts.ts";
import { stepScript } from "./workflow-step.ts";

const repository = fileURLToPath(new URL("../..", import.meta.url));

/**
 * Prints the JSON file named after its first two words, through its own `--jq` as gh does; keeps its arguments, and
 * the file it is given as a body.
 */
const GH = `#!/usr/bin/env bash
printf '%s\\n' "$*" >> "$RUNNER_TEMP/calls"
answer="$RUNNER_TEMP/$1-$2.json"
filter=.
while [ $# -gt 0 ]; do
  case "$1" in
    --jq) filter="$2" ;;
    --body-file) cp "$2" "$RUNNER_TEMP/body" ;;
  esac
  shift
done
if [ -f "$answer" ]; then jq -r "$filter" "$answer"; fi
`;

/** `files`: what is in RUNNER_TEMP before the steps run, gh's answers included. */
function runSteps(
  t: { after: (fn: () => void) => void },
  workflow: string,
  steps: string[],
  files: Record<string, unknown>,
  env: Record<string, string> = {},
) {
  const root = mkdtempSync(join(tmpdir(), "pull-request-steps-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const [name, content] of Object.entries(files)) writeFileSync(join(root, name), JSON.stringify(content));
  writeFileSync(join(root, "gh"), GH);
  chmodSync(join(root, "gh"), 0o755);
  for (const step of steps) {
    writeFileSync(join(root, "step.sh"), stepScript(workflow, step));
    const run = spawnSync("bash", [join(root, "step.sh")], {
      cwd: repository,
      encoding: "utf8",
      env: {
        PATH: `${root}:${process.env.PATH}`,
        RUNNER_TEMP: root,
        GITHUB_OUTPUT: join(root, "output"),
        GITHUB_RUN_ID: "7",
        GH_REPO: "owner/repo",
        PR_NUMBER: "900",
        ISSUE_NUMBER: "101",
        DEFAULT_BRANCH: "main",
        GITHUB_SHA: HEAD,
        RUN_URL: "https://github.test/runs/7",
        ACTIONS_TOKEN: "actions",
        ...env,
      },
    });
    assert.equal(run.status, 0, run.stderr);
  }
  const written = (file: string) => (existsSync(join(root, file)) ? readFileSync(join(root, file), "utf8") : "");
  return { calls: written("calls"), body: written("body"), output: written("output"), reviewRequest: written("review-request.json") };
}

describe("the pull request opened for a review's rejected push", () => {
  const open = (t: Parameters<typeof runSteps>[0], body: string, labels: string[]) =>
    runSteps(
      t,
      "agent-review.yml",
      ["Open a pull request for the rejected push"],
      { "pr-view.json": { title: "First ticket", body, labels: labels.map((name) => ({ name })) } },
      { BRANCH: "agent/issue-101-1", FALLBACK_BRANCH: "agent/issue-101-1-7", BASE_REF: "agent/spec-100" },
    );

  test("names the original's ticket, and carries its points", (t) => {
    const run = open(t, "Closes #101, a ticket of spec #100.\n\nFixes #55 too.", ["points:3", "agent:in-progress"]);

    assert.equal(ticketNamedIn(run.body), 101);
    assert.match(run.calls, /^pr create .*--label needs-a-human --label points:3 /m);
    assert.doesNotMatch(run.calls, /agent:in-progress/);
  });

  test("names none, and has no points, when the original doesn't", (t) => {
    const run = open(t, "Bumps a library.", []);

    assert.equal(ticketNamedIn(run.body), null);
    assert.doesNotMatch(run.calls, /--label points:/);
  });
});

test("an inline comment says it is the review's, since the maintainer's come from the same account", (t) => {
  const comment = { path: "A.java", line: 3, side: "RIGHT", body: "Which code?\n\n**Answer:** Answer 404." };
  const run = runSteps(t, "agent-review.yml", ["Post the inline comments"], { "review-comments.json": { commit_id: HEAD, comments: [comment] } }, { TARGET: "900" });

  assert.deepEqual(JSON.parse(run.reviewRequest).comments, [{ ...comment, body: `${comment.body}\n\n_From the factory's review, not the maintainer._` }]);
});

describe("a pull request whose commits were refused because the full check did not pass", () => {
  const REASON = `The full check, \`scripts/verify-branch\`, did not pass for commit ${HEAD}, run by the workflow: \`$(touch x)\`.`;
  const REFUSED = { CLAIM_RESULT: "success", PUSH_RESULT: "failure", DECISION: "refuse", REASON, FALLBACK: "", BRANCH: "agent/issue-101-1", FALLBACK_BRANCH: "agent/issue-101-1-7" };
  const on = { title: "First ticket", state: "OPEN", isDraft: true, headRefOid: HEAD, headRefName: REFUSED.BRANCH, baseRefName: "agent/spec-100", isCrossRepository: false, mergeable: "MERGEABLE", labels: [] };
  const stopped = (run: ReturnType<typeof runSteps>, label: string) => {
    assert.match(run.calls, /^pr edit 900 --add-label needs-a-human$/m);
    assert.ok(run.body.includes(REASON), run.body);
    assert.ok(run.body.includes("(https://github.test/runs/7)"), run.body);
    assert.ok(run.body.includes(`Re-add \`${label}\` to`), run.body);
  };

  test("still gets the review's verdict, with its inline findings as text", (t) => {
    const comment = { path: "A.java", line: 3, side: "RIGHT", body: "Which code?" };
    const files = { "review-verdict.md": "The verdict.", "review-comments.json": { commit_id: HEAD, comments: [comment] } };
    const { body } = runSteps(t, "agent-review.yml", ["Post the verdict on the pull request"], files, { ...REFUSED, PUSHED_HEAD: "", HEAD_SHA: HEAD });

    assert.match(body, /The verdict\.[^]*\*\*not pushed\*\*[^]*\*\*`A\.java`, line 3\*\*\n\nWhich code\?/);
  });

  test("stops after a review, with the reason, the run and the label that starts it again", (t) => {
    const files = { "pr-view.json": on, "history.json": { labels: [], labelsAdded: [], comments: [] } };
    const env = { ...REFUSED, REVIEW_RESULT: "success", WAITED: "", FALLBACK_URL: "", PUSHED_HEAD: "", HEAD_SHA: HEAD };

    stopped(runSteps(t, "agent-review.yml", ["Decide what happens next", "Act on the decision"], files, env), "agent:review");
  });

  test("stops after the implementer, with the reason, the run and the label that starts it again", (t) => {
    const env = { ...REFUSED, IMPLEMENT_RESULT: "success" };

    stopped(runSteps(t, "agent-implement-pr.yml", ["Report back on the pull request"], { "pr-view.json": on }, env), "agent:implement");
  });
});

describe("whether a label starts a run", () => {
  const REVIEW_STEPS = ["Decide whether the label starts a review", "Decline the label"];
  const IMPLEMENT_STEPS = ["Decide whether the label starts the implementer", "Decline the label"];
  /** What pull-request-history wrote: the label on since a minute before NOW, and `later` after it. */
  const history = (label: string, { labels, later = [] }: { labels?: string[]; later?: string[] } = {}) => ({
    "history.json": { labels: labels ?? [label, ...later], labelsAdded: added(label, ...later), comments: [] },
  });
  const NONE = { nodes: [] };
  /** The ticket's spec, as both queries read it: no branch yet, and another ticket before this one. */
  const parent = (names: string[]) => {
    const labels = { nodes: names.map((name) => ({ name })) };
    const first = { number: 100, state: "OPEN", labels: NONE, blockedBy: NONE, reopenings: NONE, unlabelings: NONE, labelings: NONE };
    const issue = { number: 99, state: "OPEN", labels, labelings: NONE, comments: NONE, subIssues: { totalCount: 1, nodes: [first] } };
    return {
      "api-graphql.json": { data: { repository: { ref: null, pullRequests: NONE, issue: { ...issue, parent: issue } } } },
      "pr-list.json": [],
    };
  };
  const noParent = { "api-graphql.json": { data: { repository: { issue: { parent: null } } } } };

  test("agent:review on a spec's final pull request comes off, with a comment", (t) => {
    const run = runSteps(t, "agent-review.yml", REVIEW_STEPS, history("agent:review"), { BRANCH: "agent/spec-100" });

    assert.match(run.output, /^action=decline$/m);
    assert.match(run.calls, /^pr edit 900 --remove-label agent:review\npr comment 900 /);
    assert.match(run.body, /^`agent:review` came off [^]*\n\[Logs\]/);
  });

  test("agent:implement on a spec's final pull request comes off, with a comment", (t) => {
    const run = runSteps(t, "agent-implement-pr.yml", IMPLEMENT_STEPS, history("agent:implement"), { BRANCH: "agent/spec-100" });

    assert.match(run.output, /^action=decline$/m);
    assert.match(run.calls, /^pr edit 900 --remove-label agent:implement\npr comment 900 /);
    assert.match(run.body, /^`agent:implement` came off [^]*\n\[Logs\]/);
  });

  test("agent:implement on a ticket comes off, with a comment, when it is not its turn or nobody has started its spec", (t) => {
    for (const labels of [["agent:implement-spec"], ["points:5"]]) {
      const run = runSteps(t, "agent-implement.yml", IMPLEMENT_STEPS, { ...history("agent:implement"), ...parent(labels) });

      assert.match(run.output, /^action=decline$/m);
      assert.match(run.calls, /\nissue edit 101 --remove-label agent:implement\nissue comment 101 /);
      assert.match(run.body, /^`agent:implement` came off [^]*\n\[Logs\]/);
    }
  });

  test("agent:implement on a ticket without a spec starts", (t) => {
    const run = runSteps(t, "agent-implement.yml", [IMPLEMENT_STEPS[0]], { ...history("agent:implement"), ...noParent });

    assert.match(run.output, /^action=start$/m);
  });

  const ALL = [
    { workflow: "agent-implement.yml", label: "agent:implement", decide: IMPLEMENT_STEPS[0] },
    { workflow: "agent-implement-pr.yml", label: "agent:implement", decide: IMPLEMENT_STEPS[0] },
    { workflow: "agent-review.yml", label: "agent:review", decide: REVIEW_STEPS[0] },
  ];
  for (const { workflow, label, decide } of ALL) {
    test(`${workflow}: a run whose label is off is \`nothing\` and calls nothing that writes`, (t) => {
      const run = runSteps(t, workflow, [decide], { ...history(label, { labels: [] }), ...noParent }, { BRANCH: "agent/issue-101-7" });

      assert.match(run.output, /^action=nothing$/m);
      assert.doesNotMatch(run.calls, /^(issue|pr|label) /m);
    });

    test(`${workflow}: a run whose label was followed by needs-a-human takes it off, and writes nothing else`, (t) => {
      const files = { ...history(label, { later: ["needs-a-human"] }), ...noParent };
      const run = runSteps(t, workflow, [decide, "Take the label off after a stop"], files, { BRANCH: "agent/issue-101-7" });

      assert.match(run.output, /^action=withdraw$/m);
      const writes = run.calls.split("\n").filter((call) => /^(issue|pr|label) /.test(call));
      assert.deepEqual(writes, [workflow === "agent-implement.yml" ? `issue edit 101 --remove-label ${label}` : `pr edit 900 --remove-label ${label}`]);
    });

    test(`${workflow}: nothing changes before the decision, and only a start goes past the first job`, () => {
      const text = readFileSync(join(repository, ".github/workflows", workflow), "utf8");
      const jobs = Object.fromEntries(
        text.slice(text.indexOf("\njobs:\n")).split(/\n(?=  [a-z-]+:\n)/).slice(1).map((job) => [job.slice(2, job.indexOf(":")), job]),
      );
      const steps = jobs.check.split(/\n(?=      - )/).slice(1);
      const decided = steps.findIndex((step) => step.includes(`- name: ${decide}\n`));

      assert.ok(decided > 0);
      assert.doesNotMatch(steps.slice(0, decided + 1).join("\n"), /gh (issue|pr) (edit|comment)|gh label/);
      assert.deepEqual(
        steps.slice(decided + 1).map((step) => /if: (.*)/.exec(step)?.[1]),
        ["steps.decide.outputs.action == 'decline'", "steps.decide.outputs.action == 'withdraw'", "steps.decide.outputs.action == 'start'"],
      );
      assert.match(jobs.claim, /\n    needs: check\n    if: needs\.check\.outputs\.action == 'start'\n/);
      const finishIf = jobs.finish.slice(0, jobs.finish.indexOf("runs-on"));
      for (const action of ["decline", "withdraw", "nothing"]) assert.ok(finishIf.includes(`needs.check.outputs.action != '${action}'`), action);
    });
  }
});

test("a history holds the labels that are on, every one that ever went on, and only trusted comments, the factory's status lines included", (t) => {
  const root = mkdtempSync(join(tmpdir(), "history-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const at = "2026-12-23T10:00:00Z";
  const comment = (author_association: string, body: string, login = "someone") => ({ author_association, body, created_at: at, user: { login } });
  const answers = {
    issue: { labels: [{ name: "agent:review" }, { name: "points:2" }] },
    events: [{ event: "labeled", label: { name: "agent:review" }, created_at: at }, { event: "unlabeled", label: { name: "x" }, created_at: at }],
    comments: [comment("OWNER", "Mine"), comment("NONE", "A stranger's"), comment("NONE", "Try 2 of 3", "github-actions[bot]")],
  };
  for (const [name, content] of Object.entries(answers)) writeFileSync(join(root, `${name}.json`), JSON.stringify(content));
  writeFileSync(
    join(root, "gh"),
    `#!/usr/bin/env bash
case "$*" in
  *repos/o/r/issues/900/events*) answer=events ;;
  *repos/o/r/issues/900/comments*) answer=comments ;;
  *repos/o/r/issues/900\\ *) answer=issue ;;
  *) exit 1 ;;
esac
jq -r "\${*: -1}" "$RUNNER_TEMP/$answer.json"
`,
  );
  chmodSync(join(root, "gh"), 0o755);
  const run = spawnSync(".github/actions/pull-request-history/read-history", ["900", join(root, "out.json")], {
    cwd: repository,
    encoding: "utf8",
    env: { PATH: `${root}:${process.env.PATH}`, RUNNER_TEMP: root, GH_REPO: "o/r" },
  });

  assert.equal(run.status, 0, run.stderr);
  assert.deepEqual(JSON.parse(readFileSync(join(root, "out.json"), "utf8")), {
    labels: ["agent:review", "points:2"],
    labelsAdded: [{ label: "agent:review", at }],
    comments: [{ body: "Mine", at }, { body: "Try 2 of 3", at }],
  });
});
