[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-logging/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-logging)

# Matrix Logging

`matrix-logging` is an optional convenience module for Groovy scripts and small
tools using Matrix.

Matrix itself does not require a logging framework. Matrix code logs through the
JDK `System.Logger` facade, and project/application users can wire logging to
SLF4J, Log4j 2, or JUL as they prefer. Some Matrix modules use third-party
libraries that log through SLF4J or Log4j, though, and Groovy script users often
expect those dependencies to work without extra logging setup.

This module provides a simple SLF4J-based default when its dependencies are on
the application classpath:

- `slf4j-simple` as the lightweight SLF4J provider
- `slf4j-jdk-platform-logging` to route Matrix `System.Logger` calls to SLF4J
- `log4j-to-slf4j` to route Log4j API calls from third-party libraries to SLF4J

## Groovy scripts

Grab this module alongside the Matrix modules you use. `systemClassLoader=true`
is required so SLF4J can discover the grabbed provider and Log4j bridge:

```groovy
@GrabConfig(systemClassLoader=true)
@Grab('se.alipsa.matrix:matrix-core:3.9.1')
@Grab('se.alipsa.matrix:matrix-logging:0.1.3')
import se.alipsa.matrix.core.Matrix
```

Grape and `groovy -cp` load dependencies after the JVM has selected its
`System.LoggerFinder`. Consequently, this script setup routes SLF4J and Log4j
API calls to `slf4j-simple`, but Matrix `System.Logger` calls continue to use
the JDK's default JUL backend. To route JPL/System.Logger calls through SLF4J,
put `matrix-logging` and its runtime dependencies on the JVM launch classpath,
for example with a Gradle or Maven build, `java -cp`, or the `CLASSPATH`
environment variable when launching with `java`. The `groovy` launcher does not
qualify: neither `groovy -cp` nor `CLASSPATH` places entries on the JVM launch
classpath.

## Gradle

```groovy
dependencies {
  implementation(platform('se.alipsa.matrix:matrix-bom:3.0.0'))
  implementation('se.alipsa.matrix:matrix-core')
  runtimeOnly('se.alipsa.matrix:matrix-logging')
}
```

For full applications, prefer wiring your logging backend explicitly. See
[Logging setup](../docs/logging.md) for SLF4J/Logback, Log4j 2, and JUL
examples. Do not depend on `matrix-logging` from an application that already
configures a logging backend: it transitively adds `slf4j-simple` and
`log4j-to-slf4j`, which can introduce a second provider or a routing loop.

## Contributor verification

Use JDK 21 and the repository Gradle wrapper:

```bash
./gradlew :logging-docs:codenarcMain :logging-docs:codenarcTest
./gradlew :logging-docs:spotlessCheck :matrix-logging:spotlessCheck
./gradlew :matrix-logging:check --configuration-cache-problems=fail
bash scripts/check-logging-task-graph.sh
```

`check` runs the smoke tests, `testMissingLog4jBridge` (positive and negative
child-JVM routing checks), `checkDocumentedVersion` (guide/README/BOM/catalog
consistency), and `testLoggingDocumentation` (shared parser and Gradle TestKit
fixtures). These checks work offline once their ordinary build dependencies are
cached. The checker uses Gradle's bundled Groovy and a Java parser; it does not
fetch release metadata or resolve the guide's logging examples.

To compile and run the actual guide snippets with Gradle and Maven:

```bash
./gradlew :matrix-logging:testLoggingDocExamples
```

This explicit opt-in task requires JDK 21, Maven **3.9.9 or newer** on `PATH`,
and network access to Maven Central and build-plugin repositories on a cold
cache. It is intentionally outside `check`. It extracts dependencies, startup
code and Logback configuration from [the guide](../docs/logging.md), generates
projects under `build/logging-doc-examples`, and checks JUL delivery, SLF4J
version alignment, and expected compilation failures with the original runtime
scope. Per-process logs, including a derived Maven dependency tree without the
SLF4J BOM, stay in that directory for diagnosis. Generated fixture projects may
be replaced on each invocation; no flags or parameters are required.

The `Matrix logging` workflow runs both checks on relevant pull requests, every
Monday, and manually. Logback is tracked for dependency updates through a
resolvable, non-consumable `docsOnly` configuration. It is excluded from this
module's runtime dependencies and published metadata. During release review,
run `./gradlew :matrix-logging:dependencyUpdates` and review stable upstream
releases, excluding alpha, beta, milestone, RC, preview, early-access and
SNAPSHOT versions.

To compare configuration overhead, use
`bash scripts/profile-logging-configuration.sh before` and repeat with `after`
after the included plugin has been built. The optional label defaults to
`sample`; it accepts letters, digits, underscores and hyphens. The script also
requires Python 3 (standard library only). It saves all Gradle logs and profile
reports under `build/reports/logging-configuration/<label>` and prints five-run
medians. Compare warm uncached medians; revisit the build-logic design if the
increase exceeds the larger of 25% of the baseline or 150 ms. Cache-hit timings
are a sanity check. Use the same JDK and machine, keep dependencies cached, and
avoid concurrent profiling builds. The preparation run is excluded; this does
not measure initial plugin compilation.
