# Each test run gets its own schema in harvester_test

Several test runs often use `harvester_test` at once: two agents on different tickets, or one agent running `verify` beside a single test class. When every run shared `public` and the first test context ran Flyway clean on it, one run deleted the tables another was still using (issue #66). So each test run (each JVM) now creates its own schema, `test_<random id>`, migrates into it and sets it as the `search_path` of every connection; table names, migrations and queries are unchanged. The run drops its schema when the JVM exits, and a run that is killed leaves it behind, so each run, as it starts, drops `test_*` schemas older than three hours that no connection holds (a run keeps one connection open, named after its schema, for its whole life). `FlywayCleanGuard` lets clean empty only the run's own schema, named by `harvester.test-schema`, never `public` or another run's.

Considered options:
- **A database per run.** Needs the test login to have `CREATEDB` on a server shared with other projects, and breaks the rule that each profile's login may open only its own database.
- **Docker or embedded PostgreSQL (Testcontainers, zonky).** The dev container has no Docker, and an embedded server downloads and runs a second PostgreSQL per run. Either would also test against a server other than the shared one the app runs on.
- **Runs take turns behind a lock** (an advisory lock around the whole run). Safe, but a `verify` holds it for minutes, so a quick single-class run waits for it; the point is to let runs work side by side.

A schema per run needs only what the test login already has (it owns `harvester_test` and may create schemas there), keeps one shared server, and lets runs work in parallel.

Consequences:
- Anything a test reads from the catalogue must use `current_schema()`, not `public`.
- Stale schemas are found by their comment (the creation time) and by `pg_stat_activity.application_name`; a `test_*` schema without a readable creation time is never dropped automatically.
- Known limit: a run counts as live only while its one idle lease connection is open. If the server drops that connection while the run goes on, and the run is also older than three hours, another run starting then drops its schema. Accepted rather than re-opening a lost lease: PostgreSQL closes idle sessions only when `idle_session_timeout` is set (off by default) or on a restart, which also breaks the run's other connections, and no run comes near three hours (`verify` takes minutes). Detecting the loss would need a check before every test or a background thread, for a case that does not arise. If it starts to, `HarnessReset` can check the lease (`Connection.isValid`) and re-open it.
