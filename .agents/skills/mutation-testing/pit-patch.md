# Fixing the PIT patch

Grouping runs on a `pitest-entry` whose `SettingsFactory.getMutationGrouper()` uses the grouper plugin when exactly one is found, else `DefaultMutationGrouperFactory`. `build-tools/patched-pitest-entry/grouper-plugin.diff` holds that change as a diff against PIT's source, and the install reapplies it with GNU `patch`, no fuzz, to `pom.xml`'s `pitest.version`. Until the diff is fixed, grouping stays off and each run retries the install.

1. Read the failure in `target/mutation-test-install.log`: `patch` names the hunk that failed, `javac` the line that doesn't compile.
2. Unpack the new `SettingsFactory.java` from `~/.m2/repository/org/pitest/pitest-entry/<version>/pitest-entry-<version>-sources.jar` into `a/` and `b/` folders (`org/pitest/mutationtest/config/SettingsFactory.java` under each).
3. Make the same change to `getMutationGrouper()` in `b/`.
4. From the folder holding `a/` and `b/`, write the new diff: `diff -u a/org/pitest/mutationtest/config/SettingsFactory.java b/org/pitest/mutationtest/config/SettingsFactory.java | sed -E '1,2s/\t.*//' > <checkout>/build-tools/patched-pitest-entry/grouper-plugin.diff` (the `sed` drops the timestamps).
5. Done when `build-tools/install` and then `scripts/mutation-test-test` pass.

If PIT has made the grouper pluggable itself, delete `build-tools/patched-pitest-entry` and the `grouping` profile's patched `pitest-entry` instead.
