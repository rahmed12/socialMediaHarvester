# Building a spec

Part of [the software factory](software-factory.md). Each ticket of a spec gets its own small pull request into the spec's branch, which merges there by itself, and one final pull request takes that branch to `main`. Why: [ADR 0020](../adr/0020-a-specs-small-pull-requests-merge-into-its-own-branch.md).

```text
main
 └─ the spec's branch
     ├─ ticket A's pull request   review + CI pass → merged here, A closes
     ├─ ticket F's pull request   blocked by A, so it starts with A's code → merged here, F closes
     └─ ...
 final pull request: the spec's branch → main   CI passes → ready → merged, the spec closes
```

You start it with the label `agent:implement-spec` on the spec, and merge the final pull request, unless [the factory may](software-factory-merging.md#a-specs-final-pull-request). In between, review the small pull requests whenever you like, merged ones too, and [ask for changes](#asking-for-a-change).

`agent-implement-spec.yml` builds nothing itself. Each run reads the spec's facts from GitHub, `.sandcastle/agent-workflows/decide/` answers with the spec's next step and its reason, which the run's page shows, and the run carries it out. A ticket goes through the same [implement, review and merge steps](software-factory-review-loop.md#a-tickets-pull-request) as a single one, and the last job of each of their runs starts the spec's next step. So nothing waits for the timer, which is only the backup: it starts a run for each labelled spec, and [picks up a run that was lost](#when-it-stops). It is set to every 15 minutes, but GitHub has started it hours apart (3 to 11 in December 2026), so a lost run can wait that long.

## The tickets

- **Writing them**: a spec with no sub-issues first gets its tickets written. `agent:creating-tickets` is on the spec meanwhile, and nothing of the spec is built while it is on. A run that fails or is lost leaves it on, takes `agent:implement-spec` off, and says so in a comment, which names what was created only when the run failed; check the sub-issues, tidy up, take `agent:creating-tickets` off and label the spec again.
- **Which one is next**: the first open one in sub-issue order with no open "blocked by" issue and no open pull request into the spec's branch, whoever opened it. A blocker outside the spec counts as done once it is closed, also when its code is not on the spec's branch. A pull request belongs to the ticket its description names first ("Closes #n"). Tickets labelled `ready-for-human` or `needs-a-human` are skipped; take `needs-a-human` off to put a ticket back in line.
- **A stop while a ticket is built**: put `needs-a-human` on the ticket. The build finishes, but its pull request gets the label too instead of a review, and then the next ticket starts. One put on just as the build starts ends it before an agent runs. Go on from there as with a pull request that can't pass, below. Once the pull request is open, put the label on that.
- **One at a time**: the next ticket starts once the factory's pull request before it merged or stopped, so it always has that code. One that stopped is on its way again as soon as you add a label to it: the spec waits for it and keeps its own label. A pull request a person opened into the spec's branch holds up only its own ticket.
- **A pull request per ticket**: each ticket is built on `agent/issue-<n>-<run id>`, from the tip of the spec's branch, `agent/spec-<n>`, which the spec's run cuts from `main` before the first one gets its label. So a ticket the factory started never goes into `main`, also when the spec is closed right then. It goes through [the review loop](software-factory-review-loop.md) like any other, and the ticket closes when it [merges into the spec's branch](software-factory-merging.md#into-a-specs-branch).
- **Merged, but the ticket is still open**, because a run was lost or you merged it yourself: the next run closes the ticket instead of building it again, also when it carries `needs-a-human`. What counts is the ticket's newest pull request, opened after the ticket was last reopened; one opened before that doesn't, and the ticket is built again. Nor does one closed without merging while another for the ticket is open or merged, as when a review's rejected push opened a second one and you kept either.
- **A pull request that can't pass**: once it carries `needs-a-human`, the next run puts the label and the reason on its ticket too. Only the tickets that depend on it wait. Go on [with a label there](software-factory.md#the-labels-and-who-adds-them), and put `agent:implement-spec` on the spec if it is off; its merge then closes the ticket and starts the spec's next step.
- **A pull request you close without merging**: the next run puts `needs-a-human` on its ticket, and it waits for you. Say on the ticket what should be different, take the label off, reopen the ticket if you closed it and wait for the factory's comment there, then put `agent:implement-spec` on the spec if it is off, as it is after reopening, and it is built again. To go on with that pull request instead, reopen it and add `agent:review` to it.

## The final pull request

- **When it opens**: once every ticket is closed and no pull request into the spec's branch is open. It starts as a draft, and closes the spec when it merges. It lists every small pull request with a box to tick: a reminder for you, which blocks nothing.
- **What it shows of each small pull request**, brought up to date on each run of this step; your ticks and anything you wrote stay (`decide/final-pull-request.ts`):
  - **Its reviews**: a link to the last one with how it ended, and links to the earlier ones. A review is a comment with a `## Standards` heading by [an account the agents read](software-factory-review-loop.md#whose-comments-an-agent-reads), so one from a chat session counts too (`decide/posted-reviews.ts`).
  - **What is missing**: the line says so when there is no review, when the last one doesn't cover the commit that merged, or when the reviews could not be read. None of these holds anything up.
  - **Screenshots**: the pictures the last review took. When it took none, those of the newest review that did, marked as from an earlier review. They are all left out when the description would pass GitHub's length limit.
- **No agent reviews the whole**: each small pull request had its own review, and CI tests them together. How the tickets fit together is checked only when you run `/code-review` on it. `agent:review` there comes off, with a comment saying what to do instead.
- **`agent:implement` on it** comes off the same way, since the spec's branch changes only through small pull requests. [Ask for a change](#asking-for-a-change) instead.
- **When it is ready**: the spec's run waits, and marks it ready once CI is green on its newest commit, every ticket is closed and no pull request into the spec's branch is open, whoever opened it. When something opens meanwhile, the run goes on with that instead.
- **Who merges it**: you, unless the whole spec was [small and safe](software-factory-merging.md#a-specs-final-pull-request): then the run adds `agent:merge`. Otherwise its comment says why it is yours.
- **Then the factory has finished**, and `agent:implement-spec` comes off the spec. So with the label on, it is working on the spec; with it off, nothing of the spec starts by itself.
- **When its CI fails, or it conflicts with `main`**: failed CI is first [rerun once](software-factory-review-loop.md#failed-ci-is-rerun-once). When that fails too, or on a conflict, it stops at `needs-a-human`, with the failing log. No agent tries to fix it. For a failure, say what is wrong on the ticket it belongs to, reopen that and wait for the factory's comment there, or write a new ticket in the spec. For a conflict, merge `main` into the spec's branch, or ask Claude for that in a chat session. Then put `agent:implement-spec` on the spec.
- **When you add a ticket to the spec**, put `agent:implement-spec` on again. The pull request is a draft again as soon as that ticket's build starts. [Reopening one](#asking-for-a-change) makes it a draft at once. Once the ticket's pull request merged, it is added to the list with its reviews, your ticks stay, and the whole is tested again.
- **When you reopen the spec after it merged** and label it, its open tickets are built on a new branch from `main`, and a second final pull request takes them there. It lists only the small pull requests since the first. Whether it merges itself still depends on every ticket and small pull request of the spec, so one that ever stopped leaves it to you. A stop on the first final pull request doesn't count. With nothing new to merge, the factory says so on the spec instead.

## Asking for a change

Ask any time before the final pull request merges. What to do depends on the ticket's own pull request:

| The ticket's pull request | Built by the factory | Built with `/implement-spec` |
| --- | --- | --- |
| Still open | Tell Claude in a chat session, or comment on the pull request and label it `agent:implement` | Tell Claude in a chat session |
| Merged | Tell Claude in a chat session, or [reopen the ticket](#reopening-a-ticket-holds-the-spec) and say there what is wrong | Tell Claude in a chat session |

A change to an open pull request is made on that pull request. A change to a merged one arrives as a new small pull request into the spec's branch, with its own review and CI, and the final pull request is a draft until the whole has passed CI again. Every fix follows [the three rules](fixing-a-mistake.md).

**In a chat session**, say which ticket and what should be different, such as "On #157, keep the old words in the page's title". It works the same for a spec built either way: Claude finds the spec's branch, holds what could merge meanwhile, makes the change and lets the spec go on. Its steps are in [Building a spec by hand](building-a-spec-by-hand.md#a-change-asked-for-in-chat).

### Reopening a ticket holds the spec

Reopening starts nothing. `agent-hold-spec.yml` takes `agent:implement-spec` off the spec, makes the final pull request a draft, and comments on the ticket within about a minute:

- **On hold**: no ticket starts, and nothing of the spec merges into `main`. The factory's `agent:merge` that already waits on the final pull request comes off at its next look, at most half a minute later.
- **What still finishes**: a ticket whose build has started goes on through review and CI, and merges into the spec's branch.
- **To go on**: take days if you like to say on the ticket what should change. Wait for the factory's comment, then put `agent:implement-spec` on the spec. The ticket is built from its description and comments as they are at that moment, and closes when its new pull request merges. If it carries `needs-a-human`, take that off too.
- **To call the hold off**, as after reopening by mistake: close the ticket, then put `agent:implement-spec` on the spec.

Three limits:

1. **After the final pull request has merged, reopening a ticket does nothing**, and nor does it on a spec the factory was never asked to build. After the merge, a fix needs a new ticket. Or reopen the ticket, then the spec, wait a minute, and put `agent:implement-spec` on the spec: what is built then gets a [second final pull request](#the-final-pull-request).
2. **Reopening a ticket built with `/implement-spec` starts nothing**, and leaves the final pull request as it is. Tell Claude in a chat session instead.
3. **No agent reviews how all the tickets fit together**: see [The final pull request](#the-final-pull-request).

## When it stops

- **Failures**: a failed or cancelled job ends at `needs-a-human` and a comment saying which step stopped, on the ticket or pull request it was working on, or else on the spec, and the spec's next step starts. A spec's own is posted once: a spec that carries the label already gets no second one.
- **A run GitHub lost**, or a label whose run never started, says nothing by itself. The timer finds it, when a label has waited over half an hour or a run has lasted over eight (`START_LIMIT` and `RUN_LIMIT`, `decide/run-state.ts`): the ticket is built again, and a pull request gets a fresh review. After three starts it stops at `needs-a-human`. A final pull request nobody waits on any more is waited on again, however often that takes; a job that failed says so on the spec. A ticket with `needs-a-human` is not built again, and its pull request stops at once instead of getting the review, also when you had started it again.
- **Nothing left it can do**: `agent:implement-spec` comes off the spec, and one comment says why, with the factory's last word on each ticket that stopped, and which label to add where. That is a spec with open tickets none of which can be built, more sub-issues than the factory reads, a run that wrote its tickets and never finished, a final pull request closed without merging, or every ticket closed and either nothing on its branch, nothing new since the final pull request merged, or a pull request into it that waits for you. Settle it and put the label on again.

## By hand or by the factory, never both

The local `/implement-spec` stops when the spec carries `agent:implement-spec`, and otherwise puts `agent:in-progress` on the spec. The factory skips a spec carrying that label, and says so on the spec once. Its pull requests are on branches outside `agent/`, so the factory leaves them alone: [Building a spec by hand](building-a-spec-by-hand.md).

`agent:implement` on one ticket starts only what the spec would do next: with `agent:implement-spec` on, a ticket whose turn it is. Otherwise the label comes off, with a comment saying what to do instead: on a ticket whose turn it is not, on one whose spec is built by hand, on one whose spec is open without its label, on hold or never started, and on one whose spec is closed with a branch that is not merged yet. Built on its own, it would go into `main` without the code of the others. `agent:explore` still explores such a ticket and comments what it found, and then its `agent:implement` comes off in the same way. Any other ticket is built as usual, into `main`: one without a spec, or whose spec is closed and has no branch. So to have one built alone, take it out of its spec first.

## Local edits to the skills

These skills come from mattpocock/skills, and `npx skills update` overwrites them. Restore these edits from git after an update, as #165 did with the others:

- `.agents/skills/implement-spec/SKILL.md`: its goal paragraph and every step but 2. The rules themselves are in [Building a spec by hand](building-a-spec-by-hand.md), which an update doesn't touch.
- `.agents/skills/code-review/SKILL.md`: "A merged pull request" in step 1, which compares a merged pull request with the commit it started from.
- `.agents/skills/ask-matt/SKILL.md`: what it says of `/implement-spec` in step 3 of the main flow.
