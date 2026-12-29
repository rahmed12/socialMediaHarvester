# Story size log: spec #281's tickets

Rows kept apart from [the story size log](story-size-log.md) to keep each file small enough for an agent to read whole. The columns are explained there. The same for every row:

- **PR**: #301, made of one small pull request per ticket and four fixes: 121 files, +8390 / −8248. The spec was estimated at 13 points, its tickets at 42, and they came to ~68.
- **Main-session peak context**: ~289k for the session that ran the build, compacted several times, and ~254k for the one that wrote the spec.
- **Mutants**: 0, as the factory is workflows, prompts and TypeScript, with no main Java. Its own tests are `npm test --prefix .sandcastle`.
- **Files / lines changed**: the ticket's small pull request, review fixes included, unlike in spec #241's log.
- **Subagents** are each agent's peak context, and not counted in the main sessions'. Over 100 ran, about two thirds of them reviewers: each full review was three agents, ~90k to ~270k each.
- **The four fixes**: #298 (a missing `BASE_REF`, found only by the live trial), #299 (CI's failing log), #302 and #303 (minor points). 2 to 24 files each.
- **Seen live**: every ticket in a copy of the repository, and there a single ticket and a small spec from their label to `main`. Not seen: a change asked for in chat on a factory-built spec, the stop after three tries, and any run in this repository.

| Story | Closed | Story points | Acceptance criteria | Files / lines changed | Notes |
|---|---|---|---|---|---|
| #284 Merging is its own step, started by `agent:merge` | 2026-12-27 | 5 estimated, ~8 actual | 11 | 16 files, +1081 / −16 | #292. Implementer ~194k, three fixers ~152k to ~163k, four reviews. Waiting for running agents was built, then dropped for a simpler rule. |
| #285 Review waits for CI and starts the next step, for single tickets | 2026-12-28 | 8 estimated, ~13 actual | 11 | 52 files, +2685 / −709 | #293. Implementer ~292k, fixers ~299k and ~204k, three reviews. |
| #286 The reviewer answers easy questions and sends them back to be built | 2026-12-28 | 5 estimated, ~8 actual | 9 | 33 files, +969 / −310 | #294. Implementer ~230k, fixers ~197k and ~142k, three reviews. |
| #287 A spec's tickets go through the same chain | 2026-12-28 | 8 estimated, ~13 actual | 10 | 71 files, +3021 / −2623 | #295. Too big for one agent: built by three, up to ~336k, and a fourth for the trial. Five reviews. Part of the rework is the maintainer's label rules, agreed here. |
| #288 A spec's final pull request is tested, then merged or left for you | 2026-12-28 | 5 estimated, ~8 actual | 10 | 45 files, +1029 / −554 | #296. Implementer ~353k, fixers ~235k and ~162k, three reviews. |
| #289 Reopening a ticket holds the spec until you label it again | 2026-12-28 | 3 estimated, ~5 actual | 7 | 28 files, +433 / −84 | #297. Implementer ~236k, fixers ~167k and ~208k, three reviews. |
| #290 Switch the old workflows off in the test copy and prove the new chain there | 2026-12-28 | 3 estimated, ~5 actual | 15 | none of its own | Two trial agents, ~216k and ~140k. Led to #298 and #299. |
| #291 Delete what was replaced and rewrite the documents | 2026-12-28 | 5 estimated, ~8 actual | 9 | 92 files, +707 / −5694 | #300. Two implementers, ~365k (the largest) and ~311k, one review. |
