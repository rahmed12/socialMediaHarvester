# A PIT filter for changed lines, and how to ship its jar (#125)

Researched 2026-12-21 against PIT 1.30.2, the version in `pom.xml`. Every claim links to its source. The measurements are runs on this machine (8 cores, `threads=4`), described under [Measurements](#measurements).

## The answer

**By the issue's own rule, the plugin is not worth building yet.** The rule is to build only if typical single-ticket runs still take more than about a minute. Measured at 4 threads, three single-ticket changes took **48 s, 57 s and 65 s**. A working prototype of the filter brought them to **36 s, 49 s and 48 s**, saving 8 to 17 s per run. That is about a quarter of `scripts/mutation-test`, and a few percent of `scripts/verify-branch`, whose `clean verify` alone takes about 1.5 min ([verify-branch reports](#measurements)). The issue estimated 20 to 45 s with the filter. The real floor is higher because PIT still starts one test JVM, with its Spring context and throwaway PostgreSQL, for every class that keeps a mutant. On a small change the filter cuts mutants but rarely JVMs; on a large one it drops whole classes too, and #104 went from 6 min 24 s to 3 min 15 s ([big changes](pit-diff-filter-big-changes.md)).

**Decided 2026-12-21:** upgrade PIT to the latest release; build option B and ship it with option 4; add `-XX:TieredStopAtLevel=1`; and run several classes per test JVM through a one-file PIT patch we keep ourselves ([big changes](pit-diff-filter-big-changes.md#decided-2026-12-21)).

**Smallest fix: no plugin, no jar.** Have `scripts/mutation-test` pass PIT's built-in `excludedMethods` setting, listing every method of the target classes that holds no changed line. It reads the method line tables with `javap`. Verdicts were identical in all three runs, and it saved 1 s, 4 s and 15 s, so every run finished under a minute (47 s, 53 s, 51 s). What it misses: it works per method, not per line, and it matches method **names** across all target classes. It therefore keeps mutants a line filter would drop, which costs 1 to 11 s more than the plugin ([details](pit-diff-filter-ways.md#c-no-jar-the-script-passes-excludedmethods)).

**If you want the plugin anyway**, that is a fair choice: it meets the goal and it is small. Build **option B, our own `MutationInterceptor`**, which reads `target/mutation-test.lines`. Ship it with **option 4**: the source lives in `build-tools/pit-diff-filter/`, and `scripts/mutation-test` installs it into `~/.m2` the first time it is missing. The prototype is 99 lines, compiled against 1.30.2 and ran in all three measurements. Option 4 is the only way to ship it where a PIT upgrade that breaks the API shows up as a compile failure the script can step around. With the other options it is a failure inside the PIT run. It also needs no second repository, release, URL or checksum to keep up to date, and it works in every place PIT runs.

### The ways to build the speedup

| | Way | How it works in PIT | Measured (#161 / #157 / #115) | Size | On a PIT upgrade | Verdict |
| --- | --- | --- | --- | --- | --- | --- |
| — | **Today**: 4 threads and the CSV filtered afterwards | Whole classes mutated | 48 s / 57 s / 65 s | — | — | Meets the goal for 2 of 3 |
| C | **Script passes `excludedMethods`** (no jar) | The mutation engine skips methods by name glob | 47 s / 53 s / 51 s | ~30 lines of shell/awk | A documented setting; nothing to rebuild | **Smallest fix**; all 3 under a minute |
| B | **Our own `MutationInterceptor`** reading `target/mutation-test.lines` | `PRE_SCAN_FILTER` interceptor drops mutants before coverage and analysis | 36 s / 49 s / 48 s | ~100 lines + tests | API we use unchanged since 1.11.0 (2023); break shows up as compile error (option 4) or run failure (options 1, 2) | **The plugin to build** if you want one |
| A | **Reuse `MikeSafonov/pitest-git-changes-plugin` 0.0.4** | `FILTER` interceptor that diffs with JGit | Not run (blocked, see [unverified](#unverified)) | Config only | Built against PIT 1.11.7, unmaintained since 2023 | **No**: by its source it drops changed-line mutants in nested classes (14 of 75 in #157) |
| D | **Arcmutate git integration** | Commercial `+GIT` feature, line scope by default | Not run | Config + licence | Needs PIT ≥ 1.31.0 | **No**: paid, per named user and package; no price published |

### Shipping the jar (for B)

| | Option | Devcontainer, worktrees | GitHub runners (CI, factory agents) | Cloud sessions | Update effort | On a PIT upgrade |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | Public repo + JitPack | ✅ | ✅ | ✅ if jitpack.io is reachable | Two repos; tag, then bump the version in the pom | A break fails the PIT run until a new tag |
| 2 | Public repo + GitHub Releases + `install:install-file` | ✅ after an image rebuild (the image is another repo's Dockerfile) | ✅ one step in `prepare-build` | Only with a SessionStart hook | Two repos; release, then bump URL + SHA-256 in the Dockerfile, `prepare-build` and the hook | Same as 1 |
| **4** | **Source in `build-tools/pit-diff-filter/`, installed by the script** | ✅ once per machine (`~/.m2` is shared by all worktrees) | ✅ built per run, ~2 s | ✅ | One PR, one repo | **Compile error at install, so the script warns and runs without it** |

**Recommendation: option 4**, with the design rule kept. The script adds the plugin's Maven profile only after the install succeeds, and it keeps filtering the CSV either way, so a missing or broken jar never fails a run ([details](pit-diff-filter-shipping.md#option-4-in-detail)).

---

## 1. The smallest fix first: what PIT already offers

| Mechanism | Does it target lines or a diff? | Finding |
| --- | --- | --- |
| A built-in line or diff option | No | pitest-maven 1.30.2 has one mutation goal, `mutationCoverage`, plus three report goals ([`PitMojo.java` L43](https://github.com/hcoles/pitest/blob/1.30.2/pitest-maven/src/main/java/org/pitest/maven/PitMojo.java#L43), [report mojos](https://github.com/hcoles/pitest/tree/1.30.2/pitest-maven/src/main/java/org/pitest/maven/report)). |
| `scmMutationCoverage` goal | No longer exists | Removed in commit [`a099fe83` "remove scm mojo"](https://github.com/hcoles/pitest/commit/a099fe83), first released in 1.18.0. It picked whole files from SCM status; it never did lines. |
| `withHistory` / `historyInputFile` (incremental analysis) | No, and it errors | Since commit [`1b87fddb` "remove default history analysis"](https://github.com/hcoles/pitest/commit/1b87fddb1d704d09ef729f4dcf071f884e861123), first released in 1.23.0, open-source PIT has no history implementation. Turning history on without a plugin throws *"History has been enabled but no history plugin has been installed/activated"* ([`ErroringHistoryFactory.java`](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/incremental/ErroringHistoryFactory.java), chosen when no history feature is enabled: [`SettingsFactory.java` L168-L182](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/config/SettingsFactory.java#L168-L182)). [pitest.org's incremental-analysis page](https://pitest.org/quickstart/incremental_analysis/) still describes the old built-in feature, so it is out of date. The replacement is Arcmutate's `+arcmutate_history`, which needs a licence ([Arcmutate docs](https://docs.arcmutate.com/docs/history.html)). |
| `timeoutConstant` / `timeoutFactor` | No | A mutant's allowed time is `normal × factor + constant` ([`PercentAndConstantTimeoutStrategy.java` L37-L39](https://github.com/hcoles/pitest/blob/1.30.2/pitest/src/main/java/org/pitest/mutationtest/build/PercentAndConstantTimeoutStrategy.java#L37-L39)). pitest-maven defaults to 1.25 and **3000 ms** ([`PitMojo.java` L171-L178](https://github.com/hcoles/pitest/blob/1.30.2/pitest-maven/src/main/java/org/pitest/maven/PitMojo.java#L171-L178)); [pitest.org](https://pitest.org/quickstart/maven/) says 4000, the core default ([L24-L25](https://github.com/hcoles/pitest/blob/1.30.2/pitest/src/main/java/org/pitest/mutationtest/build/PercentAndConstantTimeoutStrategy.java#L24-L25)). On a timeout the test JVM exits ([`TimeOutSystemExitSideEffect.java` L16](https://github.com/hcoles/pitest/blob/1.30.2/pitest/src/main/java/org/pitest/mutationtest/execute/TimeOutSystemExitSideEffect.java#L16)), so a new JVM, with its PostgreSQL, starts for the rest of the class. **None of the 12 runs measured here had a timeout**, so tuning gains nothing for single tickets. Lowering the constant would only shorten each wait, not the restart. It also risks a false `TIMED_OUT`, which `scripts/mutation-test` counts as killed, hiding a survivor. |
| `excludedMethods` | Per method name | *"List of globs to match against method names. Methods matching the globs will be excluded from mutation."* ([pitest.org](https://pitest.org/quickstart/maven/)). The engine matches the name only, not the class ([`GregorEngineFactory.java` L57-L61](https://github.com/hcoles/pitest/blob/1.30.2/pitest/src/main/java/org/pitest/mutationtest/engine/gregor/config/GregorEngineFactory.java#L57-L61)), and `$` is escaped, so `lambda$find$0` works. **This is the smallest fix**: see [C](pit-diff-filter-ways.md#c-no-jar-the-script-passes-excludedmethods). |
| `mutationUnitSize` | No | Mutants are grouped one unit per class, and a size above 0 splits a class into more units ([`DefaultGrouper.java` L24-L39](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/build/DefaultGrouper.java#L24-L39)). Each unit is its own test JVM ([`WorkerFactory.java`](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/build/WorkerFactory.java#L55-L65)), so this would add JVM starts. Not measured. |

**Does the smallest fix meet the goal?** Yes, by the issue's threshold. Today's setup already finishes two of the three single-ticket runs under a minute, and `excludedMethods` brings the third (65 s) to 51 s. It misses the last 3 to 11 s that only line-level filtering gets.

## 2. The ways to build it

In [pit-diff-filter-ways.md](pit-diff-filter-ways.md): PIT's interceptor API in 1.30.2 and how stable it has been, then ways B, C, A and D in detail.

## 3. Shipping the jar

In [pit-diff-filter-shipping.md](pit-diff-filter-shipping.md): options 1, 2 and 4 in detail, and how the pom switches the plugin on.

## 4. Is it worth building

<a id="measurements"></a>
### Measurements

**Method.**

- **Changes.** Three merged single-ticket changes to `src/main/java` that `scripts/mutation-test` can run at their own commit: #161 (`2e7537f`), #157 (#155, `8563938`) and #115 (`9145596`). #161 and #157 are the only Java changes since #124 set 4 threads. #141 removed one line and has no mutants. #99 (single-ticket, the one with 9 timeouts in the issue) was not re-run for lack of time; #104 is a whole frontend rewrite, not a single ticket.
- **Worktrees.** Each was checked out under `/fastbuild/socialMediaHarvester/measure-<n>` and compiled once untimed.
- **Script.** A copy of today's `scripts/mutation-test`, with one line changed: the base is the commit's parent, not `merge-base HEAD origin/main` ([L19](https://github.com/rahmed12/socialMediaHarvester/blob/5e32e04c35b939ca3765f2bc9eea13113ff40e8a/scripts/mutation-test#L19)).
- **Runs.** One run with today's setup and one with each fix; #161 and #157 had two runs of today's setup.
- **Filter run.** The pitest-maven plugin got the prototype jar as a dependency, and `-Dfeatures=+CHANGED_LINES(...)`.
- **#115.** Its pom predates #124, so `-Dthreads=4` was passed. Its test `FirstAdminServiceTest` fails in PIT's green-suite check at that commit in this environment, so it was excluded with `excludedTestClasses` in every #115 run. Its 4 `NO_COVERAGE` and 7 `SURVIVED` come from that, and its times are **not** comparable with the issue's 48 s, which the current script's extra changed-test classes may also affect (unverified).
- **Cleanup.** The worktrees and the prototype jar were removed afterwards.

**Results.**

| Change | Classes changed | Mutants | On changed lines | Today (4 threads) | C: `excludedMethods` | B: line filter | Timeouts | Verdict (all runs) |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| #161 | 4 | 78 | 9 (12%) | 48 s, 49 s | 47 s (19 mutants) | **36 s** (9) | 0 | 9 KILLED |
| #157 | 16 | 163 | 75 (46%) | 57 s, 57 s | 53 s (79) | **49 s** (75) | 0 | 75 KILLED |
| #115 | 18 | 148 | 33 (22%) | 64 s, 66 s | 51 s (36) | **48 s** (33) | 0 | 7 SURVIVED, 4 NO_COVERAGE, 22 KILLED |

**Where the time goes**, from PIT's own `Timings` block in `target/mutation-test.log`:

| Change | Run | Coverage | Mutation analysis | Classes with mutants |
| --- | --- | --- | --- | --- |
| #161 | today → line filter | 11 s → 12 s | 33 s → **20 s** | 4 → 4 |
| #157 | today → line filter | 8 s → 8 s | 44 s → **36 s** | 15 → 13 |
| #115 | today → line filter | 11 s → 12 s | 49 s → **32 s** | 11 → 8 |

Coverage, about 10 s, is the same in every run. In #161 the filter kept 9 mutants, spread across all 4 classes, and analysis still took 20 s. PIT runs each class as its own unit in its own JVM ([`DefaultGrouper.java` L24-L25](https://github.com/hcoles/pitest/blob/1.30.2/pitest-entry/src/main/java/org/pitest/mutationtest/build/DefaultGrouper.java#L24-L25)), and each JVM starts Spring and a throwaway PostgreSQL ([`pom.xml` L474-L479](https://github.com/rahmed12/socialMediaHarvester/blob/5e32e04c35b939ca3765f2bc9eea13113ff40e8a/pom.xml#L474-L479)). Most of what is left is therefore start-up per class, not mutants (an inference from these timings, not measured separately). That is why the issue's estimate, which scaled time with mutant count, was too low. A further speedup would have to make that start-up cheaper, which is outside this ticket.

For context, recent `verify-branch` runs show `clean verify` taking 1:18 to 1:37 min (`Total time` in `/fastbuild/socialMediaHarvester/verify-reports/*/verify.log`, 11 runs, 2026-12-17 to 12-20). #155's run took 59 s in mutation testing, against our 57 s for #157. The line filter would take about 8 to 17 s off a verify-branch of about 2.5 min.

**Conclusion.** Typical single-ticket runs are already around a minute: 48 to 66 s. By the issue's threshold, the plugin is not needed. The no-jar `excludedMethods` change gets all three under a minute. The plugin gets a further 1 to 11 s, and the most where a change touches few lines of a class with many methods (#161). It matters more on large branches: on #104 (746 mutants) it cut 6 min 24 s to 3 min 15 s with the same verdicts ([big changes](pit-diff-filter-big-changes.md)).

## Unverified

- **MikeSafonov plugin, not run.** The plugin was not run: auto mode blocked downloading and running it. The nested-class finding comes from reading its source at [`7d7de55`](https://github.com/MikeSafonov/pitest-git-changes-plugin/tree/7d7de55058dbdede15e02435baf781fad29cef84). Its handling of untracked files through JGit's `FileTreeIterator` was not checked.
- **Arcmutate.** Its prices, and how CI or factory agents count as licensed users.
- **JitPack from cloud sessions.** Whether jitpack.io is reachable from cloud-session sandboxes.
- **Fresh-runner install cost.** How long option 4's first install takes on a fresh runner, including downloading `maven-install-plugin`.
- **`javap` format.** That its output format stays stable across JDKs, which option C relies on.
- **#115 times.** Why today's #115 run takes 64 s when the issue measured 48 s at 4 threads.
- **Per-class start-up.** Measured since, in part: about 3 s for Spring and 0.35 s for PostgreSQL per test JVM ([big changes](pit-diff-filter-big-changes.md#start-up-cost-per-test-jvm)). The split of a whole run between start-up and tests is still an estimate.
