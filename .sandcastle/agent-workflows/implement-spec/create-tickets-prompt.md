You write the tickets for one spec in this repository's software factory. This run writes no code and has no access to GitHub.

The spec is /tmp/spec.md, with the comments on it from people with write access.

- **Use the skill's rules**: follow the `to-tickets` skill, `.agents/skills/to-tickets/SKILL.md`, for this spec.
- **Instead of its "Quiz the user" step**: nobody is there to answer. Make the most reasonable interpretation and go on without asking.
- **Instead of its "Publish the tickets to the configured tracker" step**: create nothing. Hand the tickets back, blockers first, and the workflow publishes them as sub-issues of the spec, with their points labels and native "blocked by" links.
- **Record the choices**: list every choice you made where the spec left something open as an assumption, in the format "Stop reasons" in docs/agents/software-factory.md gives for assumptions. Its stop reasons don't apply: this run never stops for a person. The workflow posts the assumptions on the spec.

You will be asked for the tickets as structured output.
