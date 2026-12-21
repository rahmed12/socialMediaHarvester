# The software factory

Six GitHub Actions workflows that run Claude Code unattended (AFK) on this repository, each in its own throwaway runner. A label starts each one. Ported from the AI Hero cohort's `cohort-005-project` for this Maven build.

| Workflow | Started by | What it does |
| --- | --- | --- |
| `agent-explore.yml` | `agent:explore` on one or more issues | Explores every open `agent:explore` issue as one batch, read-only: verifies each claim against the code and the running app, closes duplicates onto the oldest, and comments findings, blast radius and open questions. An easy call goes on to `agent:implement` by itself; the rest get `needs-a-human`, for you to settle and then label `agent:implement` yourself. |
| `agent-implement.yml` | `agent:implement` on an issue | Builds the ticket on `agent/issue-<n>-<run id>`, opens a **draft** pull request and labels it `agent:review`. |
| `agent-implement-pr.yml` | `agent:implement` on a pull request | Works through the PR's unresolved review threads, review summaries and comments from people with write access: fixes what is right as commits on the PR's branch, replies in each thread, and posts a summary. Does not start on a PR with merge conflicts. |
| `agent-update-branch.yml` | `agent:update-branch` on a pull request | Merges the base into the PR's branch. A clean merge is pushed as is; on conflicts an agent resolves them, runs `./mvnw clean verify`, and reports how it resolved each. Same-repository PRs only. |
| `agent-review.yml` | `agent:review` on a pull request | Reviews from a cold checkout (diff, standards, the ticket the PR closes), fixes what it can as commits, leaves the rest as inline comments, posts a verdict and marks the PR ready. |
| `agent-implement-spec.yml` | `agent:implement-spec` on a spec issue, a 15-minute cron, or the Run button | Decomposes the spec into `spec:<n>` tickets, then builds them one at a time, labelling each PR `agent:review` and dispatching itself for the next. |

The agents are Sandcastle scripts in `.sandcastle/agent-workflows/`, each with its prompt next to it. `.sandcastle/` has its own `package.json`; the app's build stays Maven. To change the model or bill the API instead of a subscription, edit `.sandcastle/agent-workflows/shared/common.ts`. The agent's Bash inherits the job's environment, `$GITHUB_ENV` included: `noSandbox()` passes it through (@ai-hero/sandcastle 0.20).

## Setting it up

A workflow started by an issue label runs from the default branch, so it does nothing until it is on `main`. One started by a pull request label runs that pull request's own copy.

1. **`FACTORY_PAT`**: a fine-grained personal access token on this repository only, with Actions, Issues, Pull requests, Contents and Workflows all read/write. Save it as a repository secret under exactly that name. The built-in `GITHUB_TOKEN` cannot do the factory's job: by default it may not open a pull request, and a label it applies starts no workflow, so the chain from implement to review would break.
2. **`CLAUDE_CODE_OAUTH_TOKEN`**: run `claude setup-token`, copy the token without stray newlines, and save it as a repository secret.
3. **Labels**: no workflow can create the label that starts it, so create them once with `scripts/create-github-labels -R <owner/repo>`, which creates or updates every label the project uses and is safe to rerun.

   `agent:implement` serves both implement workflows: on an issue it builds the ticket, on a pull request it works through the feedback. A workflow also creates any label it applies that is missing, and the per-spec `spec:<n>` labels come only from `agent-implement-spec.yml`.
4. **Who can start it**: only people with triage access or above can label. In the repository settings, limit issue and pull request creation to collaborators, so strangers cannot feed the agents.

Each workflow's header comment explains its triggers, where the tokens go and why. Before it commits, the agent runs `./mvnw clean verify` through `.github/actions/prepare-build`, the same setup `ci.yml` uses, and its commits go through `scripts/git-hooks/pre-commit`.
