# A large change, PIT 1.31.1, and the start-up cost per test JVM (#125)

Follow-up to [pit-diff-filter.md](pit-diff-filter.md), measured 2026-12-21 on the same machine (8 cores, `threads=4`, worktrees on `/fastbuild`). Each setup ran **once**.

## The answer

- **On a large change the line filter halves the run.** #104 took 6 min 24 s today and 3 min 15 s with the filter, with identical verdicts. It drops whole classes, not only mutants: 58 mutation units (one test JVM each) became 37.
- **PIT 1.31.1 alone is not shown to be faster.** Its one run of #104 took 5 min 30 s against 6 min 24 s, but the difference matches the 9 timeouts that run on 1.30.2 had and the 1.31.1 run did not. With the filter, both versions took the same time (3 min 15 s and 3 min 11 s).
- **A throwaway PostgreSQL costs about 0.35 s per test JVM**, so one server shared by a whole PIT run would save about 5 s on #104. Not worth it.
- **Spring starts in about 3 s per test JVM on `/fastbuild`.** Lazy bean creation breaks start-up, and the JDK AOT cache cannot be made for these JVMs. Neither is a way forward.

## #104 at 4 threads

#104 ([`0e3b0ae`](https://github.com/rahmed12/socialMediaHarvester/commit/0e3b0ae75ca129df1b7201f55531b48bbe1227f9)) changed 68 classes. Method as in [pit-diff-filter.md](pit-diff-filter.md#measurements): its own worktree, base = its parent, `-Dthreads=4` because its pom predates the property. For 1.31.1 the worktree's pom had the pitest-maven version changed; the prototype interceptor, compiled against 1.30.2, loaded and ran unchanged.

| PIT | Setup | Wall time | Mutants run | Mutation units | Timeouts | Coverage stage |
| --- | --- | --- | --- | --- | --- | --- |
| 1.30.2 | today | 6 min 24 s | 746 | 58 | 9 | 26 s |
| 1.30.2 | line filter | **3 min 15 s** | 149 | 37 | 0 | 27 s |
| 1.31.1 | today | 5 min 30 s | 746 | 58 | 0 | 27 s |
| 1.31.1 | line filter | **3 min 11 s** | 149 | 37 | 0 | 26 s |

All four runs gave the same verdict on the changed lines: 9 SURVIVED, 10 NO_COVERAGE, 130 KILLED. The issue recorded 3 min 23 s for #104 at 4 threads with today's setup; why this run took 6 min 24 s is **unexplained**.

**What 1.31.x changes.** From the release notes: [1.31.0](https://github.com/hcoles/pitest/releases/tag/1.31.0) switches PIT's link to its test JVMs to Unix domain sockets, adds pluggable coverage generators, filters mutants in defensive `Arrays.copyOf` and `List/Set.copyOf`, and needs Java 17 or later. [1.31.1](https://github.com/hcoles/pitest/releases/tag/1.31.1) raises ASM limits for large methods and fixes "1.30.0 regression - handle thread interrupt flag". Whether that fix is why the 1.31.1 run had no timeouts is **unverified**: one run each.

## Start-up cost per test JVM

PIT runs one mutated class per test JVM, and this is hard-coded: *"We cannot have more than 1 class mutated within a JVM or else the last mutation will poison the next"* ([`SettingsFactory.java` L149-L155](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/config/SettingsFactory.java#L149-L155)). So a speedup has to make each JVM start faster or start fewer of them.

**Throwaway PostgreSQL.** The steps `ThrowawayPostgres` takes per JVM, timed by hand five times on a scratch copy of the template:

| Step | Time |
| --- | --- |
| `cp -a` the template | 70 ms |
| Add the login and database (`postgres --single`) | 57 ms |
| `pg_ctl start -w` with the test settings | 110 ms |
| `pg_ctl stop -m immediate` (in a shutdown hook) | 105 ms |
| **Total** | **~345 ms** |

#104 starts about 60 to 70 test JVMs (58 units, the coverage JVM and restarts after timeouts). That is about 20 to 25 s of server starts, about 5 to 6 s across 4 threads, out of 6 min 24 s.

**Spring.** `DatabasePasswordTest` in a worktree on `/fastbuild`, three runs: Spring's context started in 2.8, 2.8 and 3.1 s, with the JVM ready after 4.5 to 4.8 s. The same test in the main checkout on `/workspaces` took 14 s once, so the disk matters. Run by hand, `scripts/mutation-test` works in whatever checkout it is called from.

**Lazy beans.** With `-Dspring.main.lazy-initialization=true` the start took 2.2 s (three runs), but the application context failed to load and both tests errored. Rejected.

**JDK AOT cache.** A training run with `-XX:AOTCacheOutput` (JDK 25.0.5.1, Surefire with `useManifestOnlyJar=false`) made no cache. The JVM reported *"Error: non-empty directory '…/target/classes'"*, and the same for `target/test-classes`. Every test JVM also prints *"Sharing is only supported for boot loader classes because bootstrap classpath has been appended"*, so even with the classes in jars only JDK classes would be shared, which the JDK's default archive already does. BlockHound is a likely source of that append (**unverified**); it stays enabled. Rejected.

## Where #104's time goes

At about 5 s per test JVM (JVM, Spring, PostgreSQL), 58 units on 4 threads spend roughly 70 s starting up, so most of the 6 min 24 s is tests running against mutants. That is an estimate from the numbers above, not a measured split. The line filter attacks both parts: fewer mutants and fewer JVMs.
