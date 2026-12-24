// Whether a push job pushes an agent's commits, decided from what its job
// handed over. No GitHub calls, no environment, no files: plain data in, an
// action and its reason out. Node runs it with no packages.

export interface PushFacts {
  /** The names of the result files the agent's job handed over. */
  resultNames: string[];
  /** The names the caller takes. */
  expectedResults: string[];
  /** The commits after the run's start, the tip first: each one's `Factory-Built` trailer values. */
  commits: { factoryBuilt: string[] }[];
  /** Every path the commits add, change or delete, with renames as both paths. */
  changedFiles: string[];
  /**
   * The ticket an implement-spec build marks as built. Its marker commit, the
   * tip, is the factory's, not the agent's. Null for any other run.
   */
  builtTicket: number | null;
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
 * covers only `.github/workflows/`, and update-branch must push the base's
 * workflow changes. A push ruleset restricting these paths stops the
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

  const nothing: PushAnswer = { action: "nothing", reason: "The agent made no commits, so there is nothing to push." };
  const [tip, ...rest] = facts.commits;
  if (tip === undefined) {
    return nothing;
  }
  if (facts.builtTicket !== null && tip.factoryBuilt.join() !== `#${facts.builtTicket}`) {
    return {
      action: "refuse",
      reason: `The last commit is not the factory's own, which marks #${facts.builtTicket} as built.`,
    };
  }
  const agentCommits = facts.builtTicket === null ? facts.commits : rest;
  if (agentCommits.length === 0) {
    return nothing;
  }
  if (agentCommits.some((commit) => commit.factoryBuilt.length > 0)) {
    return {
      action: "refuse",
      reason:
        "One of the agent's commits ends in a `Factory-Built` trailer, which only the factory's own commit may carry.",
    };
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
  return { action: "push", reason: "No file the commits change is one only a person changes." };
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
