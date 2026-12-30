package external

import static org.junit.jupiter.api.Assumptions.assumeTrue

import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.JdbcDatabaseContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.mariadb.MariaDBContainer
import org.testcontainers.mysql.MySQLContainer
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

import se.alipsa.groovy.datautil.ConnectionInfo
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory

import java.sql.Connection
import java.time.Duration
import java.util.function.Supplier

/**
 * Pre-flight and lifecycle fixture for opt-in external database profiles. Never uses Testcontainers
 * {@code disabledWithoutDocker} or JUnit assumptions around the round-trip body.
 *
 * <p>When {@code sql.requireExternalTests=true} (always set by the Gradle {@code externalTest} task),
 * unavailable Docker, unknown profiles, unreachable endpoints, missing credentials/configuration, or
 * container startup/probe failures throw {@link IllegalStateException} (never skip). When require mode
 * is off (for example an IDE invocation), only pre-flight environment unavailability skips via JUnit
 * {@code assumeTrue}; SQL and assertion failures from the round-trip contract always fail.</p>
 *
 * <p>Configuration is read from {@code sql.<profile>.jdbcUrl}, {@code sql.<profile>.user},
 * {@code sql.<profile>.password}, {@code sql.<profile>.driverVersion} (and {@code sql.oracle.adminPassword})
 * system properties, or environment variables {@code SQL_<PROFILE>_JDBC_URL}, {@code SQL_<PROFILE>_USER},
 * {@code SQL_<PROFILE>_PASSWORD}, {@code SQL_<PROFILE>_DRIVER_VERSION}, {@code SQL_ORACLE_ADMIN_PASSWORD}.
 * System properties take precedence over environment variables. Container passwords default to
 * disposable local-only credentials documented in the README.</p>
 */
class SqlExternalFixture {

  static final String REQUIRE_PROP = 'sql.requireExternalTests'
  static final String SELECTION_PROP = 'sql.test.databases'
  static final String TRUE_VALUE = 'true'

  private static final String K_URL = 'jdbcUrl'
  private static final String K_USER = 'user'
  private static final String K_PASSWORD = 'password'
  private static final String K_DRIVER_VERSION = 'driverVersion'
  private static final String K_DRIVER_CLASS = 'driverClassName'
  private static final String K_ADMIN_PASSWORD = 'adminPassword'

  private static final String ORACLE_READY_LOG = '.*DATABASE IS READY TO USE!.*'
  private static final long ORACLE_SHM_SIZE_BYTES = 2147483648L
  private static final long MILLIS_PER_SECOND = 1000L
  private static final long POLL_INTERVAL_MILLIS = 1000L
  private static final int PROBE_LOGIN_TIMEOUT_SECONDS = 10
  private static final int SPLIT_LIMIT_KEEP_ALL = -1
  private static final String COMMA_SPACE = ', '

  /** Source of system properties; replaceable in unit tests to avoid mutating global JVM state. */
  Properties systemProperties = System.getProperties()

  /** Source of environment variables; replaceable in unit tests for isolation. */
  Map<String, String> environment = System.getenv()

  /** Supplies Docker daemon availability; injectable for deterministic unit tests. */
  Supplier<Boolean> dockerAvailable

  /** Pre-flight endpoint probe returning null when reachable or an error message when unavailable. */
  Closure<String> connectionProbe

  /** Builds (without starting) the container for a profile and its resolved configuration. */
  Closure<GenericContainer<?>> containerBuilder

  /** Executes the round-trip contract body after pre-flight availability has succeeded. */
  Closure<Void> roundTripRunner

  /** Optional JDBC readiness timeout override in seconds; negative uses profile default (0 probes once). */
  int jdbcProbeTimeoutSeconds = SPLIT_LIMIT_KEEP_ALL

  /**
   * Creates a fixture with production Testcontainers/Docker and MatrixSql defaults. All closures can be
   * replaced by unit tests to exercise branches without Docker or network access.
   */
  SqlExternalFixture() {
    dockerAvailable = { defaultDockerAvailable() } as Supplier<Boolean>
    connectionProbe = { Map<String, String> ep -> defaultConnectionProbe(ep) }
    containerBuilder = { SqlExternalProfile p, Map<String, String> cfg -> buildContainer(p, cfg) }
    roundTripRunner = { MatrixSql ms, SqlExternalProfile p -> new SqlRoundTripContract().run(ms, p) }
  }

  /**
   * Returns true when {@code sql.requireExternalTests} is {@code 'true'} (case-insensitive).
   *
   * @param props properties to inspect; defaults to JVM system properties
   * @return true when require mode is enabled
   */
  static boolean isRequireMode(Properties props = System.getProperties()) {
    TRUE_VALUE.equalsIgnoreCase(props.getProperty(REQUIRE_PROP))
  }

  /**
   * Parses and validates a comma-separated profile selection. Trims tokens, normalizes case with
   * {@link Locale#ROOT}, deduplicates preserving first-seen order, and rejects missing/blank input,
   * blank tokens (including trailing commas), and unknown profile names before any Docker or network work.
   *
   * @param raw raw comma-separated profile list such as {@code 'postgresql, mysql'}
   * @return normalized, deduplicated canonical profile ids
   * @throws IllegalArgumentException if input is blank, contains blank entries, or names unknown profiles
   */
  static List<String> parseSelection(String raw) {
    if (raw == null || raw.trim().isEmpty()) {
      throw new IllegalArgumentException(
          "Profile selection must be non-blank (supported: ${SqlExternalProfile.SUPPORTED_IDS.join(COMMA_SPACE)})")
    }
    List<String> tokens = raw.split(',', SPLIT_LIMIT_KEEP_ALL).collect { String s -> s.trim().toLowerCase(Locale.ROOT) }
    if (tokens.any { String s -> s.isEmpty() }) {
      throw new IllegalArgumentException("Profile selection '$raw' contains a blank profile entry")
    }
    List<String> unknown = tokens.findAll { String s -> !SqlExternalProfile.SUPPORTED_IDS.contains(s) }.unique()
    if (!unknown.isEmpty()) {
      throw new IllegalArgumentException(
          "Unknown external SQL profile(s): ${unknown.join(COMMA_SPACE)}. " +
          "Supported profiles: ${SqlExternalProfile.SUPPORTED_IDS.join(COMMA_SPACE)}")
    }
    tokens.unique()
  }

  /**
   * Reads the selected profile list from {@link #systemProperties} under {@code sql.test.databases}.
   *
   * @return normalized, deduplicated selected profile ids
   */
  List<String> selectedProfiles() {
    parseSelection(systemProperties.getProperty(SELECTION_PROP))
  }

  /**
   * Runs one selected profile (container profile or explicit JDBC endpoint override). In require mode
   * any unavailability throws {@link IllegalStateException}; otherwise pre-flight unavailability skips
   * via JUnit assumption. Round-trip failures always propagate as failures.
   *
   * @param profileId canonical profile id (case-insensitive; whitespace trimmed)
   */
  void runProfile(String profileId) {
    String normalizedId = profileId?.trim()?.toLowerCase(Locale.ROOT)
    SqlExternalProfile profile = SqlExternalProfile.forId(normalizedId)
    Map<String, String> cfg = resolveConfig(profile)
    if (cfg.get(K_URL) != null) {
      runExternalEndpoint(profile, cfg)
    } else {
      runContainerEndpoint(profile, cfg)
    }
  }

  private Map<String, String> resolveConfig(SqlExternalProfile profile) {
    String id = profile.id
    String url = lookup(id, K_URL, 'JDBC_URL', null)
    [
        (K_URL): url != null ? url.trim() : null,
        (K_USER): lookup(id, K_USER, 'USER', profile.defaultUser),
        (K_PASSWORD): lookup(id, K_PASSWORD, 'PASSWORD', profile.defaultPassword),
        (K_DRIVER_VERSION): lookup(id, K_DRIVER_VERSION, 'DRIVER_VERSION', profile.driverVersion),
        (K_DRIVER_CLASS): profile.driverClassName,
        (K_ADMIN_PASSWORD): lookup(id, K_ADMIN_PASSWORD, 'ADMIN_PASSWORD', profile.adminPassword)
    ]
  }

  private String lookup(String profileId, String propKey, String envSuffix, String defaultValue) {
    String propName = "sql.${profileId}.${propKey}"
    String fromProp = systemProperties.getProperty(propName)
    if (fromProp != null && !fromProp.isEmpty()) {
      return fromProp
    }
    String envName = "SQL_${profileId.toUpperCase(Locale.ROOT)}_${envSuffix}"
    String fromEnv = environment.get(envName)
    if (fromEnv != null && !fromEnv.isEmpty()) {
      return fromEnv
    }
    defaultValue
  }

  private void runExternalEndpoint(SqlExternalProfile profile, Map<String, String> cfg) {
    Map<String, String> endpoint = new LinkedHashMap<>(cfg)
    String probeError = probeSafely(endpoint)
    if (probeError != null) {
      unavailable('Configured JDBC endpoint is unreachable or rejected credentials/login ' +
          "(profile '$profile.id'): $probeError")
    }
    MatrixSql ms = openMatrixSql(endpoint)
    try {
      roundTripRunner.call(ms, profile)
    } finally {
      closeQuietly(ms)
    }
  }

  private void runContainerEndpoint(SqlExternalProfile profile, Map<String, String> cfg) {
    String dockerError = dockerUnavailableReason()
    if (dockerError != null) {
      unavailable("Docker unavailable for profile '$profile.id' (image ${profile.image}, " +
          "image archs ${profile.cpuArchitectures.join(COMMA_SPACE)}, host arch ${hostArch()}): $dockerError")
    }
    GenericContainer<?> container = null
    Map<String, String> endpoint = null
    String preflightError = null
    try {
      container = containerBuilder.call(profile, cfg)
      container.start()
      endpoint = containerEndpoint(profile, cfg, container)
      int probeTimeout = jdbcProbeTimeoutSeconds >= 0 ? jdbcProbeTimeoutSeconds : profile.jdbcProbeTimeoutSeconds
      preflightError = awaitJdbcReady(endpoint, probeTimeout)
    } catch (Exception e) {
      preflightError = describe(e)
    }
    if (preflightError != null) {
      stopContainerQuietly(container)
      unavailable("Container failed to start or become JDBC-ready for profile '$profile.id' " +
          "(image ${profile.image}, image archs ${profile.cpuArchitectures.join(COMMA_SPACE)}, " +
          "host arch ${hostArch()}): $preflightError")
    }
    MatrixSql ms = null
    try {
      ms = openMatrixSql(endpoint)
      roundTripRunner.call(ms, profile)
    } finally {
      closeQuietly(ms)
      stopContainerQuietly(container)
    }
  }

  private String awaitJdbcReady(Map<String, String> endpoint, int timeoutSeconds) {
    long deadline = System.currentTimeMillis() + timeoutSeconds * MILLIS_PER_SECOND
    String lastError = 'not probed'
    while (true) {
      lastError = probeSafely(endpoint)
      if (lastError == null) {
        return null
      }
      long now = System.currentTimeMillis()
      if (now >= deadline) {
        break
      }
      try {
        Thread.sleep(Math.min(POLL_INTERVAL_MILLIS, deadline - now))
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt()
        return "Interrupted while waiting for JDBC readiness after: $lastError"
      }
    }
    "JDBC endpoint not ready within ${timeoutSeconds}s (last error: $lastError)"
  }

  private String probeSafely(Map<String, String> endpoint) {
    try {
      return connectionProbe.call(endpoint)
    } catch (Exception e) {
      return describe(e)
    }
  }

  private String dockerUnavailableReason() {
    try {
      if (dockerAvailable.get() == true) {
        return null
      }
      return 'DockerClientFactory.isDockerAvailable() returned false (no reachable Docker daemon/socket)'
    } catch (Throwable t) {
      return "Docker availability check failed with ${t.getClass().name}: ${t.message}"
    }
  }

  private MatrixSql openMatrixSql(Map<String, String> endpoint) {
    ConnectionInfo ci = new ConnectionInfo()
    ci.setUrl(endpoint.get(K_URL))
    ci.setUser(endpoint.get(K_USER))
    ci.setPassword(endpoint.get(K_PASSWORD))
    ci.setDriver(endpoint.get(K_DRIVER_CLASS))
    MatrixSqlFactory.create(ci, endpoint.get(K_DRIVER_VERSION))
  }

  private String defaultConnectionProbe(Map<String, String> endpoint) {
    MatrixSql ms = openMatrixSql(endpoint)
    try {
      Connection con = ms.connect()
      return con.isValid(PROBE_LOGIN_TIMEOUT_SECONDS) ? null : 'Connection.isValid returned false'
    } catch (Exception e) {
      return describe(e)
    } finally {
      closeQuietly(ms)
    }
  }

  private static GenericContainer<?> buildContainer(SqlExternalProfile profile, Map<String, String> cfg) {
    switch (profile.id) {
      case SqlExternalProfile.POSTGRESQL, SqlExternalProfile.MYSQL, SqlExternalProfile.MARIADB ->
        buildTypedJdbcContainer(profile, cfg)
      default -> buildGenericVendorContainer(profile, cfg)
    }
  }

  private static GenericContainer<?> buildTypedJdbcContainer(SqlExternalProfile profile, Map<String, String> cfg) {
    JdbcDatabaseContainer c
    switch (profile.id) {
      case SqlExternalProfile.POSTGRESQL -> c = new PostgreSQLContainer(DockerImageName.parse(profile.image))
      case SqlExternalProfile.MYSQL -> c = new MySQLContainer(DockerImageName.parse(profile.image))
      default -> c = new MariaDBContainer(DockerImageName.parse(profile.image))
    }
    c.withDatabaseName(profile.defaultDatabase)
    c.withUsername(cfg.get(K_USER))
    c.withPassword(cfg.get(K_PASSWORD))
    finishContainer(c, profile)
  }

  private static GenericContainer<?> buildGenericVendorContainer(SqlExternalProfile profile,
                                                                 Map<String, String> cfg) {
    GenericContainer<?> c = baseGenericContainer(profile)
    switch (profile.id) {
      case SqlExternalProfile.SQLSERVER -> {
        c.withEnv('ACCEPT_EULA', 'Y')
        c.withEnv('MSSQL_SA_PASSWORD', cfg.get(K_PASSWORD))
      }
      case SqlExternalProfile.ORACLE -> {
        c.withSharedMemorySize(ORACLE_SHM_SIZE_BYTES)
        c.withEnv('ORACLE_PASSWORD', cfg.get(K_ADMIN_PASSWORD))
        c.withEnv('APP_USER', cfg.get(K_USER))
        c.withEnv('APP_USER_PASSWORD', cfg.get(K_PASSWORD))
        c.waitingFor(Wait.forLogMessage(ORACLE_READY_LOG, 1))
      }
      case SqlExternalProfile.DB2 -> {
        c.withPrivilegedMode(true)
        c.withEnv('LICENSE', 'accept')
        c.withEnv('DB2INSTANCE', 'db2inst1')
        c.withEnv('DB2INST1_PASSWORD', cfg.get(K_PASSWORD))
        c.withEnv('DBNAME', profile.defaultDatabase)
      }
      default -> throw new IllegalArgumentException("No container builder for profile ${profile.id}")
    }
    finishContainer(c, profile)
  }

  private static GenericContainer<?> baseGenericContainer(SqlExternalProfile profile) {
    GenericContainer<?> c = new GenericContainer<>(DockerImageName.parse(profile.image))
    c.withExposedPorts(profile.port)
    c.waitingFor(Wait.forListeningPort())
    c
  }

  private static GenericContainer<?> finishContainer(GenericContainer<?> c, SqlExternalProfile profile) {
    c.withStartupTimeout(Duration.ofSeconds(profile.startupTimeoutSeconds))
    c
  }

  private static Map<String, String> containerEndpoint(SqlExternalProfile profile, Map<String, String> cfg,
                                                       GenericContainer<?> container) {
    String host = container.getHost()
    int port = container.getMappedPort(profile.port)
    String db = profile.defaultDatabase
    String url
    switch (profile.id) {
      case SqlExternalProfile.POSTGRESQL -> url = "jdbc:postgresql://${host}:${port}/${db}"
      case SqlExternalProfile.MYSQL -> url = "jdbc:mysql://${host}:${port}/${db}"
      case SqlExternalProfile.MARIADB -> url = "jdbc:mariadb://${host}:${port}/${db}"
      case SqlExternalProfile.SQLSERVER ->
        url = "jdbc:sqlserver://${host}:${port};databaseName=${db};encrypt=true;trustServerCertificate=true"
      case SqlExternalProfile.ORACLE -> url = "jdbc:oracle:thin:@//${host}:${port}/${db}"
      case SqlExternalProfile.DB2 -> url = "jdbc:db2://${host}:${port}/${db}"
      default -> throw new IllegalArgumentException("No container JDBC URL builder for profile ${profile.id}")
    }
    [
        (K_URL): url,
        (K_USER): cfg.get(K_USER),
        (K_PASSWORD): cfg.get(K_PASSWORD),
        (K_DRIVER_VERSION): cfg.get(K_DRIVER_VERSION),
        (K_DRIVER_CLASS): cfg.get(K_DRIVER_CLASS)
    ]
  }

  private static boolean defaultDockerAvailable() {
    try {
      DockerClientFactory.instance().isDockerAvailable()
    } catch (Throwable ignored) {
      false
    }
  }

  private void unavailable(String message) {
    if (isRequireMode(systemProperties)) {
      throw new IllegalStateException(message)
    }
    assumeTrue(false, message)
  }

  private static String describe(Throwable t) {
    "${t.getClass().name}: ${t.message ?: t.toString()}"
  }

  private static String hostArch() {
    String arch = System.getProperty('os.arch') ?: 'unknown'
    arch == 'aarch64' || arch == 'arm64' ? 'arm64' : arch
  }

  private static void closeQuietly(MatrixSql ms) {
    if (ms != null) {
      try {
        ms.close()
      } catch (Exception ignored) {
        // never let close failure mask a test failure
      }
    }
  }

  private static void stopContainerQuietly(GenericContainer<?> container) {
    if (container != null) {
      try {
        if (container.isRunning()) {
          container.stop()
        }
      } catch (Exception ignored) {
        // never let container teardown failure mask a test failure
      }
    }
  }
}
