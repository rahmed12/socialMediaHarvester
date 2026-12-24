# Social Media Harvester

Collects posts and engagement data from social media Platforms for tracked Handles. Terms: [GLOSSARY.md](GLOSSARY.md). Decisions: [docs/adr/](docs/adr/).

## Run

Choose a profile with `SPRING_PROFILES_ACTIVE`. There is no default: without one, startup stops and says so.

| Profile | Database | Login variables |
| --- | --- | --- |
| `local` | `harvester_dev`, application logging at DEBUG; Platform calls answered from recorded responses | `DB_USER_HARVEST_DEV`, `DB_PASSWORD_HARVEST_DEV` |
| `dev` | `harvester_dev`; calls the real Platforms | `DB_USER_HARVEST_DEV`, `DB_PASSWORD_HARVEST_DEV` |
| `prod` | `harvester_prod` | `DB_USER_HARVEST_PROD`, `DB_PASSWORD_HARVEST_PROD` |
| `test` | `harvester_test` on each test JVM's own throwaway PostgreSQL, used by the tests only (`@ActiveProfiles("test")`) | `DB_USER_HARVEST_TEST`, `DB_PASSWORD_HARVEST_TEST` |

`local` sends no Platform call: each is answered from its recording in `src/main/resources/platform-responses/` (the routing table is `client.recorded.RecordedRoutes`), and one with no recording fails as "No recording for GET …". Every recorded date-time is moved by one offset so the newest is a day old, so "Run now" on the YouTube Handle `@NBA` with the default Tracking Window collects the recorded Posts. It needs no Platform key, since `application-local.yml` gives each one a placeholder. An environment variable still outranks that file, so a real key set as one (such as `HARVESTER_PLATFORMS_YOUTUBE_APIKEY`) is read, but it goes nowhere: nothing is sent. "Connect" on a Connect Link opens the app's own stand-in consent page, which approves at once with a recorded code, so a YouTube or Instagram Platform Login finishes from recordings too. To call the real Platforms on the same `harvester_dev` database, use `SPRING_PROFILES_ACTIVE=dev` with the keys below. `local` and `prod` together refuse to start, like any two profiles.

Each profile file (`application-<profile>.yml`) names its database host, port and name, and the variables holding its login. In PostgreSQL each login may connect only to its own database (`REVOKE CONNECT ... FROM PUBLIC`), so a profile paired with the wrong login or database fails at sign-in.

Environment variables:

| Variable | Required | Purpose |
| --- | --- | --- |
| The active profile's login variables (above) | always | Database login for both R2DBC and Flyway; startup names a missing one |
| `HARVESTER_FIRST_ADMIN_EMAIL`, `HARVESTER_FIRST_ADMIN_USERNAME`, `HARVESTER_FIRST_ADMIN_PASSWORD` | when the database has no user accounts | The first Admin, created at startup; the username is 1 to 30 letters, digits, ".", "-" or "_" |
| `PLATFORM_SEC_YT_API_KEY` | to add or collect YouTube Handles | YouTube Data API key, the System Credential for Public Data; held as a `Secret` and never logged. Until it is set, adding or running a YouTube Handle fails as a System Credential failure naming it |
| `PLATFORM_SEC_HARVESTER_TOKEN_ENCRYPTION_KEY` | once an owner grants an Authorization | AES-GCM key owner tokens are stored with: 32 random bytes, base64 (`openssl rand -base64 32`). A supplied key of the wrong size stops startup. Losing it means every Authorization must be granted again; keep it in the password manager |
| `PLATFORM_SEC_YT_CLIENT_SECRET` | to Connect YouTube | Google OAuth client secret for YouTube's Platform Login; held as a `Secret` and never logged |
| `GOOGLE_OAUTH_CLIENT_ID` | no (the project's own client, in `platforms/youtube.yml`) | Google OAuth client id (Web application) for YouTube's Platform Login; not a secret. Register `<HARVESTER_PUBLIC_URL>/connect/callback/youtube` as an authorized redirect URI of that client |
| `PLATFORM_SEC_INSTA_SYSTEM_USER_TOKEN` | to add or collect Instagram Handles (no, if `PLATFORM_SEC_FB_SYSTEM_USER_TOKEN` is set) | Instagram's System Credential: Instagram's own Meta System User token (held as a `Secret` and never logged), used only for Public Data; Instagram Private Data comes only through Connect Instagram (ADR 0004). Business Discovery falls back to Facebook's token when Instagram's own is unset or Meta rejects it. It runs through our own Instagram professional account, the one linked to a Page the System User can see, found once per app start; give the System User access to only one Instagram-linked Page in Meta Business Settings. Until a token is set, adding or running an Instagram Handle fails as a System Credential failure naming the variables |
| `PLATFORM_SEC_FB_SYSTEM_USER_TOKEN` | to add or collect Facebook Handles | Facebook's System Credential, the Meta System User token that lists our own Pages; Instagram falls back to it without its own. Held as a `Secret` and never logged |
| `PLATFORM_SEC_FB_APP_SECRET` | to connect Instagram or Facebook accounts | The Meta app secret; when set, every Graph API call carries Meta's `appsecret_proof`, and Connect Instagram and Connect Facebook send it, in the request body, to turn the owner's code into a token. Held as a `Secret` and never logged |
| `META_APP_ID` | to connect Instagram or Facebook accounts | The Meta app id for Connect Instagram and Connect Facebook (Facebook Login for Business); not a secret. Register `<HARVESTER_PUBLIC_URL>/connect/callback/instagram` and `<HARVESTER_PUBLIC_URL>/connect/callback/facebook` as valid OAuth redirect URIs of the app. Until it and the app secret are set, connecting fails naming them |
| `META_INSTA_CONFIG_ID` | no | A Facebook Login for Business configuration for Connect Instagram, which then decides the permissions asked for; without it they are asked for by name. Either way the owner must grant `instagram_basic`, `instagram_manage_insights`, `pages_show_list` and `pages_read_engagement` |
| `FACEBOOK_LOGIN_CONFIG_ID` | no | The same for Connect Facebook. Either way the owner must grant `pages_show_list`, `pages_read_engagement` and `read_insights`; each picked Page's Authorization holds its Page token, and its Posts' lifetime Insights (views, reach) become Private Metric Snapshots |
| `META_FLB_CONFIG_ID` | no | The Facebook Login for Business configuration Connect Instagram and Connect Facebook fall back to when `META_INSTA_CONFIG_ID` or `FACEBOOK_LOGIN_CONFIG_ID` is unset. One configuration serves both Platforms only if it includes `instagram_basic`, `instagram_manage_insights`, `pages_show_list`, `pages_read_engagement` and `read_insights` |
| `HARVESTER_PUBLIC_URL` | no (`http://localhost:<PORT>`) | The app's address as account owners reach it; Connect YouTube sends them back to it |
| `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | to email Admins | The SMTP server that emails every Admin about a failed or missed daily purge. Without a host the alert is still raised on the Alerts page, and the email is tried again at each check. The password is masked in Actuator |
| `HARVESTER_MAIL_FROM` | no (`harvester@localhost`) | The sender of those emails |
| `PORT` | no (8080) | HTTP port |
| `HARVESTER_FIRST_ADMIN_STARTUP_TIMEOUT_MINUTES` | no (`1`) | How long startup waits for the first Admin to be saved |
| `APP_LOG_LEVEL` | no (INFO; DEBUG in `local`) | Log level of the application's own code. Any other logger's level is set with `LOGGING_LEVEL_<LOGGER>` (for example `LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY=DEBUG`); log levels can't be changed over HTTP, since Actuator's `loggers` endpoint is not exposed |

```sh
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

### Docker image

The `Dockerfile` builds one image: a JDK stage runs the Maven build (frontend included), and a JRE stage runs the jar, which serves the frontend and the API. PostgreSQL stays outside the container. The image holds no secret: the profile, the profile's login variables and the first-Admin settings are passed at `docker run`.

```sh
docker build -t social-media-harvester .
docker run -p 8080:8080 --add-host=host.docker.internal:host-gateway \
  -e SPRING_PROFILES_ACTIVE=prod -e DB_USER_HARVEST_PROD -e DB_PASSWORD_HARVEST_PROD \
  -e HARVESTER_FIRST_ADMIN_EMAIL -e HARVESTER_FIRST_ADMIN_USERNAME -e HARVESTER_FIRST_ADMIN_PASSWORD \
  -e PLATFORM_SEC_YT_API_KEY \
  -e PLATFORM_SEC_HARVESTER_TOKEN_ENCRYPTION_KEY -e PLATFORM_SEC_YT_CLIENT_SECRET \
  -e HARVESTER_PUBLIC_URL -e PLATFORM_SEC_INSTA_SYSTEM_USER_TOKEN \
  -e PLATFORM_SEC_FB_SYSTEM_USER_TOKEN \
  -e PLATFORM_SEC_FB_APP_SECRET -e META_APP_ID -e META_INSTA_CONFIG_ID -e FACEBOOK_LOGIN_CONFIG_ID -e META_FLB_CONFIG_ID -e SPRING_MAIL_HOST -e SPRING_MAIL_PORT -e SPRING_MAIL_USERNAME \
  -e SPRING_MAIL_PASSWORD -e HARVESTER_MAIL_FROM \
  social-media-harvester
```

`-e NAME` with no value copies the variable from your shell, so values stay off the command line. The profiles reach PostgreSQL at `host.docker.internal:35432`; `--add-host` makes that name work on Linux. To reach a server elsewhere, set `HARVESTER_DB_HOST` / `HARVESTER_DB_PORT`. The image's `HEALTHCHECK` calls `/actuator/health`, which needs no sign-in. The dev container has no Docker, so build and run the image wherever Docker is available.

Tests: `./mvnw clean test` (runs the frontend tests too; needs `DB_USER_HARVEST_TEST` / `DB_PASSWORD_HARVEST_TEST`). Each test JVM starts its own throwaway PostgreSQL 17 before its first test (`support.ThrowawayPostgres`, ADR 0013): a copy of a template made once by `initdb`, on `127.0.0.1` and a free port, with crash safety off, holding an empty `harvester_test` owned by the test login, which signs in with its password. It is stopped and deleted when the JVM exits, and a JVM that was killed leaves a folder the next one cleans up. So the tests never touch the Windows server, and test JVMs and parallel builds never share a server. The servers live in `$TMPDIR/harvester-test-postgres` (override with `-Dharvester.test-postgres.folder=`); the binaries are read from `/usr/lib/postgresql/17/bin` (`-Dharvester.test-postgres.bin=`). The test JVMs run in UTC. Without them every test fails at once with the commands to install them. Surefire runs `forkCount` test JVMs at once (default 2, `-DforkCount=4` for more).

Browser smoke tests per role:

```sh
./mvnw verify -Psmoke
```

This builds the jar, installs Playwright and Chromium in `smoke/`, starts the jar in the `test` profile against its own schema in `harvester_test` on the test JVM's own server (same login variables as the tests) with the Platform APIs stubbed, collects one YouTube Handle from the recorded responses, and adds a Viewer and an Operator. Playwright then signs in as each role and checks the sidebar, the actions shown, a refused page ("Not available to your role") and a Post's side panel, whose Raw Payload only the Admin sees. The unit and frontend tests do not run in this profile. Output: `target/smoke/playwright.log` and the app's own `target/smoke/app.log`. A new screen or role-gated action gets a row in `smoke/tests/roles.js`. Chromium needs system libraries once per machine: `smoke/node_modules/.bin/playwright install-deps chromium` (as root, after the first run has installed Playwright).

## Before letting an agent work on this project

Manual setup only a person can do. To go through it step by step, ask Claude Code to run the `/wizard` skill on this section. Written for this environment: Windows host, VS Code dev container, PostgreSQL on the host. Never paste a password or secret into a chat; put values in the env files yourself.

Container-wide pieces (the `/fastbuild` volume, worktree hooks, seccomp) are explained in `myProjects/devcontainer-config/README.md` in the workspace (outside this repo).

### Dev container

- [ ] `/fastbuild` is mounted. Check: `mountpoint /fastbuild`. Fix: add `"source=devcontainer-fastbuild,target=/fastbuild,type=volume"` to `mounts` in `.devcontainer/devcontainer.json`, then **Dev Containers: Rebuild Container**.
- [ ] Both env files are loaded. Check: `runArgs` in `devcontainer.json` has `--env-file .env` and `--env-file ${localWorkspaceFolder}/../.devcontainer-secrets/platform-secrets.env`, and both files exist. Fix: add them and rebuild.
- [ ] The seccomp profile is set. Check: `runArgs` has `--security-opt seccomp=…/devcontainer-config/seccomp/codex-seccomp.json`. Fix: see the devcontainer-config README.
- [ ] Tools are installed. Check: `command -v jq java node git gh`. Fix: add the missing one to the Dockerfile and rebuild.

### Claude Code

- [ ] `CLAUDE_CONFIG_DIR` points at `myProjects/.claude`. Check: `echo $CLAUDE_CONFIG_DIR`.
- [ ] Worktree hooks are set. Check: `jq .hooks "$CLAUDE_CONFIG_DIR/settings.json"` shows `WorktreeCreate` and `WorktreeRemove` running `devcontainer-config/worktree-create.sh` and `worktree-remove.sh`. Fix: copy the block from the devcontainer-config README, then restart Claude Code (hooks load only at startup).
- [ ] The hook scripts are executable. Check: `ls -l …/devcontainer-config/worktree-*.sh`. Fix: `chmod +x worktree-*.sh`.
- [ ] Worktrees land on the fast disk. Check: start an agent with its own worktree; `git worktree list` shows it under `/fastbuild/socialMediaHarvester/`.
- [ ] Remember: worktrees of finished background agents are not removed automatically. Remove each with `echo '{"worktree_path":"<path>"}' | …/devcontainer-config/worktree-remove.sh`.

### PostgreSQL

The tests start their own throwaway server and need nothing below but their login variables; the `local`, `dev` and `prod` profiles use the Windows server.

- [ ] The PostgreSQL 17 server is installed in the dev container, without a default cluster. Check: `ls /usr/lib/postgresql/17/bin/initdb && pg_lsclusters` (no clusters listed). Fix: rebuild the dev container; the test run's own failure message lists the install commands.

The Windows server is shared with other projects: touch only the `harvester_*` databases.

- [ ] The server is reachable at `host.docker.internal:35432` (port 5432 accepts connections but never answers). Check: `pg_isready -h host.docker.internal -p 35432`.
- [ ] Each profile has its own login, which owns its own database and is the only login that can connect to it. Check, in pgAdmin's Query Tool:
  ```sql
  SELECT datname, pg_get_userbyid(datdba) AS owner,
         has_database_privilege('public', datname, 'CONNECT') AS anyone_can_connect
  FROM pg_database WHERE datname LIKE 'harvester_%';
  ```
  Expect one row each for `harvester_dev` and, once needed, `harvester_prod`, each with its own owner and `anyone_can_connect = false`.
  Fix, as an admin login, for each missing profile:
  ```sql
  CREATE ROLE <login> LOGIN PASSWORD '<password>';
  CREATE DATABASE harvester_<profile> OWNER <login>;
  REVOKE CONNECT ON DATABASE harvester_<profile> FROM PUBLIC;
  ```
- [ ] No login is a superuser. Check: `SELECT rolname, rolsuper FROM pg_roles WHERE rolname = '<login>';`.

### Environment variables

Set in `.env` (names here, values only in the file).

- [ ] `DB_USER_HARVEST_DEV`, `DB_PASSWORD_HARVEST_DEV`
- [ ] `DB_USER_HARVEST_TEST`, `DB_PASSWORD_HARVEST_TEST` (the tests' throwaway server is made with this login)
- [ ] `DB_USER_HARVEST_PROD`, `DB_PASSWORD_HARVEST_PROD` (once `harvester_prod` exists)
- [ ] `HARVESTER_FIRST_ADMIN_EMAIL`, `HARVESTER_FIRST_ADMIN_USERNAME`, `HARVESTER_FIRST_ADMIN_PASSWORD`
- [ ] Platform API secrets (`PLATFORM_SEC_*`) in `platform-secrets.env`, as each Platform's tickets need them.

Check, inside the container: `for v in <names>; do [ -n "${!v}" ] && echo "$v set" || echo "$v MISSING"; done`. After editing an env file, rebuild the container.

### Git hooks

`scripts/git-hooks/pre-commit` checks only the staged files, in under 3 seconds, and refuses the commit with a message saying what to do instead: a file over 5,000 tokens (bytes ÷ 4; lock files, recorded Platform responses, migrations and GitHub workflow files, which cannot be split, skipped), an edited, renamed or deleted migration in `db/migration`, a `var` local, `@Value(`, a `@ConfigurationProperties` prefix written as a string instead of `PREFIX`, and an obvious SQL concatenation in `src/main` Java: `.sql(` followed on the same line by `+` and a variable, as in `database.sql("... = " + id)`, refused with PMD's `SqlValueConcatenated` message. It runs no build and no tests; `./mvnw clean verify` and CI do. The build also runs PMD's SQL rules (`config/pmd/sql-rules.xml`) over `src/main`: the SQL text given to `DatabaseClient.sql(...)` must be fixed, with values through `.bind(...)`, and each rule's message names the fix. Checkstyle refuses a PMD suppression (`@SuppressWarnings("PMD...")`, `@SuppressWarnings("all")` or `// NOPMD`) in `src/main` and `src/test` (ADR 0015).

- [ ] Git runs the hooks. Check: `git config core.hooksPath` prints `scripts/git-hooks`. Fix: any `./mvnw` build sets it, in the clone's config, which its worktrees share. To commit before a first build: `git config core.hooksPath scripts/git-hooks`.

### GitHub

- [ ] `gh auth status` is logged in with the `repo` and `workflow` scopes. Fix: `gh auth login`.
- [ ] The labels exist. Check: `gh label list`. Fix: `scripts/create-github-labels`.
- [ ] The software factory is set up, if you use it: its workflows, labels and setup steps are in [`docs/agents/software-factory.md`](docs/agents/software-factory.md).
- [ ] The factory merges its own small, safe pull requests, if you want it to: it is off until the repository variable is set. Check: `gh variable list` shows `FACTORY_MERGES_SMALL_SAFE_PRS` as `true`. Fix: `gh variable set FACTORY_MERGES_SMALL_SAFE_PRS --body true`; `--body false` stops it. Which pull requests qualify: [`docs/agents/software-factory-merging.md`](docs/agents/software-factory-merging.md).

### Final check

- [ ] `SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run`, then `curl localhost:8080/actuator/health` returns `UP`.
- [ ] `./mvnw clean verify` passes; `scripts/test-summary` shows 0 failures.
