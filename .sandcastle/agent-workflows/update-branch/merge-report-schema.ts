import { z } from "zod/v4";

// The workflow posts the comment on the pull request as it is.
export const mergeReportSchema = z
  .strictObject({
    comment: z
      .string()
      .min(1)
      .describe(
        "The PR comment, in Markdown: each conflicted file, how you resolved it and from which side's intent, whether `./mvnw clean verify` passed, and anything you were unsure of. The author should spot a bad call in 30 seconds."
      ),
  })
  .describe("Your report on the merge.");
