---
name: mutation-testing
description: Mutation-test the staged changes with PIT and account for every surviving mutant.
disable-model-invocation: true
---

# Mutation testing the staged changes

A **mutant** is a small change PIT makes to a compiled class (a flipped condition, a removed call, a changed return). A **survivor** is a mutant the tests stayed green through: a review comment on the **test**, not the code.

This runs only on what is staged: the staged `src/main/java` classes, with only the mutants on staged lines reported. Never run it over the whole codebase.

## Steps

1. Stage the change to test (`git add`). Unstaged edits to a staged file shift its line numbers, so stage them or stash them first; the script refuses to run otherwise.
2. Run `scripts/mutation-staged`. It runs PIT (`-Pmutation`) on the staged classes against the tests named after them (`<package>.<Class>*Test`), then prints one line per mutant on a staged line that is not killed, and the counts by status on staged lines:

   ```
   src/main/java/.../model/CountedRateLimit.java:25  SURVIVED     NegateConditionalsMutator  negated conditional
   Mutants on staged lines: 3 KILLED, 2 SURVIVED
   ```

   Every mutant `NO_COVERAGE` usually means no test matched. When the class's tests have other names, pass them: `scripts/mutation-staged --tests 'com.harvester.socialmediaharvester.service.RateLimitServiceTest'` (comma-separated globs). It exits 0 with survivors too; non-zero means it refused to run or PIT failed (a compile error, say), with PIT's output in `target/mutation-staged.log`.
3. Account for every line it prints (statuses below). Done when each `SURVIVED` and `NO_COVERAGE` line is either killed by a tightened test (rerun to see it gone) or stated, in your report, as behaviour that is unspecified and accepted.

## The statuses

| Status | Meaning |
| --- | --- |
| `SURVIVED` | A test ran the mutated code and passed. **Act on it.** |
| `NO_COVERAGE` | No test ran the mutated line. **Act on it.** |
| `KILLED`, `TIMED_OUT` | A test caught the change. Not printed. |
| `MEMORY_ERROR`, `RUN_ERROR`, `NON_VIABLE`, `NOT_STARTED`, `STARTED` | PIT could not test the mutant. Not a signal about your tests; printed so a run that tested nothing is visible. |

## The report

`target/pit-reports/` holds the last run (`clean` deletes it):

- `mutations.xml`: every mutant of the staged classes, staged lines or not. Each `<mutation>` has the attribute `status` and the elements `sourceFile`, `mutatedClass`, `mutatedMethod`, `lineNumber`, `mutator`, `description`, `killingTest`.
- `index.html`: the same, line by line, for a person to open in a browser.
