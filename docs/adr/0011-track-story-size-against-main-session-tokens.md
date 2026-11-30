# Track story size against main-session tokens

We don't yet know how big a story can be before its main session leaves the ~150k-token smart zone. So when a story's PR merges, we add one row to the table below: how big the story was and how many tokens its main sessions used. Subagent tokens are not counted. Once every first-release ticket is closed, we analyse the table and turn what it shows into a sizing rule for the `to-tickets` skill.

- **Closed**: the date the story's PR merged, not the date its issue was closed; review rounds after the issue closes are part of the story.
- **Peak context**: the most tokens in a main session's context window at any point. This is the number to compare with the 150k limit. A story usually spans several sessions (build, review rounds, retro): record the build session's peak, then the highest peak, the number of sessions and how many were compacted.
- **Story points**: the agile effort estimate on the Fibonacci scale (1, 2, 3, 5, 8, 13), set when the ticket is written, before work starts. Anything above 13 should be split.
- **Size**: acceptance criteria, then files and lines changed by the merged PR (lockfiles excluded): `git diff --shortstat <merge>^ <merge> -- . ':!**/package-lock.json'`.
- **Notes**: work that wasn't the story itself (outages, design detours, rework), so a large number isn't blamed on the story alone.

## Where the numbers come from

Claude Code keeps one log per session, `<session id>.jsonl`, in a folder named after the repo's path with every `/` turned into `-`. In this workspace that is `myProjects/.claude/projects/-workspaces-audiobook-ai-docker-image-myProjects-AiHeroClass-myProjects-javaSpringBootProjects-socialMediaHarvester/`. The story's sessions are the logs whose entries carry `"gitBranch":"<the story's branch>"`; the build session may have started on another branch, so check its date too. In each log, a session's context size at a turn is `input_tokens + cache_read_input_tokens + cache_creation_input_tokens` from an assistant message's `usage`; its peak is the largest of these. Skip entries with `"isSidechain": true` (subagents). A `system` entry whose subtype mentions `compact` marks a compaction.

| Story | Closed | Story points | Acceptance criteria | Files / lines changed | Main-session peak context | Notes |
|---|---|---|---|---|---|---|
| #28 Walking skeleton | 2026-11-30 (PR #54 merged) | 8 (estimated after the fact) | 9 | 77 files, +2889 / −20 | Build ~145k; highest 165k across 11 sessions, 2 compacted | Build session: a PostgreSQL port mix-up, restructuring to package-by-layer, writing CODING_STANDARDS.md, adding then removing ArchUnit, and a BlockHound flake. Then 10 more sessions over 5 days: three review rounds, a retro with environment changes, and the switch to per-profile database logins; three of them passed 150k. |
