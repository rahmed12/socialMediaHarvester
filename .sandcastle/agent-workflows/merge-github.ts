// A stand-in for GitHub as agent-merge.yml's steps see it: `runStep` runs one of them in bash with a `gh`, `sleep` and
// `date` on the PATH that answer from a list of polls.
import { spawnSync } from "node:child_process";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { MERGE, PARKED } from "./decide/factory.ts";
import { stepScript } from "./workflow-step.ts";

export const repository = fileURLToPath(new URL("../../", import.meta.url));
export const HEAD = "c0ffee0000000000000000000000000000000000";

/** What GitHub says on one poll. */
export interface Poll {
  head?: string;
  state?: string;
  mergeable?: string;
  isDraft?: boolean;
  /** CI's conclusion on the head; "running", or null when it has no run. */
  ci?: string | null;
  /** GitHub refuses this poll's merge. */
  refuses?: boolean;
  /** Its labels; `agent:merge` alone when left out. */
  labels?: string[];
  /** Every label added so far, a minute apart, oldest first; `agent:merge` alone when left out. */
  added?: string[];
  /** Reading the pull request fails. */
  unread?: boolean;
}

/**
 * Logs what changes the pull request, with the token it was done with, and
 * fails on a call it does not know. `sleep` moves on to the next poll; the
 * last one repeats. A `needs-a-human` taken off stays off for as many polls as list no later one.
 */
const GH = `#!/usr/bin/env node
const { readFileSync, appendFileSync, existsSync, writeFileSync } = require("node:fs");
const { spawnSync } = require("node:child_process");
const args = process.argv.slice(2);
const line = args.join(" ");
const root = process.env.RUNNER_TEMP;
const polls = JSON.parse(readFileSync(root + "/polls.json", "utf8"));
const slept = existsSync(root + "/slept") ? readFileSync(root + "/slept", "utf8").length : 0;
const poll = { head: "${HEAD}", state: "OPEN", mergeable: "MERGEABLE", isDraft: false, ci: "success", labels: ["${MERGE}"], added: ["${MERGE}"], ...polls[Math.min(slept, polls.length - 1)] };
const unparked = existsSync(root + "/unparked") ? Number(readFileSync(root + "/unparked", "utf8")) : 0;
const stops = poll.added.filter((name) => name === "${PARKED}").length;
if (stops <= unparked) poll.labels = poll.labels.filter((name) => name !== "${PARKED}");
if (args[1] === "edit" && args[3] === "--remove-label" && args[4] === "${PARKED}") writeFileSync(root + "/unparked", String(stops));
const answer = (value) => {
  const jq = args.indexOf("--jq");
  const run = spawnSync("jq", ["-r", jq >= 0 ? args[jq + 1] : "."], { input: JSON.stringify(value), encoding: "utf8" });
  process.stdout.write(run.stdout);
  process.stderr.write(run.stderr);
  process.exit(run.status);
};
if (line.startsWith("pr view 900")) {
  if (poll.unread) process.exit(1);
  answer({
    number: 900, state: poll.state, headRefOid: poll.head, headRefName: process.env.TEST_BRANCH, baseRefName: process.env.TEST_BASE,
    isCrossRepository: false, isDraft: poll.isDraft, mergeable: poll.mergeable, labels: poll.labels.map((name) => ({ name })),
  });
}
if (line.includes("workflows/ci.yml/runs?head_sha=" + poll.head + "&event=pull_request")) {
  const done = poll.ci !== "running";
  answer({ workflow_runs: poll.ci === null ? [] : [{
    created_at: "2026-12-23T11:00:00Z", run_started_at: process.env.TEST_CLOCK || new Date().toISOString(), head_sha: poll.head,
    status: done ? "completed" : "in_progress", conclusion: done ? poll.ci : null, html_url: "https://github.test/runs/2",
  }, {
    created_at: "2026-12-23T10:00:00Z", run_started_at: "2026-12-23T10:00:00Z", head_sha: poll.head,
    status: "completed", conclusion: poll.ci === "failure" ? "success" : "failure", html_url: "https://github.test/runs/older",
  }] });
}
if (line.startsWith("api --paginate repos/o/r/issues/900/events")) {
  answer([{ event: "unlabeled", label: { name: "${PARKED}" }, created_at: "2026-12-23T12:00:00Z" },
    ...poll.added.map((name, i) => ({ event: "labeled", label: { name }, created_at: new Date(Date.UTC(2026, 11, 23, 10, i)).toISOString() }))]);
}
if (args[0] === "label") process.exit(0);
if (!/^pr (edit|ready|merge|comment) /.test(line)) { console.error("unexpected: gh " + line); process.exit(1); }
const body = args.indexOf("--body-file");
if (body >= 0) appendFileSync(root + "/comments", readFileSync(args[body + 1]));
appendFileSync(root + "/calls", process.env.GH_TOKEN + ": " + line.replace(/ --body-file .*/, "") + "\\n");
if (process.env.UNPARK_FAILS && args[4] === "${PARKED}") process.exit(1);
process.exit(args[1] === "merge" && poll.refuses ? 1 : 0);
`;

export function runStep(
  t: { after: (fn: () => void) => void },
  { step, polls = [{}], env = {} }: { step: string; polls?: Poll[]; env?: Record<string, string> },
) {
  const root = mkdtempSync(join(tmpdir(), "merge-workflow-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const executable = (name: string, content: string) => {
    writeFileSync(join(root, name), content);
    chmodSync(join(root, name), 0o755);
  };
  executable("gh", GH);
  executable("sleep", '#!/usr/bin/env bash\nprintf x >> "$RUNNER_TEMP/slept"\n');
  // With TEST_CLOCK, a clock that each `sleep` moves on by a minute.
  executable(
    "date",
    `#!/usr/bin/env bash
[ -n "\${TEST_CLOCK:-}" ] || exec /usr/bin/env PATH="\${PATH#*:}" date "$@"
slept="$(cat "$RUNNER_TEMP/slept" 2> /dev/null || true)"
exec /usr/bin/env PATH="\${PATH#*:}" date -d "$TEST_CLOCK + \${#slept} minutes" "$@"
`,
  );
  writeFileSync(join(root, "polls.json"), JSON.stringify(polls));
  writeFileSync(join(root, "step.sh"), stepScript("agent-merge.yml", step));
  const run = spawnSync("bash", [join(root, "step.sh")], {
    cwd: repository,
    encoding: "utf8",
    timeout: 60_000,
    env: {
      PATH: `${root}:${process.env.PATH}`,
      RUNNER_TEMP: root,
      GITHUB_OUTPUT: join(root, "output"),
      GH_REPO: "o/r",
      PR_NUMBER: "900",
      RUN_URL: "https://github.test/runs/1",
      ACTIONS_TOKEN: "actions",
      DEFAULT_BRANCH: "main",
      TEST_BRANCH: "agent/issue-101-1",
      // Where the maintainer's label merges; the tests about main say so.
      TEST_BASE: "agent/spec-100",
      APPROVED: "",
      ...env,
    },
  });
  const read = (name: string) => (existsSync(join(root, name)) ? readFileSync(join(root, name), "utf8") : "");
  return { ...run, calls: read("calls").split("\n").filter(Boolean), comments: read("comments"), output: read("output"), slept: read("slept").length };
}
