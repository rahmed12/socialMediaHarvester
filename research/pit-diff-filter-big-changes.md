# A large change, PIT 1.31.1, and the cost of each test JVM (#125)

Follow-up to [pit-diff-filter.md](pit-diff-filter.md), measured 2026-12-21 on the same machine (8 cores, `threads=4`, worktrees on `/fastbuild`, one PIT run at a time). Most setups ran **once**; repeats are noted. The wall times and per-mutant verdicts were re-checked from the saved `mutations.csv` and output of each run; the breakdown under [Where a filtered #104 run goes](#where-a-filtered-104-run-goes) is from the runs' logs and was not re-derived.

## The answer

- **On a large change the line filter halves the run.** #104 took 6 min 24 s today and 3 min 15 s with the filter, with identical verdicts. It drops whole classes, not only mutants: 58 mutation units (one test JVM each) became 37.
- **Most of a filtered run is fixed cost per test JVM, not tests.** In the filtered #104 run, running tests against mutants is about 10% of the mutation stage; the other 90% is each JVM starting, bringing up Spring and running every covering test once unmutated, 37 times over.
- **Two changes cut that, with identical verdicts on #104:**
  - `-XX:TieredStopAtLevel=1` on PIT's test JVMs: 193 s → 138 s (−29%). One `<jvmArg>`.
  - That flag plus **several mutated classes per test JVM**: 193 s → **64 s** (−67%); unfiltered, 384 s → 329 s. Needs a one-line change inside PIT (below) and two small plugins.
- **PIT 1.31.1 alone is not shown to be faster.** Its one unfiltered run of #104 took 5 min 30 s against 6 min 24 s, but the difference matches the 9 timeouts the 1.30.2 run had. With the filter both took the same time.
- **Ruled out:** one shared PostgreSQL (~5 s on #104), lazy beans (breaks start-up), the JDK AOT cache (cannot be made for these JVMs), `-XX:+UseSerialGC` (no gain), and a JUnit plugin that skips the unmutated pre-run (changes one verdict).

## #104 at 4 threads

#104 ([`0e3b0ae`](https://github.com/rahmed12/socialMediaHarvester/commit/0e3b0ae75ca129df1b7201f55531b48bbe1227f9)) changed 68 classes. Method as in [pit-diff-filter.md](pit-diff-filter.md#measurements): its own worktree, base = its parent, `-Dthreads=4` because its pom predates the property. "Filtered" means the prototype line filter is on (149 mutants); "unfiltered" means all 746.

| PIT | Setup | Filtered | Unfiltered | Mutation units | Verdicts |
| --- | --- | --- | --- | --- | --- |
| 1.30.2 | today | 193 s, 195 s | 384 s (9 timeouts) | 37 / 58 | baseline |
| 1.31.1 | today | 191 s | 330 s (0 timeouts) | 37 / 58 | identical |
| 1.30.2 | `-XX:TieredStopAtLevel=1` | **138 s** | not measured | 37 | identical |
| 1.30.2 | flag + `-XX:+UseSerialGC` | 137 s | not measured | 37 | identical |
| 1.30.2 | flag + several classes per JVM | **64 s** | **329 s** (the same 9 timeouts) | 4 | identical, 149/149 and 746/746 |
| 1.30.2 | that + JUnit plugin skipping the pre-run | 53, 54, 57 s | 196 s | 4 | **1 of 746 differs** |

Verdicts were compared mutant by mutant from `mutations.csv`, not only the totals. On the changed lines every run gave 9 SURVIVED, 10 NO_COVERAGE, 130 KILLED. The issue recorded 3 min 23 s for #104 at 4 threads with today's setup; why the run here took 6 min 24 s is **unexplained**.

**What 1.31.x changes.** From the release notes: [1.31.0](https://github.com/hcoles/pitest/releases/tag/1.31.0) talks to the test JVMs over Unix domain sockets, adds pluggable coverage generators, filters mutants in defensive `Arrays.copyOf` and `List/Set.copyOf`, and needs Java 17. [1.31.1](https://github.com/hcoles/pitest/releases/tag/1.31.1) raises ASM limits for large methods and fixes "1.30.0 regression - handle thread interrupt flag". Whether that fix is why its run had no timeouts is **unverified**.

## Where a filtered #104 run goes

- **Coverage stage: 25 to 28 s.** One JVM runs the 46 covering test classes (400 tests) once. Nothing tried moved it.
- **Mutation stage: 164 s, about 656 thread-seconds over 37 units.**
  - Tests against mutants: about 63 thread-seconds. 139 covered mutants, median 200 ms each (p90 614 ms, max 5.3 s), median 10 covering tests per mutant (max 80). About 100 ms of each is PIT swapping the class in.
  - Fixed cost per JVM, the rest: about 6.4 s from JVM start to Spring start (JVM, PIT's agent, BlockHound, JUnit, PostgreSQL), a Spring context start with a median of 5.9 s under 4-way contention (2.3 s in the lone coverage JVM; 46 context starts in about 36 JVMs), and a full unmutated run of every covering test class before the first mutant. pitest-junit5-plugin 1.2.3 finds tests by executing them (`launcher.execute`, not `discover`, in `JUnit5TestUnitFinder.findTestUnits`), and every test JVM does this.
- **Timeouts:** none filtered; 9 unfiltered, all in `YouTubeHarvester`. Each kills its JVM, and the replacement pays the fixed cost again.
- **Test order:** `DefaultTestPrioritiser` runs the fastest covering tests first and stops at the first kill unless `fullMutationMatrix` is set, so a surviving mutant runs all of them.

**The pieces of that fixed cost, measured alone:**

| Piece | Time | How |
| --- | --- | --- |
| Throwaway PostgreSQL: `cp -a` template, add login (`postgres --single`), `pg_ctl start -w`, `pg_ctl stop` | 70 + 57 + 110 + 105 ≈ **345 ms** | By hand, five runs on a scratch copy of the template |
| Spring context, `DatabasePasswordTest`, one JVM on its own | 2.8, 2.8, 3.1 s (JVM ready after 4.5 to 4.8 s) | Three runs on `/fastbuild`; once 14 s in the main checkout on `/workspaces`, so the disk matters |

So a PostgreSQL shared by the whole run would save about 20 to 25 s of starts on #104, about 5 to 6 s across 4 threads.

## The two changes that work

**`-XX:TieredStopAtLevel=1`.** The test JVMs are short-lived and spend their time starting up, and the JIT's C2 compiler threads competed for the 8 cores. CPU-heavy tests run slower without C2, but the coverage stage times the tests under the same flag, so PIT's timeouts scale with it; the 9 unfiltered timeouts were the same nine.

**Several mutated classes per test JVM.** PIT runs one mutated class per JVM, with the comment *"We cannot have more than 1 class mutated within a JVM or else the last mutation will poison the next"* ([`SettingsFactory.java` L149-L155](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/config/SettingsFactory.java#L149-L155)). The prototype needs three parts:

- **A grouper** (`MutationGrouperFactory`, 62 lines) that packs the classes into one unit per thread, keeping each class's mutants together.
- **A restore step** (`EnvironmentResetPlugin`, 45 lines), the answer to that comment. `MutationTestWorker` calls `resetFor(mutant)` before every mutant, so it is an open extension point. When the class changes, it puts the previous class's original bytes back: first `CatchNewClassLoadersTransformer.setMutant(previous, originalBytes)`, then `HotSwapAgent.hotSwap`. Without the first call the transformer re-inserts the old mutant; a first attempt that skipped it gave 5 false kills.
- **One line inside PIT.** `SettingsFactory.getMutationGrouper()` always returns `new DefaultMutationGrouperFactory()`, although PIT already loads grouper plugins (`PluginServices.findGroupers()`, [L58](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/config/PluginServices.java#L58) and [L102-L104](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/config/PluginServices.java#L102-L104)). The prototype shadowed the whole class in a jar listed first among the plugin's dependencies, with that line pointing at its grouper; the log showed "Created 4 mutation test units". The method below it, `createCodeSource`, already does "the plugin if there is one, else the default", which is the shape a lasting patch would take.

Risks: a mutant's side effects on static or Spring-singleton state can now reach other classes' mutants in the same JVM (none seen in 746 mutants). A timeout kills a bigger JVM and repeats its whole pre-run, which is why the unfiltered run gained only 14%; more units than threads might soften that (not measured).

## Rejected

- **JUnit plugin that skips the unmutated pre-run.** The coverage run saves each class's test ids, and each test JVM runs only the first test of each class unmutated, to warm Spring. It changes one verdict: `InstagramPlatform` `lambda$lookUpAccountId$1` line 74 (`NullReturnVals`) goes SURVIVED → KILLED, killed by `MetaCallbackTest.unsignedOrWronglySignedCallbacksAreRejectedAndChangeNothing`. Isolated by mutating `InstagramPlatform.java` alone: the standard plugin's full pre-run leaves some state that keeps that test off the mutated code (**which state is unverified**). It breaks the identical-verdicts rule.
- **One shared PostgreSQL:** about 5 s on #104, above.
- **Lazy beans** (`-Dspring.main.lazy-initialization=true`): 2.2 s instead of 2.8 s, but the application context fails to load and the tests error.
- **JDK AOT cache:** with `-XX:AOTCacheOutput` (JDK 25.0.5.1) no cache is made: *"Error: non-empty directory '…/target/classes'"*, the same for `target/test-classes`. Every test JVM, PIT's included, also prints *"Sharing is only supported for boot loader classes because bootstrap classpath has been appended"*, so only JDK classes could be shared, which the default archive already does.
- **`-XX:+UseSerialGC`:** 137 s against 138 s with the flag alone.
- **Faster individual tests:** tests against mutants are 10% of the mutation stage, and the slowest is 1.6 s.
- **Our own history plugin:** coverage is recomputed every run regardless, so it could only save part of the ~33 s mutation stage left after grouping.

## Not measured

Thread counts other than 4; more units than threads; `fullMutationMatrix` and timeout settings; the flag and grouping on PIT 1.31.1, and whether 1.31.1 still hard-codes the grouper; a pitest-junit5-plugin newer than 1.2.3; the flag and grouping on single-ticket changes (#161, #157), where grouping should matter less; run-to-run spread for most setups.

## Decided 2026-12-21

Upgrade PIT to the latest release. Build the line filter and ship it with option 4. Add `-XX:TieredStopAtLevel=1`. Group several classes per test JVM with our grouper and restore step, plus a one-file patch of PIT's `SettingsFactory` that we keep ourselves, reapplied automatically on each PIT upgrade. No request to PIT upstream for now, and not the pre-run-skipping JUnit plugin.
