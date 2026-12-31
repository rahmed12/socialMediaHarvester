# Building a spec by hand

For a chat session that runs `/implement-spec`, or that is asked to change a ticket built on a spec's branch that has not merged into `main` yet. Work reaches the spec's branch through small pull requests that the session merges; the person merges the one final pull request into `main`. Why it works this way: [ADR 0020](../adr/0020-a-specs-small-pull-requests-merge-into-its-own-branch.md).

## Branch names

| Branch | Name | Its pull request goes into |
| --- | --- | --- |
| The spec's branch | `spec/<spec>` | `main` |
| A ticket | `spec-<spec>/<ticket>` | the spec's branch |
| A later change to a merged ticket | `spec-<spec>/<ticket>-change-<k>` | the spec's branch |
| A fix that belongs to no ticket | `spec-<spec>/fix-<k>` | the spec's branch |

These names keep the factory away, the final pull request included: it acts only on branches that start `agent/`. The labels `agent:review` and `agent:implement` would start it on any pull request, so put neither on one of these. `ci.yml` runs on pull requests into `main`, `spec/*` and `agent/spec-*`.

## A small pull request

**Build.** The implementer subagent starts from the latest commit of the spec's branch, which holds the code of every ticket this one depends on:

```sh
git fetch origin && git switch --no-track -c spec-<spec>/<ticket> origin/spec/<spec>
```

A fix follows [the three rules](fixing-a-mistake.md). Once the work is committed, the subagent merges the current `origin/spec/<spec>` in, reruns its checks, pushes, and opens the pull request:

```sh
git push -u origin spec-<spec>/<ticket>
gh pr create --base spec/<spec> --head spec-<spec>/<ticket> --title "<the ticket's title>" --body-file <file outside the repo>
```

The `pr` skill gives the body's shape. Its first line is `Closes #<ticket>`, or `Part of #<spec>` for a fix that belongs to no ticket.

**Review.** A fresh subagent in its own worktree runs `git fetch origin && git switch --detach origin/spec-<spec>/<ticket>`, then calls the Skill tool with `code-review`, with `origin/spec/<spec>` as the fixed point and the ticket as the spec source. For a fix it also follows "Reviewing a fix" in [`fixing-a-mistake.md`](fixing-a-mistake.md). It posts the report as a comment on the pull request, which starts `Review of commit <full SHA>` and ends each of the headings `## Standards:` and `## Spec:` with `PASS` or `CHANGES REQUESTED`: [the final pull request](#the-final-pull-request) reads them. It attaches screenshots of a change that shows in the UI with `gh pr comment --attach`, and marks each finding serious or minor as `.sandcastle/agent-workflows/review/prompt.md` defines them.

**Wait for CI** on the same commit, as a background command:

```sh
pr=<number>
head=$(gh pr view "$pr" --json headRefOid --jq .headRefOid)
until result=$(gh run list --workflow ci.yml --event pull_request --commit "$head" --limit 1 \
    --json status,conclusion --jq '.[0] | select(.status == "completed") | .conclusion') && [ -n "$result" ]; do
  if [ "$(gh pr view "$pr" --json mergeable --jq .mergeable)" = CONFLICTING ]; then result=conflict; break; fi
  sleep 60
done
echo "$head $result"
```

Only `success` counts. `conflict` means GitHub starts no CI: a subagent merges the spec's branch into the pull request's branch and pushes. When it had to resolve something, a fresh review follows.

**Fix** what the review or CI found, in an implementer subagent on the same branch. Answer a finding you turn down on the pull request. A new commit needs its own green CI, and a fresh review when it fixes a serious finding or a failed CI run. After two such extra rounds, stop work on this ticket, tell the person why, and carry on with the tickets that don't depend on it.

**Merge** once the review holds nothing serious and CI is green for the head. Remove the worktree on the branch first, since git keeps a branch that is checked out:

```sh
gh pr merge <number> --squash --delete-branch --match-head-commit <the commit that passed>
gh issue close <ticket> --comment "Merged into spec/<spec> in #<number>."
```

GitHub closes issues only on a merge into the default branch, so the second command is needed.

## The final pull request

Open it when every ticket is closed and no pull request into the spec's branch is open, as a draft: `gh pr create --draft --base main --head spec/<spec> --title "<the spec's title>" --body-file <file>`. Its body is `Closes #<spec>.` and a sentence on what the spec adds. Then, from the repository's root on an up-to-date `main`, have the factory's script add the small ones, with their reviews and screenshots:

```sh
GH_REPO=$(gh repo view --json nameWithOwner --jq .nameWithOwner) RUNNER_TEMP=$(mktemp -d) \
  .github/actions/describe-final/describe-final <number> spec/<spec>
```

It gives the body this shape, in which GitHub shows each title after its number:

```text
## Pull requests

- [ ] #324 ([review](<link>): passed; earlier: [1](<link>), [2](<link>))
- [ ] #325 (no review)

## Screenshots

- #324

  ![after](<link>)
```

The boxes are the person's reminder of what they have looked at, and an empty one blocks nothing. [What each line can say](software-factory-building-a-spec.md#the-final-pull-request) is the same for both kinds of spec. Run the script again after another small one merges: it keeps the ticks and anything a person wrote.

Mark it ready with `gh pr ready <number>` when all of these hold for the tip of the spec's branch:

- every ticket is closed, and `gh pr list --base spec/<spec>` shows no open pull request, whoever opened it;
- CI is green, waited for as above;
- `git fetch origin && scripts/verify-branch origin/spec/<spec>` passes, with every mutant accounted for, as AGENTS.md says.

It gets [no review of the whole](software-factory-building-a-spec.md#the-final-pull-request). A failure here is fixed in a small pull request that belongs to no ticket, with the final one still a draft.

**A conflict with `main`**: a subagent merges `origin/main` into the spec's branch and pushes that merge commit straight onto it. This is the one direct push: squashed through a pull request, the merge would lose `main` as a parent and the conflict would come back. If it had to resolve anything, a fresh subagent reviews only `git show --remerge-diff <merge>`.

Once it is ready, tell the person in chat, with its link. [Merging it is theirs](software-factory-merging.md#a-specs-final-pull-request).

## A change asked for in chat

What the person can ask for, and the limits: [Asking for a change](software-factory-building-a-spec.md#asking-for-a-change).

First find the spec's branch and the ticket's newest pull request into it. The spec is the ticket's parent issue.

```sh
git ls-remote --heads origin spec/<spec> agent/spec-<spec>
gh pr list --state all --base <the spec's branch> --limit 200 --json number,state,headRefName,createdAt,body \
  --jq 'map(select([.body | scan("(?i)(closes|fixes|resolves) #([0-9]+)")][0][1] == "<ticket>")) | max_by(.createdAt) | del(.body)'
```

**On `spec/<spec>`, built by hand:**

1. Put the final pull request back to draft, if it is open, before any work starts: `gh pr ready <number> --undo`. Put `agent:in-progress` on the spec.
2. If the ticket's pull request is still open, an implementer subagent makes the change on its branch. If it merged, the subagent opens a new small one from `spec-<spec>/<ticket>-change-<k>`. Either way the change is reviewed, tested and merged as any small pull request.
3. Run the script that [describes the final one](#the-final-pull-request) again, mark it ready again on the conditions above, take `agent:in-progress` off, and tell the person.

**On `agent/spec-<spec>`, built by the factory:**

- The ticket's pull request is open: hold it first, since the factory merges it and deletes its branch as soon as its review and CI have passed.
  1. Wait until it has none of `agent:in-progress`, `agent:review` and `agent:implement`, then put `agent:in-progress` on it: `gh pr edit <number> --add-label agent:in-progress`. The factory doesn't merge it or start an agent on it while that is on, for up to eight hours: after that its timer takes the label for a lost run's. A minute later, check that `gh pr view <number> --json state --jq .state` says `OPEN`, since a merge already under way ignores the label. If it merged, take the label off and go on as for a merged one, below, from its step 1.
  2. Make the change on its branch. Just before pushing, check its state again. If it merged, don't push, which would bring back a branch nothing looks at: take the label off and make the change as for a merged one, below.
  3. Push, take `agent:in-progress` off, then add `agent:review`, in that order: `gh pr edit <number> --add-label agent:review`. Nothing else notices the push, and the label also answers a `needs-a-human`. The factory reviews, tests and merges the new commit.
  4. When you give up on the change instead, push nothing and don't add `agent:review`, which could merge the commit the person called wrong. Check its state as in step 2: if it merged, take the label off and give up as for a merged one, below, from its step 1. If it is open, comment on the pull request what they asked for, why it isn't done, and which label goes on from here: `agent:implement` to have it changed, or `agent:merge` to take it as it is. Say the same on the ticket, since the factory's own comment there quotes its last status and also offers `agent:review`. Then put `needs-a-human` on the pull request, unless it is on already, and only then take `agent:in-progress` off. Start the spec's next step, so the tickets that don't depend on it needn't wait for the timer: `gh workflow run agent-implement-spec.yml --ref main -f spec_issue=<spec>`.
  5. When the person withdraws the request, take `agent:in-progress` off and add `agent:review`; with `needs-a-human` on, add nothing.
- It merged, and the ticket is closed: hold the spec first, since the factory may merge the final pull request as soon as its CI passes.
  1. Before any work starts, take `agent:implement-spec` off the spec, if it is on: `gh issue edit <spec> --remove-label agent:implement-spec`. A ticket on its way goes on, but no other starts, and a run that waits on the final pull request ends without marking or merging it. If the final one is open, also take `agent:merge` off it, if it is on, and put it back to draft: `gh pr ready <number> --undo`. Look at both once more when the spec's run has ended, since one that had just found CI green can still mark it ready and add `agent:merge`.
  2. Open a new small pull request as above, with `agent/spec-<spec>` in place of `spec/<spec>`, and leave the ticket closed. The session reviews and merges it.
  3. Put `agent:implement-spec` on, also when it was off before because the factory had finished with the spec: `gh issue edit <spec> --add-label agent:implement-spec`. The factory builds what is still open, adds the new one to the final pull request's list, tests the whole again and marks it ready. If another ticket of the spec is open because the person reopened it, the spec was already on hold: ask first, since the label has that ticket built too.
  4. When you give up on the change instead, close its pull request if there is one. Comment on the ticket what the person asked for, why it isn't done, and how to go on: merge the final pull request as it is, or take `needs-a-human` off the ticket, reopen it, wait for the factory's comment there, then put `agent:implement-spec` on the spec, which reopening takes off, to have the change built. Put `needs-a-human` on the ticket, which stays closed: `gh issue edit <ticket> --add-label needs-a-human`. Only then put `agent:implement-spec` on, as in step 3: without `needs-a-human` the factory could merge the whole into `main` by itself. With it, the other tickets go on, and the final pull request is left to the person, with a comment that names the ticket.
  5. When the person withdraws the request, close the pull request if there is one, and do step 3.
- It merged, and the ticket was reopened: that [holds the spec](software-factory-building-a-spec.md#reopening-a-ticket-holds-the-spec) until `agent:implement-spec` is on it again. Put what the person asks for on the ticket as a comment, and the label on the spec when they want it to start: the factory then builds the change. To make it in the session instead, close the ticket and go on as above, from step 1.

**The final pull request has merged**: nothing is left to add to. The change needs a new ticket, or on a spec built by the factory, [its ticket and spec reopened](software-factory-building-a-spec.md#reopening-a-ticket-holds-the-spec).
