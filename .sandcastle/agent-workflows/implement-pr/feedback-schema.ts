import { z } from "zod/v4";

// What the agent says back on the pull request. Its commits are the rest of
// the answer. The workflow posts the replies in their threads, the comments
// as one review, and the summary as a PR comment.
export const feedbackReplySchema = z
  .strictObject({
    replies: z
      .array(
        z.strictObject({
          thread: z
            .number()
            .int()
            .describe(
              "The `id` of a thread in /tmp/pr-feedback.json. Any other number is dropped."
            ),
          body: z
            .string()
            .min(1)
            .describe(
              "The reply, in Markdown: what you changed (its commit) or why you did not."
            ),
        })
      )
      .describe("At most one reply per review thread. Empty is fine."),
    comments: z
      .array(
        z.strictObject({
          path: z
            .string()
            .min(1)
            .describe("The file, relative to the repository root."),
          line: z
            .number()
            .int()
            .positive()
            .describe(
              "A line in the file as it is now, inside a hunk of the diff against the base. A comment outside the hunks is dropped."
            ),
          body: z.string().min(1).describe("The comment, in Markdown."),
        })
      )
      .describe(
        "New inline comments, for a point the reviewer should see on its line. Empty is fine."
      ),
    summary: z
      .string()
      .min(1)
      .describe(
        "The PR comment, in Markdown: each piece of feedback, and whether you changed the code for it (its commit), answered it, or declined it and why."
      ),
  })
  .describe("Your answer to the pull request's feedback.");
