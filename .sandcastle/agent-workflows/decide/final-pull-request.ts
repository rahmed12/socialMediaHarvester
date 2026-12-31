// A spec's final pull request, from the spec's branch to the default branch:
// what of the spec still holds it back, and its description. No GitHub calls: plain data in, plain data out.
import { type PullRequestState, short } from "./factory.ts";
import { type Conversation, lastReviews, RESULTS, type Reviews, UPLOAD } from "./posted-reviews.ts";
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

const NO_REVIEW = "no review";
const UNREAD = "its reviews could not be read";
const uncovered = (commit: string) => `, but not of ${commit}, the commit that merged`;

const LINK = String.raw`\(https://[^()\s]+\)`;
/** Exactly what `noteOf` writes: anything else on a line is a person's. */
const NOTE = new RegExp(
  String.raw`\((?:${NO_REVIEW}|${UNREAD}|\[review\]${LINK}: (?:${Object.values(RESULTS).join("|")})(?:${uncovered("[0-9a-f]{7}")})?(?:; earlier: \[1\]${LINK}(?:, \[\d+\]${LINK})*)?)\)`,
);
const LISTED = /^(\s*[-*+] \[[ xX]\] #([0-9]+)\b)(.*?)(\r?)$/;
/** Exactly what `screenshotLines` writes. */
const PICTURES_OF = new RegExp(String.raw`^- #([0-9]+)(?: \(from an \[earlier review\]${LINK}\))?$`);
const PICTURE = new RegExp(String.raw`^ {2}!\[[^\]]*\]\(${UPLOAD}\)$`);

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
    const [, box, number, rest, end] = LISTED.exec(line) ?? [];
    const pr = missing.get(Number(number));
    if (!pr) return line;
    missing.delete(pr.number);
    const old = NOTE.exec(rest);
    const [before, after] = old ? [rest.slice(0, old.index), rest.slice(old.index + old[0].length)] : [" ", rest];
    const note = old && !pr.reviews ? old[0] : noteOf(pr.reviews);
    return (before + after).trim() === pr.title.trim() ? `${box} ${note}${end}` : `${box}${before}${note}${after}${end}`;
  });
  if (missing.size === 0) return lines.join("\n");
  const added = [...missing.values()].map(({ number, reviews }) => `- [ ] #${number} ${noteOf(reviews)}`);
  const last = lines.map((line) => LISTED.test(line)).lastIndexOf(true);
  return last >= 0
    ? [...lines.slice(0, last + 1), ...added, ...lines.slice(last + 1)].join("\n")
    : `${[lines.join("\n").trimEnd(), "", LIST_HEADING, "", ...added].join("\n")}\n`;
}

function noteOf(reviews: Reviews | null): string {
  if (!reviews) return `(${UNREAD})`;
  const { last, earlier, uncoveredMerge } = reviews;
  if (!last) return `(${NO_REVIEW})`;
  const stale = uncoveredMerge ? uncovered(short(uncoveredMerge)) : "";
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
  const written = section.map((line) => line.trimEnd()).filter(isWritten);
  const shown = merged.flatMap((pr) => (pr.reviews ? screenshotLines(pr.number, pr.reviews) : picturesWrittenFor(pr.number, written)));
  if (shown.join("\n") === written.join("\n")) return description;

  const persons = section.filter((line) => !isWritten(line.trimEnd())).join("\n").trim();
  const content = [...shown, ...(persons ? [persons] : [])];
  const [before, after] = start >= 0 ? [lines.slice(0, start), lines.slice(end)] : [[description.trimEnd(), ""], []];
  return [...before, ...(content.length > 0 ? [SCREENSHOTS_HEADING, ...content.flatMap((line) => ["", line]), ""] : []), ...after].join("\n");
}

const isWritten = (line: string) => PICTURES_OF.test(line) || PICTURE.test(line);

function picturesWrittenFor(number: number, written: string[]): string[] {
  const start = written.findIndex((line) => PICTURES_OF.exec(line)?.[1] === String(number));
  if (start < 0) return [];
  const next = written.findIndex((line, i) => i > start && PICTURES_OF.test(line));
  return written.slice(start, next < 0 ? undefined : next);
}

function screenshotLines(number: number, { last, newestWithScreenshots: source }: Reviews): string[] {
  if (!source) return [];
  const from = source === last ? "" : ` (from an [earlier review](${source.url}))`;
  return [`- #${number}${from}`, ...source.screenshots.map(({ alt, url }) => `  ![${alt}](${url})`)];
}
