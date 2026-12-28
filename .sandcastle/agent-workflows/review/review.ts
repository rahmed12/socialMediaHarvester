import { execFileSync } from "node:child_process";
import * as fs from "node:fs";
import * as path from "node:path";
import * as sandcastle from "@ai-hero/sandcastle";
import { noSandbox } from "@ai-hero/sandcastle/sandboxes/no-sandbox";
import type { z } from "zod";
import { claudeAgent, outputDir, required, writeJson } from "../shared/common";
import { extractionPrompt } from "../shared/extraction-prompt";
import { runWithExtraction } from "../shared/run-with-extraction";
import { diffLines } from "../shared/diff-lines";
import type { reviewScope } from "../decide/final-pull-request.ts";
import { commentOn, type ReviewResult, withFindingsLeft } from "../decide/review-loop.ts";
import { reviewSchema } from "./review-schema";

const BASE_REF = required("BASE_REF");

const git = (...args: string[]): string =>
  execFileSync("git", args, { encoding: "utf8", maxBuffer: 64 * 1024 * 1024 });

/** What the claim job decided the review covers (decide/final-pull-request.ts), as the prompt says it. */
function scope(): string {
  const { resolved }: ReturnType<typeof reviewScope> = JSON.parse(
    fs.readFileSync(path.join(outputDir(), "review-scope.json"), "utf8"),
  );
  if (resolved.length === 0) return "the whole pull request";
  // What each merge changes beyond git's own merge of its two sides: the conflicts the agent resolved.
  const files = resolved.flatMap(({ startedFrom, merge }) =>
    git("log", "--first-parent", "--remerge-diff", "--format=", "--name-only", "-z", `${startedFrom}..${merge}`)
      .split("\0")
      .filter((file) => file !== ""),
  );
  // Not simply the first one's: a merge can be recorded later than one made after it.
  const oldest = git("merge-base", "--octopus", ...resolved.map(({ startedFrom }) => startedFrom)).trim();
  const paths = [...new Set(files)].sort().map((file) => `'${file.replaceAll("'", "'\\''")}'`);
  return (
    "only the conflicts with the base that an agent resolved, in the files this command names. Its output is the " +
    "diff to review, in place of the skill's:\n" +
    `  \`git log -p --first-parent --remerge-diff ${oldest}..HEAD -- ${paths.join(" ")}\`\n` +
    "  Everything else in the pull request was reviewed in a small one of its own, so leave it alone. Read whatever " +
    "you need to judge whether each resolution keeps what both sides meant."
  );
}

// The agent fixes and commits, writes the verdict file, and hands back every
// finding with its severity. The workflow pushes the commits, posts the
// verdict and the inline comments, and asks the decision module what the
// result means for the pull request.
const result = await runWithExtraction({
  name: "review",
  agent: claudeAgent(),
  sandbox: noSandbox(),
  logging: { type: "stdout" },
  promptFile: path.join(import.meta.dirname, "prompt.md"),
  promptArgs: {
    PR_NUMBER: required("PR_NUMBER"),
    BRANCH: required("BRANCH"),
    BASE_REF,
    SCOPE: scope(),
  },
  output: sandcastle.Output.object({ tag: "findings", schema: reviewSchema }),
  extractionPrompt: extractionPrompt("findings", reviewSchema),
});

// The diff after the agent's commits: the comments land on that.
const hunks = diffLines(git("diff", `origin/${BASE_REF}...HEAD`));
const { findings, risk, door }: z.infer<typeof reviewSchema> = result.output;
const head = git("rev-parse", "HEAD").trim();

// Only the findings, the risk and the door: the finish job takes the result's two commits from the event and the push.
const review: Pick<ReviewResult, "findings" | "risk" | "door"> = {
  findings: findings.map(({ summary, severity, fixed, stop, answer }) => ({ summary, severity, fixed, stop, answer })),
  risk,
  door,
};
writeJson("review-result.json", review);

// With no verdict there is no review, which the finish job stops for.
const verdict = path.join(outputDir(), "review-verdict.md");
if (fs.existsSync(verdict)) fs.writeFileSync(verdict, withFindingsLeft(fs.readFileSync(verdict, "utf8"), findings));

const comments = findings.flatMap((finding) => {
  const { fixed, path: file, line, body } = finding;
  if (fixed || file === null || line === null || body === null) return [];
  if (hunks.get(file)?.has(line)) return [{ path: file, line, body: commentOn(finding), side: "RIGHT" }];
  console.error(`Dropping the comment on ${file}:${line}: not in the diff.`);
  return [];
});

// The request body for POST /repos/{owner}/{repo}/pulls/{n}/reviews.
writeJson("review-comments.json", {
  commit_id: head,
  event: "COMMENT",
  body: "The findings this review left, on their lines. The verdict is in its own comment.",
  comments,
});
