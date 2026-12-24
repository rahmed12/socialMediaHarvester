# Merging small, safe pull requests

Part of [the software factory](software-factory.md). Why the factory merges these itself, and why these conditions: [ADR 0019](../adr/0019-the-factory-merges-small-safe-pull-requests.md).

Whenever review and CI have both passed for a factory pull request's head, on the run that marks it ready and on every later one for that head, the hourly one included, `agent-ci-result.yml`, always `main`'s copy, asks the `merge` question (`decide/merge.ts`) and carries out the answer. It merges only when all of these hold:

- CI is green on the head, and the review passed, with nothing serious and no stop, on the head or on a commit the head only merges the base into cleanly;
- the pull request has one `points:` label, 1 or 2; implement copies it from the ticket;
- the passing review judged it low risk and a two-way door; a risk or door it did not state, or stated as anything else, leaves it to you;
- it changes no file only a person merges: workflows and agent scripts, the scripts the agents and CI run, skills and Claude Code settings, agent instructions, the standards the review judges by, dependencies and build plugins, and migrations. `ONLY_A_PERSON_MERGES` in `decide/merge.ts` lists the paths;
- it is not a whole spec's pull request (`agent/spec-<n>`);
- it is not a draft: one you made after it went ready is yours;
- the switch is on ([Setting it up](software-factory.md#setting-it-up), step 4).

It squash-merges exactly that head (`gh pr merge --squash --match-head-commit`), so a later push is never merged unchecked. There is no limit on lines changed. Once it has merged, a comment says why, naming the commit CI passed on and the one the review passed on. When GitHub refuses the merge, because the head moved or a branch rule stops it, a comment says so, once per commit; the next run for that head tries again, and a new head gets its own CI and review, which decide again. Anything else is left to you: a comment says which conditions failed, once per commit.

Only a [factory pull request](software-factory.md) merges itself. `FACTORY_PAT` acts as the maintainer, so the author can't tell the factory from a person, and a branch someone with write access names `agent/…` counts as the factory's.
