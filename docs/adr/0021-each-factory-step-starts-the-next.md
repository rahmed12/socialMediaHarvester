# Each factory step starts the next one

On a ticket's pull request, every run starts the next step itself before it ends, or stops at `needs-a-human` with the reason. The implementer sends every pull request to review. The review waits for CI on the commit it left, then asks for the merge, sends the pull request round again, or leaves it ready for the maintainer. A spec's tickets go through the same steps, from the spec's branch and into it, one at a time: the last job of each run starts the spec's next step once the ticket merged or stopped. Nothing waits for another workflow to notice that a run ended. [The review loop](../agents/software-factory-review-loop.md) lists what follows what. A spec's final pull request is the last of those steps: the spec's own run waits for its CI, marks it ready, and asks for the merge or leaves it to the maintainer.

**Why not react.** Before this, a run ended, and `agent-ci-result.yml` or `agent-check-conflicts.yml` had to notice: a CI run ending, a push, a timer. That failed in ways nobody saw:

- GitHub blocks one of the triggers, `pull_request_target`, on public repositories by default.
- The timers meant as a backup ran 3 to 9 hours apart, not every 15 to 60 minutes.
- Labels, draft states and comment tags had to agree, since every reaction worked out again what the last run already knew.
- A new step had to fit in with everything that reacts to it.

**What the count is.** A pull request gets three tries: how often `agent:review` went on since `needs-a-human` last did. That is GitHub's own history, so no comment has to be written or read to count it. A failed CI run, and findings the review leaves for the implementer, count because a review follows the work.

**Why one ticket at a time.** A ticket always starts with the code of those before it, none that is on its way can conflict with another, and one question answers what is next: is a run on any of them, or about to be? The cost is time: a ticket that depends on nothing still waits for the review of the one before it.

**The one timer.** It starts what the last job of a run would have, when GitHub lost that run. It judges by how long a label has been on: half an hour for one that waits for its run, eight hours for a run. After three starts of a ticket or its pull request a person takes over, or at once when the ticket has stopped. A spec's final pull request is waited on again, however often that takes.

**Why reopening a ticket holds the spec.** The maintainer may want days to write down what should change, and a spec that went on meanwhile could build half of it or merge without it. So reopening takes the spec's label off, and only putting it on again starts work. The small job that does it stops no run: the merge step and the spec's run read the spec on each look anyway, and end while a ticket is open. Only a person reopens a ticket today; a factory step that ever does has to say so, or it holds its own spec.

**One rule for `agent:implement` and `agent:review`.** Before a run changes anything, it checks that its label is still on and that no `needs-a-human` went on after it. Otherwise it starts nothing. With the label off it changes nothing; after a later stop it takes the label off, since GitHub starts no run for a label that is already on, so your answer to the stop would be lost. A stop that was there first is answered by the label, `agent:merge` into a spec's branch included, and comes off as the step starts: what is on after that is always a new stop. GitHub can log one label twice and start two runs, and a run can queue behind another: without the rule the second run built a ticket again, or wiped a stop the first had made.

**How an agent tells a status line from an answer.** Agents take comments by the maintainer as instructions, and `FACTORY_PAT` writes as the maintainer. So what no agent should read is written with `GITHUB_TOKEN`, as `github-actions[bot]`, whose comments agents don't get. Before, a tag in the text said so, and every reader had to look for it. The cost: those comments notify the maintainer as the bot's.

**How a merge names its commit.** The factory's token acts as the maintainer, so a label can't say who added it, and the two mean different things: the maintainer's `agent:merge` approves whatever commit CI passes on, and only into a spec's branch, the factory's only the commit that passed: its review and CI, or for a spec's final one, CI. So the review, or the spec's run, puts the label on with `GITHUB_TOKEN`, which starts no workflow, and starts `agent-merge.yml` with that commit. A run without one is the maintainer's.

**Why the maintainer's `agent:merge` doesn't merge into `main`.** It did at first, and skipped the points, the risk, the files and the check that the newest commit was reviewed: on #327 it took a 5-point spec into `main` in about 20 seconds, so one label added by mistake was enough. The factory merges small, safe work there without it, and for the rest the Merge button does the same. So it is turned away, and a `needs-a-human` stays on. Into a spec's branch it stays, since all of that still passes the final pull request.

This replaces:

- in [ADR 0019](0019-the-factory-merges-small-safe-pull-requests.md), that `agent-ci-result.yml` asks whether a pull request merges, and that a draft a person made after it went ready keeps it from merging: `needs-a-human` does that. For every pull request into `main`, also **The switch**: merging is on unless the variable turns it off. Its conditions and the reasons for them stand for a single ticket.
- in the same record, the conditions for a spec's final pull request. The size counts by the spec's tickets, and a stop on any of its tickets or pull requests counts instead of the risk and door each small review stated. A commit still has to come from a small pull request the factory reviewed. The cost: a reviewer's opinion that a small ticket is a bit risky, without a stop reason, doesn't reach the final one.
- two rules the factory followed for the small pull requests of [ADR 0020](0020-a-specs-small-pull-requests-merge-into-its-own-branch.md), which that record does not state: a person's draft kept one from merging, and the next ticket was built while another was in review. The record itself stands.

The workflows that reacted are deleted, with the ones that resolved a conflict with the base and fixed a final pull request's failed CI: both now stop for the maintainer. On a final one the exception in ADR 0020 is the maintainer's to use.

Considered and not chosen:

- **Reacting to CI with `workflow_run` only.** It covers CI, but not a conflict, on which GitHub starts no CI, nor a run that is lost.
- **A comment or commit status that says whose merge it is.** Another thing to keep in step with the labels, and a comment's wording would decide a merge.

The costs:

- **A job that only waits.** The review holds a runner while CI runs, usually a few minutes and at most five hours (15 minutes for the review's own push to show, 15 for CI to start, two hours for it to run, 15 for GitHub to say whether there is a conflict, and, when failed CI is rerun, 15 more minutes for the rerun to show and two more hours for it to run), and other agents on that pull request queue behind it.
- **A lost run on a single ticket is not picked up.** The timer looks only at labelled specs. When GitHub loses a runner, the pull request keeps `agent:in-progress` until someone takes it off and adds the label again.
