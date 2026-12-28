// The merge decision's facts, for merge.test.ts and merge-final.test.ts.
import type { MergeFacts } from "./merge.ts";
import { finalFacts, specWork } from "./test-facts.ts";

/** Spec #100's final pull request, ready, built from #801 and #802, both small and safe, so it merges; each test changes one fact. */
export function final(overrides: Partial<MergeFacts> = {}, pullRequest: Partial<MergeFacts["pullRequest"]> = {}): MergeFacts {
  return {
    ...finalFacts({}, pullRequest),
    files: [{ path: "src/main/java/App.java", previousPath: null }],
    changedFiles: 1,
    mergeSwitch: "true",
    isDraft: true,
    specWork: specWork(),
    ...overrides,
  };
}
