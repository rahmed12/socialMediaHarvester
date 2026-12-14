# SQL is fixed text, checked by PMD

Every `DatabaseClient.sql(...)` call gets fixed text, and every value goes through `.bind(...)`. A query that varies per request is still one fixed query: an optional filter is always in it and switches itself off when its value is bound null, and a user-chosen sort is an enum bound into a fixed `ORDER BY CASE`. PMD fails the build on anything else (#55, #95).

The Posts list was built per request with a `StringBuilder` (#94). That was safe, since every piece was a constant, but PMD can only see the argument at the `sql(...)` call, so it would have flagged it, and a suppression there would hide a future search box's leak. A catch-all query can cost an index, and PostgreSQL may switch a cached statement to a generic plan that keeps the null filters and sort keys. Measured on 50,000 seeded Posts (#94), neither the custom nor the generic plans got slower, and no index use was lost. If a later query does slow down on a generic plan, the fallback is `plan_cache_mode = force_custom_plan` for that connection or role, not SQL built at runtime.

PMD suppressions are refused by Checkstyle, not by a PMD rule, because a PMD rule banning suppressions could itself be suppressed.

Considered and not chosen:
- **Suppress PMD on the runtime-built queries.** A suppression switches the rules off for a whole method, and the Posts list is where a search box would go.
- **jOOQ or another query builder.** Worth it only if many dynamic search screens appear.
- **Error Prone.** The same check, but its rules are Java classes in a separate module.
- **Opengrep / Semgrep.** A separate install.
- **OpenTaint.** Trialled: it needed a debug flag to see package-private WebFlux handlers and a hand-written Reactor model, and it missed `sql(Supplier)`.
- **CodeQL.** A possible later CI layer.

The cost: PMD can't check that a switch-off filter is written correctly, that every parameter is bound, or that the `CASE` sort orders as intended; the repository tests on real PostgreSQL do.
