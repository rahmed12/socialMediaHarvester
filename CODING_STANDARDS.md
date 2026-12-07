# Coding standards

The judgement calls every change follows, checked in review. They apply to layer-first, reactive Spring Boot applications using WebFlux and R2DBC; [This project](#this-project) adds the rules only this project has. When a test or tool checks a rule, the rule leaves this file.

## Packages

The application is organised layer-first. Place a class by what it does; its name, suffix and annotations then reflect that responsibility. A class that talks to TikTok's API is a `TikTokApiClient` in `client`, not a `TikTokApiService` in `service`.

| Package | Responsibility |
| --- | --- |
| `config` | Wiring: `@Configuration` classes that build beans, `@ConfigurationProperties` records, startup triggers (an `ApplicationRunner` that calls a service) and startup guards (`EnvironmentPostProcessor`, Flyway customizers). |
| `controller` | The HTTP edge: read the request, call a service, map the result to a `dto`. A static server-rendered page, such as a sign-in form, needs no service. |
| `service` | Business behaviour: business rules and repository calls. A business failure is signalled with an application exception from `exception`. |
| `repository` | Data access: Spring Data repositories and other storage implementations. |
| `model` | Domain types: entities, value objects, enums. A model need not be a table; a result an external integration returns is a model too. |
| `dto` | API records the frontend sends and receives, such as `CreateUserRequest` and `UserResponse`. |
| `mapper` | Conversions between `model` and `dto` that more than one controller uses, or that are too long to sit in one. A one-line mapping stays a private method in its controller. |
| `exception` | Application exceptions, and the error handlers that turn failures into `ProblemDetail` responses (see [Exception handling](#exception-handling)), and the API problems module those handlers share. |
| `client` | Calls to external APIs and the external API's own request and response types. |
| `security` | Security infrastructure beyond wiring: a credential encryptor, a custom authentication manager or entry point. `SecurityConfig` stays in `config` and wires them. |
| `platform` | Plug-ins for external providers, one sub-package each (`platform.youtube`): everything one provider needs, its API calls, its settings record and the `@Configuration` binding it, behind an interface the core owns. The core finds a plug-in through that interface and never imports its package. |

## Classes and interfaces

Prefer concrete classes. Introduce an interface when a framework requires one (Spring Data repositories), when there are interchangeable implementations (one per external provider), when it defines a meaningful contract between modules, or when it isolates the application from an external technology (a storage engine the business logic must stay independent of). Interfaces exist for design, not for convention or mocking: Spring proxies concrete classes and Mockito mocks them. Names carry no `I` prefix and no `Impl` suffix; name an implementation by what makes it different (`YouTubeClient`, `InMemoryNoteRepository`).

Introduce an abstraction (an interface, a base class, a factory) only when it solves a concrete design problem, never in anticipation of one. Prefer composition over inheritance.

Spring-managed components use constructor injection with `final` dependency fields: their dependencies are visible in one place, and a test builds the class with `new`, without a Spring context. Classes and methods that need a class-based Spring proxy (`@Transactional`, `@Cacheable`, `@Async`) are not `final`, since the proxy is a subclass that overrides them.

## Comments

Make the code say what it does. When a comment explains *what* or *how*, rename and extract (a well-named variable, method or constant) until the comment is unnecessary, then delete it. This is the Comments smell in Fowler's _Refactoring_, ch. 3: a comment that compensates for unclear code.

A comment earns its place only for a *why* the code cannot express: a constraint from outside the code, such as a framework quirk or a reason a call must stay blocking. Keep it to a line or two. When the why is a design decision with alternatives and trade-offs, it belongs in an ADR in `docs/adr/`, and the comment is one line pointing to it (`// Blocks once at startup: ADR 0012.`).

## Values in code

- Each value is written in one place. A value used in more than one place, or one whose meaning isn't obvious (a header name, a JSON field, a status string), is a named `static final` constant; every use refers to it. Changing the value is then a one-line change.
- A value someone may change without changing code is a setting, not a constant (see [Configuration](#configuration)). A constant is a value that changes only when the code changes.
- A test reads a value from the same constant or settings record the code uses. A test whose purpose is to pin a value (that `prod` uses `harvester_prod`) writes the value out, since that value is what it checks.

## Local variables

Declare every local variable with its type; `var` is not used, so a reader sees the type where the variable is declared.

## Collections and streams

- A stream describes the result you want: filtering, mapping, searching, grouping, aggregation. A loop describes the steps: complex control flow, state mutation, exception handling, index-based work.
- A pipeline reads at a glance. Extract a lambda holding a condition or more than one step into a named method (`filter(this::isUnknownProfile)`), and put one operation per line once the pipeline outgrows a line. If it still does not read at a glance, write a loop.
- Use short-circuiting operations (`anyMatch`, `noneMatch`, `findFirst`) when the whole result is not needed.
- A pipeline has no side effects and modifies no shared state.
- A readable stream is not rewritten as a loop, nor a readable loop as a stream, without a concrete reason.
- Large datasets are filtered, aggregated and paginated in the database, or processed in bounded batches; a `Flux` is processed incrementally rather than collected into memory. CPU-heavy work stays off the event loop.

## Reactive code

- Reactive types are for asynchronous work: I/O, the database, HTTP calls, timers. A pure calculation returns a plain value (`int add(int a, int b)`), and its caller maps it into a pipeline.
- Blocking work (password hashing, file I/O, a blocking library) is wrapped lazily: `Mono.fromCallable(() -> readFile()).subscribeOn(Schedulers.boundedElastic())`. `Mono.just(readFile())` runs `readFile()` immediately, on the calling thread, before any scheduler applies; it is never a wrapper for blocking work.
- Controllers and services return composed pipelines and leave subscription to the framework. Calling `subscribe()` yourself starts work nobody awaits, cancels or reports. It is allowed only at an application lifecycle boundary (a scheduled job, a startup runner), with error handling and cancellation management.
- Never block on a reactive thread (event loop or `parallel` scheduler). `.block()` is allowed only on a thread you control (startup, tests, a dedicated job), with a comment saying why the code can't stay reactive. Inside request handling, compose with `flatMap`/`zip` instead.
- JDBC (`java.sql`, `javax.sql`, Spring JDBC) is used only for Flyway migrations and startup database checks. Request handling and application data access use R2DBC.
- Time is read from an injected `Clock`, never `Instant.now()`, so tests control it.

### Transactions

- Database operations that must succeed or fail together run in one reactive transaction: a `@Transactional` service method returning `Mono`/`Flux`, or `TransactionalOperator` around only the part of a pipeline that needs it.
- Transactional work executes within the same reactive pipeline and transaction context: it is composed into the returned `Mono`/`Flux`, never started in a separate `subscribe()` or on another pipeline.
- `@Transactional` works through the Spring proxy, so a call from another method in the same class bypasses it. Put the transaction boundary on the service method other beans call, use `TransactionalOperator`, or move the transactional operation to another service when it belongs there.
- A transaction stays open only around database work. Calls to an external API happen before or after it, so a slow external service never holds a database connection and its locks.

## Exception handling

- Services detect business failures and signal them as application exceptions (`Mono.error(new UserNotFoundException(id))`).
- Controllers let exceptions propagate. Every REST API error body is a Spring `ProblemDetail` (RFC 9457), so the frontend reads one format, and no exception message reaches a client.
- Client responses never expose stack traces, credentials, SQL statements or internal implementation details.
- Server logs contain enough sanitized information to diagnose failures. Credentials, passwords, tokens and other secrets are never logged.

| Failure | HTTP status |
| --- | --- |
| Invalid request | 400 |
| Authentication required | 401 |
| Permission denied | 403 |
| Resource not found | 404 |
| Conflicting resource | 409 |
| Unexpected application failure | 500 |

## Web security

- Server-rendered pages are Thymeleaf templates in `src/main/resources/templates`, never HTML built in Java strings. Every request-derived value reaches a page through `th:text` or `th:value`, which escape it; `th:utext` never renders a request-derived value.
- An endpoint about the signed-in user finds that user from the session (`/api/me`), never from an id, username or email in the path or query, so no request can ask for another user's data.
- Redirect targets are fixed paths, never taken from a request parameter.
- Every state-changing request (POST, PUT, PATCH, DELETE) is CSRF-protected, and a GET never changes state.
- A request body is a `dto` validated with `@Valid` before it reaches a service.
- Spring Security's default security headers and session-cookie settings stay on. Changing one is an explicit setting in the security config, with a comment saying why.

## Naming

Use the terms in the project glossary ([GLOSSARY.md](GLOSSARY.md)) and none of its _Avoid_ words.

## Configuration

- Secrets and deployment values come from environment variables. Database credentials come only from environment variables, with no default. A required setting has no default, so a missing value fails startup with a message naming the variable.
- Whether a setting is required and whether a supplied value is valid are separate rules. A setting needed only in some situations carries no `@NotNull`; the service that needs it checks it is present and fails with a message naming the environment variables. A supplied value is still validated on its `@Validated` record (`@Email` on an email).
- Configuration classes use `@Configuration(proxyBeanMethods = false)` unless inter-bean method interception is required. A `@Bean` method takes the beans it needs as parameters instead of calling other `@Bean` methods.
- Configuration property records are registered with `@EnableConfigurationProperties` on a config class and validated with `@Validated` where constraints apply.
- Settings are read through a `@ConfigurationProperties` record. Its prefix is a `PREFIX` constant on the record, used in the annotation, and that constant is the only place the key is written as a string. Code that runs before beans exist (an `EnvironmentPostProcessor`) binds the same record with `Binder`. An error message that names a key builds it from `PREFIX`. Then renaming a key in YAML is a one-place change in Java.
- Settings are bound with `@ConfigurationProperties`, never `@Value`. A record groups related settings, validates them at startup and shows every key in one place; `@Value` scatters key strings across classes and fails only when the bean is created.
- A number with a unit carries the unit in its name, in YAML and in Java (`raw-payload-days: 30`, `int rawPayloadDays`; `startup-timeout-seconds: 30`, `int startupTimeoutSeconds`), so a reader sees the unit without looking it up. A plain count (`batch-size`, `max-parallel-runs`) has no unit to name.
- A value someone may want to tune (a timeout, a retry count, a batch size, a pool size) is a setting, with its default in `application.yml`, so changing it is a configuration change, not a code change.

## Database

- All schema changes are Flyway migrations in `src/main/resources/db/migration`.
- A migration already applied to a persistent environment is never modified, comments included, since Flyway checksums the whole file; the change goes in a new migration.
- Data integrity is enforced by database constraints (`NOT NULL`, `UNIQUE`, `CHECK`, foreign keys), with application validation on top, not instead.

## Tests

Test packages mirror main: a test sits in the package of the class it tests. Three test packages have no main counterpart, because what they hold tests no single class:

- `architecture` holds the architecture test, which checks every package at once.
- `smoke` holds the browser smoke tests' entry point (`*IT`, run by `./mvnw verify -Psmoke`), which starts the packaged app and runs the Playwright tests in `smoke/` against it.
- `support` holds the shared test harness that many tests use: the annotation that boots the app, test doubles such as a fixed clock or a stubbed external API, and helpers such as signing in. Putting a helper in the package of one test that uses it would hide it from the others.

- Reactive results through `StepVerifier`. `.block()` is acceptable in test setup and teardown only.
- Assertions on credentials compare booleans so a failure never prints a value.
- Any change a user can see or reach in a browser runs `./mvnw verify -Psmoke` before it is reported done, besides `./mvnw clean verify`. That covers any change in `frontend/`, a server-rendered page in `templates`, styling, and a new or changed screen, action or role permission. A new screen or role-gated action also gets a row in `smoke/tests/roles.js`.
- A BlockHound allow-list entry is a verified, narrowly scoped call (one class and method) in the single allow-list class in `support`, with a comment saying why it is safe.

## Formatting

- Java lines are at most 120 characters, counting a tab as 4. Javadoc and comments wrap at the same width, evenly, not mid-phrase.

## This project

- A Harvester turns its Platform's Rate Limit refusal into a partial Harvest, never a failure.
- A Tracked Post is gone only when the Platform's answer explicitly leaves it out, never because paging didn't reach it.
- A value the Normalizer can't read is stored as not given (`NULL`); a count never defaults to 0.
- Charts show observed totals only, never summed across labels or Platforms.
- Tracked vs Frozen follows the Handle's Tracking Window, never a Tracking Window Override.
- The Meta app secret goes in request bodies, never URLs.
- Startup messages name environment variables, never their values.
- The app adds no checks against overriding the database settings: keeping environments apart is PostgreSQL's job (ADR 0014).
- A Platform's `platforms/<key>.yml` is the same in every environment; profiles override only environment differences.
- Every API error is built in `exception.ApiProblems`; every 401 is its `signInRequired` problem.
- A role rule in `config.SecurityConfig` names the lowest role that may pass, since a role includes the ones before it.
- App tests write no cleanup of their own (`support.HarnessReset` resets before each test) and sign in through `support.SignIn`.

## Mechanical rules, to automate

These rules are a fixed pattern a tool can check. Until its check lands, the reviewer checks each by hand; when it lands, the rule and its row leave this file.

| Rule | Written in | Check |
| --- | --- | --- |
| The full build passes: `./mvnw clean verify` | `AGENTS.md` | CI build job, #84 |
| A browser-visible change runs the smoke tests | [Tests](#tests) | CI smoke job, #84 |
| An applied migration is never edited | [Database](#database) | Pre-commit hook, #83; CI migration guard, #84 |
| No `var`; no `th:utext` | [Local variables](#local-variables), [Web security](#web-security) | Pre-commit hook, #83; `var` also Checkstyle, #86 |
| Line length | [Formatting](#formatting) | Checkstyle, #86 |
| `Clock`, `subscribe()`, `.block()` and JDBC only where allowed | [Reactive code](#reactive-code) | ArchUnit, #85 |
| Constructor injection, no `I` or `Impl`, `@Transactional` not `final` | [Classes and interfaces](#classes-and-interfaces) | ArchUnit, #85 |
| No `@Value`; `proxyBeanMethods = false`; keys only through `PREFIX` | [Configuration](#configuration) | ArchUnit and a source-scan test, #85 |
| Request bodies are `@Valid`; every API error comes from `ApiProblems` | [Web security](#web-security), [This project](#this-project) | ArchUnit, #85 |
| Every `WebClient` comes from Spring's `WebClient.Builder`; a Platform's API calls go through `client.PlatformCalls`; only `service.AuthorizationRevoker` revokes; only `service.PurgeService` uses `repository.RetentionRepository`; only `service.ChartSourceSelection` picks a chart's label | This table | ArchUnit, #85 |
| Every `@SpringBootTest` is an `@AppTest`; test packages mirror main; every Harvester's test extends `PlatformHarvesterContract` | [Tests](#tests), this table | ArchUnit, #85 |
