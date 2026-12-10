---
name: mutation-testing
description: Running PIT mutation tests on Java changes and reading the report — list the surviving mutants and locate each one in the source. Use at the end of a change to check its tests, after `scripts/mutation-test`, or when asked which mutants survived.
---

# Mutation testing with PIT

PIT lives in the `mutation` Maven profile, so `./mvnw verify` and CI never run it. Run it through the script, which scopes it to your change:

```bash
scripts/mutation-test                      # the staged src/main/java changes; mutants on staged lines only
scripts/mutation-test src/main/java/.../Foo.java   # whole files, staged or not
scripts/mutation-test --tests '<glob>'     # tests to run when they aren't named <Class>*Test
scripts/mutation-test --report             # reprint the last run's survivors, no rerun
```

Under the hood it is `./mvnw -Pmutation -Dskip.npm test-compile pitest:mutationCoverage -DtargetClasses=… -DtargetTests=…`. Never run that without `targetClasses`: the whole codebase takes far too long.

Staged mode refuses when a staged file also has unstaged edits, since they shift the line numbers. Every mutant `NO_COVERAGE` usually means no test matched `<Class>*Test`: pass the real tests with `--tests` (comma-separated globs).

## The report

Each run replaces `target/pit-reports/` (`clean` deletes it):

- `target/pit-reports/mutations.xml` — **the report**: every mutant of the targeted classes, the file to query.
- `target/pit-reports/index.html` — the same, line by line, for a human to open in a browser.
- `target/mutation-test.log` — PIT's output, for when the run fails.

## The survivors

The script prints them, one per line, then the counts and the mutation score:

```
src/main/java/.../model/CountedRateLimit.java:25  SURVIVED     NegateConditionalsMutator  negated conditional
Mutants: 3 KILLED, 2 SURVIVED; score 60%
```

Each line is one change to the compiled code that the suite stayed green through. `description` says what PIT changed; read that line of the file to see the original. In `mutations.xml`, a `<mutation>` also has `mutatedMethod`, `killingTest` and `succeedingTests`.

## The statuses

| Status | Meaning |
| --- | --- |
| `SURVIVED` | A test ran the mutated code and passed. **Act on it.** |
| `NO_COVERAGE` | No test ran the mutated line. **Act on it.** |
| `KILLED`, `TIMED_OUT` | A test caught the change. Not printed. |
| `MEMORY_ERROR`, `RUN_ERROR`, `NON_VIABLE` | PIT could not test the mutant. Not a signal about your tests. |

## Acting on a survivor

A survivor is a review comment on the **test**, not on the implementation: the behaviour changed and the suite did not notice. For each one, either tighten the test until it fails against the mutant, or state why that behaviour is unspecified and the mutant is accepted.

The score is information for you, not a gate: don't chase 100% with tests that pin down nothing real. Report the score before and after.

Done when every `SURVIVED` and `NO_COVERAGE` mutant printed is accounted for.
