# The software factory

Six GitHub Actions workflows that run Claude Code unattended (AFK) on this repository, each in its own throwaway runner. A label starts each one. Ported from the AI Hero cohort's `cohort-005-project` for this Maven build.

| Workflow | Started by | What it does |
| --- | --- | --- |
| `agent-explore.yml` | `agent:explore` on one or more issues | Explores every open `agent:explore` issue as one batch, read-only: verifies each claim against the code and the running app, closes duplicates onto the oldest, and comments findings, blast radius and the assumptions it made. With no [stop reason](#stop-reasons), the ticket goes on to `agent:implement` by itself; a stop gets `needs-a-human`, for you to answer and then label `agent:implement` yourself. A failed run gets `needs-a-human` too, with a comment saying why. |
| `agent-implement.yml` | `agent:implement` on an issue | Builds the ticket in an agent job, then a [push job](#the-push-job) pushes the commits to `agent/issue-<n>-<run id>`, opens a **draft** pull request with the agent's body and screenshots, and labels it `agent:review`. Commits that change a workflow or an agent script are refused, and a refused or failed run gets `needs-a-human` with a comment saying why. |
| `agent-implement-pr.yml` | `agent:implement` on a pull request | Works through the PR's unresolved review threads, review summaries and comments from people with write access in an agent job: fixes what is right as commits, and answers the rest. A [push job](#the-push-job) pushes the commits to the PR's branch, replies in each thread and posts the new inline comments, then the summary is posted. Commits that change a workflow or an agent script are refused, and a refused or failed run gets `needs-a-human` with a comment saying why. Does not start on a PR with merge conflicts. |
| `agent-update-branch.yml` | `agent:update-branch` on a pull request | Merges the base into the PR's branch. A clean merge is pushed as is; on conflicts an agent resolves them, runs `./mvnw clean verify`, and reports how it resolved each. Same-repository PRs only. |
| `agent-review.yml` | `agent:review` on a pull request | Reviews from a cold checkout (diff, standards, the ticket the PR closes and its comments from people with write access; for a spec's PR, the spec and each of its tickets), fixes what it can as commits, settles gaps in the spec as assumptions, leaves the rest as inline comments, then a [push job](#the-push-job) pushes the fixes, posts the verdict and the inline comments, and marks the PR ready. Fixes that change a workflow or an agent script are refused, and a refused or failed run, or fixes that went to a fallback branch because the PR's branch moved, gets `needs-a-human` with a comment saying why. |
| `agent-implement-spec.yml` | `agent:implement-spec` on a spec issue, or a 15-minute cron and the Run button, which look at every open spec with that label, so a spec whose chain was lost carries on from its branch | Builds the spec's tickets, its native sub-issues, one at a time on one branch, `agent/spec-<n>`, closing each once its commits are there; a spec with no sub-issues first gets its tickets written by the `to-tickets` skill's rules. When every ticket is closed, it opens one draft pull request to `main` that closes the spec, labelled `agent:review`. Wherever it stops, a comment on the ticket or the spec says why and what to do; a ticket it cannot build stays open with `needs-a-human`. |

Steps 1 and 9 of `.agents/skills/implement-spec/SKILL.md`, which keep the factory and the local `/implement-spec` from building one spec at once, are a local edit to a skill from mattpocock/skills: `npx skills update` overwrites them, so re-apply them after an update, as #165 did with the other local edits.

The agents are Sandcastle scripts in `.sandcastle/agent-workflows/`, each with its prompt next to it. What a workflow does next is decided by `.sandcastle/agent-workflows/decide/`: the workflow collects the facts from GitHub, and the module returns an action and its reason. `.sandcastle/` has its own `package.json`; the app's build stays Maven. To change the model or bill the API instead of a subscription, edit `.sandcastle/agent-workflows/shared/common.ts`. The agent's Bash inherits the job's environment, `$GITHUB_ENV` included: `noSandbox()` passes it through (@ai-hero/sandcastle 0.20).

## The push job

In `agent-implement.yml` the agent's commits reach GitHub only through a second job on a fresh runner, the way explore's plan reaches the issues only through its apply job. The agent's job uses `FACTORY_PAT` only before the agent starts, to move the labels and read the ticket. After the agent, `.github/actions/hand-over-commits` uploads its commits as a git bundle, with the result files (the pull request body, the screenshots), as one artifact. The push job checks out the default branch's `.github/actions/push-agent-commits` and the decision module, never the agent's commits: it fetches them into a repository of their own as data, with hooks off, and they must start from the commit the run started from. The module's `push` question (`decide/push.ts`) takes every file the commits change and refuses any under `.github/` or `.sandcastle/`, the workflows and the factory's agent scripts, which every agent prompt already says to leave alone. A refused push pushes nothing, names the files on the ticket and adds `needs-a-human`. Otherwise the commits are pushed, never forced; a rejected push fails the run, or goes to a fallback branch for a caller that names one.

`agent-review.yml` pushes the same way, with the verdict, the inline comments and the screenshots as its result files and `<pr branch>-<run id>` as its fallback branch, opened as a draft pull request. A refused review names the files on the pull request, still posts its verdict, with the inline comments in it as text, and leaves the pull request a draft.

`agent-implement-pr.yml` pushes the same way onto the pull request's branch, from the head the run started at. A branch that moved during the run gets the commits on `<branch>-<run id>` instead, the pull request gets `needs-a-human`, and the comment says where they are; the thread replies are still posted, the inline comments are not, since their commit is not on the pull request. A refused push posts neither, as both speak of commits that were not pushed.

## Stop reasons

Explore and review read this section; it is written here once. When a ticket or spec leaves something open, they take the smallest fix that meets its goal (AGENTS.md, "Choosing a fix") themselves, and list it under **Assumptions** in their comment or verdict, where you can correct it: one line each, the choice, the option taken and why it is the smallest. An option that cannot be undone is a one-way door, below. They stop for a person only for one of these reasons:

1. **A one-way door**: a choice that is expensive to undo once it ships, such as a Flyway migration, a URL or API that clients outside this repository rely on, or data written in a new format.
2. **A contradiction in the ticket or spec**: two parts of it ask for different things.
3. **A security or data-loss decision**: who may see or change what, a secret, or deleting or overwriting data.
4. **Something outside the repository**: an account, a token, a third party, or information only the reporter has.

A stop names its reason by its name above, what it is about, and the option the agent would take, so you can answer it in one line. Anything else is an assumption, and a ticket or spec with no stop reason in it is a normal result, however many assumptions it carries and whatever its size. Every stop ends at the `needs-a-human` label.

## Setting it up

A workflow started by an issue label runs from the default branch, so it does nothing until it is on `main`. One started by a pull request label runs that pull request's own copy.

1. **`FACTORY_PAT`**: a fine-grained personal access token on this repository only, with Actions, Issues, Pull requests, Contents and Workflows all read/write. Save it as a repository secret under exactly that name. The built-in `GITHUB_TOKEN` cannot do the factory's job: by default it may not open a pull request, and a label it applies starts no workflow, so the chain from implement to review would break.
2. **`CLAUDE_CODE_OAUTH_TOKEN`**: run `claude setup-token`, copy the token without stray newlines, and save it as a repository secret.
3. **Labels**: no workflow can create the label that starts it, so create them once with `scripts/create-github-labels -R <owner/repo>`, which creates or updates every label the project uses and is safe to rerun.

   `agent:implement` serves both implement workflows: on an issue it builds the ticket, on a pull request it works through the feedback. A workflow creates only some of the labels it applies, so run the script before the first run.
4. **Who can start it**: only people with triage access or above can label. In the repository settings, limit issue and pull request creation to collaborators, so strangers cannot feed the agents.

Each workflow's header comment explains its triggers, where the tokens go and why. Before it commits, the agent runs `./mvnw clean verify` through `.github/actions/prepare-build`, the same setup `ci.yml` uses, and its commits go through `scripts/git-hooks/pre-commit`.
