# The software factory

Six GitHub Actions workflows that run Claude Code unattended (AFK) on this repository, each in its own throwaway runner. A label starts each one. Ported from the AI Hero cohort's `cohort-005-project` for this Maven build.

| Workflow | Started by | What it does |
| --- | --- | --- |
| `agent-explore.yml` | `agent:explore` on an issue | Explores every open `agent:explore` issue as one batch, read-only. Posts findings on each issue and closes duplicates onto the oldest. Then stops: you label `agent:implement` yourself. |
| `agent-implement.yml` | `agent:implement` on an issue | Builds the ticket on `agent/issue-<n>-<run id>` and opens a **draft** pull request. |
| `agent-implement-pr.yml` | `agent:implement` on a pull request | Works through the PR's unresolved review threads, review summaries and comments from people with write access: fixes what is right as commits on the PR's branch, replies in each thread, and posts a summary. Does not start on a PR with merge conflicts. |
| `agent-update-branch.yml` | `agent:update-branch` on a pull request | Merges the base into the PR's branch. A clean merge is pushed as is; on conflicts an agent resolves them, runs `./mvnw clean verify`, and reports how it resolved each. Same-repository PRs only. |
| `agent-review.yml` | `agent:review` on a pull request | Reviews from a cold checkout (diff, standards, the ticket the PR closes), fixes what it can as commits, leaves the rest as inline comments, posts a verdict and marks the PR ready. |
| `agent-implement-spec.yml` | `agent:implement-spec` on a spec issue, a 15-minute cron, or the Run button | Decomposes the spec into `spec:<n>` tickets, then builds them one at a time, labelling each PR `agent:review` and dispatching itself for the next. |

The agents are Sandcastle scripts in `.sandcastle/agent-workflows/`, each with its prompt next to it. `.sandcastle/` has its own `package.json`; the app's build stays Maven. To change the model or bill the API instead of a subscription, edit `.sandcastle/agent-workflows/shared/common.ts`.

## Setting it up

Workflows run from the default branch, so they do nothing until they are on `main`.

1. **`FACTORY_PAT`**: a fine-grained personal access token on this repository only, with Actions, Issues, Pull requests, Contents and Workflows all read/write. Save it as a repository secret under exactly that name. The built-in `GITHUB_TOKEN` cannot do the factory's job: by default it may not open a pull request, and a label it applies starts no workflow, so the chain from implement to review would break.
2. **`CLAUDE_CODE_OAUTH_TOKEN`**: run `claude setup-token`, copy the token without stray newlines, and save it as a repository secret.
3. **Labels**: no workflow can create the label that starts it, so create them once:

   ```sh
   gh label create "agent:explore" --color 5319E7 --description "The factory explores this ticket"
   gh label create "agent:implement" --color 5319E7 --description "Hand this issue or pull request to the implementer agent"
   gh label create "agent:review" --color 5319E7 --description "Ask the review workflow to read this pull request"
   gh label create "agent:implement-spec" --color 5319E7 --description "Work this spec through the implement-spec queue"
   gh label create "agent:update-branch" --color 5319E7 --description "Merge the base into this pull request and resolve conflicts"
   ```

   `agent:implement` serves both implement workflows: on an issue it builds the ticket, on a pull request it works through the feedback. The workflows create `agent:in-progress`, `agent:blocked`, `agent:queued` and `spec:<n>` themselves.
4. **Who can start it**: only people with triage access or above can label. In the repository settings, limit issue and pull request creation to collaborators, so strangers cannot feed the agents.

Each workflow's header comment explains its triggers, where the tokens go and why. Before it commits, the agent runs `./mvnw clean verify` through `.github/actions/prepare-build`, the same setup `ci.yml` uses, and its commits go through `scripts/git-hooks/pre-commit`.
