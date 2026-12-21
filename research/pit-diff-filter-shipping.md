# PIT diff filter: shipping the jar for option B (#125)

Part of [pit-diff-filter.md](pit-diff-filter.md), which has the answer and the summary tables; the API facts are in [pit-diff-filter-ways.md](pit-diff-filter-ways.md).

The design rule from the issue holds for every option. `scripts/mutation-test` keeps filtering `mutations.csv` ([L92-L110](https://github.com/rahmed12/socialMediaHarvester/blob/5e32e04c35b939ca3765f2bc9eea13113ff40e8a/scripts/mutation-test#L92-L110)), so with or without the jar the verdicts match. The [measured runs](pit-diff-filter.md#measurements) confirm it. PIT fails on an unknown feature, and Maven fails on an unresolvable dependency ([above](pit-diff-filter-ways.md#pits-interceptor-api-1302)). So the pom needs a profile, say `pit-diff-filter`, holding both the plugin dependency and `<features>`. Something must switch that profile on only when the jar is present.

- **Switching by the script (recommended).** The script checks `~/.m2/repository/.../pit-diff-filter-<v>.jar`, installs it if missing, and adds `-Ppit-diff-filter` only when the jar is present.
- **Switching by the pom.** `<activation><file><exists>${user.home}/.m2/repository/...jar</exists>` also works: file activation supports `${user.home}`, but *"properties and values defined in the POM itself are not available"* ([Maven profiles guide](https://maven.apache.org/guides/introduction/introduction-to-profiles.html)). The version would then be written twice, in the path and in the dependency, and a custom `maven.repo.local` would turn it off silently. The script switch has neither problem.

A note on the issue's table: CI does not use `setup-java`'s `cache: maven`. `prepare-build` uses `actions/cache` with a per-job key hashed from the wrapper properties, `pom.xml` and the lockfiles. Label-started agent runs cannot save, and fall back to the `build` job's cache ([`prepare-build/action.yml` L14-L29](https://github.com/rahmed12/socialMediaHarvester/blob/5e32e04c35b939ca3765f2bc9eea13113ff40e8a/.github/actions/prepare-build/action.yml#L14-L29)). GitHub caches cannot be changed once saved, and are deleted after 7 days unused ([GitHub docs](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching)). The `build` job never runs `scripts/mutation-test`, so whichever option is chosen, a jar installed during an agent run is never in a cache the next agent run restores.

### Option 1: public repo + JitPack

JitPack builds a tag on first request, serves it as `com.github.<User>:<repo>:<tag>`, and makes public artifacts immutable after 7 days ([JitPack docs](https://docs.jitpack.io/)). It builds with **Java 8 by default**, so it needs a `jitpack.yml` with `jdk: openjdk17` or later ([building](https://docs.jitpack.io/building/)), which PIT 1.31 requires. The pom adds a `<pluginRepository>` for `https://jitpack.io`, since plugin dependencies resolve from plugin repositories ([POM reference](https://maven.apache.org/pom.html)).

- Coverage: everywhere Maven can reach jitpack.io. In cloud sandboxes with restricted egress, that is unverified.
- Update: change the second repo, tag it, wait for the build, bump the version in the pom.
- PIT upgrade: the jar is compiled against whatever PIT its own repo pins. An API break shows up as a `NoSuchMethodError` or `AbstractMethodError` inside the PIT run. The run fails, and with it the "never fail" rule, until a new tag ships, unless the script retries without the profile.
- Catch: a third-party build service enters the build's supply chain, for every plugin resolution.

### Option 2: public repo + GitHub Releases + `install:install-file`

`install:install-file` needs only `-Dfile`, and it reads the coordinates from the pom inside the jar ([install-file goal](https://maven.apache.org/plugins/maven-install-plugin/install-file-mojo.html)). The download plus SHA-256 check would have to live in three places:

- The devcontainer image. Its Dockerfile is in a **different repo**: `/workspaces/audiobook-ai-docker-image/Dockerfile`, referenced by `.devcontainer/devcontainer.json`. This repo's `Dockerfile` builds the app image, and nothing in it runs PIT ([Dockerfile](https://github.com/rahmed12/socialMediaHarvester/blob/5e32e04c35b939ca3765f2bc9eea13113ff40e8a/Dockerfile)).
- `prepare-build`.
- A SessionStart hook for cloud sessions.

Every release means bumping the URL and hash in all three, and rebuilding the image. A PIT upgrade behaves as in option 1. This option needs no token.

### Option 4: source in this repo, installed on first need (recommended)

<a id="option-4-in-detail"></a>
- **Layout.** `build-tools/pit-diff-filter/pom.xml`, a stand-alone project and not a module, with `pitest-entry` as `provided`, plus `src/main/java/...` and `src/main/resources/META-INF/services/...`.
- **In `scripts/mutation-test`, before PIT:**
  1. If the jar for the current version is not in `~/.m2`, run `./mvnw -q -f build-tools/pit-diff-filter/pom.xml install`.
  2. On success, add `-Ppit-diff-filter "-Dpit-diff-filter.file=$PWD/target/mutation-test.lines"`.
  3. On failure, print one warning line and carry on without the profile.

  `verify-branch` calls the script ([L60](https://github.com/rahmed12/socialMediaHarvester/blob/5e32e04c35b939ca3765f2bc9eea13113ff40e8a/scripts/verify-branch#L60)), so it needs nothing more.
- **Cost.** About 2 s to build and install on this machine with `~/.m2` warm (measured, 1.6 s). On a fresh runner the first build may also download `maven-install-plugin`, since `clean verify` never runs `install` (unverified how long).
- **Coverage.**
  - Devcontainer and every worktree under `/fastbuild`: built once per machine, because `~/.m2` is per user, not per worktree.
  - GitHub runners: built in each job, because of the cache note above.
  - Cloud sessions and fresh clones: built on first run, needing only what Maven already needs.
- **Staleness.** A long-lived `~/.m2` keeps an old jar after the source changes, unless the version changes with it. Either bump `<version>` in the same PR, or have the script install with `install:install-file -Dversion=<git tree hash of build-tools/pit-diff-filter>` after `package` and pass the same value to the main build. Maven's own `${revision}` placeholder would need the Flatten plugin to install correctly ([CI-friendly versions](https://maven.apache.org/guides/mini/guide-maven-ci-friendly.html)).
- **PIT upgrade.** Have the script build the filter against the main pom's PIT version, for example with `-Dpitest.version=` read from `pom.xml`. An API break then shows up as a compile failure at install time, and the script runs without the filter, slower but with correct verdicts. It gets fixed in the same PR as the PIT bump. Neither option 1 nor 2 can do this.
- **Update effort.** One PR in one repo. No release, URL, checksum or image rebuild.
