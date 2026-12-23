// A timer run looks at every open spec labelled agent:implement-spec.
import { nextSpecStep, type SpecFacts, type SpecStep } from "./spec-step.ts";

/** The answers that give a run something to do for its spec. */
const WORK: SpecStep["action"][] = ["create-tickets", "build", "close", "open-pr"];

export interface SpecSurvey {
  /** The one spec this run writes the tickets of, builds or closes a ticket of, or opens the pull request for. */
  work: { spec: number; step: SpecStep } | null;
  /** Every stalled spec whose notice is still to be posted. */
  stops: { spec: number; reason: string }[];
  /** Every spec built by hand whose notice is still to be posted. */
  byHand: { spec: number; reason: string }[];
  /** Every spec's answer, for the run's log. */
  steps: { spec: number; step: SpecStep }[];
}

/** `specs` oldest first: the first with something to do is the one this run works. */
export function surveySpecs(specs: SpecFacts[]): SpecSurvey {
  const steps = specs.map((facts) => ({ spec: facts.spec.number, step: nextSpecStep(facts) }));
  const work = steps.find(({ step }) => WORK.includes(step.action)) ?? null;
  const noticesOf = (action: SpecStep["action"]) =>
    steps.flatMap(({ spec, step }) => (step.action === action ? [{ spec, reason: step.reason }] : []));
  return { work, stops: noticesOf("stop"), byHand: noticesOf("built-by-hand"), steps };
}
