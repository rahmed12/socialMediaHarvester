# The factory merges its small, safe pull requests itself

Once review and CI have both passed for a factory pull request's head, `agent-ci-result.yml` asks the decision module (`.sandcastle/agent-workflows/decide/merge.ts`) whether it merges, and squash-merges exactly that head when it does. Everything else waits for a person, with a comment saying which conditions failed. [Merging small, safe pull requests](../agents/software-factory-merging.md) lists the conditions.

The conditions are where a wrong merge stays cheap:

- **1 or 2 points.** A small change is one a reviewer reads whole, and one a person can check in minutes after it lands. A whole spec's pull request is many tickets together, so it never qualifies.
- **Low risk and a two-way door, as the review judged them.** A revert fully undoes a two-way door, and low risk means a mistake hurts little before the revert. A risk or door the review didn't state counts against it, so a gap never merges.
- **No file only a person merges.** These are the files that change how the agents work or judge (workflows, agent scripts, skills, agent instructions, the standards the review reads), what the build pulls in, or what a revert cannot undo (migrations). A change to how the factory judges should not be judged only by the factory.
- **Not a draft that a person made after it went ready.** The draft says someone is still working on it.

**The switch.** Merging is off until the repository variable `FACTORY_MERGES_SMALL_SAFE_PRS` is `true`. One variable turns it off without a code change.

Considered and not chosen:

- **GitHub's auto-merge** (`gh pr merge --auto`). It merges once the required checks and approvals pass, and none of those reads a points label or the risk and door a review recorded.
- **A ruleset or required check that reads them.** It would also hold up every pull request it leaves to a person, the maintainer's own merge of them included.
- **A ruleset's bypass list, or CODEOWNERS, guarding the protected files.** `FACTORY_PAT` is the maintainer's token, so the factory and the maintainer are one identity. A bypass for the maintainer frees the factory too, and a code owner can't approve their own pull request.
- **No auto-merge, a person merges everything.** The maintainer then reads every 1-point fix the review already passed as low risk and a revert away, and that reading is the wait the factory is there to remove.

The cost: a change the review misjudged lands on `main` without a person reading it first. It is small and a revert undoes it, and the comment it leaves says which commits review and CI passed.
