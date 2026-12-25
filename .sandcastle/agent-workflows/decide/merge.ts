// Whether a factory pull request that passed merges itself, or is left to a
// person. One into a spec's branch merges there once its review and CI passed.
// Any other is decided in agent-ci-result.yml from its points, the risk and door
// its review stated, the files it changes, whether it is a draft, its review
// and CI results, and the switch; a spec's final one from the same facts of
// every small pull request it is built from. No GitHub calls: plain data in, an
// action and its reason out. Node runs it with no packages. Why the factory merges
// these itself, and why GitHub's auto-merge, rulesets and CODEOWNERS don't fit:
// docs/adr/0019-the-factory-merges-small-safe-pull-requests.md. Not
// `path.matchesGlob` for the protected paths: its `**` skips dot-files and
// dot-folders, with no option to match them.
import {
  markersIn,
  mergeMarker,
  type MergeKind,
  type PullRequestHistory,
  readCleanMergeMarker,
  readMergeMarker,
  readResolvedMarker,
  type ReviewedMarker,
  short,
  whyNotTheFactorys,
} from "./factory.ts";
import type { SpecProgress } from "./final-pull-request.ts";
import { PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES } from "./push.ts";
import { afterResults, bothPassed, keptThrough, lastPass, type ResultFacts } from "./results.ts";
import { specOfBranch, ticketNamedIn } from "./spec-step.ts";

/** What a pull request's size and safety are judged by, with its review. */
interface Change {
  labels: string[];
  /** GitHub's list of the pull request's files; a rename's old path too. */
  files: { path: string; previousPath: string | null }[];
  /** How many files GitHub says the pull request changes. */
  changedFiles: number;
}

/** A small pull request that merged into a spec's branch, whoever merged it. */
export interface MergedPullRequest extends Change, PullRequestHistory {
  number: number;
  headRefName: string;
  isCrossRepository: boolean;
  /** Its branch's head as it merged. */
  head: string;
  /** The commit it became on the spec's branch; null when GitHub names none. */
  commit: string | null;
}

/** What a spec's final pull request takes to the default branch. */
export interface SpecWork {
  pullRequests: MergedPullRequest[];
  /** The commits of the final pull request's head that its base lacks. */
  commits: string[];
  /** How many of them GitHub says there are. */
  commitCount: number;
}

export interface MergeFacts extends ResultFacts, Omit<Change, "labels"> {
  /** On a spec's final pull request, what it is built from; null on any other. */
  specWork: SpecWork | null;
  /** The value of SMALL_SAFE_MERGE_SWITCH, "" when it is not set. */
  mergeSwitch: string;
  /** Whether the pull request is a draft as the facts are read, before this run marks it ready. */
  isDraft: boolean;
  /** The pull request's description, which names its ticket. */
  body: string;
}

/**
 * A comment that records a decision on a commit: `marker` ends it, and
 * `alreadyOnRecord` says one with the same marker is already the last.
 */
export interface MergeComment {
  reason: string;
  marker: string;
  alreadyOnRecord: boolean;
}

/**
 * What follows a merge into a spec's branch, where GitHub closes no issue:
 * close `ticket`, when the description names one, and start the spec's next step.
 */
export interface IntoSpec {
  spec: number;
  ticket: number | null;
}

/**
 * `merge`: squash-merge exactly `commit`, the head review and CI passed for, then
 * post `merged`; or post `refused` when GitHub refuses the merge. `intoSpec` is
 * there only on a merge into a spec's branch.
 */
export type MergeAnswer =
  | { action: "merge"; commit: string; merged: MergeComment; refused: MergeComment; intoSpec?: IntoSpec }
  | ({ action: "leave" } & MergeComment);

/** The repository variable that turns on merging small, safe pull requests, with the value `true`. */
const SMALL_SAFE_MERGE_SWITCH = "FACTORY_MERGES_SMALL_SAFE_PRS";

/** The branches implement-spec opens a whole spec's pull request from. */
const SPEC_BRANCH_PREFIX = "agent/spec-";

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

export function mergeOrLeave(facts: MergeFacts): MergeAnswer {
  const head = facts.pullRequest.head;
  const leave = (reason: string): MergeAnswer => ({
    action: "leave",
    ...mergeComment(facts, "leave", head, `Left to a person: ${reason}`),
  });
  const results = afterResults(facts);
  if (!bothPassed(results)) {
    return leave(`review and CI have not both passed for ${short(head)}. ${results.reason}`);
  }
  const unlessSwitchedOn =
    facts.mergeSwitch !== "true" &&
    `the switch for merging small, safe pull requests is off: the repository variable \`${SMALL_SAFE_MERGE_SWITCH}\` is not \`true\`.`;
  const review = lastPass(facts);
  const passed = passedFor(head, review?.commit ?? head);
  // The factory's own draft goes ready this run; a draft after that is a person's.
  const aPersonsDraft =
    facts.isDraft && results.action !== "mark-ready" &&
    "it is a draft: a person made it one after the factory marked it ready.";
  const merge = (merged: string) => ({
    action: "merge" as const,
    commit: head,
    merged: mergeComment(facts, "merge", head, merged),
    refused: mergeComment(
      facts,
      "refused",
      head,
      `GitHub refused to merge ${short(head)}, which passed everything that lets a pull request merge itself; the logs ` +
        "say why. A new head gets its own CI and review, which decide again; otherwise a person merges it.",
    ),
  });
  if (facts.spec) {
    const green = `CI is green on ${short(head)} and nothing of spec #${facts.spec.number} is open`;
    const reasons = [aPersonsDraft, ...notAllSmallAndSafe(facts, facts.spec), unlessSwitchedOn].filter(isReason);
    if (reasons.length > 0) return leave(`${green}, but\n\n${listed(reasons)}`);
    return merge(
      `This pull request merged itself: ${green}. Every pull request merged into its branch ` +
        `(${mergedOf(facts.spec).map((n) => `#${n}`).join(", ")}) is 1 or 2 points, was judged low risk and a two-way door ` +
        "by its review, and changes no file only a person merges. The switch for merging small, safe pull requests is " +
        `on (\`${SMALL_SAFE_MERGE_SWITCH}\`).`,
    );
  }
  const { baseRefName } = facts.pullRequest;
  const spec = specOfBranch(baseRefName);
  if (spec !== null) {
    if (aPersonsDraft) return leave(`${passed}, but\n\n- ${aPersonsDraft}`);
    // Its description's "Closes" is an agent's text, and closing the spec would end the build.
    const named = ticketNamedIn(facts.body);
    return {
      ...merge(`This pull request merged itself into spec #${spec}'s branch, \`${baseRefName}\`: ${passed}.`),
      intoSpec: { spec, ticket: named === spec ? null : named },
    };
  }
  const { labels } = facts.pullRequest;
  const reasons = [
    aPersonsDraft,
    facts.pullRequest.headRefName.startsWith(SPEC_BRANCH_PREFIX) &&
      `it is a whole spec's pull request (\`${facts.pullRequest.headRefName}\`).`,
    ...notSmallOrSafe({ labels, files: facts.files, changedFiles: facts.changedFiles }, review),
    unlessSwitchedOn,
  ].filter(isReason);
  if (reasons.length > 0) return leave(`${passed}, but\n\n${listed(reasons)}`);
  return merge(
    `This pull request merged itself: ${passed}. ` +
      `It is ${pointsOf(labels)[0] === 1 ? "1 point" : `${pointsOf(labels)[0]} points`}, the review judged it low risk and a two-way ` +
      `door, it changes no file only a person merges, and the switch for merging small, safe pull requests is on (\`${SMALL_SAFE_MERGE_SWITCH}\`).`,
  );
}

const isReason = (reason: string | false): reason is string => typeof reason === "string";

const listed = (reasons: string[]) => reasons.map((reason) => `- ${reason}`).join("\n");

/** Why a change's size, review or files leave it to a person; empty when they don't. */
function notSmallOrSafe(change: Change, review: Pick<ReviewedMarker, "risk" | "door"> | null): string[] {
  const points = pointsOf(change.labels);
  const protectedFiles = touchedProtected(change.files);
  return [
    points.length === 0 && "it has no `points:` label, so its size is unknown.",
    points.length > 1 &&
      `it has more than one points label (${points.map((n) => `\`points:${n}\``).join(", ")}), so its size is unclear.`,
    points.length === 1 && points[0] > 2 && `it is ${points[0]} points; only 1 or 2 merge themselves.`,
    review?.risk === "high" && "the review judged it high risk.",
    !review?.risk && "the review stated no risk, low or high.",
    review?.door === "one-way" && "the review judged it a one-way door.",
    !review?.door && "the review stated no door, two-way or one-way.",
    // Not `<`: a count that is missing is no whole list either.
    !(change.files.length >= change.changedFiles) &&
      `GitHub listed ${change.files.length} of its ${change.changedFiles} files, so the rest are unchecked.`,
    protectedFiles.length > 0 && `it changes files only a person merges: ${protectedFiles.join(", ")}.`,
  ].filter(isReason);
}

/** The numbers of the pull requests that merged into the spec's branch. */
const mergedOf = ({ pullRequests }: SpecProgress) =>
  pullRequests.filter(({ state }) => state === "MERGED").map(({ number }) => number);

/**
 * Why a spec's final pull request is not made only of small, safe pull
 * requests. Each merged one is held to the rules for merging into the default
 * branch, and each commit has to be one of theirs or a clean merge of the base,
 * so nothing gets there that no small pull request's review saw.
 */
function notAllSmallAndSafe(facts: MergeFacts, spec: SpecProgress): string[] {
  const { specWork: work, comments } = facts;
  if (!work) return ["what it is built from could not be read."];
  const numbers = mergedOf(spec);
  const perPullRequest = numbers.flatMap((number) => {
    const small = work.pullRequests.find((pr) => pr.number === number);
    return (small ? whyNotSmallAndSafe(small) : ["it could not be read."]).map((reason) => `#${number}: ${reason}`);
  });
  const resolved = markersIn(comments, readResolvedMarker).map(({ marker }) => marker.merge);
  const known = [
    ...work.pullRequests.map(({ commit }) => commit),
    ...markersIn(comments, readCleanMergeMarker).map(({ marker }) => marker.merge),
    ...resolved,
  ];
  const unknown = work.commits.filter((commit) => !known.includes(commit));
  return [
    numbers.length === 0 && "no pull request merged into its branch, so nothing says how big or safe it is.",
    ...perPullRequest,
    resolved.length > 0 && `an agent resolved a conflict with its base in ${resolved.map(short).join(", ")}.`,
    unknown.length > 0 &&
      `it has commits that are neither a small pull request's squash nor a clean merge of its base: ${unknown.map(short).join(", ")}.`,
    work.commits.length !== work.commitCount &&
      `GitHub listed ${work.commits.length} of its ${work.commitCount} commits, so the rest are unchecked.`,
  ].filter(isReason);
}

function whyNotSmallAndSafe(small: MergedPullRequest): string[] {
  const notTheFactorys = whyNotTheFactorys(small);
  const pass = lastPass(small);
  // The pass counts only for what merged, as it does before a merge.
  const review = pass && !pass.outdated && keptThrough(small, pass.commit, small.head) ? pass : null;
  return [
    notTheFactorys !== null && `${notTheFactorys[0].toLowerCase()}${notTheFactorys.slice(1)}`,
    ...(review
      ? notSmallOrSafe(small, review)
      : [
          pass?.outdated
            ? "a factory review started after the last one that passed, and did not pass."
            : `no factory review of ${short(small.head)}, the commit that merged, passed.`,
          // What needs no review to know. The line above already leaves it, so this risk and door decide nothing.
          ...notSmallOrSafe(small, { risk: "low", door: "two-way" }),
        ]),
  ].filter(isReason);
}

/** What passed for which commit: the review's may be one the head only merges the base into cleanly. */
function passedFor(head: string, reviewed: string): string {
  if (reviewed === head) return `the review passed and CI is green, both for ${short(head)}`;
  return `CI passed on ${short(head)}; the review passed on ${short(reviewed)}, and the commits since only merge the base cleanly`;
}

function mergeComment(facts: MergeFacts, kind: MergeKind, commit: string, reason: string): MergeComment {
  const last = lastMergeMarker(facts);
  return { reason, marker: mergeMarker(kind, commit), alreadyOnRecord: last?.kind === kind && last.commit === commit };
}

function lastMergeMarker(facts: MergeFacts) {
  return markersIn(facts.comments, readMergeMarker).at(-1)?.marker ?? null;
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

function isIn(path: string, { under = [], paths = [], names = [] }: Protected): boolean {
  return (
    under.some((directory) => path.startsWith(directory)) ||
    paths.includes(path) ||
    names.some((name) => path === name || path.endsWith(`/${name}`))
  );
}
