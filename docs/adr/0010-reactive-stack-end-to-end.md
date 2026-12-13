# Reactive stack end to end: WebFlux, WebClient and R2DBC

The backend is reactive from the HTTP edge to the database: Spring WebFlux serves the frontend and its API, Harvesters call Platforms with `WebClient`, PostgreSQL is reached through Spring Data R2DBC, and Spring Security runs its reactive variant. No `.block()` in application code.

We chose this over a blocking Spring MVC app with `RestClient` and JPA, and over reactive Harvesters inside a blocking core. Performance did not decide it: collection is limited by each Platform's Rate Limit, not by threads, and blocking code on Java 25 virtual threads would have been simpler and fast enough. We chose it deliberately for the team's learning and experience with the reactive model, accepting the extra complexity.

Costs we accepted:
- No JPA: Spring Data R2DBC has no lazy loading or mapped relations, so aggregates are loaded with explicit queries.
- Flyway still runs migrations over JDBC at startup, the only JDBC use.
- Any library added later must be non-blocking, or be isolated on `Schedulers.boundedElastic()`.
- Sessions live in memory, which is enough for one instance; more than one instance would need Spring Session.

See [the decision](https://github.com/rahmed12/socialMediaHarvester/issues/26).

Amended by [ADR 0012](0012-startup-may-block-once-to-seed-the-first-admin.md): startup may block once to seed the first Admin.
