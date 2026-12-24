import { execFileSync } from "node:child_process";
import * as fs from "node:fs";
import * as path from "node:path";
import * as sandcastle from "@ai-hero/sandcastle";
import { noSandbox } from "@ai-hero/sandcastle/sandboxes/no-sandbox";
import type { z } from "zod";
import { claudeAgent, required, writeJson } from "../shared/common";
import { diffLines } from "../shared/diff-lines";
import { extractionPrompt } from "../shared/extraction-prompt";
import { runWithExtraction } from "../shared/run-with-extraction";
import { IMPLEMENT } from "../decide/factory";
import { feedbackReplySchema } from "./feedback-schema";

const BASE_REF = required("BASE_REF");

// The agent commits its fixes and hands back what it wants to say. The
// workflow pushes the commits and posts the replies, comments and summary.
const result = await runWithExtraction({
  name: "implement-pr",
  agent: claudeAgent(),
  sandbox: noSandbox(),
  logging: { type: "stdout" },
  promptFile: path.join(import.meta.dirname, "prompt.md"),
  promptArgs: {
    PR_NUMBER: required("PR_NUMBER"),
    BRANCH: required("BRANCH"),
    BASE_REF,
  },
  output: sandcastle.Output.object({
    tag: "answer",
    schema: feedbackReplySchema,
  }),
  extractionPrompt: extractionPrompt("answer", feedbackReplySchema),
});

const git = (...args: string[]): string =>
  execFileSync("git", args, { encoding: "utf8", maxBuffer: 64 * 1024 * 1024 });

// A reply goes only to a thread the workflow fetched: GitHub replies by the
// thread's first comment id, and a made-up id would reply somewhere else.
const feedback: { threads: { id: number }[] } = JSON.parse(
  fs.readFileSync("/tmp/pr-feedback.json", "utf8")
);
const threadIds = new Set(feedback.threads.map(({ id }) => id));
const answer: z.infer<typeof feedbackReplySchema> = result.output;
const replies = answer.replies.filter(({ thread }) => {
  if (threadIds.has(thread)) return true;
  console.error(`Dropping the reply to thread ${thread}: not a fetched thread.`);
  return false;
});

const hunks = diffLines(git("diff", `origin/${BASE_REF}...HEAD`));
const comments = answer.comments.filter(({ path: file, line }) => {
  if (hunks.get(file)?.has(line)) return true;
  console.error(`Dropping the comment on ${file}:${line}: not in the diff.`);
  return false;
});

writeJson("implement-pr-replies.json", replies);
// The request body for POST /repos/{owner}/{repo}/pulls/{n}/reviews.
writeJson("implement-pr-review.json", {
  commit_id: git("rev-parse", "HEAD").trim(),
  event: "COMMENT",
  body: `Notes from the \`${IMPLEMENT}\` run, on their lines.`,
  comments: comments.map((comment) => ({ ...comment, side: "RIGHT" })),
});
writeJson("implement-pr-summary.json", { body: answer.summary });
