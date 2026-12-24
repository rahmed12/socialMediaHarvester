import { z } from "zod";
import { SUB_ISSUE_LIMIT } from "../decide/spec-step.ts";
import { ticketProblems, TICKET_POINTS, TITLE_MAX_LENGTH } from "../decide/tickets.ts";

// The ticket writer's answer: one spec's tickets, in the order they are
// created. The shape and its limits reach the agent as JSON Schema; the
// rules are decide/tickets.ts's, and a broken one goes back to the agent to
// correct.
export const specTicketsSchema = z
  .strictObject({
    tickets: z
      .array(
        z.strictObject({
          title: z.string().max(TITLE_MAX_LENGTH).describe("The issue title."),
          body: z
            .string()
            .describe(
              "The issue body, in the to-tickets skill's issue template. Leave out its Blocked by section: the links are set natively."
            ),
          points: z
            .literal(TICKET_POINTS)
            .describe("The ticket's points, as the to-tickets skill sizes them."),
          blocked_by: z
            .array(z.number().int().min(0))
            .describe(
              "The tickets that block this one, as 0-based indexes into this array. Each is earlier than this ticket: blockers come first. Empty when it can start immediately."
            ),
        })
      )
      .min(1)
      .max(SUB_ISSUE_LIMIT)
      .describe("The tickets, blockers first."),
    assumptions: z
      .array(z.string())
      .describe(
        "The choices made where the spec left something open, one line each, in the format \"Stop reasons\" in docs/agents/software-factory.md gives for assumptions. Empty when there were none."
      ),
  })
  .superRefine((answer, ctx) =>
    ticketProblems(answer).forEach((message) => ctx.addIssue({ code: "custom", message }))
  )
  .describe("The spec's tickets.");
