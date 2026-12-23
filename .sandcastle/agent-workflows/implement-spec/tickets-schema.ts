import { z } from "zod";

// The ticket writer's answer: one spec's tickets, in the order they are
// created. agent-implement-spec.yml checks it, then creates each ticket as a
// sub-issue of the spec with its points label and native "blocked by" links.
export const specTicketsSchema = z
  .strictObject({
    tickets: z
      .array(
        z.strictObject({
          title: z.string().min(1).max(100).describe("The issue title."),
          body: z
            .string()
            .min(1)
            .describe(
              "The issue body, in the to-tickets skill's issue template. Leave out its Blocked by section: the links are set natively."
            ),
          points: z
            .literal([1, 2, 3, 5, 8, 13])
            .describe("The ticket's points, as the to-tickets skill sizes them."),
          blocked_by: z
            .array(z.number().int().min(0))
            .describe(
              "The tickets that block this one, as 0-based indexes into this array. Each is earlier than this ticket: blockers come first. Empty when it can start immediately."
            ),
        })
      )
      .min(1)
      // survey reads the first 50 sub-issues of a spec.
      .max(50)
      .describe("The tickets, blockers first."),
    assumptions: z
      .array(z.string().min(1))
      .describe(
        "The choices made where the spec left something open, one line each, as \"Stop reasons\" in docs/agents/software-factory.md says. Empty when there were none."
      ),
  })
  .describe("The spec's tickets.");
