# SQL is fixed text, checked by PMD

Every `DatabaseClient.sql(...)` call gets fixed text: a string literal or text block, a `static final String`, or `+` of those. Every value goes through `.bind(...)`. A query that varies per request is still one fixed query: an optional filter is always in it and switches itself off when its value is bound null (`AND (CAST(:brand AS BIGINT) IS NULL OR listed.brand_id = :brand)`), and a user-chosen sort is an enum bound as `:sort` into a fixed `ORDER BY CASE :sort WHEN 'MOST_VIEWS' THEN ... END`. PMD (`config/pmd/sql-rules.xml`) fails `./mvnw verify` on anything else, with a message naming the fix (#55, #95).

The Posts list was built per request with a `StringBuilder` (#94). That was safe, since every piece was a constant, but PMD can only see the argument at the `sql(...)` call, so it would have flagged it, and a suppression there would hide a future search box's leak. A catch-all query can cost an index, and once r2dbc-postgresql's cached statement runs often enough PostgreSQL may switch to a generic plan that keeps the `IS NULL OR` filters and `CASE` sort keys. Measured on 50,000 seeded Posts (#94): the custom plans are the same before and after, because PostgreSQL folds the null filters and the constant sort away, and the generic plans are no slower (no filter 300 ms before, 200 ms after; a Brand filter 13.5 ms, 11.3 ms). The query sorts a whole derived table either way, so no index use is lost. If a later query does slow down on a generic plan, the fallback is `plan_cache_mode = force_custom_plan` for that connection or role, not SQL built at runtime.

PMD suppressions, `@SuppressWarnings` naming PMD or `"all"` and `// NOPMD`, are refused by a Checkstyle check in `config/checkstyle/checkstyle.xml`, not by a PMD rule: a PMD rule banning suppressions could itself be suppressed. The pre-commit hook gives an earlier warning on the obvious one-line concatenation, in PMD's words (#96).

Considered and not chosen:
- **Suppress PMD on the runtime-built queries.** A suppression switches the rules off for a whole method, and the Posts list is where a search box would go.
- **jOOQ or another query builder.** Worth it only if many dynamic search screens appear.
- **Error Prone.** The same check, but its rules are Java classes in a separate module.
- **Opengrep / Semgrep.** A separate install.
- **OpenTaint.** Trialled: it needed a debug flag to see package-private WebFlux handlers and a hand-written Reactor model, and it missed `sql(Supplier)`.
- **CodeQL.** A possible later CI layer.

Consequences:
- PMD can't check that a switch-off filter is written correctly, that every `:name` is bound, or that the `CASE` sort orders as intended: the repository tests on real PostgreSQL do.
- You can't bind a column or table name, so anything that picks one comes from a fixed list in the code (an enum), never from the request.
- Use `CAST(:x AS type)`, not `:x::type`: the `::` right after a named parameter can confuse Spring's parameter parsing.
