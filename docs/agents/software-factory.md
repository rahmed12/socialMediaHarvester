# The software factory

Five GitHub Actions workflows that run Claude Code unattended (AFK) on this repository, each in its own throwaway runner, and two with no agent. A label starts the first step, and [each step starts the next](../adr/0021-each-factory-step-starts-the-next.md). A pull request goes into `main`, or for a spec's ticket into the spec's branch. Ported from the AI Hero cohort's `cohort-005-project` for this Maven build.

| For | Read |
| --- | --- |
| A spec, from its label to its one merge into `main`, and how to ask for a change to one of its tickets | [Building a spec](software-factory-building-a-spec.md) |
| The same flow run from a chat session, with `/implement-spec` | [Building a spec by hand](building-a-spec-by-hand.md) |
| What follows a review or a CI run, the limit on tries, and whose comments an agent reads | [The review loop](software-factory-review-loop.md) |
| Which label to add, where and when | [The labels, and who adds them](#the-labels-and-who-adds-them) |
| Which pull requests merge themselves | [Merging](software-factory-merging.md) |
| The rules every fix follows | [Fixing a mistake](fixing-a-mistake.md) |

| Workflow | Started by | What it does |
| --- | --- | --- |
| `agent-explore.yml` | `agent:explore` on one or more issues | Explores every open `agent:explore` issue as one batch, read-only: verifies each claim against the code and the running app, closes duplicates onto the oldest, and comments findings, blast radius and the assumptions it made. With no [stop reason](#stop-reasons), the ticket goes on to `agent:implement` by itself; a stop gets `needs-a-human`, for you to answer and then label `agent:implement` yourself, or, on a ticket of an open spec, to go on [as with any stopped ticket of a spec](#the-labels-and-who-adds-them). |
| `agent-implement.yml` | `agent:implement` on an issue: from explore, from `agent-implement-spec.yml` for a spec's next ticket, or from you, but [on a spec's ticket only when it is its turn](software-factory-building-a-spec.md#by-hand-or-by-the-factory-never-both) | Builds the ticket in an agent job, then a [push job](#the-push-job) pushes the commits to `agent/issue-<n>-<run id>`, opens a **draft** pull request with the agent's body and screenshots and the ticket's `points:<N>` label, and labels it `agent:review`. A spec's ticket starts from the latest commit of the spec's branch and goes into it, and the run's last job starts the spec's next step. |
| `agent-implement-pr.yml` | `agent:implement` on a pull request, but [not on a spec's final one](software-factory-building-a-spec.md#the-final-pull-request) | Works through the PR's unresolved review threads, review summaries and comments, [yours and the factory's](software-factory-review-loop.md#whose-comments-an-agent-reads), in an agent job: fixes what is right as commits, and answers the rest. A [push job](#the-push-job) pushes the commits to the PR's branch, replies in each thread and posts the new inline comments, then the summary is posted. It ends by sending the pull request to a fresh review. |
| `agent-merge.yml` | Your `agent:merge` on a factory pull request into a spec's branch; or review, or a spec's run for its final one, with the commit that passed, when it put the label on | No agent. Waits for CI on the pull request's newest commit, then merges exactly that commit, or stops at `needs-a-human` with the reason. Into a spec's branch, it then closes the ticket and starts the spec's next step. With an agent on the pull request, or something of its spec still open, the label comes off instead, and so does yours on one into `main` ([with `agent:merge`](software-factory-merging.md#with-agentmerge)). |
| `agent-review.yml` | `agent:review` on a pull request; [not on a spec's final one](software-factory-building-a-spec.md#the-final-pull-request) | Reviews from a cold checkout: the diff, the standards, the ticket the PR closes and its comments from people with write access, and what was settled on the PR. Fixes as commits what leaves behaviour as it is, and [leaves the rest](software-factory-review-loop.md#what-the-review-does-with-a-finding) for the implementer or for you. Marks each finding serious or minor, and states the risk and the door of the change, each with a reason. A [push job](#the-push-job) pushes the fixes and posts the verdict and the inline comments. On a ticket's, the run then waits for CI and [starts what follows](software-factory-review-loop.md#a-tickets-pull-request); on yours, it [says what the review means](software-factory-review-loop.md#a-persons-pull-request). Fixes that went to a fallback branch because the PR's branch moved get `needs-a-human`, on both pull requests, for you to keep one of the two: both close the same ticket and carry its `points:<N>` label. |
| `agent-implement-spec.yml` | `agent:implement-spec` on a spec issue; the last job of each run on one of its tickets or pull requests; a timer, as the backup; or the Run button | Takes the spec's [next step](software-factory-building-a-spec.md): puts `agent:implement` on its next ticket, one at a time, closes a merged one, or puts `needs-a-human` on one that stopped. A spec with no sub-issues first gets its tickets written by the `to-tickets` skill's rules, in an agent job, and created by a job that checks them first. With every ticket closed, it opens the final draft pull request to `main`, which links to every small one's reviews and shows their screenshots, waits for its CI, marks it ready, and [asks for its merge or leaves it to you](software-factory-merging.md#a-specs-final-pull-request). Then, or when nothing can go on, it says so and takes the label off. |
| `agent-hold-spec.yml` | Reopening an issue | No agent. On a ticket of a spec that has not merged, it [holds the spec](software-factory-building-a-spec.md#reopening-a-ticket-holds-the-spec) until you label that again. On any other issue it changes nothing. |

## The labels, and who adds them

1. **You add a label only to start work, or to start it again after a stop.** Pick the step to go on from: `agent:implement` or `agent:review` after a review problem; after a merge problem, `agent:merge` into a spec's branch, and `agent:review` on a single ticket's into `main`. Add none to something that is still running. With a pull request open, the label goes on the pull request, not on the ticket.
2. **A step label answers `needs-a-human`.** Each step takes `needs-a-human` off as it starts, so you don't have to. One that appears after that is a new stop, and nothing is merged past it. The exception is `agent:merge` into `main`, which is [turned away](software-factory-merging.md#with-agentmerge) and leaves `needs-a-human` on.
3. **On a pull request the factory opened, no label means it waits for you.** Taking `needs-a-human` off, or reopening a closed one, is not enough: add the label of the step you want. When you take `agent:merge` off a spec's small one, the factory puts `needs-a-human` on, so its timer leaves it alone. One exception: on a spec's small one that never stopped, the timer takes half an hour without a label for a lost run, and starts a fresh review.
4. **Your own pull request**, one whose branch does not start `agent/`, is left alone until you label it. `agent:review` and `agent:implement` work on it. `agent:merge` is turned away: you merge it.
5. **Into `main` the factory merges by itself** only a [small, safe change](software-factory-merging.md#into-main) from a ticket or spec you started it on. The rest [you merge yourself](software-factory-merging.md#with-agentmerge).

Three stops are not on a factory's small pull request, so a label on that can't answer them:

- **On a spec's ticket without an open pull request**: take `needs-a-human` off the ticket, reopen it if it is closed and wait for the factory's comment there, then put `agent:implement-spec` on the spec if it is off, as it is after reopening. When it is the ticket's turn and the spec has its label, `agent:implement` on the ticket does the same.
- **On a spec's final pull request**: settle what its comment says, then add `agent:implement-spec` to the spec, which takes `needs-a-human` off, builds what is open, tests the whole again and leaves it ready for you. Or press Merge. `agent:implement`, `agent:review` and `agent:merge` are turned away there.
- **On the spec itself**, after a step that failed: `agent:implement-spec` starts it again, but leaves `needs-a-human` on. Take that off too, or a later failure is not said.

`agent:implement` and `agent:review` start a run only while they are still on, with no `needs-a-human` added after them: [a label whose run does nothing](software-factory-review-loop.md#tries-and-labels-whose-run-does-nothing).

`agent:in-progress` on an issue or pull request means something is working on it: a factory run or a person's session.

A **factory pull request** is one whose branch starts `agent/` and is in this repository, without `needs-a-human` (`whyNotTheFactorys`, `decide/factory.ts`): a person's is never changed for them, and one with `needs-a-human` is yours. `agent-merge.yml` merges no other, but into a spec's branch also takes one whose `needs-a-human` your `agent:merge` answers.

The agents are Sandcastle scripts in `.sandcastle/agent-workflows/`, each with its prompt next to it. `.sandcastle/` has its own `package.json`; the app's build stays Maven. To change the model or bill the API instead of a subscription, edit `.sandcastle/agent-workflows/shared/common.ts`. The agent's Bash inherits the job's environment, `$GITHUB_ENV` included: `noSandbox()` passes it through (@ai-hero/sandcastle 0.20).

## The push job

No job that runs an agent references `FACTORY_PAT`, and its `GITHUB_TOKEN` may only read: the agent's job holds the Claude credential and nothing that writes to GitHub. A claim job before it (`claim`, and in implement-spec `claim-spec`) moves the labels (in implement, implement-pr and review the `check` job before it does, right after it decided that the label starts anything), reads what the agent works from (the ticket, the spec, the pull request's feedback, or explore's batch), and hands those files to the agent's job as the `agent-input` artifact. It renders an issue with `.github/actions/render-issue`, never a pull request's copy of it. The finish job runs no code from the pull request or an agent: one that checks nothing out holds the PAT on the job, and review's and implement-pr's, which check out the default branch's decision module and scripts, on the job or its steps; a failed or cancelled claim gets `needs-a-human` and its comment there, like any other stop. `.sandcastle/agent-workflows/agent-jobs.test.ts`, run by CI's Factory package job, fails when an agent job references the PAT or may write.

In every workflow whose agent commits (implement, implement-pr and review), the commits reach GitHub only through a second job on a fresh runner. After the agent, `.github/actions/hand-over-commits` uploads its commits as a git bundle, with the run's result files (a pull request body, a verdict, the screenshots), as one artifact. The push job checks out the default branch's `.github/actions/push-agent-commits` and the decision module, never the agent's commits: it fetches them as data, with hooks off, into a new empty repository whose git reads no config but its own, and they must start from the commit the run started from, which it takes from the event or the `check` job, never from the agent's job. The module's `push` question (`decide/push.ts`) refuses three things: commits that change a file only a person changes, one of the folders and names in `PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES`, which steer later agents or run in later jobs and which the agent prompts point to; a hand-over with a result file its caller does not name; and commits whose last one has no pass of the full check, `scripts/verify-branch`. A refused push pushes nothing and fails the push job. Otherwise the commits are pushed, never forced; a rejected push fails the run, or goes to a fallback branch for a caller that names one. Only then do the result files the caller names land in `/tmp`. What the agent's job hands over, and the push's reason, reach `gh` as files or through `env:`, never pasted into a script. A refused, failed or cancelled run gets `needs-a-human` and a comment saying why, which names any refused files, or the commit without a pass and what its check said.

That pass comes from the agent's own job, since the check runs the agent's code: `.github/actions/find-or-run-check` finds or makes it there, after the agent. The rule holds for all three workflows, and a run without commits needs no pass.

`agent-review.yml`, `agent-implement-pr.yml` and `agent-merge.yml` start on `pull_request`, so their jobs that hold the PAT run the workflow file of GitHub's last test merge of the pull request with its base, which can be older than the base is now; only the renderer, the actions and scripts, and the decision module are the default branch's. That copy is still no agent's code: a push that changes `.github/` is refused, so only a person's commits, on the branch or on its base, can have changed it.

Each workflow's header says what differs for it: where the commits go, its fallback branch if it has one, and what it still posts after a refusal.

## Who writes a comment

**Status lines come from `github-actions[bot]`**: what a run did, which try starts, why it stopped or merged, and what the implementer says of its own work. **What the next agent has to read comes from `FACTORY_PAT`**, and so shows as you: explore's findings, the review's verdict and inline comments, CI's failing log on a ticket's pull request, and the tickets written for a spec.

Agents read comments as instructions, so they get only [the ones that count](software-factory-review-loop.md#whose-comments-an-agent-reads). Why the account tells them apart: [ADR 0021](../adr/0021-each-factory-step-starts-the-next.md).

One status line is still yours: that a pull request merged. [Every closed one is locked](../adr/0017-issues-and-pull-requests-are-locked.md), GitHub lets the bot comment on a locked issue but not on a locked pull request, and no agent reads a merged one.

## Stop reasons

Explore and review read this section. When a ticket or spec leaves something open, they take the smallest fix that meets its goal and can be undone (AGENTS.md, "Choosing a fix") themselves, and list it under **Assumptions** in their comment or verdict, where you can correct it: one line each, the choice, the option taken and why it is the smallest. When the code has to change for a review's answer, it goes [to the implementer](software-factory-review-loop.md#what-the-review-does-with-a-finding) instead. An option that cannot be undone is a one-way door, below. They stop for a person only for one of these reasons:

1. **A one-way door**: a choice that is expensive to undo once it ships, such as a Flyway migration, a URL or API that callers outside this repository rely on, or data written in a new format.
2. **A contradiction in the ticket or spec**: two parts of it ask for different things, or the code does not bear out what it claims, such as a bug that does not reproduce.
3. **A security or data-loss decision**: who may see or change what, a secret, or deleting or overwriting data.
4. **Something outside the repository**: an account, a token, a third party, or information only the reporter has.
5. **A file the factory may not change**: the fix is in a file only a person changes, which [the push job](#the-push-job) refuses.

A stop names its reason by its name above, what it is about, and the option the agent would take, so you can answer it in one line. Anything else is an assumption, and a ticket or spec with no stop reason in it is a normal result, however many assumptions it carries and whatever its size. Every stop ends at the `needs-a-human` label.

Their comment or verdict has an `## Assumptions` and a `## Stops` section, each "None" when it has nothing in it.

## Setting it up

A workflow started by an issue label runs from the default branch, so it does nothing until it is on `main`. One started by a pull request label runs that pull request's own copy.

1. **`FACTORY_PAT`**: a fine-grained personal access token on this repository only, with Actions, Issues, Pull requests, Contents and Workflows all read/write. Save it as a repository secret under exactly that name. The built-in `GITHUB_TOKEN` cannot do the factory's job: by default it may not open a pull request, and a label it applies starts no workflow, so the chain from implement to review would break.
2. **`CLAUDE_CODE_OAUTH_TOKEN`**: run `claude setup-token`, copy the token without stray newlines, and save it as a repository secret.
3. **Labels**: no workflow can create the label that starts it, so create them once with `scripts/create-github-labels -R <owner/repo>`, which creates or updates every label the project uses and is safe to rerun.

   `agent:implement` serves both implement workflows: on an issue it builds the ticket, on a pull request it works through the feedback. A workflow creates only some of the labels it applies, so run the script before the first run. The script never deletes a label.
4. **The switch for merging small, safe pull requests into `main`**: the repository variable `FACTORY_MERGES_SMALL_SAFE_PRS`. Merging is on unless you turn it off: not set, or `true`, is on, and any other value is off. Off, the factory leaves every pull request into `main` ready for you to merge. [Pull requests into a spec's branch](software-factory-merging.md#into-a-specs-branch) merge there either way. Turn it off with `gh variable set FACTORY_MERGES_SMALL_SAFE_PRS --body false -R <owner/repo>`, and on again with `gh variable delete FACTORY_MERGES_SMALL_SAFE_PRS -R <owner/repo>`.
5. **Who can start it**: only people with triage access or above can label. In the repository settings, limit issue and pull request creation to collaborators, so strangers cannot feed the agents.

Each workflow's header comment explains its triggers, where the tokens go and why. Before it commits, the agent runs `./mvnw clean verify` through `.github/actions/prepare-build`, the same setup `ci.yml` uses, and its commits go through `scripts/git-hooks/pre-commit`.
