import { execFileSync } from "node:child_process";
import * as path from "node:path";
import * as sandcastle from "@ai-hero/sandcastle";
import { noSandbox } from "@ai-hero/sandcastle/sandboxes/no-sandbox";
import { claudeAgent, required, writeJson } from "../shared/common";
import { extractionPrompt } from "../shared/extraction-prompt";
import { runWithExtraction } from "../shared/run-with-extraction";
import { mergeReportSchema } from "./merge-report-schema";

const PR_NUMBER = required("PR_NUMBER");
const BRANCH = required("BRANCH");
const BASE_REF = required("BASE_REF");
const base = `origin/${BASE_REF}`;

const git = (...args: string[]): string =>
  execFileSync("git", args, { encoding: "utf8", maxBuffer: 64 * 1024 * 1024 });

const isAncestor = (commit: string): boolean => {
  try {
    git("merge-base", "--is-ancestor", commit, "HEAD");
    return true;
  } catch {
    return false;
  }
};

const fail = (message: string): never => {
  console.error(`::error::${message}`);
  process.exit(1);
};

// The workflow pushes when `push` is true and posts `comment` either way.
const finish = (push: boolean, comment: string): void =>
  writeJson("update-branch.json", { push, comment });

const baseSha = git("rev-parse", base).trim().slice(0, 7);
const before = git("rev-parse", "HEAD").trim();

if (isAncestor(base)) {
  finish(false, `\`${BRANCH}\` already has \`${base}\` (\`${baseSha}\`). Nothing to merge.`);
  process.exit(0);
}

let conflicted = true;
try {
  execFileSync("git", ["merge", base, "--no-edit"], { stdio: "inherit" });
  conflicted = false;
} catch {
  if (git("diff", "--name-only", "--diff-filter=U").trim() === "") {
    fail("git merge failed without leaving a conflict to resolve.");
  }
}

if (!conflicted) {
  finish(
    true,
    `Merged \`${base}\` (\`${baseSha}\`) into \`${BRANCH}\` with no conflicts. CI on this push checks the result.`
  );
  process.exit(0);
}

const result = await runWithExtraction({
  name: "update-branch",
  agent: claudeAgent(),
  sandbox: noSandbox(),
  logging: { type: "stdout" },
  promptFile: path.join(import.meta.dirname, "prompt.md"),
  promptArgs: { PR_NUMBER, BRANCH, BASE_REF },
  output: sandcastle.Output.object({ tag: "report", schema: mergeReportSchema }),
  extractionPrompt: extractionPrompt("report", mergeReportSchema),
});

// The agent's word is not enough: the merge has to be finished, whole, and
// actually contain the base.
const unresolved = git("diff", "--name-only", "--diff-filter=U").trim();
if (unresolved) fail(`The agent left conflicts in:\n${unresolved}`);
if (git("rev-parse", "HEAD").trim() === before) fail("The agent did not commit the merge.");
if (!isAncestor(base)) fail(`HEAD does not contain ${base}: the merge was not committed.`);
if (git("status", "--porcelain").trim()) fail("The agent left uncommitted changes.");

finish(true, result.output.comment);
