# The software factory

Six GitHub Actions workflows that run Claude Code unattended (AFK) on this repository, each in its own throwaway runner. A label starts each one. Ported from the AI Hero cohort's `cohort-005-project` for this Maven build.

| Workflow | Started by | What it does |
| --- | --- | --- |
| `agent-explore.yml` | `agent:explore` on one or more issues | Explores every open `agent:explore` issue as one batch, read-only: verifies each claim against the code and the running app, closes duplicates onto the oldest, and comments findings, blast radius and the assumptions it made. With no [stop reason](#stop-reasons), the ticket goes on to `agent:implement` by itself; a stop gets `needs-a-human`, for you to answer and then label `agent:implement` yourself. |
| `agent-implement.yml` | `agent:implement` on an issue | Builds the ticket on `agent/issue-<n>-<run id>`, opens a **draft** pull request and labels it `agent:review`. |
| `agent-implement-pr.yml` | `agent:implement` on a pull request | Works through the PR's unresolved review threads, review summaries and comments from people with write access: fixes what is right as commits on the PR's branch, replies in each thread, and posts a summary. Does not start on a PR with merge conflicts. |
| `agent-update-branch.yml` | `agent:update-branch` on a pull request | Merges the base into the PR's branch. A clean merge is pushed as is; on conflicts an agent resolves them, runs `./mvnw clean verify`, and reports how it resolved each. Same-repository PRs only. |
| `agent-review.yml` | `agent:review` on a pull request | Reviews from a cold checkout (diff, standards, the ticket the PR closes and its comments from people with write access; for a spec's PR, the spec and each of its tickets), fixes what it can as commits, settles gaps in the spec as assumptions, leaves the rest as inline comments, posts a verdict and marks the PR ready. |
| `agent-implement-spec.yml` | `agent:implement-spec` on a spec issue, a 15-minute cron, or the Run button | Builds the spec's tickets, its native sub-issues, one at a time on one branch, `agent/spec-<n>`, closing each once its commits are there; a spec with no sub-issues first gets its tickets written by the `to-tickets` skill's rules. When every ticket is closed, it opens one draft pull request to `main` that closes the spec, labelled `agent:review`. Wherever it stops, a comment on the ticket or the spec says why and what to do; a ticket it cannot build stays open with `needs-a-human`. See [Building a spec](#building-a-spec). |

`agent:in-progress` on an issue or pull request means something is working on it: a factory run or a person's session.

The agents are Sandcastle scripts in `.sandcastle/agent-workflows/`, each with its prompt next to it. `.sandcastle/` has its own `package.json`; the app's build stays Maven. To change the model or bill the API instead of a subscription, edit `.sandcastle/agent-workflows/shared/common.ts`. The agent's Bash inherits the job's environment, `$GITHUB_ENV` included: `noSandbox()` passes it through (@ai-hero/sandcastle 0.20).

## Building a spec

`agent-implement-spec.yml` reads each spec's facts from GitHub, and `.sandcastle/agent-workflows/decide/` answers with the spec's next step and its reason, which the run's page shows for every spec it looked at.

- **Which specs**: the cron, and the Run button with its spec field left blank, look at every open spec labelled `agent:implement-spec`, so a spec whose chain was lost carries on from its branch. A label, the chain, or the button given a number works that one spec.
- **Which ticket**: the first open one in sub-issue order with no open "blocked by" issue. Tickets labelled `ready-for-human` or `needs-a-human` are skipped; take `needs-a-human` off to put a ticket back in line. A ticket you reopen is built again.
- **A lost run**: a ticket whose commits reached the branch but whose run ended before closing it is closed by the next run instead of rebuilt. If it carries `needs-a-human`, it waits for the label to come off, then is closed.
- **Writing the tickets**: `agent:creating-tickets` is on the spec while the factory writes them, and nothing of the spec is built while it is on. A run that fails leaves it on, with a comment saying what was created; tidy up and take the label off.
- **Stops**: a spec with open tickets none of which can be built, more sub-issues than the factory reads, a pull request closed without merging, or every ticket closed and nothing on its branch gets a comment saying why and what to do. It is posted once, and again only when its reason changes.
- **By hand or by the factory, never both**: the local `/implement-spec` stops when the spec carries `agent:implement-spec`, and otherwise puts `agent:in-progress` on the spec. The factory skips a spec carrying that label, and says so on the spec once. Those two steps (1 and 9) of `.agents/skills/implement-spec/SKILL.md` are a local edit to a skill from mattpocock/skills: `npx skills update` overwrites them, so re-apply them after an update, as #165 did with the other local edits.

## Stop reasons

Explore and review read this section. When a ticket or spec leaves something open, they take the smallest fix that meets its goal (AGENTS.md, "Choosing a fix") themselves, and list it under **Assumptions** in their comment or verdict, where you can correct it: one line each, the choice, the option taken and why it is the smallest. An option that cannot be undone is a one-way door, below. They stop for a person only for one of these reasons:

1. **A one-way door**: a choice that is expensive to undo once it ships, such as a Flyway migration, a URL or API that callers outside this repository rely on, or data written in a new format.
2. **A contradiction in the ticket or spec**: two parts of it ask for different things, or the code does not bear out what it claims, such as a bug that does not reproduce.
3. **A security or data-loss decision**: who may see or change what, a secret, or deleting or overwriting data.
4. **Something outside the repository**: an account, a token, a third party, or information only the reporter has.
5. **A file the factory may not change**: the fix is in a file the factory's agents may not edit.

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
