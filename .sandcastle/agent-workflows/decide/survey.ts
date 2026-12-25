import { nextSpecStep, specBranch, type SpecFacts, type SpecStep } from "./spec-step.ts";

/** The answers that give a run something to do for its spec. */
const WORK: SpecStep["action"][] = ["create-tickets", "build", "close", "park", "open-pr"];

export interface SpecSurvey {
  /** The one spec this run writes the tickets of, builds, closes or parks a ticket of, or opens the pull request for. */
  work: { spec: number; branch: string; step: SpecStep } | null;
  /** Every stopped spec whose notice is still to be posted. */
  stops: { spec: number; reason: string; todo: string }[];
  /** Every spec carrying agent:in-progress whose notice is still to be posted. */
  byHand: { spec: number; reason: string }[];
  /** Every spec's answer, for the run's log. */
  steps: { spec: number; step: SpecStep }[];
}

/** `specs` oldest first: the first with something to do is the one this run works. */
export function surveySpecs(specs: SpecFacts[]): SpecSurvey {
  const steps = specs.map((facts) => ({ spec: facts.spec.number, step: nextSpecStep(facts) }));
  const found = steps.find(({ step }) => WORK.includes(step.action));
  const work = found ? { spec: found.spec, branch: specBranch(found.spec), step: found.step } : null;
  const stops = steps.flatMap(({ spec, step }) =>
    step.action === "stop" ? [{ spec, reason: step.reason, todo: step.todo }] : [],
  );
  const byHand = steps.flatMap(({ spec, step }) =>
    step.action === "built-by-hand" ? [{ spec, reason: step.reason }] : [],
  );
  return { work, stops, byHand, steps };
}
