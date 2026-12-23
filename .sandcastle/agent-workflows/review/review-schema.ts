import { z } from "zod";
import { DOORS, RISKS, STOP_REASONS, type StopReason } from "../decide/review-loop.ts";

const stopReasons = Object.keys(STOP_REASONS) as [StopReason, ...StopReason[]];

// Every finding the review made, fixed or left, and its judgement of the
// change as a whole. The decision module decides from the severities whether
// the pull request passes, gets a fresh review or stops for a person, and
// from the risk and the door whether a passing one may merge itself; the
// workflow posts each finding left on a line of the diff as an inline
// comment there.
export const reviewSchema = z
  .strictObject({
    findings: z
      .array(
        z.strictObject({
          summary: z
            .string()
            .min(1)
            .describe("One line: what was wrong. A person reads it in a list of rounds."),
          severity: z
            .enum(["serious", "minor"])
            .describe("Serious or minor, as the prompt defines them, the same as in your verdict."),
          fixed: z.boolean().describe("true when one of your commits fixes it."),
          stop: z
            .enum(stopReasons)
            .nullable()
            .describe(
              "For a finding you left unfixed, why: one of the stop reasons in docs/agents/software-factory.md, or " +
                "protected-file when the fix is in .github/ or .sandcastle/. null for a fixed finding."
            ),
          path: z
            .string()
            .min(1)
            .nullable()
            .describe("For a finding you left: the file, relative to the repository root. null for a fixed one."),
          line: z
            .number()
            .int()
            .positive()
            .nullable()
            .describe(
              "For a finding you left: a line in the file as it is now, inside a hunk of the diff against the " +
                "base. A comment outside the hunks is dropped. null for a fixed one."
            ),
          body: z
            .string()
            .min(1)
            .nullable()
            .describe(
              "For a finding you left: the inline comment, in Markdown: the rule or spec line it breaks, and what " +
                "to do instead. null for a fixed one."
            ),
        })
      )
      .describe("One entry per finding, fixed or left, worst first. Empty is fine."),
    risk: z
      .strictObject({
        level: z.enum(RISKS).describe("low or high, as the prompt defines them, the same as in your verdict."),
        reason: z.string().min(1).describe("One or two sentences: why, from what the change touches."),
      })
      .describe("The risk of the change as it is now, after your fixes."),
    door: z
      .strictObject({
        kind: z
          .enum(DOORS)
          .describe("two-way when reverting the commit fully undoes the change, one-way otherwise."),
        reason: z.string().min(1).describe("One or two sentences: why, naming what a revert would leave behind."),
      })
      .describe("Whether the change as it is now, after your fixes, is a one-way or a two-way door."),
  })
  .describe("The review's findings, and the risk and the door of the change.");
