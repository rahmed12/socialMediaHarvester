// Puts each label a person or another run may change between every two calls of the steps that start a spec's ticket,
// and reads the labels between the calls that start a run on its pull request, with those steps as they are and the
// real decision module: no order builds two tickets at once, loses a stop or makes one up.
import { describe, test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { IMPLEMENT, IN_PROGRESS, PARKED, REVIEW } from "./decide/factory.ts";
import { mayImplementTicket } from "./decide/may-start.ts";
import { START_LIMIT } from "./decide/run-state.ts";
import { nextSpecStep } from "./decide/spec-step.ts";
import { added, after, FIRST_TICKET, NOW, pullRequestFor, SECOND_TICKET, specFacts, ticket } from "./decide/test-facts.ts";
import { stepScript } from "./workflow-step.ts";

/** One label change that is not the step's own, just before its call number `at`; past its last call, once it ended. */
interface Change { at: number; change: "add" | "remove"; label: string }

/** Keeps the ticket's labels in a file and logs each change, as GitHub does: none for a label that is on, or off, already. */
const GH = `
change() {
  if grep -qx "$2" labels; then [ "$1" = remove ] || return 0; else [ "$1" = add ] || return 0; fi
  if [ "$1" = add ]; then echo "$2" >> labels; else grep -vx "$2" labels > left || true; mv left labels; fi
  echo "$1 $2" >> log
}
meanwhile() { while read -r at what label; do if [ "$at" = "$1" ]; then change "$what" "$label"; fi; done < plan; }
gh() {
  case "$1 $2" in
    "issue view" | "issue edit" | "pr edit") ;;
    "workflow run") echo "$*" >> started; return 0 ;;
    "label create") return 0 ;;
    *) echo "unexpected: gh $*" >&2; return 1 ;;
  esac
  local n=$(($(wc -l < calls) + 1))
  echo "$n" >> calls
  meanwhile "$n"
  case "$4" in
    --add-label) change add "$5" ;;
    --remove-label) if grep -qx "$5" refused; then return 1; fi; change remove "$5" ;;
    --json) cat labels ;;
    *) return 1 ;;
  esac
}`;
/** More than either step makes. */
const CALLS = 9;

/**
 * Runs the step on ticket 101 with these labels, all put on over half an hour ago, and these changes meanwhile. GitHub
 * fails to take the label `refused` off.
 */
function during(script: string, before: string[], plan: Change[], files: Record<string, object>, apart: number, refused = "") {
  const root = mkdtempSync(join(tmpdir(), "label-orders-"));
  try {
    const lines = (all: string[]) => all.map((line) => `${line}\n`).join("");
    for (const [name, content] of Object.entries({
      labels: lines(before), plan: lines(plan.map(({ at, change, label }) => `${at} ${change} ${label}`)), log: "", refused: lines([refused].filter(Boolean)), calls: "", started: "", output: "",
      ...Object.fromEntries(Object.entries(files).map(([file, json]) => [file, JSON.stringify(json)])),
    })) writeFileSync(join(root, name), content);
    const rest = `for n in $(seq $(($(wc -l < calls) + 1)) ${CALLS + 1}); do meanwhile "$n"; done`;
    const ran = spawnSync("bash", ["-c", `${GH}\n( set -e\n${script}\n)\nstatus=$?\n${rest}\nexit $status`], {
      cwd: root, encoding: "utf8",
      env: { PATH: process.env.PATH, RUNNER_TEMP: root, GITHUB_OUTPUT: join(root, "output"), ACTIONS_TOKEN: "actions", ISSUE_NUMBER: String(FIRST_TICKET), PR_NUMBER: "900", SPEC: "100", DEFAULT_BRANCH: "main", RUN_URL: "https://github.test/runs/1" },
    });
    assert.equal(ran.status, refused ? 1 : 0, ran.stderr);
    const read = (name: string) => readFileSync(join(root, name), "utf8").split("\n").filter(Boolean);
    assert.ok(read("calls").length <= CALLS);
    const log = read("log").map((line, i) => {
      const [change, label] = line.split(" ");
      return { change, label, at: after(NOW, -60_000 + i * apart) };
    });
    const logged = (what: string) => log.filter(({ change }) => change === what).map(({ label, at }) => ({ label, at }));
    return {
      output: read("output"), started: read("started"), log,
      ticket: ticket(FIRST_TICKET, {
        labels: read("labels"),
        labelsAdded: [...before.map((label) => ({ label, at: after(NOW, -START_LIMIT - 60_000) })), ...logged("add")],
        labelsRemoved: logged("remove"),
      }),
    };
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
}

const EVERYWHERE = Array.from({ length: CALLS + 1 }, (_, i) => i + 1);
const once = (change: Change["change"], label: string): Change[][] => EVERYWHERE.map((at) => [{ at, change, label }]);
const twice = (first: Omit<Change, "at">, second: Omit<Change, "at">): Change[][] =>
  EVERYWHERE.flatMap((at) => EVERYWHERE.filter((later) => later >= at).map((later) => [{ at, ...first }, { at: later, ...second }]));

const labelOff = { change: "remove", label: IMPLEMENT } as const;
const MEANWHILE: Record<string, Change[][]> = {
  "nothing": [[]],
  "the label comes off": once("remove", IMPLEMENT),
  "a stop goes on": once("add", PARKED),
  "a person starts on it": once("add", IN_PROGRESS),
  "the label comes off and goes on again, as the timer does": twice(labelOff, { change: "add", label: IMPLEMENT }),
  "the label comes off and a stop goes on": twice(labelOff, { change: "add", label: PARKED }),
  "a stop goes on and the label comes off": twice({ change: "add", label: PARKED }, labelOff),
  "a person takes the label off and starts on it": twice(labelOff, { change: "add", label: IN_PROGRESS }),
};

describe("while a build of a spec's ticket starts", () => {
  const step = stepScript("agent-implement.yml", "Transition labels");
  for (const [what, plans] of Object.entries(MEANWHILE)) {
    test(`${what}: it is built alone or not at all, and a stop stays on`, () => {
      // GitHub gives whole seconds: each change in its own, and all in one.
      for (const apart of [1000, 0]) {
        for (const plan of plans) {
          const { ticket: first, output, started } = during(step, [IMPLEMENT], plan, { "history.json": { labels: [IMPLEMENT] } }, apart);
          const where = `${JSON.stringify(plan)}, ${apart} ms apart, then ${first.labels.join(" and ") || "no label"}`;
          const second = ticket(SECOND_TICKET);
          const next = nextSpecStep(specFacts({ tickets: [first, second] }));
          const asked = { labels: [IMPLEMENT], labelsAdded: added(IMPLEMENT) };
          const besides = mayImplementTicket({ ...asked, ticket: SECOND_TICKET, spec: specFacts({ tickets: [first, { ...second, ...asked }] }) });
          const stopped = plan.some(({ label }) => label === PARKED);

          if (stopped) assert.ok(first.labels.includes(PARKED), `the stop stands: ${where}`);
          if (output.includes("action=withdraw")) {
            if (stopped) assert.ok(next.action !== "build" || next.ticket === SECOND_TICKET, `not built after a stop: ${where}`);
            if (plan.every(({ label }) => label !== IN_PROGRESS)) assert.ok(!first.labels.includes(IN_PROGRESS), `its own label is off: ${where}`);
          } else {
            assert.deepEqual(output, []);
            assert.ok(first.labels.includes(IN_PROGRESS), where);
            assert.equal(next.action, "nothing", where);
            assert.equal(besides.action, "decline", where);
          }
          assert.deepEqual(started, []);
        }
      }
    });
  }

  test("a label that is off by then, or a stop, ends it before any agent runs, and a person's own agent:in-progress stays", () => {
    const start = (plan: Change[]) => during(step, [IMPLEMENT], plan, { "history.json": { labels: [IMPLEMENT] } }, 1000);
    for (const [plan, left] of [
      [[{ at: 1, ...labelOff }], []],
      [[{ at: 1, change: "add", label: PARKED }], [PARKED]],
      [[{ at: 1, ...labelOff }, { at: 1, change: "add", label: IN_PROGRESS }], [IN_PROGRESS]],
    ] as [Change[], string[]][]) {
      const { output, ticket: first } = start(plan);
      assert.deepEqual([output, first.labels], [["action=withdraw"], left]);
    }
  });

  test("the later jobs go by what it came to", () => {
    const workflow = readFileSync(new URL("../../.github/workflows/agent-implement.yml", import.meta.url), "utf8");

    assert.match(workflow, /\n {6}action: \$\{\{ steps\.transition\.outputs\.action \|\| steps\.decide\.outputs\.action \}\}\n/);
    assert.match(workflow, /- name: Transition labels\n {8}id: transition\n/);
  });
});

describe("while a label starts a stopped pull request again", () => {
  for (const [workflow, label] of [["agent-review.yml", REVIEW], ["agent-implement-pr.yml", IMPLEMENT]]) {
    const before = [PARKED, label];
    const start = (refused?: string) =>
      during(stepScript(workflow, "Transition labels"), before, [], { "history.json": { labels: before } }, 1000, refused).log;
    /** What the spec's run answers when it reads the labels after each change, the first time before any. */
    const answers = (log: ReturnType<typeof start>) =>
      [...log.keys(), log.length].flatMap((count) => {
        const changes = log.slice(0, count);
        const on = changes.reduce((labels, { change, label }) => (change === "add" ? [...labels, label] : labels.filter((name) => name !== label)), before);
        const labelsAdded = [...added(PARKED, label), ...changes.filter(({ change }) => change === "add")];
        const first = pullRequestFor(FIRST_TICKET, { labels: on, labelsAdded });
        const waiting = ticket(SECOND_TICKET, { blockedBy: [{ number: FIRST_TICKET, state: "OPEN" }] });
        return [ticket(SECOND_TICKET), waiting].map((second) => {
          const { action } = nextSpecStep(specFacts({ tickets: [ticket(FIRST_TICKET), second], pullRequestsIntoBranch: [first] }));
          return `${action} at ${on.join(" and ")}`;
        });
      });

    test(`${workflow}: it never counts as stopped in between, nor when the stop's label can't come off`, () => {
      const holds = (log: ReturnType<typeof start>, expected: string[]) => {
        assert.deepEqual(answers(log).filter((answer) => !answer.startsWith("nothing ")), []);
        assert.deepEqual(log.map(({ change, label }) => `${change} ${label}`), expected);
      };

      holds(start(), [`add ${IN_PROGRESS}`, `remove ${PARKED}`, `remove ${label}`]);
      // The step fails with all three on, and the finish job stops the pull request with a comment.
      holds(start(PARKED), [`add ${IN_PROGRESS}`]);
    });
  }
});

describe("while the spec's run starts a ticket, or gives up on one,", () => {
  const step = stepScript("agent-implement-spec.yml", "Carry out the next step").replace(/say issue "\$ticket"/g, ":");
  const build = { action: "build", ticket: FIRST_TICKET, reason: "Next." };
  const park = { action: "park", ticket: FIRST_TICKET, pullRequest: null, reason: "Lost.", todo: "Look." };

  test("agent:in-progress that went on since it read the ticket stays, so no other ticket starts beside it", () => {
    for (const answer of [build, park]) {
      for (const plan of once("add", IN_PROGRESS)) {
        const facts = specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [IMPLEMENT] })] });
        const { ticket: first } = during(step, [IMPLEMENT], plan, { "facts.json": facts, "step.json": answer }, 1000);

        assert.ok(first.labels.includes(IN_PROGRESS), `${answer.action}, ${JSON.stringify(plan)}`);
      }
    }
  });

  test("a lost run's own comes off, and a stop or another's work keeps the ticket from starting", () => {
    const facts = specFacts({ tickets: [ticket(FIRST_TICKET, { labels: [IN_PROGRESS] })] });
    const start = (plan: Change[]) => during(step, [IN_PROGRESS], plan, { "facts.json": facts, "step.json": build }, 1000);

    assert.deepEqual(start([]).ticket.labels, [IMPLEMENT]);
    for (const label of [PARKED, IN_PROGRESS]) {
      const { ticket: first, started } = start([{ at: 3, change: "add", label }]);
      assert.deepEqual([first.labels, started.length], [[label], 1], label);
    }
  });
});
