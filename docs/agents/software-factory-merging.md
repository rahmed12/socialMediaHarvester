# Which pull requests merge themselves

Part of [the software factory](software-factory.md).

| Pull request | Merges itself |
| --- | --- |
| One [into a spec's branch](#into-a-specs-branch) | When its review and CI passed |
| [A spec's final one](#a-specs-final-pull-request), into `main` | When the whole spec was small and safe, and the switch is not off |
| A single ticket's, into `main` | When it is [small and safe](#into-main), and the switch is not off |
| One into a spec's branch [with your `agent:merge`](#with-agentmerge) | When CI passed, whatever else holds |

Why: [ADR 0019](../adr/0019-the-factory-merges-small-safe-pull-requests.md) for `main`, [ADR 0020](../adr/0020-a-specs-small-pull-requests-merge-into-its-own-branch.md) for a spec's branch, [ADR 0021](../adr/0021-each-factory-step-starts-the-next.md) for who starts the merge.

A ticket's, a single one's or a spec's, is decided by its [review](software-factory-review-loop.md#a-tickets-pull-request), and a spec's final one by the spec's own run. Each asks `agent-merge.yml` to merge exactly the commit that passed.

## With `agent:merge`

**Into `main`, only the factory's own checks merge.** Your `agent:merge` there comes off with a comment and merges nothing, whatever the points or the switch, and `needs-a-human` stays as it was. Press Merge on GitHub, or ask Claude in a chat session. Why: [ADR 0021](../adr/0021-each-factory-step-starts-the-next.md), "Why the maintainer's `agent:merge` doesn't merge into `main`".

**Into a spec's branch**, add `agent:merge` to a factory pull request and walk away: that is your approval, so only CI counts, not the points, the risk or the files. The factory's own `agent:merge` is for one commit, the one that passed: a commit pushed after that stops the merge at `needs-a-human`, and so does any `needs-a-human`. `agent-merge.yml` waits for CI on the newest commit and squash-merges exactly that commit, marking a draft ready first. A commit pushed while it waits needs its own CI. To call the merge off, take the label off. The pull request then waits for you ([rule 3](software-factory.md#the-labels-and-who-adds-them)); a draft stays one unless GitHub had already refused a merge, which marks it ready first.

**Add it once the agents have finished.** The step waits for CI only. When it finds `agent:in-progress`, `agent:review` or `agent:implement` on the pull request, at its start or while it waits, it takes `agent:merge` off, the factory's own too, merges nothing, and comments how to go on when the agent has finished. That is not a stop: `needs-a-human` stays as it was, on or off.

**A spec's final pull request waits for the whole spec.** While one of its tickets, or a pull request into its branch, is open, the label comes off with a comment naming what is open. So [reopening a ticket](software-factory-building-a-spec.md#reopening-a-ticket-holds-the-spec) also stops a merge that already waits.

**`needs-a-human` stops the merge when it went on after `agent:merge`**, even when another run has taken it off since. Into a spec's branch, one that was already on is answered by your label, and comes off as the step starts, before it waits for CI.

It also stops at `needs-a-human`, each time saying why, when CI failed or ended without a result, when the pull request conflicts with its base, when CI has not started after 15 minutes or finished after two hours, when GitHub has not worked out within 15 minutes whether it conflicts (`decide/merge-step.ts`), or when GitHub keeps refusing the merge. Settle it, then add the label the comment names: into a spec's branch `agent:merge` or `agent:review`, on a single ticket's into `main` `agent:review`, and for a spec's final one `agent:implement-spec` on the spec. Into `main` you can also press Merge. On a person's pull request the label comes off with a comment.

**On a pull request that already conflicts, the label does nothing**: GitHub starts no workflow for it, so the label stays on with no comment and no `needs-a-human`. Settling the conflict doesn't start it later either. Settle the conflict first, then take `agent:merge` off and, into a spec's branch, add it again. A pull request whose newest commit says `[skip ci]` is the same. On a spec's final one, `agent:implement-spec` on the spec takes such a leftover label off as its run starts.

## Into `main`

A single ticket's pull request merges itself only when it is small and safe, which is when all of these hold:

- CI is green on the head, and the review passed on that same commit, with nothing left and nothing serious it had to fix;
- the pull request has one `points:` label, 1 or 2; implement copies it from the ticket;
- the passing review judged it low risk and a two-way door; a risk or door it did not state, or stated as anything else, leaves it to you;
- it changes no file only a person merges: workflows and agent scripts, the scripts the agents and CI run, skills and Claude Code settings, agent instructions, the standards the review judges by, dependencies and build plugins, and migrations. `ONLY_A_PERSON_MERGES` in `decide/merge.ts` lists the paths;
- its branch isn't named after a spec's, such as `agent/spec-<n>-2`, which only a person would do;
- the switch is not off ([Setting it up](software-factory.md#setting-it-up), step 4).

There is no limit on lines changed. The switch is read before the wait for CI: to stop a ticket that is already waiting, put `needs-a-human` on its pull request.

## Into a spec's branch

A ticket's pull request into a spec's branch, `agent/spec-<n>`, merges there once CI and the review passed for the same commit, by the same `agent:merge`, which its review adds. Points, risk, door, files and the switch don't count there: [the final pull request](#a-specs-final-pull-request) is held to its own conditions before it goes into `main`. GitHub closes issues only on a merge into the default branch, so `agent-merge.yml`'s last step then closes the ticket the description names first ("Closes #n") and starts `agent-implement-spec.yml` for the spec's next step (`.github/actions/next-spec-step`).

## A spec's final pull request

Once it is [ready](software-factory-building-a-spec.md#the-final-pull-request), the one from `agent/spec-<n>` to `main` merges itself when all of these hold, and is otherwise yours, with a comment naming each that doesn't (`finalMerge`, `decide/final-step.ts`):

- every ticket of the spec has one `points:` label, 1 or 2;
- it changes no file only a person merges, as for a [single ticket's](#into-main);
- no ticket and no pull request into the spec's branch ever had `needs-a-human`, nor did the final one itself. So once it stopped, it waits for you;
- every pull request into the spec's branch belongs to one of the spec's tickets;
- every commit on it is a small pull request's that the factory merged after its review. One pushed straight onto the spec's branch, or merged there by you, leaves it to you. The factory's `agent:merge` counts only when it was still on at the merge;
- the switch is not off.

They are read from GitHub at that moment, and nothing is kept from earlier. Only the switch is read before the wait for CI: to stop a spec that is already waiting, take `agent:implement-spec` off it. The risk and the door the small reviews stated don't count here.

One built with `/implement-spec`, from `spec/<n>`, is always yours: the factory acts only on branches that start `agent/`.

## Whose pull requests

Only a factory pull request merges itself. `FACTORY_PAT` acts as the maintainer, so the author can't tell the factory from a person, and a branch someone with write access names `agent/…` counts as the factory's.
