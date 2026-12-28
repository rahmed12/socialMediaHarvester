# A spec's small pull requests merge into its own branch, and a person merges the spec

[ADR 0021](0021-each-factory-step-starts-the-next.md) replaces one part of this: the factory no longer resolves a conflict with `main`, so the exception below is for a person, or a chat session they ask. It also says when a spec's final pull request merges itself.

Each ticket of a spec gets its own small pull request into the spec's branch. It merges there without a person once its review and CI have both passed, and the next ticket starts from that code. One final pull request takes the spec's branch to `main`. A person merges it, unless every small pull request was tiny and safe ([ADR 0019](0019-the-factory-merges-small-safe-pull-requests.md)). The factory and `/implement-spec` both work this way. [Building a spec](../agents/software-factory-building-a-spec.md) describes the flow.

**Why small ones merge themselves, whatever their points, risk or files.** The spec's branch is not `main`: nothing there is released, and it all passes the final pull request before it is. Waiting for a person would hold up every ticket that needs an earlier one's code. A merged pull request can still be reviewed, and a change to it is one more small pull request.

**Why a person merges into `main`.** That is the one place where the whole spec can still be stopped, and `main` never holds part of a feature. A spec made only of small fixes has nothing in it a person would have had to merge ticket by ticket, so it doesn't wait for one. Running `/implement-spec` still ends with [a person's merge](../agents/software-factory-merging.md#a-specs-final-pull-request), as it did before this record.

**The one exception: resolving a conflict with `main`.** The merge of `main` goes straight onto the spec's branch, because squashed through a pull request it would lose `main` as a parent and the conflict would come back. When an agent had to resolve something, a review checks only that, and what it corrects itself goes straight onto the branch too. CI runs again on that, a serious one gets a fresh review, a correction that would change what the code does waits for a person, and the final merge is then always a person's.

Considered and not chosen:

- **Stacked pull requests**, each based on the one before it. The person merging has to remember the order, the label, and which Merge button not to press. Every change or merge low in the stack also means repairing the ones above it. Here a pull request is never based on another open one, so nothing needs repairing.
- **Every ticket committed straight onto the spec's branch, with one pull request and one review at the end.** We did this, and dropped it: a spec's worth of changes (#206 added about 9,000 lines) is too much for one review, and a mistake in the first ticket was found only after the others were built on it.
- **Small pull requests straight into `main`.** A ticket that needs an earlier one's code would wait until a person merged that one, and `main` would hold part of a feature meanwhile.
- **An agent review of the whole final pull request.** It would read thousands of lines that were already reviewed in parts.

The costs:

- **A person reviews a small pull request after it merged.** A mistake its review and CI both missed has later tickets built on it. [The rules for a fix](../agents/fixing-a-mistake.md) make correcting those likely, not certain.
- **No agent checks how the tickets fit together**, since none reviews the whole. CI on the combined code, at the next small pull request and the final one, is what catches tickets that break each other.
- **Tiny tickets in a mixed spec wait** for the final merge with the rest. An urgent one is better as its own issue.
- **A merge pressed between a ticket reopening and the final pull request becoming a draft**, less than a minute later, goes through without the fix, which then needs a new ticket.
