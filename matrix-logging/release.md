# Matrix Logging release history

## v0.1.3 (unreleased)
- Upgrade dependencies:
  - org.slf4j:slf4j-bom 2.0.19 -> 2.0.20, aligning all SLF4J artifacts including transitive slf4j-api
- Correct the optional JUL bridge examples to use compile-visible dependencies when startup code calls SLF4JBridgeHandler
- Refresh guide examples to SLF4J 2.0.20 and Logback 1.6.10; align SLF4J with its BOM in both Gradle and Maven
- Document optional Logback JUL level propagation and migration from removed Janino conditional expressions
- Harden launch-classpath Log4j routing tests to detect fallback logging when the SLF4J bridge is missing
- Expand contributor documentation checks to validate logging dependency versions and compile the actual guide examples in dedicated CI jobs

## v0.1.2, 2026-09-22
- Document that Groovy scripts require `@GrabConfig(systemClassLoader=true)` for SLF4J provider and Log4j bridge discovery
- Clarify that JPL/System.Logger routing requires dependencies on the JVM launch classpath and is unavailable through Grape or `groovy -cp`
- Warn applications with an existing logging backend against using the convenience module transitively
- Add a documentation-version check to prevent the README and logging guide from drifting from the documented release versions
- Enable Spotless for Java-only subprojects, including `matrix-logging`
- Correct the launch-classpath smoke test's documented scope
- Dependency updates:
  - org.slf4j:slf4j-bom 2.0.18 -> 2.0.19
  - org.slf4j:slf4j-jdk-platform-logging 2.0.18 -> 2.0.19
  - org.slf4j:slf4j-simple 2.0.18 -> 2.0.19

## v0.1.1, 2026-07-10
- Dependency updates:
  - org.apache.logging.log4j:log4j-to-slf4j 2.25.3 -> 2.26.1
  - org.slf4j:slf4j-bom 2.0.17 -> 2.0.18
- Fix stale slf4j/log4j versions and matrix-core version in docs/logging.md and the README `@Grab` example, left behind by the dependency updates above
- Add a smoke test verifying System.Logger and Log4j API calls are actually routed through to slf4j-simple output

## v0.1.0, 2026-07-04
- Initial version: optional convenience module wiring a default SLF4J-based logging setup (`slf4j-simple`, `slf4j-jdk-platform-logging`, `log4j-to-slf4j`) for Groovy scripts and small tools using Matrix
- Fix broken POM/license/SCM URLs
