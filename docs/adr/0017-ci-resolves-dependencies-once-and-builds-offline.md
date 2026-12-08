# ADR-0017: CI resolves dependencies in one job and builds offline

- **Status:** Accepted
- **Date:** 2026-12-07

## Context

Maven Central answers `429 Too Many Requests` when one client downloads too much in a short time, and GitHub's
runners share their addresses. Two earlier steps did not stop the failures:

- Maven Resolver's retry handler (`.mvn/maven.config`: 6 attempts, 10 s to 5 minutes apart, on 429 and 503).
- One job (`dependencies`) that downloads everything into a cache that the build and end-to-end jobs restore.

The logs of the failed runs since then show two causes:

| Where | What was downloaded | Why it reached Maven Central |
| --- | --- | --- |
| build job, twice (PRs 25 and 32) | `spring-boot-starter-parent:xml:site:4.1.3`, which does not exist | PMD looks up the parent's site descriptor while it writes its report. The dependencies job ran with `-Dpmd.skip`, so the lookup never happened there, and the build job asked Maven Central again. |
| dependencies job, once (a main run) | `bcpkix-jdk18on:pom:1.85`, a new dependency | A changed pom has to be resolved somewhere; the retries ran out. |

Every network access in the build jobs is a chance to be rate limited, and nothing showed that the cache was
incomplete until a 429 happened to hit.

## Decision

**Only the dependencies job talks to Maven Central, and it runs the build's own goals.** It runs `verify` with the
e2e profile, with Checkstyle, PMD, CPD and SpotBugs switched on, so every plugin, plugin dependency and report
descriptor is resolved the way the build resolves it. Tests are filtered by a JUnit tag no test carries
(`-Dgroups=ci-dependency-resolution-only`): Surefire and Failsafe resolve their JUnit Platform provider and scan the
test classes but run nothing. `-Dtest=...` does not work for this: with no matching class, Surefire stops before it
resolves the provider (tried: the provider was missing, and the offline build failed on it). JaCoCo is skipped,
because zero tests would fail its coverage gate; its agent is a plugin dependency and is resolved anyway.

**The build and end-to-end jobs run Maven offline (`-o`)** and restore only the exact cache the dependencies job
saved for these poms (`fail-on-cache-miss`). They cannot be rate limited. If the dependencies job ever misses
something, the build fails at once with Maven's "offline mode" error, naming the artifact, instead of a 429 some
runs later. A missing artifact that Maven already recorded as absent (the site descriptor above) is not looked up
again offline; the analysis passes.

**A failed resolution keeps what it downloaded.** It is saved under a key of its own (`...-partial-<run>-<attempt>`),
which the next run restores through the key prefix, so a rerun downloads only the rest. The build jobs never restore
it. `MAVEN_CACHE_VERSION` is part of every key and changes **only when the resolution command changes and no pom
does** (amended 2026-12-08; see the amendment for why). A changed pom already gives a new exact key, so the
dependencies job runs the new command anyway, starting from the newest older cache.

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **Resolve once with the build's goals, build offline (chosen)** | One job reaches the network, and only when a pom changed; no external service or secret; an incomplete cache fails visibly | A changed pom is still resolved from Maven Central and can still be rate limited (with retries and a partial cache for the rerun) |
| `dependency:go-offline` | One command | Incomplete: it does not resolve what plugins resolve at run time (test providers, PMD's site descriptor, reactor modules), so it would not have prevented either failure |
| A mirror (for example Google's copy of Maven Central) | Its own rate limits | A third party in the supply chain, which also serves the checksums, so there is no independent check; new releases may arrive later. Running our own repository manager (Nexus, Artifactory) is not practical for this project |
| More retries | Simple | Already in place; the retries ran out |

A mirror stays the next step if the dependencies job itself keeps hitting 429.

## Consequences

- The dependencies job takes longer when it runs (it also runs the analysis), but it runs only when a pom changes.
- A plugin that resolves something at run time in a step the dependencies job does not run (for example a new
  report or a new profile) fails the offline build. The fix is to run that step in the dependencies job and, if no
  pom changes with it, change `MAVEN_CACHE_VERSION`.
- Docker images for Testcontainers still come from Docker Hub. This decision covers Maven only.
- Local builds are unchanged; nothing in the poms depends on the CI cache.

## Verification

- Locally, from an empty local repository in a separate worktree: the resolution command succeeded, then
  `-o -DskipTests verify`, `-o verify` (all unit and integration tests) and the offline end-to-end command passed
  with no network access. Before the tag filter, the offline test run failed on `surefire-junit-platform`
  ("Cannot access central in offline mode"), which is the failure mode this decision wants.
- In CI, the pull request ran with no cache for the new key, so its dependencies job resolved everything from
  nothing and the build and end-to-end jobs passed offline on Linux, where plugins such as protoc download
  platform-specific artifacts that a macOS run cannot check.

## Amendments

- **2026-12-08: the SonarCloud analysis, and when the cache version changes.** The SonarCloud analysis (job
  "SonarCloud analysis", after the build and panel jobs) runs offline as well: it restores the same exact cache,
  compiles and analyses. The plugin is resolved in the dependencies job by its `sonar:help` goal, which loads the
  plugin and everything it depends on but analyses nothing; the analysers and the scanner's runtime come from
  SonarCloud, not from Maven Central.

  Following the old rule, that pull request first raised `MAVEN_CACHE_VERSION` to `v3`. No `v3` cache existed, so the
  dependencies job had to download everything again, starting with Maven itself, and Maven Central refused the
  wrapper's download of the Maven distribution in both runs, three times each within a second (the wrapper does not
  print the status; a file that answers 200 elsewhere and is refused that fast from the runners' addresses points to
  the rate limit). The bump was not needed: the same pull request changed the poms, so the exact key changed anyway,
  and the `v2` prefix would have restored the old cache and left only the new plugin to download. Three changes
  follow:
  - **The rule:** `MAVEN_CACHE_VERSION` changes only when the resolution command changes and no pom does. Only then
    could an exact key written by the older command still match and skip the new command. With a pom change, a new
    version gains nothing and throws away everything downloaded so far, which is exactly what invites a 429. The
    pull request went back to `v2`.
  - **Maven has a cache of its own** (`~/.m2/wrapper`, keyed by `.mvn/wrapper/maven-wrapper.properties` alone). It
    was in the repository cache before, but only under that cache's key, so a new version lost it too. Now only a
    new Maven version downloads Maven.
  - **Spaced retries for the wrapper:** the step tries once, then again after 30, 60 and 120 seconds, in case a rate
    limit lifts within minutes. The old retries were 15 seconds apart.

  This is the third 429 in the dependencies job (the first two were artifacts after a pom change). A mirror stays the
  next step if the job keeps being refused with these changes in place.

- **2026-12-09, Docker builds in CI (ADR-0024).** The compose smoke job builds the services' images from source inside
  Docker, where the runner's `~/.m2` is out of reach and the build cache starts empty. It restores the exact cache
  like the other jobs and hands `~/.m2` to the build as the named context `maven-seed` (`compose.ci.yml`); the root
  `Dockerfile` copies it into its Maven cache before building, and the build argument `MAVEN_OFFLINE` runs Maven
  with `--offline`, as in the other jobs. Locally the context stays an empty stage and Maven runs online.
