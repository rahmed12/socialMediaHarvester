// A timer run looks at every open spec labelled agent:implement-spec, so a
// finished spec waiting for its merge does not hide the others.
import { nextSpecStep, type SpecFacts, type SpecStep } from "./spec-step.ts";

/** The answers that give a run something to do for its spec. */
const WORK: SpecStep["action"][] = ["create-tickets", "build", "open-pr"];

export interface SpecSurvey {
  /** The one spec this run writes the tickets of, builds a ticket of or opens the pull request for. */
  work: { spec: number; step: SpecStep } | null;
  /** Every stalled spec whose notice is still to be posted. */
  stops: { spec: number; reason: string }[];
  /** Every spec's answer, for the run's log. */
  steps: { spec: number; step: SpecStep }[];
}

/** `specs` oldest first: the first with something to do is the one this run works. */
export function surveySpecs(specs: SpecFacts[]): SpecSurvey {
  const steps = specs.map((facts) => ({ spec: facts.spec.number, step: nextSpecStep(facts) }));
  const work = steps.find(({ step }) => WORK.includes(step.action)) ?? null;
  const stops = steps.flatMap(({ spec, step }) =>
    step.action === "stop" ? [{ spec, reason: step.reason }] : [],
  );
  return { work, stops, steps };
}
