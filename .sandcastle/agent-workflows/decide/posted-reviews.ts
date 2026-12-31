// The reviews posted as comments on a pull request: which comments are one, how each ended, what the last covers, and its
// screenshots. An agent wrote most of the text, so only what matches exactly is taken from it.
// No GitHub calls: plain data in, plain data out.

/** What `read-comments <pull request> links` gives: only comments of the accounts an agent reads. */
export interface Conversation {
  comments: { url: string; createdAt: string; body: string }[];
  /** The pull request's newest commit, which is the one that merged. */
  head: { oid: string; committedDate: string };
}

export const RESULTS = { passed: "passed", changesRequested: "changes requested", none: "no result given" } as const;

export interface Review {
  url: string;
  result: (typeof RESULTS)[keyof typeof RESULTS];
  screenshots: { alt: string; url: string }[];
}

export interface Reviews {
  last: Review | null;
  /** Oldest first. */
  earlier: Review[];
  /** The newest one with screenshots: a last review of a change that shows nothing new takes none. */
  newestWithScreenshots: Review | null;
  /** The commit that merged, when the last review doesn't cover it. */
  uncoveredMerge: string | null;
}

export function lastReviews({ comments, head }: Conversation): Reviews {
  const posted = comments
    .filter(({ body }) => HEADING.test(unfenced(body)))
    .sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt));
  const reviews = posted.map(({ url, body }): Review => ({ url, result: resultOf(unfenced(body)), screenshots: screenshotsIn(unfenced(body)) }));
  const last = posted.at(-1);
  return {
    last: reviews.at(-1) ?? null,
    earlier: reviews.slice(0, -1),
    newestWithScreenshots: reviews.filter(({ screenshots }) => screenshots.length > 0).at(-1) ?? null,
    uncoveredMerge: last && !covers(last, head) ? head.oid : null,
  };
}

/** The code-review skill's first heading, as read-review-result asks for too. */
const HEADING = /^## Standards\b/m;
const OPENS_FENCE = /^ {0,3}((?:[ \t]*(?:[-*+]|[0-9]{1,9}[.)])[ \t]+)*)(`{3,}(?!.*`)|~{3,})/;
const CLOSES_FENCE = /^[ \t]*(`{3,}|~{3,})\s*$/;

/** The body without its code blocks, which can quote a review. A block that opens on a list item ends with that item. */
function unfenced(body: string): string {
  let fence: { marks: string; indent: number } | null = null;
  return body
    .split("\n")
    .filter((line) => {
      const indent = line.length - line.trimStart().length;
      if (fence && line.trim() !== "" && indent < fence.indent) fence = null;
      if (fence) {
        const [, marks = ""] = CLOSES_FENCE.exec(line) ?? [];
        if (marks.startsWith(fence.marks) && indent <= fence.indent + 3) fence = null;
        return false;
      }
      const opened = OPENS_FENCE.exec(line);
      if (opened) fence = { marks: opened[2], indent: opened[1] ? opened[0].length - opened[2].length : 0 };
      return !opened;
    })
    .join("\n");
}

function resultOf(body: string): Review["result"] {
  const results = ["Standards", "Spec"].map((axis) => new RegExp(`^## ${axis}: (PASS|CHANGES REQUESTED)\\b`, "m").exec(body)?.[1]);
  if (results.includes("CHANGES REQUESTED")) return RESULTS.changesRequested;
  return results.every((result) => result === "PASS") ? RESULTS.passed : RESULTS.none;
}

/** By the commit it names. One that names none, as the workflow's once did, covers what was committed before it was posted. */
function covers({ body, createdAt }: Conversation["comments"][number], head: Conversation["head"]): boolean {
  const commit = reviewedCommit(body);
  return commit ? head.oid.startsWith(commit) : Date.parse(head.committedDate) <= Date.parse(createdAt);
}

function reviewedCommit(body: string): string | undefined {
  // The workflow writes its line last, after everything of the agent's.
  const byWorkflow = [...body.matchAll(/^Reviewed by the review workflow(?: at ([0-9a-f]{40})\b)?/gm)].at(-1);
  if (byWorkflow) return byWorkflow[1];
  return /\bcommit `?([0-9a-f]{7,40})\b/i.exec(body.split(/^## /m)[0])?.[1];
}

/** A pattern: where GitHub keeps what is attached to a comment. */
export const UPLOAD = String.raw`https://github\.com/user-attachments/assets/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}`;
const PICTURE = new RegExp(String.raw`!\[([^\]\n]*)\]\((${UPLOAD})\)|<img [^>\n]*src="(${UPLOAD})"`, "g");

function screenshotsIn(body: string): Review["screenshots"] {
  return [...body.matchAll(PICTURE)].map(([, words = "", markdown, html]) => ({
    // Letters and digits only, so the words can't be Markdown, HTML or a mention.
    alt: words.replaceAll(/[^\p{L}\p{N} ,.-]/gu, "").replaceAll(/ +/g, " ").trim().slice(0, 100) || "screenshot",
    url: markdown ?? html,
  }));
}
