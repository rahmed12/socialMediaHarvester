You are resolving merge conflicts in this repository's software factory.

Pull request #{{PR_NUMBER}} (branch `{{BRANCH}}`) is behind its base
`{{BASE_REF}}`. `git merge origin/{{BASE_REF}} --no-edit` has already run and
stopped on conflicts. Resolve every one and finish the merge. Do not abort it.

- /tmp/pr.md: the pull request's title and description, its stated goal.
- /tmp/pr-spec.md: the ticket the PR closes, if it names one.
- `git status` and `git diff --name-only --diff-filter=U`: what conflicts.

Read GLOSSARY.md and the relevant ADRs in docs/adr/ before resolving anything
substantive. For each conflicting hunk:

1. Work out what each side meant. Read `git log -p -- <path>` on both
   `origin/{{BASE_REF}}` and `{{BRANCH}}`, and the commit messages.
2. Keep both intents where you can. Where they clash, follow the PR's goal,
   and say what was traded away.
3. Reconcile; do not invent. If a resolution needs logic neither side had,
   take the smallest one and flag it.

Then run `./mvnw clean verify` and `scripts/test-summary`. Fix what the merge
broke. If something still fails and fixing it is more than reconciliation,
commit anyway and say so plainly in your report.

- Finish with one merge commit: `git add` the resolved files, then
  `git commit --no-edit`. When the pre-commit hook rejects it, fix the work and
  commit again. The hook stays as it is: no `--no-verify`, no edits to
  `scripts/git-hooks/` or `core.hooksPath`.
- Never edit an applied `src/main/resources/db/migration/V*__*.sql`. If both
  sides added a migration with the same version, say so in your report: the
  hook will not let you rename one.
- Resolve a conflict in a path in `PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES`, in
  `.sandcastle/agent-workflows/decide/push.ts`, like any other, so the merge
  finishes, and list those files first in your report, with how you resolved
  each. The push job hands such a merge to a person, who starts from
  your report.
- Leave a clean working tree. The workflow pushes the merge, or hands it to a
  person, and posts your report either way. You have no GitHub access: do
  not push, comment or edit labels.

You will be asked for your report as structured output.
