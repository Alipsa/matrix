# Logging parser fixture

'se.alipsa.matrix:matrix-logging:0.1.3'

## SLF4J or Logback

Gradle:

```groovy
dependencies {
  implementation platform('org.slf4j:slf4j-bom:2.0.20')
  runtimeOnly 'ch.qos.logback:logback-classic:1.6.10'
  runtimeOnly 'org.slf4j:slf4j-jdk-platform-logging'
  runtimeOnly 'org.apache.logging.log4j:log4j-to-slf4j:2.26.1'
  implementation 'org.slf4j:jul-to-slf4j'
}
```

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
  <dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>jul-to-slf4j</artifactId>
  </dependency>
</dependencies>
```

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

## Log4j 2

Gradle:

```groovy
dependencies {
  runtimeOnly platform('org.apache.logging.log4j:log4j-bom:2.26.1')
  runtimeOnly 'org.apache.logging.log4j:log4j-core'
  runtimeOnly 'org.apache.logging.log4j:log4j-slf4j2-impl'
  runtimeOnly 'org.apache.logging.log4j:log4j-jpl'
  runtimeOnly 'org.apache.logging.log4j:log4j-jul'
}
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

## JUL

Gradle:

```groovy
dependencies {
  runtimeOnly 'org.slf4j:slf4j-jdk14:2.0.20'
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
