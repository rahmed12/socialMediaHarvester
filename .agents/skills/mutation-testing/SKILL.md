---
name: mutation-testing
description: "Mutation-test Java classes with PIT, then read the report: list the surviving mutants and locate each one in the source. Use when asked to mutation-test a change or a file, or which mutants survived."
disable-model-invocation: true
---

# Mutation testing with PIT

PIT lives in the `mutation` Maven profile, so `./mvnw verify` and CI never run it. Run it on the classes you were asked about, against their tests:

```bash
./mvnw -q -Pmutation -Dskip.npm test-compile pitest:mutationCoverage \
  -DtargetClasses='com.harvester.socialmediaharvester.model.CountedRateLimit' \
  -DtargetTests='com.harvester.socialmediaharvester.service.RateLimitServiceTest'
```

Both take comma-separated class names or globs (`…model.*`). Always set `targetClasses`: the whole codebase takes far too long. Every mutant `NO_COVERAGE` usually means `targetTests` missed the class's real tests.

Each run replaces `target/pit-reports/`, and `clean` deletes it:

- `target/pit-reports/mutations.csv`: **the report**, one mutant per row, and the file to query.
- `target/pit-reports/index.html`: the same data, line by line, for a human to open in a browser.

## The survivors

Every run, start here:

```bash
awk -F, '$6 == "SURVIVED" || $6 == "NO_COVERAGE" { n = split($3, m, "."); print $2 ":" $5 "  " $4 "  " m[n] "  " $6 }' \
  target/pit-reports/mutations.csv
```

```
com.harvester.socialmediaharvester.model.CountedRateLimit:25  limitFor  NegateConditionalsMutator  SURVIVED
```

Each line is one change to the compiled code that the suite stayed green through: the class and line, the method, and the mutator (what PIT changed). To see the original, read that line of the source file. The CSV columns are `sourceFile, mutatedClass, mutator, method, lineNumber, status, killingTest`.

## The statuses

`status` decides whether a mutant is your problem:

| Status | Meaning |
| --- | --- |
| `SURVIVED` | A test ran the mutated code and passed. **Act on it.** |
| `NO_COVERAGE` | No test ran the mutated code at all. **Act on it.** |
| `KILLED`, `TIMED_OUT` | A test caught the change. `killingTest` names it. |
| `MEMORY_ERROR`, `RUN_ERROR`, `NON_VIABLE` | PIT could not test the mutant. Not a signal about your tests. |

## Acting on a survivor

A survivor is a review comment on the **test**, not on the implementation: the behaviour changed and the suite did not notice. For each one, either tighten the test until it fails against the mutant, or state why that behaviour is unspecified and the mutant is accepted.

Done when every `SURVIVED` and `NO_COVERAGE` mutant in the report is accounted for.
