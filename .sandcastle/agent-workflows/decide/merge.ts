// Whether a factory pull request that passed merges itself, or is left to a
// person, decided in agent-ci-result.yml from its points, the risk and door
// its review stated, the files it changes, its review and CI results, and the
// switch. No GitHub calls: plain data in, an action and its reason out. Node
// runs it with no packages.
import { afterResults, lastPassingReview, type ResultFacts } from "./results.ts";

export interface MergeFacts extends ResultFacts {
  /** GitHub's list of the pull request's files; a rename's old path too. */
  files: { path: string; previousPath: string | null }[];
  /** How many files GitHub says the pull request changes. */
  changedFiles: number;
  /** The repository variable FACTORY_AUTO_MERGE, the switch; "" when it is not set. */
  autoMerge: string;
}

/**
 * `merge`: squash-merge exactly `commit`, the head review and CI passed.
 * `marker` ends the comment that says why, and `alreadyOnRecord` says the
 * same decision on the same commit already has one.
 */
export type MergeAnswer =
  | { action: "merge"; commit: string; marker: string; reason: string }
  | { action: "leave"; marker: string; alreadyOnRecord: boolean; reason: string };

/** The repository variable that turns auto-merge on, with the value `true`. */
export const SWITCH = "FACTORY_AUTO_MERGE";

/** The branches implement-spec opens a whole spec's pull request from. */
const SPEC_BRANCH_PREFIX = "agent/spec-";

/**
 * The files only a person merges, whatever the reviewer says. A path ending
 * `/` is a directory, one with a `/` in it a file, and any other a file's
 * name wherever it is. Wider than push.ts, which keeps agents out of the
 * workflows and agent scripts altogether.
 */
const ONLY_A_PERSON_MERGES: { what: string; paths: string[] }[] = [
  { what: "a workflow", paths: [".github/"] },
  { what: "an agent script", paths: [".sandcastle/", "scripts/git-hooks/"] },
  { what: "a skill", paths: [".agents/", ".claude/", "skills-lock.json"] },
  { what: "agent instructions", paths: ["AGENTS.md", "CLAUDE.md", "docs/agents/"] },
  {
    what: "a dependency",
    paths: ["pom.xml", "package.json", "package-lock.json", "mvnw", "mvnw.cmd", ".mvn/", "Dockerfile"],
  },
  { what: "a migration", paths: ["src/main/resources/db/migration/"] },
];

export function mergeOrLeave(facts: MergeFacts): MergeAnswer {
  const head = facts.pullRequest.head;
  const leave = (reason: string): MergeAnswer => {
    const marker = mergeMarker("leave", head);
    const alreadyOnRecord = lastDecision(facts) === marker;
    return { action: "leave", marker, alreadyOnRecord, reason: `Left to a person: ${reason}` };
  };
  const results = afterResults(facts);
  if (results.action !== "pass") {
    return leave(`review and CI have not both passed for ${short(head)}. ${results.reason}`);
  }
  const passed = `the review passed and CI is green, both for ${short(results.commit)}`;
  const points = pointsOf(facts.pullRequest.labels);
  const review = lastPassingReview(facts);
  const protectedFiles = touchedProtected(facts.files);
  const reasons = [
    facts.pullRequest.headRefName.startsWith(SPEC_BRANCH_PREFIX) &&
      `it is a whole spec's pull request (\`${facts.pullRequest.headRefName}\`).`,
    points.length === 0 && "it has no `points:` label, so its size is unknown.",
    points.length > 1 &&
      `it has more than one points label (${points.map((n) => `\`points:${n}\``).join(", ")}), so its size is unclear.`,
    points.length === 1 && points[0] > 2 && `it is ${points[0]} points; only 1 or 2 merge themselves.`,
    review?.risk === "none" && "the review stated no risk.",
    review?.risk === "high" && "the review judged it high risk.",
    review?.door === "none" && "the review stated no door.",
    review?.door === "one-way" && "the review judged it a one-way door.",
    facts.files.length < facts.changedFiles &&
      `GitHub listed ${facts.files.length} of its ${facts.changedFiles} files, so the rest are unchecked.`,
    protectedFiles.length > 0 && `it changes files only a person merges: ${protectedFiles.join(", ")}.`,
    facts.autoMerge !== "true" && `auto-merge is off: the repository variable \`${SWITCH}\` is not \`true\`.`,
  ].filter((reason): reason is string => typeof reason === "string");
  if (reasons.length > 0) return leave(`${passed}, but\n\n${reasons.map((reason) => `- ${reason}`).join("\n")}`);
  return {
    action: "merge",
    commit: results.commit,
    marker: mergeMarker("merge", results.commit),
    reason:
      `This pull request merges itself. The review passed and CI is green, both for ${short(results.commit)}. ` +
      `It is ${points[0]} points, the review judged it low risk and a two-way door, it changes no file only a ` +
      `person merges, and auto-merge is on (\`${SWITCH}\`).`,
  };
}

/** Ends the comment that records a decision: `<!-- factory:merge <merge|leave> <commit> -->`. */
const mergeMarker = (action: "merge" | "leave", commit: string) => `<!-- factory:merge ${action} ${commit} -->`;

/** A marker ending its comment, not one quoted inside it. */
const MERGE_MARKER = /(<!-- factory:merge \S+ [0-9a-f]{40} -->)\s*$/;

function lastDecision(facts: MergeFacts): string | null {
  return facts.comments.flatMap(({ body }) => MERGE_MARKER.exec(body)?.[1] ?? []).at(-1) ?? null;
}

/** The numbers of the pull request's `points:<N>` labels. */
function pointsOf(labels: string[]): number[] {
  return labels.flatMap((label) => {
    const match = /^points:([1-9][0-9]*)$/.exec(label);
    return match ? [Number(match[1])] : [];
  });
}

/** Each protected path the files change, a rename's old one included, with what it is. */
function touchedProtected(files: MergeFacts["files"]): string[] {
  const paths = [...new Set(files.flatMap(({ path, previousPath }) => (previousPath ? [previousPath, path] : [path])))];
  return paths.flatMap((path) => {
    const found = ONLY_A_PERSON_MERGES.find(({ paths: patterns }) => patterns.some((pattern) => matches(path, pattern)));
    return found ? [`\`${path}\` (${found.what})`] : [];
  });
}

function matches(path: string, pattern: string): boolean {
  if (pattern.endsWith("/")) return path.startsWith(pattern);
  if (pattern.includes("/")) return path === pattern;
  return path === pattern || path.endsWith(`/${pattern}`);
}

const short = (sha: string) => sha.slice(0, 7);
