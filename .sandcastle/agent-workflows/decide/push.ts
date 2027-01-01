// Whether a push job pushes an agent's commits, decided from what its job
// handed over. No GitHub calls, no environment, no files: plain data in, an
// action and its reason out. Node runs it with no packages.

/** What the agent's job says of the full check, `scripts/verify-branch`: .github/actions/find-or-run-check writes it. */
export interface CheckResult {
  /** The full id of the commit it is about. */
  commit: string;
  passed: boolean;
  ranBy: "agent" | "workflow";
  /** The check's last line, or why it has none, on one line. */
  answer: string;
}

export interface PushFacts {
  /** The names of the result files the agent's job handed over. */
  resultNames: string[];
  /** The names the caller takes. */
  expectedResults: string[];
  /** How many commits the agent made. */
  commitCount: number;
  /** The last of them, worked out by the push job; null when there are none. */
  lastCommit: string | null;
  /** Whether the caller pushes only checked commits. #343 removes this: then every caller does. */
  requireCheck: boolean;
  /** Null when the agent's job handed over none. */
  checkResult: CheckResult | null;
  /** Every path the commits add, change or delete, with renames as both paths. */
  changedFiles: string[];
}

export interface PushAnswer {
  action: "push" | "refuse" | "nothing";
  reason: string;
}

/**
 * What steers later agents or runs in later jobs: the workflows and the
 * actions they run, the factory's agent scripts and prompts, the pre-commit
 * hook, the skills, Claude Code's settings, and the instructions an agent
 * reads from any folder. The reviewer reads them from the pull request's
 * branch. The agent prompts point here.
 *
 * GitHub's own guards don't fit. A token without the Workflows permission
 * covers only `.github/workflows/`. A push ruleset restricting these paths stops the
 * maintainer too: FACTORY_PAT is their token, so a bypass frees both.
 */
export const PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES = {
  folders: [".github/", ".sandcastle/", "scripts/git-hooks/", ".agents/", ".claude/"],
  fileNames: ["AGENTS.md", "CLAUDE.md"],
};

export function pushOrRefuse(facts: PushFacts): PushAnswer {
  const unexpected = facts.resultNames.filter((name) => !facts.expectedResults.includes(name));
  if (unexpected.length > 0) {
    return {
      action: "refuse",
      reason: `The agent's job handed over results this run does not take: ${listed(unexpected)}.`,
    };
  }

  if (facts.commitCount === 0) {
    return { action: "nothing", reason: "The agent made no commits, so there is nothing to push." };
  }

  const refused = facts.changedFiles.filter(onlyAPersonChanges);
  if (refused.length > 0) {
    return {
      action: "refuse",
      reason:
        "The commits change files only a person changes, which steer the factory's agents or run in its jobs: " +
        `${listed(refused)}.`,
    };
  }

  const unchecked = facts.requireCheck ? whyUnchecked(facts.checkResult, facts.lastCommit) : null;
  if (unchecked !== null) return { action: "refuse", reason: unchecked };
  return { action: "push", reason: "No file the commits change is one only a person changes." };
}

/** Why the last commit does not count as checked; null when it does. */
function whyUnchecked(result: CheckResult | null, lastCommit: string | null): string | null {
  const check = "full check, `scripts/verify-branch`,";
  if (result === null) {
    return `The agent's job handed over no result of the ${check} for the agent's last commit, ${lastCommit}.`;
  }
  if (!result.passed) {
    return `The ${check} did not pass for commit ${result.commit}, run by the ${result.ranBy}: ${listed([result.answer])}.`;
  }
  if (result.commit !== lastCommit) {
    return `The ${check} passed for commit ${result.commit}, but the agent's last commit is ${lastCommit}.`;
  }
  return null;
}

// Lower case: a checkout on a case-insensitive disk, macOS's default, reads `claude.md` as `CLAUDE.md`.
function onlyAPersonChanges(file: string): boolean {
  const path = file.toLowerCase();
  const name = path.slice(path.lastIndexOf("/") + 1);
  const { folders, fileNames } = PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES;
  return (
    folders.some((folder) => path.startsWith(folder.toLowerCase())) ||
    fileNames.some((fileName) => name === fileName.toLowerCase())
  );
}

function listed(items: string[]): string {
  return items.map((item) => `\`${item}\``).join(", ");
}
