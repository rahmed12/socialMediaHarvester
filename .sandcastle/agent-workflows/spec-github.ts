// A stand-in `gh` and what GitHub says of spec 100 and its ticket 101, for the tests that run a workflow's own steps
// and scripts in bash with the real decision module.
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { IMPLEMENT_SPEC } from "./decide/factory.ts";

const repository = fileURLToPath(new URL("../../", import.meta.url));
export const TIP = "c0ffee0000000000000000000000000000000000";
export const MAIN = "1111111000000000000000000000000000000000";
export const AT = "2026-12-23T10:00:00Z";
export const LATER = "2026-12-23T11:00:00Z";

/** Logs each call that changes something, with its token when that is not FACTORY_PAT, unless it has an answer, and answers the reads by what their arguments contain; `gh` fails on any other, and on FAILS. */
const GH = `#!/usr/bin/env node
const { readFileSync, appendFileSync } = require("node:fs");
const { spawnSync } = require("node:child_process");
const args = process.argv.slice(2);
const line = args.join(" ");
const root = process.env.RUNNER_TEMP;
if (process.env.FAILS && line.includes(process.env.FAILS)) process.exit(1);
const answers = JSON.parse(readFileSync(root + "/answers.json", "utf8"));
const key = Object.keys(answers).find((part) => line.includes(part));
if (key !== undefined) {
  const jq = args.indexOf("--jq");
  const run = spawnSync("jq", ["-r", jq >= 0 ? args[jq + 1] : "."], { input: JSON.stringify(answers[key]), encoding: "utf8" });
  process.stdout.write(run.stdout);
  process.stderr.write(run.stderr);
  process.exit(run.status);
}
if (args[0] === "label") process.exit(0);
if (!/^((pr|issue) (edit|comment|close|create|ready) |workflow run |api --method POST )/.test(line)) { console.error("unexpected: gh " + line); process.exit(1); }
if (line.startsWith("pr create ")) console.log("https://github.test/o/r/pull/950");
const body = args.indexOf("--body-file");
if (body >= 0) appendFileSync(root + "/comments", readFileSync(args[body + 1]));
const said = args.indexOf("--body");
if (said >= 0) appendFileSync(root + "/comments", args[said + 1]);
const token = process.env.GH_TOKEN === "pat" ? "" : process.env.GH_TOKEN + ": ";
appendFileSync(root + "/calls", token + line.replace(/ --(body-file|body) [^]*/, "") + "\\n");
`;

export type Test = { after: (fn: () => void) => void };

export function run(t: Test, script: string, answers: Record<string, unknown>, { files = {}, env = {} }: { files?: Record<string, unknown>; env?: Record<string, string> } = {}) {
  const root = mkdtempSync(join(tmpdir(), "spec-steps-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const [name, content] of Object.entries({ ...files, "answers.json": answers })) writeFileSync(join(root, name), JSON.stringify(content));
  writeFileSync(join(root, "gh"), GH);
  chmodSync(join(root, "gh"), 0o755);
  const { status, stdout, stderr } = spawnSync("bash", ["-c", script], {
    cwd: repository,
    encoding: "utf8",
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      GITHUB_OUTPUT: join(root, "output"),
      GITHUB_SHA: MAIN,
      GH_REPO: "o/r",
      GH_TOKEN: "pat",
      ACTIONS_TOKEN: "actions",
      DEFAULT_BRANCH: "main",
      RUN_URL: "https://github.test/runs/1",
      SPEC: "100",
      ...env,
    },
  });
  const read = (name: string) => (existsSync(join(root, name)) ? readFileSync(join(root, name), "utf8") : "");
  return { status, stdout, stderr, read, calls: read("calls").split("\n").filter(Boolean), comments: read("comments") };
}

export const labels = (...names: string[]) => ({ nodes: names.map((name) => ({ name })) });
export const labelled = (...names: string[]) => ({ nodes: names.map((name) => ({ createdAt: AT, label: { name } })) });

/** A ticket as GitHub's GraphQL answers it. */
export const ticket = (number: number, more: object = {}) => ({
  number, state: "OPEN", labels: labels(), blockedBy: { nodes: [] },
  reopenings: { nodes: [] }, unlabelings: { nodes: [] }, labelings: { nodes: [] }, ...more,
});

/** What GitHub says of spec 100; `final` is the state of its final pull request, 950, and `finalHead` its newest commit. */
export function spec({ tickets = [ticket(101)], on = [IMPLEMENT_SPEC], tip = TIP as string | null, into = [] as object[], events = {}, final = null as string | null, finalHead = TIP, comments = [] as object[] } = {}): Record<string, unknown> {
  return {
    "query($owner: String!, $repo: String!, $n: Int!, $branch": {
      data: {
        repository: {
          defaultBranchRef: { name: "main" },
          ref: tip && { target: { oid: tip } },
          pullRequests: { nodes: final ? [{ number: 950, state: final, headRefOid: finalHead, mergedAt: final === "MERGED" ? AT : null, headRepository: { nameWithOwner: "o/r" } }] : [] },
          issue: {
            number: 100, state: "OPEN", labels: labels(...on), labelings: labelled(...on), comments: { nodes: comments },
            subIssues: { totalCount: tickets.length, nodes: tickets },
          },
        },
      },
    },
    "compare/main...agent/spec-100": { ahead_by: 3 },
    "pr list --base agent/spec-100": into,
    ...events,
  };
}

export const pullRequest = (more: object = {}) => ({
  number: 900, state: "OPEN", headRefName: "agent/issue-101-1", labels: [], body: "Closes #101.", createdAt: AT, closedAt: null, isCrossRepository: false, ...more,
});

export const off = (kind: string, number: number, ...names: string[]) => names.map((label) => `${kind} edit ${number} --remove-label ${label}`);
export const on = (kind: string, number: number, label: string) => `${kind} edit ${number} --add-label ${label}`;
