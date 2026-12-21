# Logging setup

Matrix itself does not require a logging framework. Matrix code logs through
`se.alipsa.matrix.core.util.Logger`, which is backed by the JDK `System.Logger`
facade.

Some Matrix modules use third-party libraries that log through SLF4J, Log4j,
JUL (`java.util.logging`), or JPL (JDK Platform Logging / `System.Logger`).
Those libraries may warn about missing logging providers if your application
does not choose a logging backend. The fix is to choose one backend and route
the other logging APIs into it.

## Groovy scripts and small tools

For Groovy scripts, the simplest option is to grab `matrix-logging` alongside
the Matrix modules you use. `systemClassLoader=true` is required so SLF4J can
discover the grabbed provider and Log4j bridge:

```groovy
@GrabConfig(systemClassLoader=true)
@Grab('se.alipsa.matrix:matrix-core:3.9.1')
@Grab('se.alipsa.matrix:matrix-logging:0.1.3')
import se.alipsa.matrix.core.Matrix
```

`matrix-logging` provides a lightweight SLF4J default using `slf4j-simple`,
and routes Log4j API calls from third-party libraries to SLF4J. Grape and
`groovy -cp` load dependencies after the JVM has selected its
`System.LoggerFinder`, so Matrix `System.Logger` calls continue to use the JDK's
default JUL backend in this script setup. JPL routing through SLF4J requires
`matrix-logging` and its runtime dependencies on the JVM launch classpath, for
example through a Gradle or Maven build, `java -cp`, or the `CLASSPATH`
environment variable when launching with `java`. The `groovy` launcher does not
qualify: neither `groovy -cp` nor `CLASSPATH` places entries on the JVM launch
classpath.

Do not use `matrix-logging` in an application that already configures a logging
backend. Its runtime dependencies include `slf4j-simple` and
`log4j-to-slf4j`, which can silently introduce a second SLF4J provider or a
bridge that conflicts with the application's backend. Use one of the explicit
setups below instead.

Do not install bridges in both directions. For example:

- Do not combine `log4j-to-slf4j` with `log4j-slf4j2-impl`.
- Do not combine `jul-to-slf4j` with `slf4j-jdk14`.
- Use exactly one SLF4J provider, such as Logback, `slf4j-simple`, or
  `log4j-slf4j2-impl`.

The examples below use concrete dependency versions to make the setup
copy-pasteable. If your application already manages logging versions through a
platform or framework, use those managed versions instead.

## SLF4J or Logback

Use this when your application standardizes on SLF4J, typically with Logback as
the runtime implementation.

Gradle:

```groovy
dependencies {
  implementation platform('org.slf4j:slf4j-bom:2.0.20')
  runtimeOnly 'ch.qos.logback:logback-classic:1.6.10'

  // Route Matrix System.Logger/JPL calls to SLF4J.
  runtimeOnly 'org.slf4j:slf4j-jdk-platform-logging'

  // Route Log4j API calls from third-party libraries to SLF4J.
  runtimeOnly 'org.apache.logging.log4j:log4j-to-slf4j:2.26.1'

  // Optional: route JUL calls to SLF4J. Requires installing SLF4JBridgeHandler
  // at application startup.
  implementation 'org.slf4j:jul-to-slf4j'
}
```

The Gradle examples use `implementation`, available with the `java`, `groovy`,
and `application` plugins. A library may use `api` for the JUL bridge and SLF4J
BOM to expose them to consumers, but `api` requires the `java-library` plugin:

```groovy
plugins {
  id 'java-library'
}
```

The JUL dependency and initialization are optional. If your application uses JUL,
install the bridge before application logging starts. Direct startup calls need
compile visibility (`implementation` in Gradle, default compile scope in Maven):

```groovy
import org.slf4j.bridge.SLF4JBridgeHandler

SLF4JBridgeHandler.removeHandlersForRootLogger()
SLF4JBridgeHandler.install()
```

Maven:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.slf4j</groupId>
      <artifactId>slf4j-bom</artifactId>
      <version>2.0.20</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
<dependencies>
  <dependency>
    <groupId>ch.qos.logback</groupId>
    <artifactId>logback-classic</artifactId>
    <version>1.6.10</version>
    <scope>runtime</scope>
  </dependency>
  <dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-jdk-platform-logging</artifactId>
    <scope>runtime</scope>
  </dependency>
  <dependency>
    <groupId>org.apache.logging.log4j</groupId>
    <artifactId>log4j-to-slf4j</artifactId>
    <version>2.26.1</version>
    <scope>runtime</scope>
  </dependency>
  <!-- Optional: route JUL calls to SLF4J. Requires installing SLF4JBridgeHandler. -->
  <dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>jul-to-slf4j</artifactId>
  </dependency>
</dependencies>
```

For Logback, optionally place this complete `logback.xml` on the application
runtime classpath (for example in `src/main/resources`):

```xml
<configuration>
  <contextListener class="ch.qos.logback.classic.jul.LevelChangePropagator">
    <resetJUL>true</resetJUL>
  </contextListener>
  <appender name="STDERR" class="ch.qos.logback.core.ConsoleAppender">
    <target>System.err</target>
    <encoder><pattern>%level %logger - %msg%n</pattern></encoder>
  </appender>
  <root level="INFO"><appender-ref ref="STDERR"/></root>
</configuration>
```

`LevelChangePropagator` keeps JUL levels aligned with Logback and reduces the
[overhead of disabled JUL statements](https://www.slf4j.org/legacy.html#jul-to-slf4j).
When upgrading old Logback configurations, legacy Janino `<if condition="...">`
expressions fail starting with [Logback 1.5.37](https://logback.qos.ch/news.html),
including all 1.6.x releases. Migrate to
[`<condition>` processing](https://logback.qos.ch/manual/configuration-conditional.html).

Do not add `slf4j-jdk14` or `log4j-slf4j2-impl` in this setup.

## Log4j 2

Use this when your application standardizes on Log4j 2.

Gradle:

```groovy
dependencies {
  runtimeOnly platform('org.apache.logging.log4j:log4j-bom:2.26.1')

  // Log4j implementation.
  runtimeOnly 'org.apache.logging.log4j:log4j-core'

  // Route SLF4J calls from third-party libraries to Log4j.
  runtimeOnly 'org.apache.logging.log4j:log4j-slf4j2-impl'

  // Route Matrix System.Logger/JPL calls to Log4j.
  runtimeOnly 'org.apache.logging.log4j:log4j-jpl'

  // Optional: route JUL calls to Log4j.
  runtimeOnly 'org.apache.logging.log4j:log4j-jul'
}
```

If you add `log4j-jul`, activate it before JUL initializes:

```bash
-Djava.util.logging.manager=org.apache.logging.log4j.jul.LogManager
```

Maven:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.apache.logging.log4j</groupId>
      <artifactId>log4j-bom</artifactId>
      <version>2.26.1</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
<dependencies>
  <dependency>
    <groupId>org.apache.logging.log4j</groupId>
    <artifactId>log4j-core</artifactId>
    <scope>runtime</scope>
  </dependency>
  <dependency>
    <groupId>org.apache.logging.log4j</groupId>
    <artifactId>log4j-slf4j2-impl</artifactId>
    <scope>runtime</scope>
  </dependency>
  <dependency>
    <groupId>org.apache.logging.log4j</groupId>
    <artifactId>log4j-jpl</artifactId>
    <scope>runtime</scope>
  </dependency>
  <dependency>
    <groupId>org.apache.logging.log4j</groupId>
    <artifactId>log4j-jul</artifactId>
    <scope>runtime</scope>
  </dependency>
</dependencies>
```

Do not add `log4j-to-slf4j` in this setup. That bridge sends Log4j API calls
to SLF4J, while `log4j-slf4j2-impl` sends SLF4J calls back to Log4j.

## JUL

Use this when your application wants to keep the JDK `java.util.logging`
backend. Matrix `System.Logger` calls use the JDK backend by default, so no
extra bridge is needed for Matrix itself.

Gradle:

```groovy
dependencies {
  // Route SLF4J calls from third-party libraries to JUL.
  runtimeOnly 'org.slf4j:slf4j-jdk14:2.0.20'

  // Route Log4j API calls from third-party libraries to JUL.
  runtimeOnly 'org.apache.logging.log4j:log4j-to-jul:2.26.1'
}
```

Maven:

```xml
<dependencies>
  <dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-jdk14</artifactId>
    <version>2.0.20</version>
    <scope>runtime</scope>
  </dependency>
  <dependency>
    <groupId>org.apache.logging.log4j</groupId>
    <artifactId>log4j-to-jul</artifactId>
    <version>2.26.1</version>
    <scope>runtime</scope>
  </dependency>
</dependencies>
```

Do not add `jul-to-slf4j`, `log4j-jul`, or `log4j-jpl` in this setup.

## Quick choice

- For Groovy applications, SLF4J with Logback is usually the most natural
  choice.
- For larger applications already using Log4j 2, use the Log4j 2 setup.
- For small tools or environments that prefer only JDK dependencies, use JUL.

References:

- SLF4J: https://www.slf4j.org/
- SLF4J JDK Platform Logging integration: https://central.sonatype.com/artifact/org.slf4j/slf4j-jdk-platform-logging
- SLF4J bridges: https://slf4j.org/legacy.html
- Log4j installation and bridges: https://logging.apache.org/log4j/2.x/manual/installation.html
