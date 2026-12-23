import * as path from "node:path";
import * as sandcastle from "@ai-hero/sandcastle";
import { noSandbox } from "@ai-hero/sandcastle/sandboxes/no-sandbox";
import { claudeAgent, writeJson } from "../shared/common";
import { extractionPrompt } from "../shared/extraction-prompt";
import { runWithExtraction } from "../shared/run-with-extraction";
import { specTicketsSchema } from "./tickets-schema";

// Writes tickets, not code. The workflow's publish job creates them.
const result = await runWithExtraction({
  name: "create-tickets",
  agent: claudeAgent(),
  sandbox: noSandbox(),
  logging: { type: "stdout" },
  promptFile: path.join(import.meta.dirname, "create-tickets-prompt.md"),
  output: sandcastle.Output.object({ tag: "tickets", schema: specTicketsSchema }),
  extractionPrompt: extractionPrompt("tickets", specTicketsSchema),
});

writeJson("tickets.json", result.output);
