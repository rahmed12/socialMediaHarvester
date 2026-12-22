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
Speed-ups on: lighter JIT, changed-lines filter
Speed-ups on: lighter JIT; off: changed-lines filter (install failed; see target/mutation-test-install.log)
Speed-ups on: none; off: lighter JIT (switched off), changed-lines filter (switched off)
```

`MUTATION_TEST_SPEEDUPS=off` switches every one off, so the run is plain PIT on the version in `pom.xml`. Rerun with it to check a verdict you doubt against plain PIT.

- **Lighter JIT.** PIT's test JVMs run with `-XX:TieredStopAtLevel=1`, the `mutation` profile's `pit.jitFlag`; Surefire's JVMs don't. They spend most of their time starting up, where the full JIT's compiler threads only compete for the cores. Timeouts still work: PIT times the tests under the same flag, and an infinite loop is still `TIMED_OUT`.
- **Changed-lines filter.** PIT makes mutants only on the lines in `target/mutation-test.lines`, so a class with none of them starts no test JVM. Off, PIT mutates whole classes and the script drops the other lines' mutants from its report, which gives the same verdicts more slowly. The filter is the PIT feature `CHANGED_LINES`, built from `build-tools/changed-lines-filter` and switched on by the `changed-lines-filter` Maven profile.

The plugins live in `build-tools/`, a Maven project of their own outside the app's build. `build-tools/install` builds them against `pom.xml`'s `pitest.version`, runs their tests and installs them into Maven's local repository (`~/.m2/repository`, or wherever Maven's settings put it) under `build-tools/install --version`: the PIT version and a hash of `build-tools/`. The script installs when that version's jar is missing (the first run on a machine or a fresh runner, and after a PIT or plugin change) and prints `Installing the speed-ups <version>` while it does; every worktree then shares the copy. When the install fails, the run goes ahead without that plugin and the speed-ups line names the log. A comma or bracket in the checkout's path also keeps the filter off, since PIT's feature syntax can't carry it.

`scripts/mutation-test-test` proves the rule: it runs the script on a fixed set of six classes with the speed-ups, with the off switch, and with an install made to fail (an untracked source under `build-tools/` that doesn't compile, removed afterwards), and fails on any mutant whose verdict differs, listing them. It also checks the speed-ups line, that an install leaves the version unchanged, and that when Maven can't resolve PIT's plugin (a failed download) the script's error names the plugin. It takes about a minute and a half, runs PIT in this checkout (uncommitted changes included) and leaves the last run's reports in `target/`. Run it after changing PIT's version, the `mutation` profile or a speed-up; CI runs it on a pull request that changes one of them, and on no other. A new speed-up, or a new way for one to be off, is a new entry in its `RUNS`.

## The survivors

The script prints them, then the counts and the mutation score:

```
src/main/java/com/harvester/socialmediaharvester/model/CountedRateLimit.java:25  limitFor  NegateConditionalsMutator  SURVIVED
Mutants: 2 SURVIVED, 1 KILLED; score 33% (86s; report: target/pit-reports/index.html)
```

Each line is one change to the compiled code that the suite stayed green through: the line, the method, and the mutator (what PIT changed). To see the original, read that line of the file.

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
