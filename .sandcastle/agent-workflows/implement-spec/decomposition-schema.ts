import { z } from "zod";

// The first loop's answer: one spec turned into an ordered queue of tickets.
// agent-implement-spec.yml creates one GitHub issue per entry, in `position`
// order, and the chain then works through them one at a time.
export const specDecompositionSchema = z
  .strictObject({
    tickets: z
      .array(
        z.strictObject({
          position: z
            .number()
            .int()
            .min(1)
            .describe(
              "Build order, starting at 1. The chain always takes the lowest open position whose dependencies are closed."
            ),
          title: z
            .string()
            .max(100)
            .describe(
              "The issue title. Say what the ticket delivers, not which layer it edits."
            ),
          body: z
            .string()
            .describe(
              "The ticket. Markdown, with a `## What` and a `## Done when` — the second is what the review workflow checks the pull request against, so it has to be checkable from a diff."
            ),
          shape: z
            .enum([
              "service",
              "controller-only",
              "ui-only",
              "schema-change",
              "cross-cutting",
            ])
            .describe(
              "Where the ticket's change mostly lands. `service`: a rule, calculation or query behind a service's entry point, with its tests. `controller-only`: a controller endpoint, and nothing it calls changes. `ui-only`: frontend/ components and what they render, no data change. `schema-change`: a new Flyway migration and the code that maps it. `cross-cutting`: more than one of these at once — usually a ticket worth splitting."
            ),
          points: z
            .union([
              z.literal(1),
              z.literal(2),
              z.literal(3),
              z.literal(5),
              z.literal(8),
              z.literal(13),
            ])
            .describe(
              "Story points: the ticket's effort, estimated against the other tickets in this queue. The issue gets a `points:<N>` label with it."
            ),
          depends_on: z
            .array(z.number().int().min(1))
            .describe(
              "Positions that must be finished first. Empty means it can be built the moment the queue opens — those are the ones that could run in parallel."
            ),
        })
      )
      .min(1)
      .max(12)
      .describe(
        "The queue, in build order. Keep it short. A queue longer than about eight is a spec that wanted decomposing into two specs."
      ),
  })
  .describe("The spec, cut into an ordered queue of tickets.");
