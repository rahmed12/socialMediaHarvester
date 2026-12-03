# Track story size against main-session tokens

We don't yet know how big a story can be before its main session leaves the ~150k-token smart zone. So when a story is about to be closed, we add one row to the table below: how big the story was and how many tokens its main session used. Subagent tokens are not counted. Once every first-release ticket is closed, we analyse the table and turn what it shows into a sizing rule for the `to-tickets` skill.

- **Peak context**: the most tokens in the main session's context window at any point. This is the number to compare with the 150k limit.
- **Story points**: the agile effort estimate on the Fibonacci scale (1, 2, 3, 5, 8, 13), set when the ticket is written, before work starts. Anything above 13 should be split.
- **Size**: acceptance criteria, then files and lines changed against `main` (lockfiles excluded).
- **Notes**: work that wasn't the story itself (outages, design detours, rework), so a large number isn't blamed on the story alone.

| Story | Closed | Story points | Acceptance criteria | Files / lines changed | Main-session peak context | Notes |
|---|---|---|---|---|---|---|
| #28 Walking skeleton | 2026-11-25 | 8 (estimated after the fact) | 9 | 60 files, +1817 / −21 | ~145k | Peak includes unplanned work: a PostgreSQL port mix-up, restructuring to package-by-layer, writing CODING_STANDARDS.md, adding then removing ArchUnit, and a BlockHound flake. The ticket alone would likely have used much less. |
| #66 Isolate each test run in its own PostgreSQL schema | 2026-12-03 | 3 estimated, ~5 actual | 9 | 14 files, +584 / −25 | ~73k | Built with `/implement-spec`: the main session only orchestrated, and also held the design talk and ticket writing that came before. Subagent tokens (not counted): implementer ~108k, two reviewers ~50k and ~44k, review fixer ~93k. Actual effort above the estimate because the code review raised 16 findings (the clean guard accepted any `test_*` schema, not just this run's), which needed a second implementation pass and a new `TestRunSchemaName` type. |
| #30 Docker image | 2026-12-03 | 3 estimated, ~3 actual | 5 | 4 files, +122 / −0 | ~40k (shared) | Built with /implement-spec as one ticket of spec #27; one main session orchestrates every ticket, so its peak is shared and only an upper bound for this story. Image not built or run: no Docker in the dev container, so a text-level DockerImageTest checks the Dockerfile and the jar was smoke-run instead. Uses the per-profile DB_USER_HARVEST_<PROFILE> variables from #28, not the single names in the ticket. |
