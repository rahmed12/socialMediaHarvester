# The review loop

Part of [the software factory](software-factory.md). On a ticket's pull request, a single one's or one into a spec's branch, [each run starts the next](#a-tickets-pull-request). A spec's final one gets no review: [the spec's own run](software-factory-building-a-spec.md#the-final-pull-request) waits for its CI.

## A ticket's pull request

Why it works this way: [ADR 0021](../adr/0021-each-factory-step-starts-the-next.md).

After a review, `agent-review.yml` waits for CI on the commit the review left, asking the decision module's `after-review` question (`decide/after-review.ts`) every half minute. Its last job then starts what follows:

| What the review and CI say | What follows |
| --- | --- |
| Nothing left, CI passed, and it goes [into a spec's branch](software-factory-merging.md#into-a-specs-branch) or is [small and safe](software-factory-merging.md#into-main) | It goes ready, and `agent:merge` merges exactly that commit |
| The same, but it goes into `main` and is not small and safe | It goes ready for you, with a comment saying why. Merge it, or add `agent:merge` |
| CI failed for the first time on that commit | [One rerun](#failed-ci-is-rerun-once), and the wait goes on |
| CI failed again, or GitHub refused the rerun | `agent:implement`, with the failing part of the log in a comment; then a fresh review |
| CI passed, and the review left [findings or answered questions](#what-the-review-does-with-a-finding) for the implementer | `agent:implement`; then a fresh review. When CI failed too, both are one try |
| CI passed, and the review only fixed something serious | `agent:review`, for a fresh review |
| A commit was pushed after the review | `agent:review`, since nobody reviewed that commit |
| A [stop reason](software-factory.md#stop-reasons) | `needs-a-human` at once, before CI has ended, with the reason and the option the factory would take |
| A conflict with the base; GitHub starts nothing on one | `needs-a-human`: settle it on the branch, then add `agent:review`, or `agent:implement` for findings the review left, which the comment names |
| CI that never starts, never ends or ends without a result (`decide/ci-wait.ts` has the limits) | `needs-a-human`, saying which |
| Any of the above that needs another try after the third | `needs-a-human`, listing what each try was for |
| `needs-a-human` went on meanwhile | Nothing more from this run: you decide |
| `agent:implement` or `agent:review` went on meanwhile, against [rule 1](software-factory.md#the-labels-and-who-adds-them) | `needs-a-human`, and the label comes off |

**On a spec's ticket**, the last step of every review, implementer and merge run also starts the spec's next step once the pull request merged or stopped (`.github/actions/next-spec-step`), so the spec's other tickets go on. While it is on its way, the next ticket waits.

### Failed CI is rerun once

A failure can come from outside the code, such as a download that was refused. So on a ticket's pull request, and on [a spec's final one](software-factory-building-a-spec.md#the-final-pull-request), the factory reruns only CI's failed jobs, on the same commit, before it treats the failure as real (`rerunOnce`, `decide/ci-wait.ts`). A comment says so and links the run. The rerun uses up no [try](#tries-and-labels-whose-run-does-nothing), adds no label and starts no agent.

**The limit is one rerun for each commit.** Once CI on a commit has had a second attempt, whoever started it, the factory reruns it no more, and a second failure is real. The time limits count from the rerun. When GitHub refuses the rerun, the failure is real at once, and the comment says it was refused.

`agent:merge` and a review of a person's pull request rerun nothing.

### What the review does with a finding

- **It fixes it itself** when the fix leaves what the code does as it is: a typo, a name, a comment, a test.
- **It leaves it for the implementer** when the fix changes what the code does, whatever its severity. An easy question the spec leaves open goes the same way when the code has to change for the answer: the review answers it with the smallest option that can be undone. Otherwise the answer is an assumption.
- **It leaves it for you** only for a [stop reason](software-factory.md#stop-reasons).

**On a person's pull request no implementer follows** by itself (`isTheFactorysToChange`, `decide/chain.ts`): any finding left stops it at `needs-a-human`, with the option the factory would take. Your own `agent:implement` still has it built.

The verdict's `## For the implementer` and `## Stops` list each finding left with its answer or option, written from the review's structured result, never only by the agent (`withFindingsLeft`, `decide/review-loop.ts`). The implementer reads the verdict; so does the next review, by an agent that did not write the code, which takes the answers as settled.

### Whose comments an agent reads

- **On a pull request**: only what the repository's owner and the account behind `FACTORY_PAT` wrote, in the conversation, in reviews and in unresolved threads (`.github/actions/pull-request-comments/comments.jq`).
- **On a ticket or spec**: only what people with write access wrote (`.github/actions/render-issue/issue.jq`).
- **Never a status line**: both leave out [what `github-actions[bot]` wrote](software-factory.md#who-writes-a-comment). One exception: the implementer gets its own replies in a thread, to see what it already answered. The next review doesn't, so it judges the code.

So a reply of yours reaches both agents, and nobody else's text does.

### Tries, and labels whose run does nothing

**The implementer's run on a pull request always ends in a review**, whether or not it pushed anything, or at `needs-a-human` when it failed, was refused or the pull request conflicts. So does a new pull request from `agent-implement.yml`; it stops too when `needs-a-human` went on its ticket during the build.

**Tries.** A pull request gets three: the first review and two more. The number is how often `agent:review` went on since `needs-a-human` last did, from GitHub's own history; a label logged twice within seconds counts once. Each new one has a comment, "Try 2 of 3", saying why. After a stop, answer in a comment, "yes" being enough for the option it names, and add `agent:implement`, or `agent:review` when nothing has to change; the agent reads your answer, and the count starts again. Work you ask for with `agent:implement` is always reviewed once, past the third too.

**A label whose run does nothing.** A run for `agent:implement` or `agent:review`, on a ticket too, first checks that its label is still on and that no `needs-a-human` went on after it (`decide/may-start.ts`). Otherwise it starts nothing and posts no comment; only its log says why:

- **The label is off**: it changes nothing. So a label GitHub logged twice starts one run.
- **`needs-a-human` went on after it**: it takes its own label off and changes nothing else, so the stop stands. To go on, add [the label you want](software-factory.md#the-labels-and-who-adds-them). Taking `needs-a-human` off starts nothing: on a spec's, whose ticket stopped too, the [timer](software-factory-building-a-spec.md#when-it-stops) puts it back.

A review's or an implementer's run that stops at `needs-a-human` takes both labels off first, and its comment names one that was waiting. So once no run is on the pull request or waiting, neither label is on, and adding one starts a run, unless the pull request conflicts. The exception is a waiting run you cancel yourself: its label stays on, so take it off before you add it again.

A run that is cancelled or fails ends at `needs-a-human` too. While a run is on the pull request, its CI wait included, `agent:in-progress` is on, and `agent:merge` is turned away.

## A person's pull request

`agent:review` on your own pull request reviews it once, and the run ends with one of these (`decide/review-run.ts`). It doesn't wait for CI, and the merge is yours.

- **Nothing left, and nothing serious fixed**: it goes ready, with the risk and the door the review stated.
- **Serious findings, all fixed**: `agent:review` goes on again, for a fresh review by an agent that did not write the fixes. The same three [tries](#tries-and-labels-whose-run-does-nothing) count.
- **Any finding left**: `needs-a-human`, since [no implementer follows](#what-the-review-does-with-a-finding).
- **A run that failed, was cancelled or was refused, or whose fixes went to a fallback branch**: `needs-a-human`.
- **`needs-a-human` went on during the run**: nothing more, so your stop stays.
- **You merged or closed it during the run**: nothing more.
