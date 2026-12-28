# The review loop

Part of [the software factory](software-factory.md). Every factory pull request goes through it. On a single ticket's, any that is neither a spec's final one nor into a spec's branch, [each run starts the next](#a-single-tickets-pull-request). On [a spec's pull requests](#a-specs-pull-requests) `agent-ci-result.yml` still reacts to each result, until #281 moves them over.

## A single ticket's pull request

Why it works this way: [ADR 0021](../adr/0021-each-factory-step-starts-the-next.md).

After a review, `agent-review.yml` waits for CI on the commit the review left, asking the decision module's `after-review` question (`decide/after-review.ts`) every half minute. Its last job then starts what follows:

| What the review and CI say | What follows |
| --- | --- |
| Nothing left, CI passed, and it is [small and safe](software-factory-merging.md#into-main) | It goes ready, and `agent:merge` merges exactly that commit |
| The same, but it is not small and safe | It goes ready for you, with a comment saying why. Merge it, or add `agent:merge` |
| CI failed | `agent:implement`, with the failing part of the log in a comment; then a fresh review |
| CI passed, and the review left [findings or answered questions](#what-the-review-does-with-a-finding) for the implementer | `agent:implement`; then a fresh review. When CI failed too, both are one try |
| CI passed, and the review only fixed something serious | `agent:review`, for a fresh review |
| A commit was pushed after the review | `agent:review`, since nobody reviewed that commit |
| A [stop reason](software-factory.md#stop-reasons) | `needs-a-human` at once, before CI has ended, with the reason and the option the factory would take |
| A conflict with the base; GitHub starts nothing on one | `needs-a-human`: settle it on the branch, then add `agent:review`, or `agent:implement` for findings the review left, which the comment names |
| CI that never starts, never ends or ends without a result (`decide/ci-wait.ts` has the limits) | `needs-a-human`, saying which |
| Any of the above that needs another try after the third | `needs-a-human`, listing what each try was for |
| `needs-a-human`, `agent:implement` or `agent:review` went on meanwhile | Nothing more from this run: a person or that label's own run goes on |

### What the review does with a finding

- **It fixes it itself** when the fix leaves what the code does as it is: a typo, a name, a comment, a test.
- **It leaves it for the implementer** when the fix changes what the code does, whatever its severity. An easy question the spec leaves open goes the same way when the code has to change for the answer: the review answers it with the smallest option that can be undone. Otherwise the answer is an assumption.
- **It leaves it for you** only for a [stop reason](software-factory.md#stop-reasons).

**Where no implementer follows.** Only on the factory's own work does a finding left for the implementer start one: on a single ticket's pull request, or on the factory's into a spec's branch (`isTheFactorysToChange`, `decide/chain.ts`). On any other, a person's or a spec's final one, it stops at `needs-a-human` with each finding and the option the factory would take, whatever the severity. On a person's, your own `agent:implement` still builds it.

The verdict's `## For the implementer` and `## Stops` list each finding left with its answer or option, written from the review's structured result, never only by the agent (`withFindingsLeft`, `decide/review-loop.ts`). The implementer reads the verdict; so does the next review, by an agent that did not write the code, which takes the answers as settled.

**Whose comments count.** Both read only what the repository's owner and the account behind `FACTORY_PAT` wrote on the pull request, picked by account in `.github/actions/pull-request-comments/comments.jq`; nobody else's text reaches an agent from there. The next review does not get what the implementer says of its own work, which is tagged `factory:status`, so it judges the code. A reply of yours reaches both from a comment on the pull request or an unresolved thread.

**The implementer's run on a pull request always ends in a review**, whether or not it pushed anything, or at `needs-a-human` when it failed, was refused or the pull request conflicts. So does a new pull request from `agent-implement.yml`.

**Tries.** A pull request gets three: the first review and two more. The number is how often `agent:review` went on since `needs-a-human` last did, from GitHub's own history; a label logged twice within seconds counts once. Each new one has a comment, "Try 2 of 3", saying why. After a stop, answer in a comment, "yes" being enough for the option it names, and add `agent:implement`, or `agent:review` when nothing has to change; the agent reads your answer, and the count starts again. Work you ask for with `agent:implement` is always reviewed once, past the third too.

**A label whose run does nothing.** A run for `agent:implement` or `agent:review`, on a ticket too, first checks that its label is still on and that no `needs-a-human` went on after it (`decide/may-start.ts`). Otherwise it starts nothing and posts no comment; only its log says why:

- **The label is off**: it changes nothing. So a label GitHub logged twice starts one run.
- **`needs-a-human` went on after it**: it takes the label off and changes nothing else, so the stop stands. `agent:implement` and `agent:review` both come off when the stop came after both, since GitHub keeps only the newest waiting run. To go on, add the label you want; taking `needs-a-human` off starts nothing.

A review's or an implementer's run that stops at `needs-a-human` takes both labels off first, and its comment names one that was waiting. So once no run is on the pull request or waiting, neither label is on, and adding one starts a run, unless the pull request conflicts. The exception is a waiting run you cancel yourself, or that a hand-started `agent-update-branch.yml` replaces: its label stays on, so take it off before you add it again.

A run that is cancelled or fails ends at `needs-a-human` too. While a run is on the pull request, its CI wait included, `agent:in-progress` is on, and `agent:merge` is turned away.

## A spec's pull requests

A serious finding, fixed or not, or any finding left holds a pull request up, and every loop ends. A person's pull request, when `agent:review` goes on it, is reviewed this way too, but goes ready on a pass, and nothing reacts to its CI. The review marks each finding serious or minor, as its prompt (`review/prompt.md`) defines them, and its result records the commit it reviewed and the head after its own fixes. Once the run's jobs end, review's finish job asks the decision module's `review-run` question (`decide/review-run.ts`) and carries out the answer. A run that failed, was cancelled, was refused or went to a fallback branch stops for a person; otherwise the answer comes from the review's result and the rounds used (`decide/review-loop.ts`):

- **Nothing serious and nothing left**: pass. The finish job records the commit the result is for, the head after the review's own fixes, with the risk and the door the review stated and their reasons (`review/prompt.md` defines both), in a comment tagged `factory:reviewed <sha> risk:<risk> door:<door>`, and CI on that commit decides what comes next (below).
- **Serious findings, all fixed**: a fresh review in a new run, which sees none of this one. The finish job comments the round, then adds `agent:review` itself.
- **A finding left with a [stop reason](software-factory.md#stop-reasons), whatever its severity**: `needs-a-human`.
- **[A finding left for the implementer](#what-the-review-does-with-a-finding)**: a round too, announced the same way, with `agent:implement`. A fresh review follows its work.
- **Serious findings fixed, or findings left, again after two extra rounds**: `needs-a-human`, with a summary of each round.
- **`needs-a-human`, `agent:implement` or `agent:review` went on during the run**: no round, and no label from this run. A stop you add stays.

### What follows CI

A result belongs to one commit. Each `agent-ci-result.yml` run asks the `results` question (`decide/results.ts`) about the head and carries out the answer, acting only on known mergeability, which it asks GitHub for a few times.

- **CI failed on the head**: a round. The failing part of the log goes on the pull request in a comment, not tagged `factory:status`, so the implementer reads it as feedback, then `agent:implement` starts `agent-implement-pr.yml` on it. CI rounds and review rounds count together toward the same two extra rounds; once they are used up, `needs-a-human`, with a summary of each round and the log. A run that timed out counts as failed.
- **CI on the head ended without a result** (`cancelled`, `startup_failure`, `action_required`, `neutral`, `skipped`, `stale`): `needs-a-human`, saying to re-run it.
- **CI green, and a passing review for the head**: the pull request goes ready, once per commit (its comment is tagged `factory:ready <sha>`): a draft you make stays one until a loop label or `needs-a-human` goes on. A loop label [declined on a spec's final pull request](software-factory-building-a-spec.md#the-final-pull-request) leaves it a draft. Then [the merge decision](software-factory-merging.md) decides whether it merges itself. Only this and [`agent:merge`](software-factory-merging.md#with-agentmerge) mark a factory pull request ready; a CI fix, a fresh review or a stop makes it a draft again, a wait or a retry leaves it as it is. A pass counts only while no review has started since it, so one that later stopped or failed outdates it. A passing review counts for the head it left, its own minor fixes included, and for a clean merge of the base on top of it: update-branch's report on a clean merge is tagged `factory:clean-merge <merge> <head it merged into>`.
- **CI green, but no passing review is for the head**, such as after a CI fix or a person's push: a fresh review, with kind `unreviewed`, which is not a round; the CI round that made the commits was one.
- **Wait**: while an agent is on the pull request (`agent:in-progress`, or a loop label waiting for its run), CI has not started or is running on the head, the head conflicts with its base (GitHub then starts no `pull_request` workflow on it, CI included), or its mergeability is unknown. Whatever ends next asks again, or the hourly run does. A result for an older commit never counts for the head. Past `WAIT_LIMIT` (`decide/results.ts`), timed from when the label went on, CI started, or either side's latest commit (or the pull request opening, if that was later): `needs-a-human`, saying what it waited for since when, and what to do.
- **A loop label whose run never started**: one that went on before the last `agent:in-progress` did and is still on. It is taken off and put on again, with kind `retry`, which is not a round; its comment says why it never started.

### How rounds are counted

Rounds are counted from the factory's own comments, so the count survives between runs. `FACTORY_PAT` acts as the maintainer, so a label event cannot say who added it (a GitHub App of the factory's own would; [Setting it up](software-factory.md#setting-it-up) uses the one PAT instead): before the factory adds a round's label, its comment is tagged `factory:round <kind> <label>`, and the label it announces must follow within ten minutes. Any other `agent:review` or `agent:implement` added to the pull request is a person's, and starts the count again. The kinds: `review` and `ci` are rounds; `update`, the review `agent-update-branch.yml` starts after an agent resolved a conflict, is the factory's label but not a round, since its base moving caused it, and so are `unreviewed` and `retry`. Each tag is a line of its own in a code span, and counts only in the comment's closing block (`closingTags`, `decide/factory.ts`).

### A spec's final pull request

It gets [no review of the whole](software-factory-building-a-spec.md#the-final-pull-request). So two answers differ, and the rest are as above:

- **CI failed on the head**: [a small pull request fixes it](software-factory-building-a-spec.md#the-final-pull-request), not a push to this one. The comment that asks for one holds the failing log and is tagged `factory:fix <sha>`; each is a round.
- **CI green**: it goes ready without a review, once nothing of the spec is open and a review has passed any conflict an agent resolved (tagged `factory:resolved <merge> <head it merged into>` by update-branch, or, for an agent's merge its run left without a tag, by the comment that asks for the review). While something is open it waits as a draft, for as long as that takes; the comment that makes it one is tagged `factory:draft <sha>`, so the same commit can go ready again.
