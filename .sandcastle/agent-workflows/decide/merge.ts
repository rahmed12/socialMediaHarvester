// What makes a change small and safe enough for the factory to merge into the default branch by itself:
// docs/agents/software-factory-merging.md has the rules. after-review.ts asks for a single ticket's pull request,
// final-step.ts for a spec's final one. No GitHub calls: plain data in, plain data out. Node runs it with no packages.
// Why the factory merges these itself, and why GitHub's auto-merge, rulesets and
// CODEOWNERS don't fit: docs/adr/0019-the-factory-merges-small-safe-pull-requests.md.
// Not `path.matchesGlob` for the protected paths: its `**` skips
// dot-files and dot-folders, with no option to match them.
import type { Door, Risk } from "./factory.ts";
import { PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES } from "./push.ts";

/** What a pull request's size and safety are judged by, with its review. */
export interface Change {
  labels: string[];
  /** GitHub's list of the pull request's files; a rename's old path too. */
  files: { path: string; previousPath: string | null }[];
  /** How many files GitHub says the pull request changes. */
  changedFiles: number;
}

/** The repository variable that turns merging small, safe pull requests into the default branch off. */
export const SMALL_SAFE_MERGE_SWITCH = "FACTORY_MERGES_SMALL_SAFE_PRS";

/** Not set is on, and so is `true`. Anything else is off: whoever set it meant to stop something. */
const switchedOff = (value: string): boolean => !["", "true"].includes(value.trim().toLowerCase());

/** Why the switch leaves a pull request to a person; empty when it is on. */
export const whySwitchedOff = (value: string): string[] =>
  switchedOff(value)
    ? [`merging small, safe pull requests is switched off: the repository variable \`${SMALL_SAFE_MERGE_SWITCH}\` is \`${value}\`.`]
    : [];

/**
 * Starts a spec's own branch, whose final pull request is decided before this is looked at, and any named after it,
 * such as a review's fallback, `agent/spec-<n>-<run id>`, which holds the whole spec's commits.
 */
const SPEC_BRANCH_PREFIX = "agent/spec-";

/** Why a pull request from a branch named after a spec's is left to a person; empty for any other. */
export const namedAfterASpec = (headRefName: string): string[] =>
  headRefName.startsWith(SPEC_BRANCH_PREFIX)
    ? [`its branch, \`${headRefName}\`, is named after a spec's, as a review's fallback is, so it can hold the whole spec's work.`]
    : [];

interface Protected {
  what: string;
  /** Directories, and everything in them. */
  under?: readonly string[];
  /** Files, by their path from the repository's root. */
  paths?: readonly string[];
  /** Files by their name, in any directory. */
  names?: readonly string[];
}

/**
 * The files only a person merges, whatever the reviewer says: what changes
 * how the agents work or judge, or what the build pulls in, or what a revert
 * cannot undo.
 */
const ONLY_A_PERSON_MERGES: Protected[] = [
  // The agents' own checks: verify-branch, the mutation scripts it runs and
  // test-summary; and the git and Claude Code hooks.
  { what: "a script the agents or CI run", under: ["scripts/"] },
  { what: "a skill or Claude Code setting", under: [".agents/", ".claude/"], paths: ["skills-lock.json"] },
  { what: "agent instructions", under: ["docs/agents/"], names: ["AGENTS.md", "CLAUDE.md"] },
  {
    what: "a standard the review judges by",
    under: ["docs/adr/"],
    paths: ["CODING_STANDARDS.md", "BACKEND_CODING_STANDARDS.md", "FRONTEND_CODING_STANDARDS.md"],
  },
  {
    what: "a dependency or build plugin",
    under: [".mvn/", "build-tools/"],
    names: ["pom.xml", "package.json", "package-lock.json", "mvnw", "mvnw.cmd", "Dockerfile"],
  },
  { what: "a migration", under: ["src/main/resources/db/migration/"] },
  // Last, so a group above says what the rest of what only a person changes is.
  {
    what: "a workflow or an agent script",
    under: PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES.folders,
    names: PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES.fileNames,
  },
];

const isReason = (reason: string | false): reason is string => typeof reason === "string";

/** Why a change's size, review or files leave it to a person; empty when they don't. */
export function whyNotSmallAndSafe(change: Change, review: { risk: Risk | null; door: Door | null }): string[] {
  return [
    ...whySizeLeavesIt(change.labels),
    review.risk === "high" && "the review judged it high risk.",
    !review.risk && "the review stated no risk, low or high.",
    review.door === "one-way" && "the review judged it a one-way door.",
    !review.door && "the review stated no door, two-way or one-way.",
    ...whyFilesLeaveIt(change),
  ].filter(isReason);
}

/** Why a ticket's or a pull request's points leave it to a person; empty for 1 or 2. */
export function whySizeLeavesIt(labels: string[]): string[] {
  const points = pointsOf(labels);
  return [
    points.length === 0 && "it has no `points:` label, so its size is unknown.",
    points.length > 1 &&
      `it has more than one points label (${points.map((n) => `\`points:${n}\``).join(", ")}), so its size is unclear.`,
    points.length === 1 && points[0] > 2 && `it is ${points[0]} points; only 1 or 2 merge themselves.`,
  ].filter(isReason);
}

/** Why the files leave it to a person: one only a person merges, or some GitHub did not list. */
export function whyFilesLeaveIt({ files, changedFiles }: Omit<Change, "labels">): string[] {
  const protectedFiles = touchedProtected(files);
  return [
    // Not `<`: a count that is missing is no whole list either.
    !(files.length >= changedFiles) && `GitHub listed ${files.length} of its ${changedFiles} files, so the rest are unchecked.`,
    protectedFiles.length > 0 && `it changes files only a person merges: ${protectedFiles.join(", ")}.`,
  ].filter(isReason);
}

/** The numbers of the pull request's `points:<N>` labels. */
function pointsOf(labels: string[]): number[] {
  return labels.flatMap((label) => {
    const match = /^points:([1-9][0-9]*)$/.exec(label);
    return match ? [Number(match[1])] : [];
  });
}

/** Each protected path the files change, a rename's old one included, with what it is. */
function touchedProtected(files: Change["files"]): string[] {
  const paths = [...new Set(files.flatMap(({ path, previousPath }) => (previousPath ? [previousPath, path] : [path])))];
  return paths.flatMap((path) => {
    const found = ONLY_A_PERSON_MERGES.find((guarded) => isIn(path, guarded));
    return found ? [`\`${path}\` (${found.what})`] : [];
  });
}

function isIn(path: string, { under = [], paths = [], names = [] }: Protected): boolean {
  return (
    under.some((directory) => path.startsWith(directory)) ||
    paths.includes(path) ||
    names.some((name) => path === name || path.endsWith(`/${name}`))
  );
}
