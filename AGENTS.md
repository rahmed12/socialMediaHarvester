# Social Media Harvester

## Build and test

- While working: `./mvnw test -Dtest='<Class>,architecture.*Test' -Dskip.npm` for the classes you changed; the architecture tests check layer boundaries and the coding rules. Leave out `-Dskip.npm` in a new worktree or after `clean`, or page tests fail with 500s. Frontend: in `frontend/`, `PATH=$PWD/node:$PATH npm run check`.
- When a test fails, work out whether the code or the test is wrong before editing. Never weaken an assertion or skip a test just to make it pass.
- To check for deprecations, run `./mvnw` without `-q`, which prints errors only, and read signatures with `javap -v`, since plain `javap` hides `@Deprecated`.
- Subagents: start them with `isolation: "worktree"`, in parallel, each small enough to finish under about 200k tokens (past 250k they lose track). One is done when the checks above pass for what it touched and its work is committed. Once a subagent has reported back, and its commit is merged or it made none, remove its worktree and branch: `git worktree remove <path>; git branch -D <branch>`. An unchanged worktree is removed for you but its branch stays. Without `--force`, git refuses a worktree with uncommitted changes, so the agent's unfinished work survives.
- Main session: done when `scripts/verify-branch` passes and every mutant it prints is accounted for (skill `mutation-testing`). Hand each failure to a subagent with the output and the reports path, merge, rerun.
- Existing PR branch: `git fetch`, then `git worktree add /fastbuild/socialMediaHarvester/<name> -B <branch> origin/<branch>`; `-B` resets the local branch, so first check it has no unpushed commits. Merge a PR with `gh pr merge <n> --squash --delete-branch`, after removing any worktree on its branch.

### Seeing the app run

`SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`, then `curl localhost:8080/actuator/health`. `local` answers every Platform call from the recordings in `src/main/resources/platform-responses/` and sends none, so it needs no Platform key and spends no quota; the YouTube Handle `@NBA` and the Instagram Handle `@nba` have recordings. `meta/permissions-granted.json` is hand-made from the captured `permissions-instagram-granted.json` and `permissions-facebook-granted.json`, since one `me/permissions` route answers both Meta Logins. `SPRING_PROFILES_ACTIVE=dev` calls the real Platforms; both use the `harvester_dev` database. Sign in as the first Admin to check a sign-in or UI change yourself instead of asking the person you're working for, with `HARVESTER_FIRST_ADMIN_EMAIL` and `HARVESTER_FIRST_ADMIN_PASSWORD`. The top bar shows its username, `HARVESTER_FIRST_ADMIN_USERNAME`.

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
| "No recording for GET …" in the log, the call shown as failed | Under `local`, no recording answers that request. Add the recording to `src/main/resources/platform-responses/` and its route to `client.recorded.RecordedRoutes`, or use `dev` to call the real Platform. |

## Agent skills

### Issue tracker

GitHub issues, through `gh`. See `docs/agents/issue-tracker.md`.

### Triage labels

The five default triage labels, each named after its role. See `docs/agents/triage-labels.md`.

### Software factory

Label-driven agent workflows (`agent:implement` on an issue or a PR, `agent:review`, `agent:update-branch`, `agent:implement-spec`) in `.github/workflows/agent-*.yml`, with their agents in `.sandcastle/`. See `docs/agents/software-factory.md`.

### Domain docs

Single-context: `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.
