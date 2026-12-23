import { z } from "zod";
import { SUB_ISSUE_LIMIT } from "../decide/spec-step.ts";

// The ticket writer's answer: one spec's tickets, in the order they are
// created. agent-implement-spec.yml checks it again by the same rules, then
// creates each ticket as a sub-issue of the spec with its points label and
// native "blocked by" links: change the rules in both places together.
export const specTicketsSchema = z
  .strictObject({
    tickets: z
      .array(
        z.strictObject({
          title: z.string().regex(/\S/).max(100).describe("The issue title."),
          body: z
            .string()
            .regex(/\S/)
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
      // A spec with more sub-issues than survey reads stalls.
      .max(SUB_ISSUE_LIMIT)
      .superRefine((tickets, ctx) =>
        tickets.forEach(({ blocked_by }, i) =>
          blocked_by
            .filter((blocker) => blocker >= i)
            .forEach((blocker) =>
              ctx.addIssue({
                code: "custom",
                path: [i, "blocked_by"],
                message: `Ticket ${i} is blocked by ${blocker}, which is not an earlier ticket.`,
              })
            )
        )
      )
      .describe("The tickets, blockers first."),
    assumptions: z
      .array(z.string().regex(/\S/))
      .describe(
        "The choices made where the spec left something open, one line each, in the format \"Stop reasons\" in docs/agents/software-factory.md gives for assumptions. Empty when there were none."
      ),
  })
  .describe("The spec's tickets.");
