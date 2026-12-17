# Social Media Harvester

## Build and test

- While working: `./mvnw test -Dtest=<Class> -Dskip.npm` for the classes you changed. After deleting or renaming files, use `./mvnw clean test -Dtest=<Class>` (no `-Dskip.npm`: `clean` deletes the built frontend). In a new worktree, the first build also runs without `-Dskip.npm`, or page tests fail with 500s.
- Frontend: in `frontend/`, `PATH=$PWD/node:$PATH npm run check` (type check, lint, tests) with the Node that Maven installs.
- Adding or moving a class: also run `LayerBoundariesTest`.
- Before you report a task done: `./mvnw clean verify`, then `scripts/test-summary`. Subagents too. Outside a subagent's worktree, run it in one on `/fastbuild`: `git worktree add --detach /fastbuild/socialMediaHarvester/<name> <branch>`, then `git worktree remove` it. To commit to an existing PR branch, `git fetch` and then `git worktree add /fastbuild/socialMediaHarvester/<name> -B <branch> origin/<branch>`, so a stale local branch can't hide newer commits; `-B` resets the local branch, so first check it has no unpushed commits. A merge of subagents' commits is the exception: push it and let the pull request's CI build the combination. Build it yourself only when you changed code while merging, such as resolving a conflict.
- When you changed code under `src/main/java`, also run `scripts/mutation-test` before you report the task done, and deal with every `SURVIVED` and `NO_COVERAGE` mutant it prints: tighten a test, or say why the mutant is accepted (skill `mutation-testing`). If every mutant is `NO_COVERAGE`, rerun with `--tests changed`.
- When a test fails, work out whether the code or the test is wrong before editing. Never weaken an assertion or skip a test just to make it pass.
- Start subagents that build or run tests with `isolation: "worktree"`. Once you've merged their commit, remove their worktree and branch in one line, so neither is left behind: `git worktree remove --force <path> && git branch -D <branch>`.
- Merge a pull request with `gh pr merge <n> --squash --delete-branch`: it deletes the branch locally and on GitHub. Remove any worktree on that branch first, or its local branch stays.
- Split a list of work (review findings, several fixes or tickets) into independent tasks small enough that each subagent finishes under about 200k tokens; past 250k they lose track. Run them in parallel, each with `isolation: "worktree"`. Parallel builds are safe because each test JVM gets its own throwaway PostgreSQL; only one build may run per worktree.

### Seeing the app run

`SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`, then `curl localhost:8080/actuator/health`. Sign in as the first Admin to check a sign-in or UI change yourself instead of asking the person you're working for, with `HARVESTER_FIRST_ADMIN_EMAIL` and `HARVESTER_FIRST_ADMIN_PASSWORD`. The top bar shows its username, `HARVESTER_FIRST_ADMIN_USERNAME`.

#### About agent-browser

agent-browser lets you drive a real browser through the app from the terminal: open a page, click, and read the DOM back. Use it to check a change that the build and tests cannot see, and to answer a question about the page yourself rather than asking the person you are working for. See the `run-agent-browser` skill.

## When something breaks

| Symptom | Cause |
| --- | --- |
| `BlockingOperationError` in a test | A blocking call on a reactive thread, usually in main code: move that work to `Schedulers.boundedElastic()`. If the stack shows safe framework or library code, allow-list that one method in `support.BlockHoundAllowList` with a comment saying why. Keep BlockHound enabled. |
| `LayerBoundariesTest` fails | A class sits outside the package of its responsibility, or uses a package the failing rule in `LayerBoundariesTest` forbids. Move the class to the package that matches what it does, or call through the layer in between (controller → service → repository). Renaming it or moving it into `config` only hides the problem. |
| Flyway "checksum mismatch" at startup | An applied `V*__*.sql` was edited, comments included. Restore it and put the change in a new migration. |
| Startup: "Environment variable DB_..._HARVEST_<X> is not set", or PostgreSQL "permission denied for database" | Each profile has its own login, and PostgreSQL lets it open only that profile's database. Ask the person you're working for to set the missing variable; another profile's login will not work, and copying it in is the mistake this separation is there to stop. |
| Frontend change missing from the running app | Maven builds `frontend/` into the jar at `process-resources`; restart through `./mvnw`. |

## Agent skills

### Issue tracker

GitHub issues, through `gh`. See `docs/agents/issue-tracker.md`.

### Triage labels

The five default triage labels, each named after its role. See `docs/agents/triage-labels.md`.

### Software factory

Label-driven agent workflows (`agent:implement` on an issue or a PR, `agent:review`, `agent:update-branch`, `agent:implement-spec`) in `.github/workflows/agent-*.yml`, with their agents in `.sandcastle/`. See `docs/agents/software-factory.md`.

### Domain docs

Single-context: `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.
