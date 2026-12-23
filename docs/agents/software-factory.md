# The software factory

Six GitHub Actions workflows that run Claude Code unattended (AFK) on this repository, each in its own throwaway runner. A label starts each one. Ported from the AI Hero cohort's `cohort-005-project` for this Maven build.

| Workflow | Started by | What it does |
| --- | --- | --- |
| `agent-explore.yml` | `agent:explore` on one or more issues | Explores every open `agent:explore` issue as one batch, read-only: verifies each claim against the code and the running app, closes duplicates onto the oldest, and comments findings, blast radius and the assumptions it made. With no [stop reason](#stop-reasons), the ticket goes on to `agent:implement` by itself; a stop gets `needs-a-human`, for you to answer and then label `agent:implement` yourself. A failed run gets `needs-a-human` too, with a comment saying why. |
| `agent-implement.yml` | `agent:implement` on an issue | Builds the ticket on `agent/issue-<n>-<run id>`, opens a **draft** pull request and labels it `agent:review`. |
| `agent-implement-pr.yml` | `agent:implement` on a pull request | Works through the PR's unresolved review threads, review summaries and comments from people with write access: fixes what is right as commits on the PR's branch, replies in each thread, and posts a summary. Does not start on a PR with merge conflicts. |
| `agent-update-branch.yml` | `agent:update-branch` on a pull request | Merges the base into the PR's branch. A clean merge is pushed as is; on conflicts an agent resolves them, runs `./mvnw clean verify`, and reports how it resolved each. Same-repository PRs only. |
| `agent-review.yml` | `agent:review` on a pull request | Reviews from a cold checkout (diff, standards, the ticket the PR closes and its comments from people with write access), fixes what it can as commits, settles gaps in the spec as assumptions, leaves the rest as inline comments, posts a verdict and marks the PR ready. |
| `agent-implement-spec.yml` | `agent:implement-spec` on a spec issue, a 15-minute cron, or the Run button | Builds the spec's tickets, its native sub-issues, one at a time on one branch, `agent/spec-<n>`, so each ticket starts from the commits of the ones before it. The next ticket is the first open sub-issue, in sub-issue order, with no open "blocked by" issue, inside the spec or not. It is built with `agent-implement.yml`'s prompt and the spec as context, closed once its commits are on the branch, and the workflow dispatches itself for the next. No pull request opens per ticket. A failed ticket stays open with `agent:blocked` and is skipped until you take the label off. A spec with no sub-issues gets its tickets first: an agent writes them by the `to-tickets` skill's rules, making the most reasonable reading instead of asking, and the workflow creates them as `/to-tickets` would (sub-issues, native "blocked by" links, `points:<N>`, `ready-for-agent`), comments its assumptions on the spec, and starts building. `agent:creating-tickets` is on the spec until every ticket and link exists, and nothing of a spec carrying it is built; a run that fails leaves it on and comments what it created, so you tidy up and take it off to retry. |

A spec is built by the factory or by hand with the local `/implement-spec`, never by both. `/implement-spec` stops on a spec labelled `agent:implement-spec`, saying the factory is building it; otherwise it puts `agent:in-progress` on the spec while it builds and takes it off when it finishes. `agent-implement-spec.yml` leaves a spec carrying `agent:in-progress` alone and says why once, in a comment on the spec. Those two steps in `.agents/skills/implement-spec/SKILL.md` are a local edit to a skill from mattpocock/skills: `npx skills update` overwrites them, so re-apply them after an update, as #165 did with the other local edits.

The agents are Sandcastle scripts in `.sandcastle/agent-workflows/`, each with its prompt next to it. What a workflow does next is decided by `.sandcastle/agent-workflows/decide/`: the workflow collects the facts from GitHub, and the module returns an action and its reason. It makes no GitHub calls and imports only Node's own modules, so a job runs it with plain Node 22 (`node .sandcastle/agent-workflows/decide/cli.ts <question> < facts.json`); `ci.yml`'s factory job type-checks the package and runs its tests (`npm test --prefix .sandcastle`). `.sandcastle/` has its own `package.json`; the app's build stays Maven. To change the model or bill the API instead of a subscription, edit `.sandcastle/agent-workflows/shared/common.ts`. The agent's Bash inherits the job's environment, `$GITHUB_ENV` included: `noSandbox()` passes it through (@ai-hero/sandcastle 0.20).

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
