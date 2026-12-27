# Fixing a mistake

For every agent that fixes or reviews, in the factory or in a chat session. A **fix** corrects wrong behaviour in code that is already on `main`, on a spec's branch or in an open pull request, whether a bug ticket, a reopened ticket, a review finding, a failed CI run or a person in chat reported it. Building something new is not a fix, nor is a change that leaves behaviour alone, such as a rename or a comment.

## The three rules

1. **Start with a failing test.** Write a test that fails because of the mistake, see it fail for that reason, then fix the code. Where no test can reach the mistake, as in a workflow or a document, run a check that shows it before the fix and its absence after.
2. **Fix every use in the same pull request.** Look up everything that relies on the behaviour you change, code from later tickets included: callers, and what relies on them where the change passes through; tests that expect the mistake; and uses by name that no compiler finds, such as templates, SQL, configuration, the frontend, workflows and documents. You are done when every use is either corrected or known to be right as it is.
3. **List what you checked.** End the message of the commit that makes the fix with the list, and put the same list in the pull request's text: its description, or your comment on one that is already open. The reviewer reads the commit message.

```text
Uses checked:
- `RetryPlanner.next`: changed, it added the missing minute itself
- `HarvestStatusController.show`: no change, it only prints the time
```

Name each use and say whether it needed a change and why. When nothing else uses the code, write `Uses checked: none`, and what you searched for.

**When a second fix fails for the same reason**, stop before trying a third: write down what both fixes took for granted, and check that first.

**A pull request behind its base**: the base may hold uses your branch doesn't have, so search it too, with `git grep <name> origin/<base>`. When one of those needs a change, merge the base in first and fix it here. A factory run can't push such a merge, so it lists the use as `needs a change, only on <base>`.

**A use in a file you may not change**: list it as `needs a change, left for a person`.

## Reviewing a fix

Read the full commit messages, `git log <base>..HEAD`. A pull request holds a fix when its ticket reports a mistake or was reopened, or when a commit corrects an earlier one's behaviour. For each fix, look up the uses yourself before you read its list, then compare:

- **A missed use**, one that needed a change and didn't get it, or that the list wrongly calls right: a serious finding, whether or not the list names it.
- **A missing list, or one that leaves out a use that is right as it is**: a minor finding. Put the complete list in your review, so the pull request has it.
- **No test that fails without the fix**, where a test could: a serious finding.

A fix you make yourself while reviewing follows the three rules too.
