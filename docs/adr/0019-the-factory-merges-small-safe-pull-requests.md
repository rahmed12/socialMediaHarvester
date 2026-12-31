# The factory merges its small, safe pull requests itself

[ADR 0021](0021-each-factory-step-starts-the-next.md) replaces parts of this: how a merge is decided and started (`agent-ci-result.yml` is gone), the draft condition, the conditions for a spec's final pull request, and the switch, which is now on unless turned off. It also says why a person's `agent:merge` doesn't merge into `main`.

This is about what reaches `main`. A small pull request into a spec's branch merges there whatever its size or risk: [ADR 0020](0020-a-specs-small-pull-requests-merge-into-its-own-branch.md).

Once review and CI have both passed for the head of a factory pull request into `main`, `agent-ci-result.yml` asks the decision module (`.sandcastle/agent-workflows/decide/merge.ts`) whether it merges, and squash-merges exactly that head when it does. Everything else waits for a person, with a comment saying which conditions failed. [Which pull requests merge themselves](../agents/software-factory-merging.md) lists the conditions.

The conditions are where a wrong merge stays cheap:

- **1 or 2 points.** A small change is one a reviewer reads whole, and one a person can check in minutes after it lands. A whole spec's pull request is judged by its parts, below.
- **Low risk and a two-way door, as the review judged them.** A revert fully undoes a two-way door, and low risk means a mistake hurts little before the revert. A risk or door the review didn't state counts against it, so a gap never merges.
- **No file only a person merges.** These are the files that change how the agents work or judge (workflows, agent scripts, skills, agent instructions, the standards the review reads), what the build pulls in, or what a revert cannot undo (migrations). A change to how the factory judges should not be judged only by the factory.
- **Not a draft that a person made after it went ready.** The draft says someone is still working on it.

**A spec's final pull request.** It is many tickets together, so this record first said it never merges itself. Since ADR 0020 each ticket has its own small pull request, reviewed on its own, and a spec made only of small fixes shouldn't wait for a person. So the final one merges itself when every pull request merged into the spec's branch meets the conditions above, whoever merged it, and is left to a person when one doesn't. Two more things leave it to a person, since no small pull request's review saw that code: a conflict with `main` that an agent resolved, even once reviewed, and any commit that is neither a small pull request's squash nor a clean merge of `main`.

**The switch.** Merging is off until the repository variable `FACTORY_MERGES_SMALL_SAFE_PRS` is `true`. One variable turns it off without a code change.

Considered and not chosen:

- **GitHub's auto-merge** (`gh pr merge --auto`). It merges once the required checks and approvals pass, and none of those reads a points label or the risk and door a review recorded.
- **A ruleset or required check that reads them.** It would also hold up every pull request it leaves to a person, the maintainer's own merge of them included.
- **A ruleset's bypass list, or CODEOWNERS, guarding the protected files.** `FACTORY_PAT` is the maintainer's token, so the factory and the maintainer are one identity. A bypass for the maintainer frees the factory too, and a code owner can't approve their own pull request.
- **No auto-merge, a person merges everything.** The maintainer then reads every 1-point fix the review already passed as low risk and a revert away, and that reading is the wait the factory is there to remove.

The cost: a change the review misjudged lands on `main` without a person reading it first. It is small and a revert undoes it, though a spec's final pull request lands as one commit, so a revert takes the whole spec back, and the comment it leaves says which commits review and CI passed.
