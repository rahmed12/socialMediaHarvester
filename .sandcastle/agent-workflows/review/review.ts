import { execFileSync } from "node:child_process";
import * as path from "node:path";
import * as sandcastle from "@ai-hero/sandcastle";
import { noSandbox } from "@ai-hero/sandcastle/sandboxes/no-sandbox";
import type { z } from "zod";
import { claudeAgent, required, writeJson } from "../shared/common";
import { extractionPrompt } from "../shared/extraction-prompt";
import { runWithExtraction } from "../shared/run-with-extraction";
import { diffLines } from "../shared/diff-lines";
import type { ReviewResult } from "../decide/review-loop.ts";
import { reviewSchema } from "./review-schema";

const BASE_REF = required("BASE_REF");
// The pull request's head as the event saw it: the commit this review read.
const HEAD_SHA = required("HEAD_SHA");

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
  },
  output: sandcastle.Output.object({ tag: "findings", schema: reviewSchema }),
  extractionPrompt: extractionPrompt("findings", reviewSchema),
});

const git = (...args: string[]): string =>
  execFileSync("git", args, { encoding: "utf8", maxBuffer: 64 * 1024 * 1024 });

// The diff after the agent's commits: the comments land on that.
const hunks = diffLines(git("diff", `origin/${BASE_REF}...HEAD`));
const { findings, risk, door }: z.infer<typeof reviewSchema> = result.output;
const head = git("rev-parse", "HEAD").trim();

// What the decision module reads: the commit reviewed, the head after the
// review's own fixes, each finding's severity, and the risk and the door.
const review: ReviewResult = {
  reviewedCommit: HEAD_SHA,
  head,
  findings: findings.map(({ summary, severity, fixed, stop }) => ({ summary, severity, fixed, stop })),
  risk,
  door,
};
writeJson("review-result.json", review);

const comments = findings.flatMap(({ fixed, path: file, line, body }) => {
  if (fixed || file === null || line === null || body === null) return [];
  if (hunks.get(file)?.has(line)) return [{ path: file, line, body, side: "RIGHT" }];
  console.error(`Dropping the comment on ${file}:${line}: not in the diff.`);
  return [];
});

// The request body for POST /repos/{owner}/{repo}/pulls/{n}/reviews.
writeJson("review-comments.json", {
  commit_id: head,
  event: "COMMENT",
  body: "The findings this review left for you, on their lines. The verdict is in its own comment.",
  comments,
});
