// Runs the one step of agent-hold-spec.yml: what reopening ticket 101 of spec 100 changes on GitHub.
import { test } from "node:test";
import assert from "node:assert/strict";
import { MAIN, off, run, spec, type Test, ticket } from "./spec-github.ts";
import { stepScript } from "./workflow-step.ts";

const reopen = (t: Test, github: Record<string, unknown>, { parent = { number: 100 } as object | null, env = {} } = {}) =>
  run(t, stepScript("agent-hold-spec.yml", "Hold its spec"), { "{ parent { number } }": { data: { repository: { issue: { parent } } } }, ...github }, {
    env: { ISSUE_NUMBER: "101", ...env },
  });
const LABEL_OFF = off("issue", 100, "agent:implement-spec");

test("the spec's label comes off first, then the final pull request is a draft, then the ticket says how to go on", (t) => {
  const held = reopen(t, spec({ final: "OPEN" }));

  assert.equal(held.status, 0, held.stderr);
  assert.deepEqual(held.calls, [...LABEL_OFF, "pr ready --undo 950", "issue comment 101"]);
  assert.match(held.comments, /^Spec #100 is on hold[^]*put `agent:implement-spec` on #100\.[^]*`factory:status`\n$/);
});

test("without a final pull request nothing else is touched", (t) => {
  assert.deepEqual(reopen(t, spec()).calls, [...LABEL_OFF, "issue comment 101"]);
});

test("a spec held before its branch was cut gets the branch, so no label on its ticket builds that into main", (t) => {
  assert.deepEqual(reopen(t, { "git/ref/heads/main": { object: { sha: MAIN } }, ...spec({ tip: null }) }).calls, [
    ...LABEL_OFF,
    `api --method POST repos/o/r/git/refs -f ref=refs/heads/agent/spec-100 -f sha=${MAIN} --silent`,
    "issue comment 101",
  ]);
});

test("a ticket without a spec, or of one that is not the factory's to hold, changes nothing", (t) => {
  for (const ran of [reopen(t, {}, { parent: null }), reopen(t, spec({ on: ["agent:in-progress"] }))]) {
    assert.equal(ran.status, 0, ran.stderr);
    assert.deepEqual(ran.calls, []);
  }
});

test("a hold that could not be read or carried out fails, and the ticket says what to do by hand", (t) => {
  for (const FAILS of ["graphql", "remove-label", "pr ready"]) assert.notEqual(reopen(t, spec({ final: "OPEN" }), { env: { FAILS } }).status, 0, FAILS);

  const said = run(t, stepScript("agent-hold-spec.yml", "Say that it is not held"), {}, { env: { ISSUE_NUMBER: "101" } });
  assert.deepEqual(said.calls, ["issue comment 101"]);
  assert.match(said.comments, /take `agent:implement-spec` off/);
});
