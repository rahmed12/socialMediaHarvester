import { test } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";

// docs/agents/software-factory.md, "The push job": no job that runs an agent holds FACTORY_PAT, and its
// GITHUB_TOKEN may only read. Also: each agent script gets every
// variable it requires. Read without a YAML parser, since CI runs these tests before any install.

const workflows = new URL("../../.github/workflows/", import.meta.url);

/**
 * The secret an agent cannot start without: a job that references it, or installs Claude Code, is one an agent can
 * run in, whatever its name or the script it calls.
 */
const AGENT_MARKERS = ["CLAUDE_CODE_OAUTH_TOKEN", "@anthropic-ai/claude-code"];

interface Job {
  name: string;
  lines: string[];
}

const indentOf = (line: string): number => line.length - line.trimStart().length;

/** Each top-level key's lines, comment lines left out, so a comment that names the PAT is no finding. */
function sections(lines: string[], indent: number): Map<string, string[]> {
  const found = new Map<string, string[]>();
  let current: string[] | undefined;
  for (const line of lines) {
    if (/^\s*(#|$)/.test(line)) continue;
    const key = indentOf(line) === indent ? /^\s*([\w-]+):/.exec(line)?.[1] : undefined;
    if (key !== undefined) {
      current = [line];
      found.set(key, current);
    } else {
      current?.push(line);
    }
  }
  return found;
}

/** A `permissions:` key's grants, inline (`{}`, `read-all`) or one per line; undefined when it is absent. */
function permissions(section: string[] | undefined): string | undefined {
  if (section === undefined) return undefined;
  return section
    .map((line, i) => (i === 0 ? line.slice(line.indexOf(":") + 1) : line).replace(/\s#.*$/, ""))
    .join("\n");
}

function parsed(workflow: string): { top: Map<string, string[]>; jobs: Job[] } {
  const top = sections(workflow.split("\n"), 0);
  const jobs: Job[] = [...sections(top.get("jobs")?.slice(1) ?? [], 2)].map(([name, lines]) => ({ name, lines }));
  return { top, jobs };
}

const runsAnAgent = (job: Job): boolean => job.lines.some((line) => AGENT_MARKERS.some((m) => line.includes(m)));

/** The names of the jobs an agent can run in. */
function agentJobNames(workflow: string): string[] {
  return parsed(workflow).jobs.filter(runsAnAgent).map((job) => job.name);
}

function problems(workflow: string): string[] {
  const { top, jobs } = parsed(workflow);
  const found: string[] = [];
  // Everything outside `jobs:`, the top-level env above all, reaches every job.
  const outside = [...top].filter(([key]) => key !== "jobs").flatMap(([, lines]) => lines);
  if (outside.some((line) => line.includes("FACTORY_PAT"))) {
    found.push("FACTORY_PAT is referenced outside the jobs, where every job gets it");
  }
  const agentJobs = jobs.filter(runsAnAgent);
  if (agentJobs.length === 0) found.push("no job runs an agent, so this check would pass on anything");
  const workflowGrants = permissions(top.get("permissions"));
  for (const job of agentJobs) {
    if (job.lines.some((line) => line.includes("FACTORY_PAT"))) {
      found.push(`${job.name} runs an agent and references FACTORY_PAT`);
    }
    const grants = permissions(sections(job.lines.slice(1), 4).get("permissions")) ?? workflowGrants;
    if (grants === undefined) {
      found.push(`${job.name} runs an agent with the repository's default GITHUB_TOKEN permissions`);
    } else if (grants.includes("write")) {
      found.push(`${job.name} runs an agent and its GITHUB_TOKEN may write`);
    }
  }
  return found;
}

const agentJob = (extra: string) => `
permissions:
  contents: read
jobs:
  claim:
    steps:
      - env:
          GH_TOKEN: \${{ secrets.FACTORY_PAT }}
        run: gh issue edit 1 --add-label agent:in-progress
  build:
    needs: claim
${extra}
    steps:
      - env:
          CLAUDE_CODE_OAUTH_TOKEN: \${{ secrets.CLAUDE_CODE_OAUTH_TOKEN }}
        run: tsx implement.ts
`;

test("finds nothing wrong with an agent job that holds only the agent's credential and reads", () => {
  assert.deepEqual(problems(agentJob("")), []);
});

test("finds FACTORY_PAT in an agent job, but not in a comment", () => {
  assert.deepEqual(problems(agentJob("    # FACTORY_PAT is the claim job's")), []);
  assert.deepEqual(problems(agentJob("    env:\n      GH_TOKEN: ${{ secrets.FACTORY_PAT }}")), [
    "build runs an agent and references FACTORY_PAT",
  ]);
});

test("finds FACTORY_PAT outside the jobs, which every job gets", () => {
  assert.deepEqual(problems(`env:\n  GH_TOKEN: \${{ secrets.FACTORY_PAT }}\n${agentJob("")}`), [
    "FACTORY_PAT is referenced outside the jobs, where every job gets it",
  ]);
});

test("finds an agent job whose GITHUB_TOKEN may write, by its own permissions or the workflow's", () => {
  assert.deepEqual(problems(agentJob("    permissions:\n      contents: read\n      issues: write")), [
    "build runs an agent and its GITHUB_TOKEN may write",
  ]);
  assert.deepEqual(problems(agentJob("    permissions: write-all")), [
    "build runs an agent and its GITHUB_TOKEN may write",
  ]);
  assert.deepEqual(problems(agentJob("").replace("contents: read", "pull-requests: write")), [
    "build runs an agent and its GITHUB_TOKEN may write",
  ]);
});

test("finds an agent job left with the repository's default permissions", () => {
  assert.deepEqual(problems(agentJob("").replace("permissions:\n  contents: read\n", "")), [
    "build runs an agent with the repository's default GITHUB_TOKEN permissions",
  ]);
});

test("finds a workflow with no agent job, which a workflow that runs none must be named for", () => {
  const claimOnly = agentJob("").slice(0, agentJob("").indexOf("  build:"));
  assert.deepEqual(agentJobNames(agentJob("")), ["build"]);
  assert.deepEqual(agentJobNames(claimOnly), []);
  assert.deepEqual(problems(claimOnly), ["no job runs an agent, so this check would pass on anything"]);
});

/** The names in the `env:` of these sections. */
const envNames = (found: Map<string, string[]>, indent: number): string[] => [
  ...sections(found.get("env")?.slice(1) ?? [], indent).keys(),
];

/** Each step that runs an agent script: the script, and the names its workflow, job and own `env:` give it. */
function scriptSteps(workflow: string): { script: string; given: string[] }[] {
  const { top, jobs } = parsed(workflow);
  return jobs.flatMap((job) => {
    const keys = sections(job.lines.slice(1), 4);
    const steps = (keys.get("steps")?.slice(1) ?? []).join("\n").split(/^ {6}- /m);
    return steps.flatMap((step) => {
      const script = /\/tsx \.sandcastle\/agent-workflows\/(\S+\.ts)/.exec(step)?.[1];
      if (script === undefined) return [];
      const own = sections(`        ${step}`.split("\n"), 8);
      return [{ script, given: [...envNames(top, 2), ...envNames(keys, 6), ...envNames(own, 10)] }];
    });
  });
}

/** The variables a script stops without: its own `required("...")` calls, and those of shared/, which every one uses. */
function requiredBy(script: string): string[] {
  const shared = readdirSync(new URL("shared/", import.meta.url)).map((file) => `shared/${file}`);
  return [script, ...shared].flatMap((file) =>
    [...readFileSync(new URL(file, import.meta.url), "utf8").matchAll(/\brequired\("(\w+)"\)/g)].map(([, name]) => name),
  );
}

test("reads what a step gets from its workflow, its job and itself, and no other step's", () => {
  const workflow = `
env:
  TOP: a
jobs:
  another:
    env:
      ANOTHER_JOBS: e
    steps:
      - run: npm ci
  build:
    env:
      JOB: b
    steps:
      - name: Another step
        env:
          OTHER: c
        run: npm ci
      - name: Build
        env:
          OWN: d
        run: .sandcastle/node_modules/.bin/tsx .sandcastle/agent-workflows/implement/implement.ts
`;
  assert.deepEqual(scriptSteps(workflow), [{ script: "implement/implement.ts", given: ["TOP", "JOB", "OWN"] }]);
});

const CHECK = "./.github/actions/find-or-run-check";

test("agent-implement.yml checks the agent's commits in its own job, and the push job refuses them without a pass", () => {
  const { jobs } = parsed(readFileSync(new URL("agent-implement.yml", workflows), "utf8"));
  const checking = jobs.filter((job) => job.lines.some((line) => line.includes(CHECK)));
  assert.deepEqual(checking.map((job) => job.name), ["implement"]);
  const job = checking[0].lines.join("\n");
  const order = ["implement/implement.ts", CHECK, "./.github/actions/hand-over-commits"].map((part) => job.indexOf(part));
  assert.ok(order[0] >= 0 && order[0] < order[1] && order[1] < order[2], "the check is not between the agent and the hand-over");

  const step = job.split(/^ {6}- /m).find((text) => text.includes(CHECK)) ?? "";
  assert.doesNotMatch(step, /secrets\.|token/i);
  const id = /^ {8}id: (\S+)$/m.exec(step)?.[1];
  assert.ok(job.includes(`      check-result: \${{ steps.${id}.outputs.check-result }}`));

  const push = jobs.find(({ name }) => name === "push")?.lines.join("\n") ?? "";
  assert.ok(push.includes('          require-check: "true"'));
  assert.ok(push.includes("          check-result: ${{ needs.implement.outputs.check-result }}"));
});

const agentWorkflows = readdirSync(workflows).filter((file) => /^agent-.*\.ya?ml$/.test(file));

/**
 * The agent workflows that run no agent, named one by one: any other workflow with no agent job still fails, so
 * the check cannot pass by finding nothing.
 */
const RUN_NO_AGENT = ["agent-hold-spec.yml", "agent-merge.yml"];

test("reads every agent workflow", () => {
  assert.ok(agentWorkflows.length >= 7, `found only ${agentWorkflows.join(", ")}`);
  for (const file of RUN_NO_AGENT) assert.ok(agentWorkflows.includes(file), `${file} is not in .github/workflows`);
});

for (const file of agentWorkflows) {
  const workflow = readFileSync(new URL(file, workflows), "utf8");
  if (RUN_NO_AGENT.includes(file)) {
    test(`${file}: runs no agent`, () => {
      assert.deepEqual(agentJobNames(workflow), []);
    });
  } else {
    test(`${file}: no agent job holds FACTORY_PAT or a GITHUB_TOKEN that may write`, () => {
      assert.deepEqual(problems(workflow), []);
    });
    test(`${file}: gives its agent script every variable the script requires`, () => {
      const steps = scriptSteps(workflow);
      assert.ok(steps.length > 0, "no step runs an agent script, so this check would pass on anything");
      for (const { script, given } of steps) {
        const missing = requiredBy(script).filter((name) => !given.includes(name));
        assert.deepEqual(missing, [], `${script} requires what its step is not given`);
      }
    });
  }
}
