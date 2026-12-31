// The reviews posted as comments on a pull request: which comments are one, how each ended, what the last covers, and its
// screenshots. An agent wrote most of the text, so only what matches exactly is taken from it.
// No GitHub calls: plain data in, plain data out.

/** What `read-comments <pull request> links` gives: only comments of the accounts an agent reads. */
export interface Conversation {
  comments: { url: string; createdAt: string; body: string }[];
  /** The pull request's newest commit, which is the one that merged. */
  head: { oid: string; committedDate: string };
}

export interface Review {
  url: string;
  result: "passed" | "changes requested" | "no result given";
  screenshots: { alt: string; url: string }[];
}

export interface Reviews {
  last: Review | null;
  /** Oldest first. */
  earlier: Review[];
  /** The newest one with screenshots: a last review of a change that shows nothing new takes none. */
  illustrated: Review | null;
  /** The commit that merged, when the last review doesn't cover it. */
  missed: string | null;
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
    illustrated: reviews.filter(({ screenshots }) => screenshots.length > 0).at(-1) ?? null,
    missed: last && !covers(last, head) ? head.oid : null,
  };
}

/** The code-review skill's first heading, as read-review-result asks for too. */
const HEADING = /^## Standards\b/m;
const FENCED = /^ {0,3}(`{3,}|~{3,})[^]*?(?:^ {0,3}\1[`~]*\s*$|$(?![^]))/gm;

const unfenced = (body: string) => body.replaceAll(FENCED, "");

function resultOf(body: string): Review["result"] {
  const results = ["Standards", "Spec"].map((axis) => new RegExp(`^## ${axis}: (PASS|CHANGES REQUESTED)\\b`, "m").exec(body)?.[1]);
  if (results.includes("CHANGES REQUESTED")) return "changes requested";
  return results.every((result) => result === "PASS") ? "passed" : "no result given";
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

const UPLOAD = String.raw`https://github\.com/user-attachments/assets/[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}`;
const PICTURE = new RegExp(String.raw`!\[([^\]\n]*)\]\((${UPLOAD})\)|<img [^>\n]*src="(${UPLOAD})"`, "g");

function screenshotsIn(body: string): Review["screenshots"] {
  return [...body.matchAll(PICTURE)].map(([, words = "", markdown, html]) => ({
    // Letters and digits only, so the words can't be Markdown, HTML or a mention.
    alt: words.replaceAll(/[^\p{L}\p{N} ,.-]/gu, "").replaceAll(/ +/g, " ").trim().slice(0, 100) || "screenshot",
    url: markdown ?? html,
  }));
}
