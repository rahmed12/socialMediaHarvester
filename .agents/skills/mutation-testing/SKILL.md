---
name: mutation-testing
description: "Mutation-test Java changes with PIT, then read the report: list the surviving mutants and locate each one in the source. Use when scripts/verify-branch prints surviving or uncovered mutants (AGENTS.md), when asked to mutation-test a change or a file, or which mutants survived."
---

# Mutation testing with PIT

PIT lives in the `mutation` Maven profile, so `./mvnw verify` and CI never run it. Run it through the script:

```bash
scripts/mutation-test                       # the changed lines since main; whole classes whose tests alone changed
scripts/mutation-test src/main/java/com/harvester/socialmediaharvester/model/CountedRateLimit.java   # whole class
scripts/mutation-test --tests 'com.harvester.socialmediaharvester.service.RateLimitServiceTest'      # other tests
scripts/mutation-test --tests changed       # the test classes changed since main
MUTATION_TEST_SPEEDUPS=off scripts/mutation-test   # plain PIT, every speed-up off
```

**A verdict you doubt: rerun with `MUTATION_TEST_SPEEDUPS=off`.** That run is plain PIT on the version in `pom.xml`, the reference the [speed-ups](#speed-ups) must match.

With no files, it diffs against where the branch left `main`, so committed, staged, unstaged and untracked changes all count. It writes the lines to test to `target/mutation-test.lines` (`path line`, or `path *` for a class mutated whole: one untracked, named on the command line, or whose tests changed when it didn't) and reports only the mutants on those lines. A test class maps to the class it is named after, `<Class>Test` or `<Class><Anything>Test` in the same package, the longest such class that exists. By default each class is tested by `<Class>*Test` and by the test classes changed since main, such as a controller test covering a DTO. When every mutant is `NO_COVERAGE`, its real tests have other names and didn't change, so pass them with `--tests` (comma-separated globs).

Each run replaces these files below `target/`, and `clean` deletes them:

- `target/pit-reports/mutations.csv`: **the report**, every mutant PIT made: those on the listed lines with the changed-lines filter on, every one of the mutated classes with it off. Columns: `sourceFile, mutatedClass, mutator, method, lineNumber, status, killingTest`.
- `target/pit-reports/index.html`: the same data, line by line, for a human to open in a browser.
- `target/mutation-test.log`: PIT's output, for when the run fails.
- `target/mutation-test-install.log`: the last install of the speed-up plugins, for when it failed.

## Mutate whole classes when

Changed lines can miss what a change breaks. Name the files to mutate them whole when:

- the change alters something other code in the class relies on: a field, a constant, a shared private helper, or a condition or return value other methods use;
- the class is code where a missed bug is costly: sign-in, encryption, tokens and secrets, code that writes stored data, code that publishes to a Platform, and Rate Limits;
- the changed lines yield too few mutants, about three or fewer, for the score to say much.

In any whole-class run, named or because only its tests changed, survivors on changed lines are accounted for as in [Acting on a survivor](#acting-on-a-survivor). Survivors on unchanged lines are existing gaps: listing them in the PR accounts for them, and fix only those the change made reachable.

## Speed-ups

Speed-ups make the run faster and never change a verdict (ADR 0018). Before the run, the script prints which were on and, for each that was off, why:

```
Speed-ups on: lighter JIT, grouping; off: changed-lines filter (install failed; see target/mutation-test-install.log)
```

- **Lighter JIT.** PIT's test JVMs run with `-XX:TieredStopAtLevel=1` (`pit.jitFlag` in the `mutation` profile). They spend most of their time starting up, where the full JIT only competes for the cores. PIT times the tests under the same flag, so an infinite loop is still `TIMED_OUT`.
- **Changed-lines filter.** PIT makes mutants only on the lines in `target/mutation-test.lines`, so a class with none of them starts no test JVM. Off, the script drops the other lines' mutants from its report instead, more slowly. `build-tools/changed-lines-filter`.
- **Grouping.** Several mutated classes share each test JVM, which pays the JVM and Spring start-up once for all of them. A class's mutants stay in one mutation unit, but PIT runs a unit's mutants in hash order, so a JVM may switch between classes many times; each switch puts the last class's unmutated bytecode back first. What a mutant did to static state or to a Spring singleton can still reach the next mutants in that JVM. `build-tools/grouping`, on a patched `pitest-entry`.

`build-tools/install` builds the plugins against `pom.xml`'s `pitest.version` and installs them into Maven's local repository, which every worktree shares; the script runs it when the installed version is missing. A speed-up whose install fails is off for that run, and the run goes ahead without it.

**When the speed-ups line says `PIT patch does not apply`, or a speed-up needs PIT's source**, see [pit-patch.md](pit-patch.md).

After changing PIT's version, the `mutation` profile, a speed-up or `scripts/mutation-test`, run `scripts/mutation-test-verdicts`: it compares every mutant's verdict with and without the speed-ups, checks each way one turns off, and checks which classes a test-only change mutates whole. It takes about 7 minutes on CI. Its runs with the speed-ups and the off switch leave their reports in this checkout's `target/`; the others run in a copy and keep each one's logs and reports in `target/mutation-test-verdicts/<run>/`. CI runs it on a pull request that changes one of them. A new speed-up, or a new way for one to be off, is a new entry in its `RUNS`.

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
