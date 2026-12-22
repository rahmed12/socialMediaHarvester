# Mutation-test speed-ups patch PIT at install time, from `build-tools/`

`scripts/mutation-test` runs PIT with three speed-ups: the lighter JIT (`-XX:TieredStopAtLevel=1` on PIT's test JVMs), the changed-lines filter (a PIT feature that makes mutants only on the changed lines), and grouping (several mutated classes share each test JVM). Most of a run is each test JVM starting up, bringing up Spring and running the covering tests once unmutated, and that is what they cut: on #104's change, 193 s became 64 s with identical verdicts (#125). A speed-up never changes a verdict. The script still filters PIT's report to the changed lines, and `MUTATION_TEST_SPEEDUPS=off` switches all three off, so a run is plain PIT on `pom.xml`'s version, to check a verdict against.

Grouping needs one change inside PIT: `SettingsFactory.getMutationGrouper()` always returns PIT's default grouper, although PIT loads grouper plugins. We keep that change as a diff against PIT's source. At install time it is applied to the configured version's `pitest-entry` sources, the one class is compiled and tested, and the patched `pitest-entry` is installed under our own version, which the `grouping` profile picks by version. A PIT upgrade is then only a `pitest.version` change. When the diff stops applying, only grouping turns off, and the run says so.

The plugins and the patch live in `build-tools/`, a Maven project of its own outside the app's build: they belong on PIT's classpath, not the app's, and `./mvnw verify` never builds them. `build-tools/install` builds them against `pom.xml`'s PIT version and installs them into the local Maven repository when that version is missing, so a PIT change that breaks one shows up at install time, where the script runs on without it, and not inside the PIT run.

Considered and not chosen:
- **PIT's default grouping, one mutated class per test JVM.** Every class pays the JVM's start-up again.
- **Asking PIT upstream to make the grouper pluggable.** Not for now. If PIT does, the patch module and the profile's patched `pitest-entry` go.
- **A fork of PIT.** A release of all of PIT on every upgrade, for a one-method change the diff reapplies by itself.
- **A full copy of `SettingsFactory` placed first on the plugin's classpath** (#125's prototype). It depends on classpath order and pins the rest of the class to one PIT version.
- **The script passing `excludedMethods`, with no plugin.** It keeps whole changed methods and reads line numbers from `javap` output, which is meant for people.
- **`withHistory`.** Open-source PIT has no history implementation, and turning it on is an error.
- **Arcmutate's git integration.** A paid licence per named user and package.
- **`pitest-git-changes-plugin`.** It drops changed-line mutants in nested classes.
- **Shipping the plugins from a second repository**, through JitPack or GitHub Releases. Two repositories and a release per change, and a PIT change that breaks a plugin fails the PIT run.
- **A JUnit plugin that skips the unmutated pre-run.** It changed one verdict on #104.
- **One shared PostgreSQL, lazy beans, the JDK AOT cache, `-XX:+UseSerialGC`.** Little or no gain, or start-up broke.

The cost: with grouping, what a mutant did to static state or to a Spring singleton in a cached context can reach the next mutants in the same JVM. Only the bytecode is reset between classes. `scripts/mutation-test-verdicts` compares the verdicts with and without the speed-ups on a fixed set of classes.
