import { z } from "zod";
import { DOORS, RISKS } from "../decide/factory.ts";
import { STOP_REASONS, type StopReason } from "../decide/review-loop.ts";

const stopReasons = Object.keys(STOP_REASONS) as [StopReason, ...StopReason[]];

// Every finding the review made, fixed or left, and its judgement of the
// change as a whole. The decision module decides from what was fixed, what was
// left and why, whether the pull request passes, goes to the implementer, gets
// a fresh review or stops for a person, and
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
          fixed: z
            .boolean()
            .describe("true when one of your commits fixes it, or your verdict gives the missing list of a fix's uses."),
          stop: z
            .enum(stopReasons)
            .nullable()
            .describe(
              'For a finding you left for a person, its stop reason, from docs/agents/software-factory.md, "Stop ' +
                'reasons": protected-file is reason 5, A file the factory may not change. null for a finding you ' +
                "fixed or left for the implementer."
            ),
          answer: z
            .string()
            .min(1)
            .nullable()
            .describe(
              "For a finding you left, one or two sentences. For the implementer: what to build, as you decided it. " +
                "For a person: the option you would take, so they can answer it in one line. null only for a fixed one."
            ),
          path: z
            .string()
            .min(1)
            .nullable()
            .describe(
              "For a finding you left: the file, relative to the repository root. null for a fixed one, or one " +
                "about no file, such as a contradiction in the spec."
            ),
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
              "For a finding you left: the inline comment, in Markdown: the rule or spec line it breaks, or what " +
                "is open. `answer` is added below it. null for a fixed one."
            ),
        })
        // Refused, so the agent is asked again: left without one, nobody would know what to build or to say yes to.
        .refine(({ fixed, answer }) => fixed || answer !== null, {
          path: ["answer"],
          error: "`answer` is required for a finding you left: what to build, or the option you would take.",
        })
      )
      .describe("One entry per finding, fixed or left, worst first. Empty is fine."),
    risk: z
      .strictObject({
        value: z.enum(RISKS).describe("low or high, as the prompt defines them."),
        reason: z.string().min(1).describe("One or two sentences: why, from what the change touches."),
      })
      .describe("The risk of the change as it is now, after your fixes."),
    door: z
      .strictObject({
        value: z.enum(DOORS).describe("two-way or one-way, as the prompt defines them."),
        reason: z.string().min(1).describe("One or two sentences: why, naming what a revert would leave behind."),
      })
      .describe("The door of the change as it is now, after your fixes."),
  })
  .describe("The review's findings, and the risk and the door of the change.");
