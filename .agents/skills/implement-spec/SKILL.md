---
name: implement-spec
description: "Implement the result of /to-spec and /to-tickets in code."
disable-model-invocation: true
---

You have been provided a spec. This spec should have tickets associated with it, describing how to implement the spec.

The issue tracker should have been provided to you. If not, tell the user to run `/setup-matt-pocock-skills`.

The goal is the entire spec implemented on a single **integration branch**, the spec's branch, with every ticket reaching it as its own small, reviewed pull request, and one final pull request to `main` for the user to merge. `docs/agents/building-a-spec-by-hand.md` holds the branch names, the commands and the conditions for each: read it before you start, and point every subagent to it.

The tickets are not a list of steps. They are a **task graph** with blocking relationships between them. This means there is always a **frontier** of tickets which are ready to be grabbed.

Delegate all hands-on work, including debugging, to subagents, each started with a fresh context window.

Communication to and from subagents should be sparse. Communicate primarily through **context pointers**: to the spec, tickets, research notes, and previous commits. Don't duplicate information already available via pointers.

**Implementer subagents** should be run in the background where possible for maximum concurrency.

## Steps

1. Read the spec and tickets to understand the task graph. If the spec carries the `agent:implement-spec` label, stop here and tell the user the factory is building it: a spec is built by the factory or by hand, never both. Otherwise add `agent:in-progress` to the spec, which tells the factory to leave it alone. If the integration branch already exists, an earlier session started this spec: carry on from the pull requests into it, first closing any open ticket whose newest pull request merged after the ticket was last opened.

2. (optional) Use an **exploration subagent** to conduct any exploration required by the tickets - relevant codebase files or external documentation. Ensure the exploration subagent can save files - it should save its markdown notes in a directory outside the repo, accessible by all future subagents. This lets **implementer subagents** focus on implementation rather than exploration.

3. Create the integration branch from `origin/main` and push it.

4. Use a fresh **implementer subagent** for each ticket on the frontier, each in its own worktree on its own branch. A ticket is on the frontier once every ticket that blocks it is closed, and it has no open pull request. Each implementer subagent:
   - starts its branch from the latest commit of the integration branch;
   - calls the Skill tool with `tdd` to build the ticket;
   - merges the integration branch tip into its own branch, then opens the ticket's pull request into the integration branch, and reports its number.

5. Take each pull request through review, CI, merge and closing its ticket, as "A small pull request" in the document says. Each one moves at its own pace: while one is in review, the others carry on.

6. Every closed ticket can change the **frontier**: kick off **implementer subagents** for the tickets it unblocked straight away.

7. Once every ticket is closed, open the final pull request as a draft and bring it to ready, as "The final pull request" in the document says.

8. Remove the subagents' worktrees and branches, take `agent:in-progress` off the spec, and tell the user the final pull request is ready for them to merge. A change they ask for after that follows "A change asked for in chat" in the document.
