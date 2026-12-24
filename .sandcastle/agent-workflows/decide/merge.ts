// Whether a factory pull request that passed merges itself, or is left to a
// person, decided in agent-ci-result.yml from its points, the risk and door
// its review stated, the files it changes, its review and CI results, and the
// switch. No GitHub calls: plain data in, an action and its reason out. Node
// runs it with no packages.
//
// GitHub's own guards don't fit. Its auto-merge (`gh pr merge --auto`) merges
// once the required checks and approvals pass, and none of those reads a
// points label or the risk and door a review recorded. A ruleset or required
// check that did would hold up every pull request it leaves to a person too,
// the maintainer's own merge of them included. CODEOWNERS can't guard the
// protected files: FACTORY_PAT is the maintainer's token, so the code owner
// would have to approve their own pull request, which GitHub refuses.
import { markersIn, short } from "./factory.ts";
import { PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES } from "./push.ts";
import { afterResults, bothPassed, lastPass, type ResultFacts } from "./results.ts";

export interface MergeFacts extends ResultFacts {
  /** GitHub's list of the pull request's files; a rename's old path too. */
  files: { path: string; previousPath: string | null }[];
  /** How many files GitHub says the pull request changes. */
  changedFiles: number;
  /** The value of MERGE_SWITCH_VARIABLE, "" when it is not set. */
  mergeSwitch: string;
}

/**
 * A comment that records a decision on a commit: `marker` ends it, and
 * `alreadyOnRecord` says one with the same marker is already the last.
 */
export interface Decision {
  reason: string;
  marker: string;
  alreadyOnRecord: boolean;
}

/**
 * `merge`: squash-merge exactly `commit`, the head review and CI passed, then
 * post `merged`; or post `refused` when GitHub refuses the merge.
 */
export type MergeAnswer =
  | { action: "merge"; commit: string; merged: Decision; refused: Decision }
  | ({ action: "leave" } & Decision);

/** The repository variable that turns on merging small, safe pull requests, with the value `true`. */
const MERGE_SWITCH_VARIABLE = "FACTORY_MERGES_SMALL_SAFE_PRS";

/** The branches implement-spec opens a whole spec's pull request from. */
const SPEC_BRANCH_PREFIX = "agent/spec-";

interface Protected {
  what: string;
  /** Directories, and everything in them. */
  under?: readonly string[];
  /** Files, by their path from the repository's root. */
  files?: readonly string[];
  /** Files by their name, in any directory. */
  named?: readonly string[];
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
  { what: "a skill", under: [".agents/", ".claude/"], files: ["skills-lock.json"] },
  { what: "agent instructions", under: ["docs/agents/"], named: ["AGENTS.md", "CLAUDE.md"] },
  // The review prompt's standards.
  {
    what: "a standard the review judges by",
    under: ["docs/adr/"],
    files: ["CODING_STANDARDS.md", "BACKEND_CODING_STANDARDS.md", "FRONTEND_CODING_STANDARDS.md"],
  },
  {
    what: "a dependency or build plugin",
    under: [".mvn/", "build-tools/"],
    named: ["pom.xml", "package.json", "package-lock.json", "mvnw", "mvnw.cmd", "Dockerfile"],
  },
  { what: "a migration", under: ["src/main/resources/db/migration/"] },
  // Last, so a group above says what the rest of what only a person changes is.
  {
    what: "a workflow or an agent script",
    under: PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES.folders,
    named: PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES.fileNames,
  },
];

export function mergeOrLeave(facts: MergeFacts): MergeAnswer {
  const head = facts.pullRequest.head;
  const leave = (reason: string): MergeAnswer => ({
    action: "leave",
    ...decision(facts, "leave", head, `Left to a person: ${reason}`),
  });
  const results = afterResults(facts);
  if (!bothPassed(results)) {
    return leave(`review and CI have not both passed for ${short(head)}. ${results.reason}`);
  }
  const passed = `the review passed and CI is green, both for ${short(head)}`;
  const points = pointsOf(facts.pullRequest.labels);
  const review = lastPass(facts);
  const protectedFiles = touchedProtected(facts.files);
  const reasons = [
    facts.pullRequest.headRefName.startsWith(SPEC_BRANCH_PREFIX) &&
      `it is a whole spec's pull request (\`${facts.pullRequest.headRefName}\`).`,
    points.length === 0 && "it has no `points:` label, so its size is unknown.",
    points.length > 1 &&
      `it has more than one points label (${points.map((n) => `\`points:${n}\``).join(", ")}), so its size is unclear.`,
    points.length === 1 && points[0] > 2 && `it is ${points[0]} points; only 1 or 2 merge themselves.`,
    review?.risk === "high" && "the review judged it high risk.",
    !review?.risk && "the review stated no risk, low or high.",
    review?.door === "one-way" && "the review judged it a one-way door.",
    !review?.door && "the review stated no door, two-way or one-way.",
    facts.files.length < facts.changedFiles &&
      `GitHub listed ${facts.files.length} of its ${facts.changedFiles} files, so the rest are unchecked.`,
    protectedFiles.length > 0 && `it changes files only a person merges: ${protectedFiles.join(", ")}.`,
    facts.mergeSwitch !== "true" &&
      `the switch for merging small, safe pull requests is off: the repository variable \`${MERGE_SWITCH_VARIABLE}\` is not \`true\`.`,
  ].filter((reason): reason is string => typeof reason === "string");
  if (reasons.length > 0) {
    return leave(`${passed}, but\n\n${reasons.map((reason) => `- ${reason}`).join("\n")}`);
  }
  const commit = short(head);
  return {
    action: "merge",
    commit: head,
    merged: decision(
      facts,
      "merge",
      head,
      `This pull request merged itself. The review passed and CI is green, both for ${commit}. ` +
        `It is ${points[0] === 1 ? "1 point" : `${points[0]} points`}, the review judged it low risk and a two-way ` +
        `door, it changes no file only a person merges, and the switch for merging small, safe pull requests is on (\`${MERGE_SWITCH_VARIABLE}\`).`,
    ),
    refused: decision(
      facts,
      "refused",
      head,
      `GitHub refused to merge ${commit}, which passed everything that lets a pull request merge itself; the logs ` +
        "say why. A new head gets its own CI and review, which decide again; otherwise a person merges it.",
    ),
  };
}

type DecisionKind = "merge" | "refused" | "leave";

function decision(facts: MergeFacts, kind: DecisionKind, commit: string, reason: string): Decision {
  const marker = `<!-- factory:merge ${kind} ${commit} -->`;
  return { reason, marker, alreadyOnRecord: lastDecision(facts) === marker };
}

/** A marker ending its comment, not one quoted inside it. */
const MERGE_MARKER = /(<!-- factory:merge \S+ [0-9a-f]{40} -->)\s*$/;

function lastDecision(facts: MergeFacts): string | null {
  return markersIn(facts.comments, (body) => MERGE_MARKER.exec(body)?.[1] ?? null).at(-1)?.marker ?? null;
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
    const found = ONLY_A_PERSON_MERGES.find((guarded) => isIn(path, guarded));
    return found ? [`\`${path}\` (${found.what})`] : [];
  });
}

function isIn(path: string, { under = [], files = [], named = [] }: Protected): boolean {
  return (
    under.some((directory) => path.startsWith(directory)) ||
    files.includes(path) ||
    named.some((name) => path === name || path.endsWith(`/${name}`))
  );
}
