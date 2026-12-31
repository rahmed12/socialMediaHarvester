// A spec's final pull request, from the spec's branch to the default branch:
// what of the spec still holds it back, and its description. No GitHub calls: plain data in, plain data out.
import { type PullRequestState, short } from "./factory.ts";
import { type Conversation, lastReviews, type Reviews } from "./posted-reviews.ts";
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

export interface MergedPullRequest {
  number: number;
  title: string;
  /** Null when it could not be read. */
  conversation: Conversation | null;
}

export interface DescriptionFacts {
  /** The final pull request's description now. */
  description: string;
  /** Every pull request merged into the spec's branch, whoever merged it; on a spec reopened after its final merge, only those since. */
  merged: MergedPullRequest[];
}

type Reviewed = Omit<MergedPullRequest, "conversation"> & { reviews: Reviews | null };

const LIST_HEADING = "## Pull requests";
const SCREENSHOTS_HEADING = "## Screenshots";
/** GitHub refuses a description of more than 65536 characters. */
const LONGEST = 65_000;

const NO_REVIEW = "(no review)";
const UNREAD = "(its reviews could not be read)";
const URL = String.raw`\(https://[^()\s]+\)`;
/** Exactly what `reviewNote` writes: anything else on a line is a person's. */
const NOTE = String.raw`\((?:no review|its reviews could not be read|\[review\]${URL}: (?:passed|changes requested|no result given)(?:, but not of [0-9a-f]{7}, the commit that merged)?(?:; earlier: \[1\]${URL}(?:, \[\d+\]${URL})*)?)\)`;
const LISTED = new RegExp(String.raw`^(\s*[-*+] \[[ xX]\] #([0-9]+)\b)(?: (${NOTE}))?(.*?)(\r?)$`);
/** Exactly what `screenshotLines` writes. */
const SHOWN_FOR = new RegExp(String.raw`^- #([0-9]+)(?: \(from an \[earlier review\]${URL}\))?$`);
const SHOWN = /^ {2}!\[[^\]]*\]\(https:\/\/github\.com\/user-attachments\/assets\/[0-9a-f-]+\)$/;

/**
 * The final pull request's description with every merged pull request in its list, the reviews of each, and the
 * screenshots those took. No titles: GitHub adds one to each number that starts a list item.
 * docs/agents/building-a-spec-by-hand.md gives the same shape.
 */
export function finalDescription({ description, merged }: DescriptionFacts): { description: string; changed: boolean } {
  const reviewed = merged
    .map(({ conversation, ...pr }) => ({ ...pr, reviews: conversation && lastReviews(conversation) }))
    .sort((a, b) => a.number - b.number);
  const listed = withList(description, reviewed);
  const shown = withScreenshots(listed, reviewed);
  const after = shown.length > LONGEST ? withScreenshots(listed, []) : shown;
  return { description: after, changed: after !== description };
}

function withList(description: string, merged: Reviewed[]): string {
  const missing = new Map(merged.map((pr) => [pr.number, pr]));
  const lines = description.split("\n").map((line) => {
    const [, box, number, note, rest, end] = LISTED.exec(line) ?? [];
    const pr = missing.get(Number(number));
    if (!pr) return line;
    missing.delete(pr.number);
    return `${box} ${pr.reviews ? reviewNote(pr.reviews) : (note ?? UNREAD)}${rest.trim() === pr.title.trim() ? "" : rest}${end}`;
  });
  if (missing.size === 0) return lines.join("\n");
  const added = [...missing.values()].map(({ number, reviews }) => `- [ ] #${number} ${reviews ? reviewNote(reviews) : UNREAD}`);
  const last = lines.map((line) => LISTED.test(line)).lastIndexOf(true);
  return last >= 0
    ? [...lines.slice(0, last + 1), ...added, ...lines.slice(last + 1)].join("\n")
    : `${[lines.join("\n").trimEnd(), "", LIST_HEADING, "", ...added].join("\n")}\n`;
}

function reviewNote({ last, earlier, missed }: Reviews): string {
  if (!last) return NO_REVIEW;
  const stale = missed ? `, but not of ${short(missed)}, the commit that merged` : "";
  const before = earlier.map(({ url }, i) => `[${i + 1}](${url})`).join(", ");
  return `([review](${last.url}): ${last.result}${stale}${before && `; earlier: ${before}`})`;
}

/** Only the lines this module wrote are replaced, and only when they differ: a person's words between them stay. */
function withScreenshots(description: string, merged: Reviewed[]): string {
  const lines = description.split("\n");
  const start = lines.findIndex((line) => line.trimEnd() === SCREENSHOTS_HEADING);
  const next = lines.findIndex((line, i) => i > start && /^##? /.test(line));
  const end = next >= 0 ? next : lines.length;
  const section = start >= 0 ? lines.slice(start + 1, end) : [];
  const written = section.map((line) => line.trimEnd()).filter(isShown);
  const shown = merged.flatMap((pr) => (pr.reviews ? screenshotLines(pr.number, pr.reviews) : shownFor(pr.number, written)));
  if (shown.join("\n") === written.join("\n")) return description;

  const persons = section.filter((line) => !isShown(line.trimEnd())).join("\n").trim();
  const content = [...shown, ...(persons ? [persons] : [])];
  const [before, after] = start >= 0 ? [lines.slice(0, start), lines.slice(end)] : [[description.trimEnd(), ""], []];
  return [...before, ...(content.length > 0 ? [SCREENSHOTS_HEADING, ...content.flatMap((line) => ["", line]), ""] : []), ...after].join("\n");
}

const isShown = (line: string) => SHOWN_FOR.test(line) || SHOWN.test(line);

function shownFor(number: number, written: string[]): string[] {
  const start = written.findIndex((line) => SHOWN_FOR.exec(line)?.[1] === String(number));
  if (start < 0) return [];
  const next = written.findIndex((line, i) => i > start && SHOWN_FOR.test(line));
  return written.slice(start, next < 0 ? undefined : next);
}

function screenshotLines(number: number, { last, illustrated }: Reviews): string[] {
  if (!illustrated) return [];
  const from = illustrated === last ? "" : ` (from an [earlier review](${illustrated.url}))`;
  return [`- #${number}${from}`, ...illustrated.screenshots.map(({ alt, url }) => `  ![${alt}](${url})`)];
}
