# Backend coding standards

The judgement calls every change to the Spring Boot application (`src/`, `pom.xml`) and the build plugins (`build-tools/`) follows, checked in review. They apply to layer-first, reactive Spring Boot applications using WebFlux and R2DBC; `build-tools/` is plain Java, so there only the rules that don't depend on Spring or the application's layers apply. [This project](#this-project) adds the rules only this project has. The rules every change follows, frontend or backend, are in [CODING_STANDARDS.md](CODING_STANDARDS.md). When a test or tool checks a rule, the rule leaves this file.

## Packages

The application is organised layer-first, with one exception: each external provider is a plug-in packaged by provider under `platform` (ADR 0004). Place a class by what it does; its name, suffix and annotations then reflect that responsibility. A class that talks to TikTok's API is a `TikTokApiClient` in `client`, not a `TikTokApiService` in `service`.

| Package | Responsibility |
| --- | --- |
| `config` | Wiring: `@Configuration` classes that build beans, `@ConfigurationProperties` records, startup triggers (an `ApplicationRunner` that calls a service) and startup guards (`EnvironmentPostProcessor`, Flyway customizers). |
| `controller` | The HTTP edge: read the request, call a service, map the result to a `dto`. |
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

Prefer concrete classes. Introduce an interface when a framework requires one (Spring Data repositories), when there are interchangeable implementations (one per external provider), when it defines a meaningful contract between modules, or when it isolates the application from an external technology (a storage engine the business logic must stay independent of). Interfaces exist for design, not for convention or mocking: Spring proxies concrete classes and Mockito mocks them. Name an implementation by what makes it different (`YouTubeClient`, `InMemoryNoteRepository`).

Introduce an abstraction (an interface, a base class, a factory) only when it solves a concrete design problem, never in anticipation of one. Prefer composition over inheritance.

**Safe by default.** A protection every call needs (a timeout, redacted logging, escaping, an auth check) is built into the shared object every caller already gets, not offered as a wrapper each caller must remember. Build that object once, where the application is wired (a `@Bean` in `config` or in a plug-in's `@Configuration`), and inject it finished; a class handed a raw builder must remember to configure it. The protection has an application-wide default that a plug-in's own setting overrides, so an object built outside that path is still protected. A wrapper is only for behaviour some calls opt into, such as retrying a call that is safe to repeat. Ask of any new wrapper: what happens if someone forgets to call it?

## Values in code

- Each value is written in one place. A value used in more than one place, or one whose meaning isn't obvious (a header name, a JSON field, a status string), is a named `static final` constant; every use refers to it. Changing the value is then a one-line change.
- A value someone may change without changing code is a setting, not a constant (see [Configuration](#configuration)). A constant is a value that changes only when the code changes.
- A test reads a value from the same constant or settings record the code uses. A test whose purpose is to pin a value (that `prod` uses `harvester_prod`) writes the value out, since that value is what it checks.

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
- A `subscribe()` at a lifecycle boundary (a scheduled job, a startup runner) handles errors and cancellation.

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

A request answers with the first failure in the order it moves through the server: authentication (401), permission (403), the request itself (400), what it names (404), then its state (409). So an invalid request naming a missing resource answers 400.

## Web security

- The backend renders no HTML: every page is the frontend's, and the backend answers it with JSON. A redirect, such as the end of a Platform Login, goes to a page of the frontend.
- An endpoint about the signed-in user finds that user from the session (`/api/me`), never from an id, username or email in the path or query, so no request can ask for another user's data.
- Redirect targets are fixed paths, never taken from a request parameter.
- Every state-changing request (POST, PUT, PATCH, DELETE) is CSRF-protected, and a GET never changes state.
- Spring Security's default security headers and session-cookie settings stay on. Changing one is an explicit setting in the security config, with a comment saying why.

## Configuration

- Secrets and deployment values come from environment variables. Database credentials come only from environment variables, with no default. A required setting has no default, so a missing value fails startup with a message naming the variable.
- Whether a setting is required and whether a supplied value is valid are separate rules. A setting needed only in some situations carries no `@NotNull`; the service that needs it checks it is present and fails with a message naming the environment variables. A supplied value is still validated on its `@Validated` record (`@Email` on an email).
- What differs by profile is one `@Profile` bean in `config` that customizes or replaces the shared one, so every caller runs the same code in every profile. A `local` stand-in fills only a blank value, never one that is set (`${VAR:default}` keeps an empty variable, so the blank check is code), and answers only what it was recorded for.
- A `@Bean` method takes the beans it needs as parameters instead of calling other `@Bean` methods.
- Configuration property records are registered with `@EnableConfigurationProperties` on a config class and validated with `@Validated` where constraints apply.
- A number with a unit carries the unit in its name, in YAML and in Java (`raw-payload-days: 30`, `int rawPayloadDays`; `startup-timeout-seconds: 30`, `int startupTimeoutSeconds`), so a reader sees the unit without looking it up. A plain count (`batch-size`, `max-parallel-runs`) has no unit to name.
- A value someone may want to tune (a timeout, a retry count, a batch size, a pool size) is a setting, with its default in `application.yml`, so changing it is a configuration change, not a code change.

## Database

- All schema changes are Flyway migrations in `src/main/resources/db/migration`.
- Data integrity is enforced by database constraints (`NOT NULL`, `UNIQUE`, `CHECK`, foreign keys), with application validation on top, not instead.

## Tests

- A test helper that more than one test uses goes in `support`, where the other tests find it.
- Cases that share one test body are a `@ParameterizedTest`, so each passes or fails under its own name.
- Reactive results through `StepVerifier`. `.block()` is acceptable in test setup and teardown only.
- Assertions on credentials compare booleans so a failure never prints a value.
- A BlockHound allow-list entry is a verified, narrowly scoped call (one class and method) in the single allow-list class in `support`, with a comment saying why it is safe.

## Formatting

- Javadoc and comments wrap evenly, not mid-phrase.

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
- Every 401 is `exception.ApiProblems`' `signInRequired` problem.
- Secrets are held as `model.Secret`, whose text and JSON form is `****`; actuator masks them through `security.SecretSanitizingFunction`, and its `loggers` endpoint stays off HTTP.
- What a role may do is written once, in `model.Permission`: each permission names the lowest role allowed it, since a role includes the ones before it. An `/api` rule in `config.SecurityConfig` passes the role of the permission it guards, and an endpoint no rule names stays Admin-only. Page paths have no role rule: every signed-in page gets the frontend, which asks `/api/me` for the user's permissions (ADR 0016).
- App tests write no cleanup of their own (`support.HarnessReset` resets before each test) and sign in through `support.SignIn`.
