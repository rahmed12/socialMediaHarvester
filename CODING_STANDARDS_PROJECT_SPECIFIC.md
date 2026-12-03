# Coding standards: Social Media Harvester

How [CODING_STANDARDS.md](CODING_STANDARDS.md) applies to this project, plus the rules only this project has. Alongside them:

- Domain terms to use in code: [GLOSSARY.md](GLOSSARY.md)
- Architecture decisions a change must respect: [docs/adr/](docs/adr/)
- Running the app, profiles and required environment variables: [README.md](README.md#run)

## Packages

- Every class sits under `com.harvester.socialmediaharvester`.
- The architecture test is `architecture.LayerBoundariesTest`.
- Each Platform is a plug-in package `platform.<key>` (`platform.youtube`) implementing `client.Platform`, with its settings record, its `@Configuration` and its API calls (ADR 0004). The core finds it by string key through `service.PlatformRegistry`, never by an enum and never by importing the package (`LayerBoundariesTest.coreNeverImportsAPlatformPackage`). A Platform's settings file is `src/main/resources/platforms/<key>.yml`, imported by `application.yml` and the same in every environment (#19); profiles override only environment differences, and the test profile points its base URL at the stub server.
- A Platform's Platform Login implements `client.PlatformLogin` in its plug-in package (`platform.youtube.YouTubeLogin`) and is offered through `Platform.login()`; the core reaches it only through `PlatformRegistry.loginFor(key)` and `withLogin()`. It returns a `model.PlatformGrant` and never saves anything: `service.AuthorizationService` turns the owner's picks into Authorizations.
- Owner tokens are stored only as `security.TokenEncryptor` output (AES-GCM, key `harvester.token-encryption.key`), held in memory as `model.Secret`, and wiped when an Authorization is Replaced or Revoked.
- The Connect Link pages (`controller.ConnectPageController`, templates `connect*.html`) are the only pages open without signing in besides `/login`. They keep the Platform Login under way, and then the grant waiting for the owner's pick, in the browser session, and render their own failures as pages.
- A per-Platform Harvester implements `client.PlatformHarvester` (one method, `Mono<Harvest>`), in its plug-in package, and `client.Platform.harvester()` hands it to the core. It charges every call to the `client.RateLimitCounter` it is given, stops early with a partial Harvest when refused, and never saves anything. A `Harvest` it returns is a `model`. Every Harvester passes the shared contract suite: its Platform's test extends `client.PlatformHarvesterContract` (test code) and queues its recordings.
- `service.CollectionRunService` stores each payload of a Harvest as a Raw Payload first, then calls `service.Normalizer` on it, Post by Post; a Post that fails to normalize is logged and skipped. The Normalizer reads the Platform's YAML field mappings (`normalizer:` in `platforms/<key>.yml`, JSON Pointers bound into `model.NormalizerMapping`) and its code hook `Platform.derivePostFields`. A value it can't read is stored as not given (`NULL`) with a warning; a count never defaults to 0.
- Raw Payload content is `jsonb`, written by hand in `repository.RawPayloadRepository` (`CAST(:content AS jsonb)`), since a text parameter can't fill a `jsonb` column.
- Lists that join or count rows (`repository.HandleListRepository`) map rows by hand through `DatabaseClient`: Spring Data's DTO projections read class files on first use, which BlockHound rejects on the event loop.
- Charts (#23) are computed in `repository.ChartRepository`: per UTC day, each Post's latest Metric Snapshot of each label as of that day, summed per Handle and label, never across labels or Platforms. Which label a chart shows is decided only in `service.ChartSourceSelection`, the Private-over-Public seam. Charts show observed totals only, never growth figures or other derived metrics.
- `service.UserAccountService` is the user-account module and the only class that uses `UserAccountRepository` (`LayerBoundariesTest` checks it). It holds the account rules: emails trimmed on create and lookup, stored as typed and matched in any case (the unique index on `lower(email)` decides duplicates), passwords hashed off the event loop, creation time from the app's `Clock`, and a duplicate email reported as `exception.EmailAlreadyInUseException`. First-Admin seeding and the sign-in lookup call it.
- `SignInController` serves the sign-in form from a Thymeleaf template, with no service call.

## Naming

- A class named `Harvester*` is a per-Platform Harvester and nothing else.
- Say "sign in" in code and UI text; "Login" appears only as part of **Platform Login** and in the `/login` URL.
- A future wording test fails on "log in", "logged in" or "logged out" in `src/main` (see _Mechanical rules, to automate_ in CODING_STANDARDS.md). It skips the migrations in `db/migration`: an applied `V*__*.sql` is never edited, since Flyway checksums the whole file, comments included.

## Errors and security

- API paths are `/api/**`, defined only in `exception.ApiProblems`, the API problems module. Every API error is built there, and every 401 is its `signInRequired` problem with the detail "Sign in", so the React app returns to `/login`. The handlers are thin adapters onto it: `security.ProblemDetailAuthenticationEntryPoint` answers API requests made without signing in (pages redirect to `/login`); `exception.GlobalExceptionHandler` turns application exceptions from controllers into problems, including a signed-in account that no longer exists, which also ends the session (only that path does: the plain not-signed-in 401 keeps the session, so a CSRF token survives); `exception.ApiErrorWebExceptionHandler` answers other API errors outside a controller. `security.NotAvailableToYourRoleHandler` answers a role that may not open something: the API with the 403 problem "Not available to your role", a page with the plain `templates/not-available.html`.
- Every role rule is a path rule in `config.SecurityConfig`, enforced on the server whatever the UI shows; an `/api/**` path without its own rule is Admin-only. A role includes the ones before it (`model.Role.includedRoles`), so a rule names the lowest role that may pass. `security.SignedInAccountRefreshFilter` reloads the signed-in account on every request, so a role change applies to open sessions and a disabled account's session ends.
- The React app sends the CSRF token from `/api/csrf` in a header with every change.
- Secrets are held as `model.Secret`, whose text and JSON form is `****`. Actuator `env` and `configprops` mask secrets through `security.SecretSanitizingFunction`. Every `WebClient` comes from Spring's `WebClient.Builder`, which logs calls through `client.RedactingHttpLogFilter`; Spring's and Reactor Netty's own client loggers stay at INFO, since they print whole URLs.
- A slow Platform API never runs inside a database transaction.

## Configuration

- Environment profiles: `local`, `dev`, `prod`, and `test` for tests only, named once in `config.EnvironmentProfile`, which holds every rule about the active profile. At startup `config.EnvironmentProfileCheck`, the only environment post-processor, calls `EnvironmentProfile.checkActive`, which stops at the first problem, in this order: no profile, an unknown one or more than one; a YAML file not in the build (`test` outside the tests); a missing or blank database host, port or name; a missing login variable.
- Each profile file names its own database host, port and name (issue #28), and its own login variables (`DB_USER_HARVEST_<DEV|TEST|PROD>`); no variable is shared between databases. The login is read as raw text, never bound into `config.DatabaseProperties`, and startup messages name variables, never values.
- Keeping each environment on its own database is PostgreSQL's job, not the app's: each login may connect only to its own database. The app adds no checks against overriding the database settings.
- The first-Admin settings (`HARVESTER_FIRST_ADMIN_EMAIL`, `HARVESTER_FIRST_ADMIN_PASSWORD`) are needed only on an empty database; `FirstAdminService` checks they are present, and `FirstAdminProperties` validates a supplied email. How long startup waits for the seed is `harvester.first-admin.startup-timeout` (default in `application.yml`).
- The application's log level is `APP_LOG_LEVEL`.
- JDBC appears only in `config.Flyway*`, and in the test harness's `support.TestSchema` (with its test), which creates, leases and drops a test run's schema for Flyway on the JUnit thread.

## Tests

- Tests use only `harvester_test`, and in it only their own schema: each test run (JVM) creates `test_<random id>`, migrates into it, points every connection's `search_path` at it and drops it at the end, so runs side by side never share tables (`support.TestSchema`, ADR 0013). `config.FlywayCleanGuard` refuses clean unless exactly one profile is active, that profile says Flyway's target database is disposable (only `test` has one, `harvester_test`, named in `config.EnvironmentProfile`) and every schema clean would empty is this run's own schema (`harvester.test-schema`, a `config.TestRunSchemaName`), never `public` or another run's. The app only checks these names; only test code makes them (`support.RandomTestRunSchemaName`).
- `@AppTest` boots the whole app for integration tests. `support` also holds `HarnessReset` (puts the clock, the stub and the database, with the first Admin, back before every app test, so app tests write no cleanup of their own), `SignIn` (signs in through the real sign-in form, as the first Admin or as a new member of any role), `UserAccountRows` and `HandleRows` (write rows directly when a test needs a state the app would not produce yet), `AuthorizationRows` (reads Authorizations' stored tokens, which no API shows), `CollectedRows` (reads what a run stored that no API serves yet), `FakeRateLimitCounter` (for the Harvester contract), `TestClock`, `PlatformApiStub` (started per test context before settings bind, so the test profile points every Platform's base URL at it, `harvester.platform-api-stub.base-url`; it replays recorded responses from `src/test/resources/platform-responses`, which `scripts/record-youtube-responses` records), `RandomTestRunSchemaName` and `BlockHoundAllowList`.
- `HarnessTest` holds the check that BlockHound rejects a deliberate blocking call.
