# Merging small, safe pull requests

Part of [the software factory](software-factory.md). Why the factory merges these itself, and why these conditions: [ADR 0019](../adr/0019-the-factory-merges-small-safe-pull-requests.md).

Whenever review and CI have both passed for a factory pull request's head, on the run that marks it ready and on every later one for that head, the hourly one included, `agent-ci-result.yml`, always `main`'s copy, asks the `merge` question (`decide/merge.ts`) and carries out the answer. [One into a spec's branch](#into-a-specs-branch) and [a spec's final one](#a-specs-final-pull-request) have their own rules. Any other merges only when all of these hold:

- CI is green on the head, and the review passed, with nothing serious and no stop, on the head or on a commit the head only merges the base into cleanly;
- the pull request has one `points:` label, 1 or 2; implement copies it from the ticket;
- the passing review judged it low risk and a two-way door; a risk or door it did not state, or stated as anything else, leaves it to you;
- it changes no file only a person merges: workflows and agent scripts, the scripts the agents and CI run, skills and Claude Code settings, agent instructions, the standards the review judges by, dependencies and build plugins, and migrations. `ONLY_A_PERSON_MERGES` in `decide/merge.ts` lists the paths;
- its branch isn't named after a spec's, as a review's fallback branch `agent/spec-<n>-<run id>` is;
- it is not a draft: one you made after it went ready is yours;
- the switch is on ([Setting it up](software-factory.md#setting-it-up), step 4).

It squash-merges exactly that head (`gh pr merge --squash --match-head-commit`), so a later push is never merged unchecked. There is no limit on lines changed. Once it has merged, a comment says why, naming the commit CI passed on and the one the review passed on. When GitHub refuses the merge, because the head moved or a branch rule stops it, a comment says so, once per commit; the next run for that head tries again, and a new head gets its own CI and review, which decide again. Anything else is left to you: a comment says which conditions failed, once per commit.

## Into a spec's branch

A factory pull request into a spec's branch, `agent/spec-<n>`, squash-merges there once CI is green and the review passed as above. Points, risk, door, files and the switch don't count, since they are looked at before the spec's branch goes into `main`; only a draft a person made after it went ready is left to them. GitHub closes issues only on a merge into the default branch, so `agent-ci-result.yml` then closes the ticket the description names ("Closes #n") and starts `agent-implement-spec.yml` for the spec's next step.

## A spec's final pull request

The one from `agent/spec-<n>` to `main` goes ready on a green CI alone, once nothing of the spec is open. It then merges itself when all of these hold, and is otherwise yours, with a comment naming each small pull request that didn't qualify and why:

- every pull request merged into the spec's branch, whoever merged it, is a factory pull request with one `points:` label, 1 or 2, a passing review of the commit that merged that judged it low risk and a two-way door, and no file only a person merges. One without points or a factory review, such as a CI fix that belongs to no ticket or a change made in a chat session, leaves the final one to you;
- no agent resolved a conflict with `main` on it, reviewed or not;
- each of its commits is a small pull request's squash or update-branch's clean merge of `main`, so a commit pushed or merged onto the spec's branch any other way leaves it to you;
- it is not a draft you made after it went ready, and the switch is on.

The final pull request of a spec built with `/implement-spec`, from `spec/<n>`, is always yours: the factory acts only on branches that start `agent/`.

## Whose pull requests

Only a [factory pull request](software-factory.md) merges itself. `FACTORY_PAT` acts as the maintainer, so the author can't tell the factory from a person, and a branch someone with write access names `agent/…` counts as the factory's.
