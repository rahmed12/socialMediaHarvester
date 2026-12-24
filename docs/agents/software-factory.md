# The software factory

Six GitHub Actions workflows that run Claude Code unattended (AFK) on this repository, each in its own throwaway runner. A label starts each one. Ported from the AI Hero cohort's `cohort-005-project` for this Maven build.

| Workflow | Started by | What it does |
| --- | --- | --- |
| `agent-explore.yml` | `agent:explore` on one or more issues | Explores every open `agent:explore` issue as one batch, read-only: verifies each claim against the code and the running app, closes duplicates onto the oldest, and comments findings, blast radius and the assumptions it made. With no [stop reason](#stop-reasons), the ticket goes on to `agent:implement` by itself; a stop gets `needs-a-human`, for you to answer and then label `agent:implement` yourself. |
| `agent-implement.yml` | `agent:implement` on an issue | Builds the ticket in an agent job, then a [push job](#the-push-job) pushes the commits to `agent/issue-<n>-<run id>`, opens a **draft** pull request with the agent's body and screenshots, and labels it `agent:review`. |
| `agent-implement-pr.yml` | `agent:implement` on a pull request | Works through the PR's unresolved review threads, review summaries and comments from people with write access in an agent job: fixes what is right as commits, and answers the rest. A [push job](#the-push-job) pushes the commits to the PR's branch, replies in each thread and posts the new inline comments, then the summary is posted. Does not start on a PR with merge conflicts. |
| `agent-update-branch.yml` | `agent:update-branch` on a pull request | Merges the base into the PR's branch, and a [push job](#the-push-job) pushes the merge. A clean merge needs no agent; on conflicts an agent resolves them, runs `./mvnw clean verify`, and reports how it resolved each. Same-repository PRs only. |
| `agent-review.yml` | `agent:review` on a pull request | Reviews from a cold checkout (diff, standards, the ticket the PR closes and its comments from people with write access; for a spec's PR, the spec and each of its tickets), fixes what it can as commits, settles gaps in the spec as assumptions, leaves the rest as inline comments, then a [push job](#the-push-job) pushes the fixes, posts the verdict and the inline comments, and marks the PR ready. Fixes that went to a fallback branch because the PR's branch moved get `needs-a-human` too, for you to keep one of the two pull requests. |
| `agent-implement-spec.yml` | `agent:implement-spec` on a spec issue, a 15-minute cron, or the Run button | Builds the spec's tickets, its native sub-issues, one at a time on one branch, `agent/spec-<n>`: an agent job builds each, and a [push job](#the-push-job) pushes its commits and closes it. A spec with no sub-issues first gets its tickets written by the `to-tickets` skill's rules, in an agent job, and created by a job that checks them first. When every ticket is closed, it opens one draft pull request to `main` that closes the spec, labelled `agent:review`. Wherever it stops, a comment on the ticket or the spec says why and what to do; a ticket it cannot build, or whose push is refused, stays open with `needs-a-human`. See [Building a spec](#building-a-spec). |

`agent:in-progress` on an issue or pull request means something is working on it: a factory run or a person's session.

The agents are Sandcastle scripts in `.sandcastle/agent-workflows/`, each with its prompt next to it. `.sandcastle/` has its own `package.json`; the app's build stays Maven. To change the model or bill the API instead of a subscription, edit `.sandcastle/agent-workflows/shared/common.ts`. The agent's Bash inherits the job's environment, `$GITHUB_ENV` included: `noSandbox()` passes it through (@ai-hero/sandcastle 0.20).

## Building a spec

`agent-implement-spec.yml` reads each spec's facts from GitHub, and `.sandcastle/agent-workflows/decide/` answers with the spec's next step and its reason, which the run's page shows for every spec it looked at.

- **Which specs**: the cron, and the Run button with its spec field left blank, look at every open spec labelled `agent:implement-spec`, so a spec whose chain was lost carries on from its branch. A label, the chain, or the button given a number works that one spec.
- **Which ticket**: the first open one in sub-issue order with no open "blocked by" issue. Tickets labelled `ready-for-human` or `needs-a-human` are skipped; take `needs-a-human` off to put a ticket back in line. A ticket you reopen is built again.
- **A lost run**: a ticket whose commits reached the branch but whose run ended before closing it is closed by the next run instead of rebuilt. If it carries `needs-a-human`, it waits for the label to come off, then is closed.
- **Failures**: a failed or cancelled job ends at `needs-a-human` and a comment saying which step stopped, on the ticket it was building, or else on the spec. A spec's is posted once: a spec that carries the label already gets no second one.
- **Writing the tickets**: `agent:creating-tickets` is on the spec while the factory writes them, and nothing of the spec is built while it is on. A run that fails leaves it on, with a comment saying what was created; tidy up and take the label off.
- **Stops**: a spec with open tickets none of which can be built, more sub-issues than the factory reads, a pull request closed without merging, or every ticket closed and nothing on its branch gets a comment saying why and what to do. It is posted once, and again only when its reason changes.
- **By hand or by the factory, never both**: the local `/implement-spec` stops when the spec carries `agent:implement-spec`, and otherwise puts `agent:in-progress` on the spec. The factory skips a spec carrying that label, and says so on the spec once. Those two steps (1 and 9) of `.agents/skills/implement-spec/SKILL.md` are a local edit to a skill from mattpocock/skills: `npx skills update` overwrites them, so re-apply them after an update, as #165 did with the other local edits.

## The push job

No job that runs an agent references `FACTORY_PAT`, and its `GITHUB_TOKEN` may only read: the agent's job holds the Claude credential and nothing that writes to GitHub. A claim job before it (`claim`, and in implement-spec `claim-spec` and `claim-ticket`) moves the labels, reads what the agent works from (the ticket, the spec, the pull request's feedback, or explore's batch), and hands those files to the agent's job as the `agent-input` artifact. It renders an issue with `.github/actions/render-issue`, never a pull request's copy of it. The finish job, which checks nothing out and runs no code from the repository or an agent, holds the PAT on the job; a failed or cancelled claim gets `needs-a-human` and its comment there, like any other stop. `.sandcastle/agent-workflows/agent-jobs.test.ts`, run by CI's Factory package job, fails when an agent job references the PAT or may write.

In every workflow whose agent commits (implement, implement-pr, update-branch, review, and implement-spec's builds), the commits reach GitHub only through a second job on a fresh runner, the way explore's plan reaches the issues only through its apply job. After the agent, `.github/actions/hand-over-commits` uploads its commits as a git bundle, with the run's result files (a pull request body, a verdict, the screenshots), as one artifact. The push job checks out the default branch's `.github/actions/push-agent-commits` and the decision module, never the agent's commits: it fetches them as data, with hooks off, into a new empty repository whose git reads no config but its own, and they must start from the commit the run started from, which it takes from the event, never from the agent's job. The module's `push` question (`decide/push.ts`) refuses three things: commits that change a file only a person changes, one of the folders and names in `PATHS_AND_NAMES_ONLY_A_PERSON_CHANGES`, which steer later agents or run in later jobs and which the agent prompts point to; a `Factory-Built` trailer on any commit but implement-spec's own marker; and a hand-over with a result file its caller does not name. A refused push pushes nothing and fails the push job. Otherwise the commits are pushed, never forced; a rejected push fails the run, or goes to a fallback branch for a caller that names one. Only then do the result files the caller names land in `/tmp`. What the agent's job hands over, and the push's reason, reach `gh` as files or through `env:`, never pasted into a script. A refused or failed run gets `needs-a-human` and a comment saying why, which names any refused files.

A caller that merged a branch in names it, as update-branch does its base: that branch's commits are not the agent's and are left out, and the merge counts only where it differs from git's own merge of the two sides, so the files of a conflict the agent resolved. A clean merge is always pushed, workflow changes from the base included.

`agent-review.yml` and `agent-implement-pr.yml` start on `pull_request`, so their claim and push jobs run the pull request's own copy of the workflow; only the renderer, the push action and the decision module are the default branch's. That copy is still no agent's code: a push that changes `.github/` is refused, so the branch's `.github/` differs from the default branch's only by commits a person made, on the branch or on the default branch since it was cut. The exception is a branch that has not merged the default branch since the push job came in: its agents pushed unchecked, and its workflows still push from the agent's job. Label it `agent:update-branch` first, which merges the default branch's workflows in.

Each workflow's header says what differs for it: where the commits go, its fallback branch if it has one, and what it still posts after a refusal.

## Stop reasons

Explore and review read this section. When a ticket or spec leaves something open, they take the smallest fix that meets its goal (AGENTS.md, "Choosing a fix") themselves, and list it under **Assumptions** in their comment or verdict, where you can correct it: one line each, the choice, the option taken and why it is the smallest. An option that cannot be undone is a one-way door, below. They stop for a person only for one of these reasons:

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

   `agent:implement` serves both implement workflows: on an issue it builds the ticket, on a pull request it works through the feedback. A workflow creates only some of the labels it applies, so run the script before the first run.
4. **Who can start it**: only people with triage access or above can label. In the repository settings, limit issue and pull request creation to collaborators, so strangers cannot feed the agents.

Each workflow's header comment explains its triggers, where the tokens go and why. Before it commits, the agent runs `./mvnw clean verify` through `.github/actions/prepare-build`, the same setup `ci.yml` uses, and its commits go through `scripts/git-hooks/pre-commit`.
