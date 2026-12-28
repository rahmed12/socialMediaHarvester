# Which pull requests merge themselves

Part of [the software factory](software-factory.md).

| Pull request | Merges itself |
| --- | --- |
| One [into a spec's branch](#into-a-specs-branch) | When its review and CI passed |
| [A spec's final one](#a-specs-final-pull-request), into `main` | When every small one was small and safe, and the switch is not off |
| A single ticket's, into `main` | When it is [small and safe](#into-main), and the switch is not off |
| Any factory pull request into `main` [with `agent:merge`](#with-agentmerge) | When CI passed, whatever else holds |

Why: [ADR 0019](../adr/0019-the-factory-merges-small-safe-pull-requests.md) for `main`, [ADR 0020](../adr/0020-a-specs-small-pull-requests-merge-into-its-own-branch.md) for a spec's branch, [ADR 0021](../adr/0021-each-factory-step-starts-the-next.md) for who starts the merge.

A single ticket's is decided by its [review](software-factory-review-loop.md#a-single-tickets-pull-request), which asks `agent-merge.yml` to merge exactly the commit that passed. The rest of this section is about a spec's.

Whenever everything that makes a spec's pull request ready has passed for its head, on the run that marks it ready and on every later one for that head, the hourly one included, `agent-ci-result.yml`, always `main`'s copy, asks the `merge` question (`decide/merge.ts`) and carries out the answer.

It squash-merges exactly that head (`gh pr merge --squash --match-head-commit`), so a later push is never merged unchecked. Once it has merged, a comment says why, naming the commit CI passed on and, except on a spec's final one, the one the review passed on. When GitHub refuses the merge, because the head moved or a branch rule stops it, a comment says so, once per commit; the next run for that head tries again, and a new head gets its own CI and review, which decide again. Anything else is left to you: a comment says which conditions failed, once per commit.

## With `agent:merge`

Add `agent:merge` to a factory pull request into `main` and walk away: that is your approval, so only CI counts, not the points, the risk, the files or the switch. The factory's own `agent:merge` is for one commit, the one its review and CI passed for: a commit pushed after that stops the merge at `needs-a-human`, and so does any `needs-a-human`. `agent-merge.yml` waits for CI on the newest commit and squash-merges exactly that commit, marking a draft ready first. A commit pushed while it waits needs its own CI. To call the merge off, take the label off: the other labels stay as they were, `needs-a-human` included, and a draft stays one unless GitHub had already refused a merge, which marks it ready first.

**Add it once the agents have finished.** The step waits for CI only. When it finds `agent:in-progress`, `agent:review` or `agent:implement` on the pull request, at its start or while it waits, it takes `agent:merge` off, merges nothing, and comments to add it again when the agent has finished. That is not a stop: `needs-a-human` stays as it was, on or off.

**`needs-a-human` stops the merge when it went on after `agent:merge`**, even when another run has taken it off since. One that was already on doesn't: adding `agent:merge` to a pull request that stopped is your approval.

It also stops at `needs-a-human`, each time saying why, when CI failed or ended without a result, when the pull request conflicts with its base, when CI has not started after 15 minutes or finished after two hours, when GitHub has not worked out within 15 minutes whether it conflicts (`decide/merge-step.ts`), or when GitHub keeps refusing the merge. Settle it, then add `agent:merge` again. On a person's pull request, or one into a spec's branch, the label comes off with a comment.

**On a pull request that already conflicts, the label does nothing**: GitHub starts no workflow for it, so the label stays on with no comment and no `needs-a-human`, and the workflows that react to conflicts and CI leave the pull request alone because of it. Settling the conflict doesn't start it later either. Settle the conflict first, then take `agent:merge` off and add it again. A pull request whose newest commit says `[skip ci]` is the same.

## Into `main`

A single ticket's pull request merges itself only when it is small and safe, which is when all of these hold:

- CI is green on the head, and the review passed on that same commit, with nothing left and nothing serious it had to fix;
- the pull request has one `points:` label, 1 or 2; implement copies it from the ticket;
- the passing review judged it low risk and a two-way door; a risk or door it did not state, or stated as anything else, leaves it to you;
- it changes no file only a person merges: workflows and agent scripts, the scripts the agents and CI run, skills and Claude Code settings, agent instructions, the standards the review judges by, dependencies and build plugins, and migrations. `ONLY_A_PERSON_MERGES` in `decide/merge.ts` lists the paths;
- its branch isn't named after a spec's, as a review's fallback branch `agent/spec-<n>-<run id>` is;
- the switch is not off ([Setting it up](software-factory.md#setting-it-up), step 4).

There is no limit on lines changed.

## Into a spec's branch

A factory pull request into a spec's branch, `agent/spec-<n>`, squash-merges there once CI is green and the review passed as above. Points, risk, door, files and the switch don't count, since they are looked at before the spec's branch goes into `main`; only a draft a person made after it went ready is left to them. While an agent is on the spec's final pull request, or its label has just gone on, the merge waits, since the agent's push to the spec's branch would be rejected; the hourly run merges it once the agent is done, or once its label is older than `WAIT_LIMIT` (`decide/results.ts`). GitHub closes issues only on a merge into the default branch, so `agent-ci-result.yml` then closes the ticket the description names ("Closes #n") and starts `agent-implement-spec.yml` for the spec's next step.

## A spec's final pull request

Once it is [ready](software-factory-building-a-spec.md#the-final-pull-request), the one from `agent/spec-<n>` to `main` merges itself when all of these hold, and is otherwise yours, with a comment naming each small pull request that didn't qualify and why:

- every pull request merged into the spec's branch, whoever merged it, is a factory pull request with one `points:` label, 1 or 2, a passing review of the commit that merged that judged it low risk and a two-way door, and no file only a person merges. One without points or a factory review, such as a CI fix that belongs to no ticket or a change made in a chat session, leaves the final one to you;
- no agent resolved a conflict with `main` on it, reviewed or not;
- each of its commits is a small pull request's squash or update-branch's clean merge of `main`, so a commit pushed or merged onto the spec's branch any other way leaves it to you;
- it is not a draft you made after it went ready, and the switch is not off.

One built with `/implement-spec`, from `spec/<n>`, is always yours: the factory acts only on branches that start `agent/`.

## Whose pull requests

Only a factory pull request merges itself. `FACTORY_PAT` acts as the maintainer, so the author can't tell the factory from a person, and a branch someone with write access names `agent/…` counts as the factory's.
