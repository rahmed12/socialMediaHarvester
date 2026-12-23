// Whether a push job pushes an agent's commits, decided from the files they
// change. No GitHub calls, no environment, no files: plain data in, an action
// and its reason out. Node runs it with no packages.

export interface PushFacts {
  /** Every path the commits add, change or delete, with renames as both paths. */
  changedFiles: string[];
}

export type PushAnswer =
  | { action: "push"; reason: string }
  | { action: "refuse"; files: string[]; reason: string };

/**
 * The workflows and the actions they run (`.github/`), and the factory's agent
 * scripts and prompts (`.sandcastle/`). Every agent prompt says to leave them
 * untouched; this is where that is enforced.
 */
export const ONLY_A_PERSON_CHANGES = [".github/", ".sandcastle/"];

export function pushOrRefuse(facts: PushFacts): PushAnswer {
  const files = facts.changedFiles.filter((file) =>
    ONLY_A_PERSON_CHANGES.some((prefix) => file.startsWith(prefix)),
  );
  if (files.length > 0) {
    return {
      action: "refuse",
      files,
      reason:
        "The commits change the factory's own workflows or agent scripts, which only a person changes: " +
        files.map((file) => `\`${file}\``).join(", ") +
        ".",
    };
  }
  return {
    action: "push",
    reason: "No file the commits change is a workflow or one of the factory's agent scripts.",
  };
}
