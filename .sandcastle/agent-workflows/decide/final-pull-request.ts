// A spec's final pull request, from the spec's branch to the default branch:
// what of the spec still holds it back, and its description. No GitHub calls: plain data in, plain data out.
import type { PullRequestState } from "./factory.ts";
import type { IssueState } from "./spec-step.ts";

/** What of the spec is still open, or null when nothing is. */
export function stillOpen({ tickets, pullRequests }: {
  tickets: { number: number; state: IssueState }[];
  pullRequests: { number: number; state: PullRequestState }[];
}): string | null {
  const open = [
    named("ticket", tickets),
    named("pull request", pullRequests, " into its branch"),
  ].filter((part) => part !== null);
  return open.length > 0 ? open.join("; ") : null;
}

function named(noun: string, all: { number: number; state: string }[], where = ""): string | null {
  const open = all.filter(({ state }) => state === "OPEN").map(({ number }) => `#${number}`);
  if (open.length === 0) return null;
  return `${noun}${open.length === 1 ? "" : "s"} ${open.join(", ")}${where}`;
}

export interface DescriptionFacts {
  /** The final pull request's description now. */
  description: string;
  /** Every pull request merged into the spec's branch, whoever merged it; on a spec reopened after its final merge, only those since. */
  merged: { number: number; title: string }[];
}

const LIST_HEADING = "## Pull requests";
const LISTED = /^\s*[-*+] \[[ xX]\] #([0-9]+)\b/;

/**
 * The final pull request's description with every merged pull request in its
 * list. A line already there is left as it is, since a person ticks its box.
 * docs/agents/building-a-spec-by-hand.md gives the same shape.
 */
export function finalDescription({ description, merged }: DescriptionFacts): { description: string; changed: boolean } {
  const lines = description.split("\n");
  const listed = lines.flatMap((line) => LISTED.exec(line)?.[1] ?? []).map(Number);
  const missing = merged
    .filter(({ number }) => !listed.includes(number))
    .sort((a, b) => a.number - b.number)
    .map(({ number, title }) => `- [ ] #${number} ${title}`);
  if (missing.length === 0) return { description, changed: false };
  const last = lines.map((line) => LISTED.test(line)).lastIndexOf(true);
  const after =
    last >= 0
      ? [...lines.slice(0, last + 1), ...missing, ...lines.slice(last + 1)].join("\n")
      : `${[description.trimEnd(), "", LIST_HEADING, "", ...missing].join("\n")}\n`;
  return { description: after, changed: true };
}
