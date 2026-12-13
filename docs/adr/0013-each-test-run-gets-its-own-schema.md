# Each test JVM gets its own throwaway PostgreSQL, and its own schema in it

Since #79 each test JVM runs on its own private, throwaway PostgreSQL, started before its first test and deleted after its last, instead of the shared server the app runs on. Profiling showed the tests spending about 40% of their time waiting on the shared server, mostly on resetting tables between tests, and it slowed down sharply when several builds ran at once. The private server is the PostgreSQL 17 installed in the dev container, the major version production runs, so it needs no Docker and downloads nothing.

Before that, test runs shared one `harvester_test` database, and one run's Flyway clean deleted the tables another was still using (#66). The fix then was a schema per run, `test_<random id>`, with stale schemas swept and Flyway's clean confined to the run's own schema. We keep it on the private server: it costs little and keeps the harness safe if tests ever point at a shared server again.

Considered options:
- **Docker or embedded PostgreSQL (Testcontainers, zonky).** The dev container has no Docker, and an embedded server downloads and runs a second PostgreSQL build.
- **A database per run on the shared server.** Needs the test login to have `CREATEDB` on a server shared with other projects, and breaks the rule that each profile's login opens only its own database (ADR 0014).
- **Runs take turns behind a lock.** Safe, but a `verify` holds it for minutes, so a quick single-class run waits for it.
