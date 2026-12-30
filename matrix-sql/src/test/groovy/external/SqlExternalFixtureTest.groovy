package external

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNotNull
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

import org.junit.jupiter.api.Test
import org.opentest4j.TestAbortedException
import org.testcontainers.containers.GenericContainer

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.sql.MatrixSql

import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier

class SqlExternalFixtureTest {

  @Test
  void selectionTrimsNormalizesCaseAndDeduplicates() {
    assertEquals(['postgresql', 'mysql', 'mariadb'],
        SqlExternalFixture.parseSelection(' PostgreSQL , MYSQL,postgresql,  MariaDB '))
    assertEquals(['sqlserver', 'oracle', 'db2'],
        SqlExternalFixture.parseSelection('sqlserver,oracle,db2'))
  }

  @Test
  void blankMissingAndBlankTokenSelectionsRejected() {
    [null, '', '   ', ',', 'postgresql,,mysql', 'postgresql,', ',postgresql'].each { String input ->
      assertThrows(IllegalArgumentException) { SqlExternalFixture.parseSelection(input) }
    }
    SqlExternalFixture fixture = fixtureFor(true)
    fixture.systemProperties.setProperty('sql.test.databases', '  ')
    assertThrows(IllegalArgumentException) { fixture.selectedProfiles() }
  }

  @Test
  void unknownProfileRejectedBeforeDockerOrContainerWork() {
    IllegalArgumentException ex = assertThrows(IllegalArgumentException) {
      SqlExternalFixture.parseSelection('postgresql,bogusdb')
    }
    assertTrue(ex.message.contains('bogusdb'))
    assertTrue(ex.message.contains('postgresql'))

    AtomicInteger dockerChecks = new AtomicInteger()
    AtomicInteger containerBuilds = new AtomicInteger()
    SqlExternalFixture fixture = fixtureFor(true)
    fixture.dockerAvailable = { dockerChecks.incrementAndGet(); false } as Supplier<Boolean>
    fixture.containerBuilder = { a, b -> containerBuilds.incrementAndGet(); null }

    assertThrows(IllegalArgumentException) { fixture.runProfile('bogusdb') }
    assertEquals(0, dockerChecks.get(), 'Unknown profile must be rejected before Docker availability check')
    assertEquals(0, containerBuilds.get(), 'Unknown profile must never start/build a container')

    assertThrows(IllegalArgumentException) { fixture.runProfile('mysql,typo') }
  }

  @Test
  void dockerUnavailableRequireModeThrowsIllegalStateExceptionNeverSkips() {
    SqlExternalFixture fixture = fixtureFor(true)
    fixture.dockerAvailable = { false } as Supplier<Boolean>
    IllegalStateException ex = assertThrows(IllegalStateException) {
      fixture.runProfile('postgresql')
    }
    assertTrue(ex.message.contains('postgresql'))
    assertTrue(ex.message.toLowerCase(Locale.ROOT).contains('docker'))

    SqlExternalFixture throwingFixture = fixtureFor(true)
    throwingFixture.dockerAvailable = { throw new IllegalStateException('socket missing') } as Supplier<Boolean>
    IllegalStateException ex2 = assertThrows(IllegalStateException) {
      throwingFixture.runProfile('mysql')
    }
    assertTrue(ex2.message.contains('socket missing'))
  }

  @Test
  void dockerUnavailableNonRequireModeSkipsWithTestAbortedException() {
    SqlExternalFixture fixture = fixtureFor(false)
    AtomicInteger containerBuilds = new AtomicInteger()
    fixture.dockerAvailable = { false } as Supplier<Boolean>
    fixture.containerBuilder = { a, b -> containerBuilds.incrementAndGet(); null }

    assertThrows(TestAbortedException) { fixture.runProfile('postgresql') }
    assertEquals(0, containerBuilds.get(), 'Skipped Docker pre-flight must not build containers')

    SqlExternalFixture throwingFixture = fixtureFor(false)
    throwingFixture.dockerAvailable = { throw new IllegalStateException('no docker') } as Supplier<Boolean>
    assertThrows(TestAbortedException) { throwingFixture.runProfile('mariadb') }
  }

  @Test
  void unreachableExplicitEndpointRequireModeThrowsIllegalStateException() {
    SqlExternalFixture fixture = fixtureFor(true)
    fixture.systemProperties.setProperty('sql.postgresql.jdbcUrl', 'jdbc:postgresql://127.0.0.1:1/nonexistent')
    fixture.connectionProbe = { 'Connection refused (simulated fast probe)' }
    AtomicInteger runnerCalls = new AtomicInteger()
    fixture.roundTripRunner = { ms, p -> runnerCalls.incrementAndGet() }

    IllegalStateException ex = assertThrows(IllegalStateException) {
      fixture.runProfile('postgresql')
    }
    assertTrue(ex.message.contains('postgresql'))
    assertTrue(ex.message.contains('Connection refused'))
    assertEquals(0, runnerCalls.get())

    SqlExternalFixture throwingProbe = fixtureFor(true)
    throwingProbe.systemProperties.setProperty('sql.postgresql.jdbcUrl', 'jdbc:postgresql://127.0.0.1:1/db')
    throwingProbe.connectionProbe = { throw new IllegalStateException('probe timeout') }
    assertThrows(IllegalStateException) { throwingProbe.runProfile('postgresql') }
  }

  @Test
  void unreachableExplicitEndpointNonRequireModeSkipsWithTestAbortedException() {
    SqlExternalFixture fixture = fixtureFor(false)
    fixture.systemProperties.setProperty('sql.mysql.jdbcUrl', 'jdbc:mysql://127.0.0.1:1/nonexistent')
    fixture.connectionProbe = { 'Connection timed out' }
    assertThrows(TestAbortedException) { fixture.runProfile('mysql') }
  }

  @Test
  void reachableExplicitEndpointRunsRoundTripWithPinnedDriverAndNoDocker() {
    SqlExternalFixture fixture = fixtureFor(true)
    fixture.systemProperties.setProperty('sql.postgresql.jdbcUrl', 'jdbc:postgresql://127.0.0.1:5999/mydb')
    fixture.systemProperties.setProperty('sql.postgresql.user', 'alice')
    fixture.systemProperties.setProperty('sql.postgresql.password', 'secret')
    fixture.systemProperties.setProperty('sql.postgresql.driverVersion', '42.7.8')
    AtomicInteger dockerCalls = new AtomicInteger()
    AtomicInteger containerBuilds = new AtomicInteger()
    fixture.dockerAvailable = { dockerCalls.incrementAndGet(); false } as Supplier<Boolean>
    fixture.containerBuilder = { a, b -> containerBuilds.incrementAndGet(); null }
    fixture.connectionProbe = { Map ep -> assertEquals('jdbc:postgresql://127.0.0.1:5999/mydb', ep.jdbcUrl); null }

    List seen = []
    fixture.roundTripRunner = { MatrixSql ms, SqlExternalProfile profile ->
      seen.add(ms)
      assertEquals(DataBaseProvider.POSTGRESQL, profile.provider)
      assertEquals('org.postgresql:postgresql:42.7.8', ms.connectionInfo.dependency)
      assertEquals('alice', ms.connectionInfo.user)
      assertEquals('secret', ms.connectionInfo.password)
      assertEquals('org.postgresql.Driver', ms.connectionInfo.driver)
    }

    fixture.runProfile('postgresql')
    assertEquals(1, seen.size(), 'Reachable external endpoint must run round trip exactly once')
    assertEquals(0, dockerCalls.get(), 'Explicit external endpoint mode must not require Docker')
    assertEquals(0, containerBuilds.get(), 'Explicit external endpoint mode must not start containers')
  }

  @Test
  void roundTripAssertionErrorPropagatesUnwrappedAndNotSkipped() {
    AssertionError failure = new AssertionError('assertion inside contract')
    [true, false].each { boolean require ->
      SqlExternalFixture fixture = fixtureFor(require)
      fixture.systemProperties.setProperty('sql.mariadb.jdbcUrl', 'jdbc:mariadb://127.0.0.1:3306/test')
      fixture.connectionProbe = { null }
      fixture.roundTripRunner = { ms, p -> throw failure }

      AssertionError thrown = assertThrows(AssertionError) { fixture.runProfile('mariadb') }
      assertSame(failure, thrown, 'Contract AssertionError must propagate unwrapped and never become a skip')
    }
  }

  @Test
  void containerModeRunsAndAlwaysStopsContainerOnFailure() {
    [true, false].each { boolean require ->
      List events = []
      SqlExternalFixture fixture = fixtureFor(require)
      fixture.dockerAvailable = { true } as Supplier<Boolean>
      fixture.connectionProbe = { null }
      fixture.containerBuilder = { p, cfg -> fakeContainer(events, null) }
      AssertionError failure = new AssertionError('container round trip failed')
      fixture.roundTripRunner = { ms, p -> throw failure }

      AssertionError thrown = assertThrows(AssertionError) { fixture.runProfile('mysql') }
      assertSame(failure, thrown)
      assertTrue(events.contains('start'))
      assertTrue(events.contains('stop'), 'Container must be stopped even when round-trip assertion fails')
    }
  }

  @Test
  void containerStartFailureRequireFailsLoudlyNonRequireSkipsOnlyInPreflight() {
    RuntimeException startError = new RuntimeException('exec format error (amd64 emulation missing)')
    SqlExternalFixture requireFixture = fixtureFor(true)
    requireFixture.dockerAvailable = { true } as Supplier<Boolean>
    AtomicInteger runnerCalls = new AtomicInteger()
    requireFixture.containerBuilder = { p, cfg -> fakeContainer([], startError) }
    requireFixture.connectionProbe = { null }
    requireFixture.roundTripRunner = { ms, p -> runnerCalls.incrementAndGet() }

    IllegalStateException ex = assertThrows(IllegalStateException) {
      requireFixture.runProfile('sqlserver')
    }
    assertTrue(ex.message.contains('sqlserver'))
    assertTrue(ex.message.contains('exec format error'))
    assertEquals(0, runnerCalls.get(), 'Round trip must not run if container failed to start')

    SqlExternalFixture optionalFixture = fixtureFor(false)
    optionalFixture.dockerAvailable = { true } as Supplier<Boolean>
    optionalFixture.containerBuilder = { p, cfg -> fakeContainer([], startError) }
    optionalFixture.connectionProbe = { null }
    optionalFixture.roundTripRunner = { ms, p -> runnerCalls.incrementAndGet() }
    assertThrows(TestAbortedException) { optionalFixture.runProfile('sqlserver') }
    assertEquals(0, runnerCalls.get())
  }

  @Test
  void jdbcProbeTimeoutInContainerModeFailsUnderRequire() {
    List events = []
    SqlExternalFixture fixture = fixtureFor(true)
    fixture.jdbcProbeTimeoutSeconds = 0
    fixture.dockerAvailable = { true } as Supplier<Boolean>
    fixture.containerBuilder = { p, cfg -> fakeContainer(events, null) }
    fixture.connectionProbe = { 'database is starting' }
    AtomicInteger runnerCalls = new AtomicInteger()
    fixture.roundTripRunner = { ms, p -> runnerCalls.incrementAndGet() }

    long start = System.currentTimeMillis()
    IllegalStateException ex = assertThrows(IllegalStateException) { fixture.runProfile('postgresql') }
    assertTrue(System.currentTimeMillis() - start < 5000L, 'Injected 0s readiness timeout must fail fast')
    assertTrue(ex.message.contains('database is starting'))
    assertTrue(events.contains('stop'), 'Container failing JDBC readiness must be stopped')
    assertEquals(0, runnerCalls.get())
  }

  @Test
  void systemPropertiesOverrideEnvironmentCredentialsAndUrls() {
    SqlExternalFixture fixture = fixtureFor(true)
    fixture.environment = [
        'SQL_MYSQL_JDBC_URL': 'jdbc:mysql://envhost:3306/envdb',
        'SQL_MYSQL_USER': 'envuser',
        'SQL_MYSQL_PASSWORD': 'envpass'
    ]
    List captured = []
    fixture.connectionProbe = { Map ep -> captured.add([ep.user, ep.password, ep.jdbcUrl]); null }
    fixture.roundTripRunner = { ms, p -> }

    fixture.runProfile('mysql')
    assertEquals(['envuser', 'envpass', 'jdbc:mysql://envhost:3306/envdb'], captured[0])

    fixture.systemProperties.setProperty('sql.mysql.user', 'propuser')
    fixture.systemProperties.setProperty('sql.mysql.password', 'proppass')
    fixture.systemProperties.setProperty('sql.mysql.jdbcUrl', 'jdbc:mysql://prophost:3306/propdb')
    fixture.runProfile('mysql')
    assertEquals(['propuser', 'proppass', 'jdbc:mysql://prophost:3306/propdb'], captured[1])
  }

  @Test
  void profileMetadataIsPinnedAndMatchesCatalogVersions() {
    assertEquals(['postgresql', 'mysql', 'mariadb', 'sqlserver', 'oracle', 'db2'],
        SqlExternalProfile.SUPPORTED_IDS)
    SqlExternalProfile.SUPPORTED_IDS.each { String id ->
      SqlExternalProfile p = SqlExternalProfile.forId(id)
      assertTrue(p.image.contains(':'), "Image must pin a tag for $id: ${p.image}")
      assertFalse(p.image.endsWith(':latest'), "Image must never use latest tag for $id")
      String catalogVersion = System.getProperty("matrix.sql.external.${id}.driverVersion")
      assertNotNull(catalogVersion, "Catalog driver version property must be passed by Gradle for $id")
      assertEquals(catalogVersion, p.driverVersion, "Default driver version for $id must match catalog")
      assertFalse(p.cpuArchitectures.isEmpty())
      assertTrue(p.binaryColumnType.length() > 0)
      assertTrue(p.driverClassName.length() > 0)
    }
    assertEquals(['linux/amd64'], SqlExternalProfile.forId('sqlserver').cpuArchitectures)
    assertFalse(SqlExternalProfile.forId('db2').cpuArchitectures.contains('linux/arm64'))
    assertEquals(['linux/amd64', 'linux/arm64', 'linux/386', 'linux/arm/v5', 'linux/arm/v7', 'linux/ppc64le', 'linux/riscv64', 'linux/s390x'],
        SqlExternalProfile.forId('postgresql').cpuArchitectures)
    assertEquals(['linux/amd64', 'linux/arm64', 'linux/ppc64le', 'linux/s390x'],
        SqlExternalProfile.forId('mariadb').cpuArchitectures)
    assertTrue(SqlExternalProfile.forId('oracle').cpuArchitectures.contains('linux/arm64'))
    assertTrue(SqlExternalProfile.forId('postgresql').underscoreSchemaRegression)
    assertFalse(SqlExternalProfile.forId('mysql').underscoreSchemaRegression)
    assertFalse(SqlExternalProfile.forId('mariadb').underscoreSchemaRegression)
  }

  @Test
  void isRequireModeReadsBooleanPropertyCaseInsensitively() {
    Properties props = new Properties()
    assertFalse(SqlExternalFixture.isRequireMode(props))
    props.setProperty('sql.requireExternalTests', 'TRUE')
    assertTrue(SqlExternalFixture.isRequireMode(props))
    props.setProperty('sql.requireExternalTests', 'false')
    assertFalse(SqlExternalFixture.isRequireMode(props))
  }

  private static SqlExternalFixture fixtureFor(boolean require) {
    SqlExternalFixture fixture = new SqlExternalFixture()
    Properties props = new Properties()
    if (require) {
      props.setProperty('sql.requireExternalTests', 'true')
    }
    fixture.systemProperties = props
    fixture.environment = [:]
    return fixture
  }

  private static GenericContainer fakeContainer(List<String> events, RuntimeException startFailure) {
    [
        start: {
          if (startFailure != null) {
            events.add('start-failed')
            throw startFailure
          }
          events.add('start')
        },
        isRunning: { true },
        stop: { events.add('stop') },
        getHost: { '127.0.0.1' },
        getMappedPort: { int originalPort -> 15432 }
    ] as GenericContainer
  }
}
