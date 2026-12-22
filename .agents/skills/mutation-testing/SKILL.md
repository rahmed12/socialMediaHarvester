---
name: mutation-testing
description: "Mutation-test Java changes with PIT, then read the report: list the surviving mutants and locate each one in the source. Use when scripts/verify-branch prints surviving or uncovered mutants (AGENTS.md), when asked to mutation-test a change or a file, or which mutants survived."
---

# Mutation testing with PIT

PIT lives in the `mutation` Maven profile, so `./mvnw verify` and CI never run it. Run it through the script:

```bash
scripts/mutation-test                       # the classes changed since main; reports changed lines only
scripts/mutation-test src/main/java/com/harvester/socialmediaharvester/model/CountedRateLimit.java   # whole class
scripts/mutation-test --tests 'com.harvester.socialmediaharvester.service.RateLimitServiceTest'      # other tests
scripts/mutation-test --tests changed       # the test classes changed since main
MUTATION_TEST_SPEEDUPS=off scripts/mutation-test   # plain PIT, every speed-up off
```

With no files, it diffs against where the branch left `main`, so committed, staged, unstaged and untracked changes all count. It writes the lines to test to `target/mutation-test.lines` (`path line`, or `path *` for an untracked file or one named on the command line, which is mutated whole) and reports only the mutants on those lines. By default each class is tested by `<Class>*Test` and by the test classes changed since main, such as a controller test covering a DTO. When every mutant is `NO_COVERAGE`, its real tests have other names and didn't change, so pass them with `--tests` (comma-separated globs).

Each run replaces these files below `target/`, and `clean` deletes them:

- `target/pit-reports/mutations.csv`: **the report**, every mutant PIT made: those on the listed lines with the changed-lines filter on, every one of the mutated classes with it off. Columns: `sourceFile, mutatedClass, mutator, method, lineNumber, status, killingTest`.
- `target/pit-reports/index.html`: the same data, line by line, for a human to open in a browser.
- `target/mutation-test.log`: PIT's output, for when the run fails.
- `target/mutation-test-install.log`: the last install of the speed-up plugins, for when it failed.

## Speed-ups

Speed-ups make the run faster and never change a verdict. Before the run, the script prints which were on and, for each that was off, why:

```
Speed-ups on: lighter JIT, changed-lines filter, grouping
Speed-ups on: lighter JIT, grouping; off: changed-lines filter (install failed; see target/mutation-test-install.log)
Speed-ups on: lighter JIT, changed-lines filter; off: grouping (PIT patch does not apply to PIT 1.31.1; see target/mutation-test-install.log)
Speed-ups on: lighter JIT, changed-lines filter; off: grouping (install failed; see target/mutation-test-install.log)
Speed-ups on: none; off: lighter JIT (switched off), changed-lines filter (switched off), grouping (switched off)
```

`MUTATION_TEST_SPEEDUPS=off` switches every one off, so the run is plain PIT on the version in `pom.xml`. Rerun with it to check a verdict you doubt against plain PIT.

- **Lighter JIT.** PIT's test JVMs run with `-XX:TieredStopAtLevel=1`, the `mutation` profile's `pit.jitFlag`; Surefire's JVMs don't. They spend most of their time starting up, where the full JIT's compiler threads only compete for the cores. Timeouts still work: PIT times the tests under the same flag, and an infinite loop is still `TIMED_OUT`.
- **Changed-lines filter.** PIT makes mutants only on the lines in `target/mutation-test.lines`, so a class with none of them starts no test JVM. Off, PIT mutates whole classes and the script drops the other lines' mutants from its report, which gives the same verdicts more slowly. The filter is the PIT feature `CHANGED_LINES`, built from `build-tools/changed-lines-filter` and switched on by the `changed-lines-filter` Maven profile.
- **Grouping.** Several mutated classes share each test JVM, so a run pays the JVM, Spring and pre-run start-up a few times instead of once per class. Plain PIT makes one mutation unit, one test JVM at a time, per class; with grouping it makes one unit per `pit.threads`, fewer when fewer classes have mutants, and `target/mutation-test.log` says `Created 4 mutation test units`. A class's mutants stay in one unit. In the test JVM, before a mutant of another class than the last one runs, the last class's original bytecode is put back, so no mutant stays in place. What a mutant did to static state, or to a Spring singleton in a cached context, can now reach other classes' mutants in the same JVM: if a verdict looks wrong only with the speed-ups, rerun with the off switch. A timeout kills the JVM, and PIT starts another for the rest of its unit. Grouping is `build-tools/grouping` (the grouper plugin, and the reset plugin that puts the bytecode back) on a patched `pitest-entry` (below), both switched on by the `grouping` Maven profile; it is off when either fails to install.

The plugins live in `build-tools/`, a Maven project of their own outside the app's build. `build-tools/install` builds them against `pom.xml`'s `pitest.version`, runs their tests and installs them into Maven's local repository (`~/.m2/repository`, or wherever Maven's settings put it) under `build-tools/install --version`: the PIT version and a hash of `build-tools/`. The script installs when that version's jar is missing (the first run on a machine or a fresh runner, and after a PIT or plugin change) and prints `Installing the speed-ups <version>` while it does; every worktree then shares the copy. When the install fails, the run goes ahead without that plugin and the speed-ups line names the log. A comma or bracket in the checkout's path also keeps the filter off, since PIT's feature syntax can't carry it.

### The PIT patch

PIT already loads grouper plugins, but `SettingsFactory.getMutationGrouper()` always returns its default grouper. `build-tools/patched-pitest-entry/grouper-plugin.diff` changes that one method, and is kept as a diff against PIT's source, not a copy of the class. At install time, that module fetches `pitest-entry`'s sources for `pom.xml`'s `pitest.version`, applies the diff with GNU `patch` (no fuzz, so every context line must match), compiles the class, and runs `GrouperPluginTest` against it. It then puts the class among that version's other classes and installs the jar as `org.pitest:pitest-entry` at the speed-ups' version. The `grouping` profile swaps it in for pitest-maven's own `pitest-entry` by that version, beside PIT's `pitest-entry` pom, which brings in the same dependencies as before.

A PIT upgrade needs only the `pitest.version` change: the next run installs again and reapplies the diff. If the diff no longer applies, or the patched class doesn't compile or fails its test, only that module fails. The other speed-ups still install, the run goes ahead without grouping, and the speed-ups line says `PIT patch does not apply to PIT <version>`. Until the diff is fixed, each run tries the install again, which takes a few seconds. To fix it:

1. Read the failure in `target/mutation-test-install.log`: `patch` names the hunk that failed, `javac` the line that doesn't compile.
2. Unpack the new `SettingsFactory.java` from `~/.m2/repository/org/pitest/pitest-entry/<version>/pitest-entry-<version>-sources.jar` into `a/` and `b/` folders (`org/pitest/mutationtest/config/SettingsFactory.java` under each).
3. Make the same change to `getMutationGrouper()` in `b/`: the grouper plugin when exactly one is found, else `DefaultMutationGrouperFactory`.
4. From the folder holding `a/` and `b/`, write the new diff: `diff -u a/org/pitest/mutationtest/config/SettingsFactory.java b/org/pitest/mutationtest/config/SettingsFactory.java | sed -E '1,2s/\t.*//' > <checkout>/build-tools/patched-pitest-entry/grouper-plugin.diff` (the `sed` drops the timestamps).
5. Run `build-tools/install` and then `scripts/mutation-test-test`.

If PIT has made the grouper pluggable itself, delete the module and the profile's patched `pitest-entry` instead.

`scripts/mutation-test-test` proves the rule: it runs the script on a fixed set of six classes with the speed-ups, with the off switch, and with an install made to fail (an untracked source that doesn't compile in the filter's and grouping's modules, removed afterwards), with a PIT patch that doesn't apply (a context line of `grouper-plugin.diff` changed, and restored afterwards), and fails on any mutant whose verdict differs, listing them. It also checks the speed-ups line, that grouping makes one mutation unit per thread, that an install leaves the version unchanged, and that when Maven can't resolve PIT's plugin (a failed download) the script's error names the plugin. It takes about two minutes, runs PIT in this checkout (uncommitted changes included) and leaves the last run's reports in `target/`. Run it after changing PIT's version, the `mutation` profile or a speed-up; CI runs it on a pull request that changes one of them, and on no other. A new speed-up, or a new way for one to be off, is a new entry in its `RUNS`.

## The survivors

The script prints them, then the counts and the mutation score:

```
src/main/java/com/harvester/socialmediaharvester/model/CountedRateLimit.java:25  limitFor  NegateConditionalsMutator  SURVIVED
Mutants: 2 SURVIVED, 1 KILLED; score 33% (86s; report: target/pit-reports/index.html)
```

They come in the order PIT finished them, which differs between runs. Each line is one change to the compiled code that the suite stayed green through: the line, the method, and the mutator (what PIT changed). To see the original, read that line of the file.

## The statuses

`status` decides whether a mutant is your problem:

| Status | Meaning |
| --- | --- |
| `SURVIVED` | A test ran the mutated code and passed. **Act on it.** |
| `NO_COVERAGE` | No test ran the mutated code at all. **Act on it.** |
| `KILLED`, `TIMED_OUT` | A test caught the change. `killingTest` names it. Not printed. |
| `MEMORY_ERROR`, `RUN_ERROR`, `NON_VIABLE` | PIT could not test the mutant. Not a signal about your tests. |

## Acting on a survivor

A survivor is a review comment on the **test**, not on the implementation: the behaviour changed and the suite did not notice. For each one, either tighten the test until it fails against the mutant, or state why that behaviour is unspecified and the mutant is accepted. Rerun to see it gone, and report the score before and after.

Done when every `SURVIVED` and `NO_COVERAGE` mutant printed is accounted for.
