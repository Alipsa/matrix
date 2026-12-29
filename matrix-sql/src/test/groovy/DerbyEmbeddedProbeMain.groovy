import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory
import se.alipsa.mavenutils.ArtifactLookup

import java.sql.Connection
import java.sql.ResultSet
import java.sql.Statement

/**
 * Forked-JVM probe for embedded Derby factory creation. Each invocation runs in a fresh JVM
 * whose classpath has no Derby jars, verifies the classloader hierarchy cannot load
 * {@code EmbeddedDriver}, then exercises generic {@code create()} or {@code createDerby()}
 * with an explicit version or simulated latest-version lookup failure, runs SQL, and verifies
 * connection closure on {@code MatrixSql.close()}.
 */
class DerbyEmbeddedProbeMain {

  private static final String EMBEDDED_DRIVER_CLASS = 'org.apache.derby.jdbc.EmbeddedDriver'
  private static final String DRIVER_RESOURCE = 'org/apache/derby/jdbc/EmbeddedDriver.class'
  private static final String MODE_GENERIC_EXPLICIT = 'genericExplicit'
  private static final String MODE_GENERIC_FALLBACK = 'genericFallback'
  private static final String MODE_DEDICATED_EXPLICIT = 'dedicatedExplicit'
  private static final String MODE_DEDICATED_FALLBACK = 'dedicatedFallback'
  private static final String TABLE_NAME = 'factory_probe'
  private static final String APP_USER = 'APP'
  private static final String APP_PASSWORD = 'app'

  static void main(String[] args) {
    String mode = args[0]
    String version = args[1] == 'NULL' ? null : args[1]
    String expectedDependency = args[2]

    assertParentCannotLoadDriver()
    boolean simulateOffline = mode in [MODE_GENERIC_FALLBACK, MODE_DEDICATED_FALLBACK]
    ArtifactLookup original = MatrixSqlFactory.artifactLookup
    if (simulateOffline) {
      MatrixSqlFactory.artifactLookup = failingLookup()
    }
    MatrixSql ms = null
    try {
      String dbName = "probe_${mode}_${System.nanoTime()}"
      ms = openDatabase(mode, dbName, version)
      verifyConnectionSqlAndClosure(ms)
      if (ms.connectionInfo.dependency != expectedDependency) {
        throw new IllegalStateException("Dependency mismatch: expected ${expectedDependency}, got ${ms.connectionInfo.dependency}")
      }
      if (ms.connectionInfo.driver != EMBEDDED_DRIVER_CLASS) {
        throw new IllegalStateException('Unexpected driver: ' + ms.connectionInfo.driver)
      }
      System.out.println('PROBE_OK')
    } finally {
      MatrixSqlFactory.artifactLookup = original
      if (ms != null) {
        ms.close()
      }
    }
  }

  private static MatrixSql openDatabase(String mode, String dbName, String version) {
    switch (mode) {
      case MODE_GENERIC_EXPLICIT:
        return MatrixSqlFactory.create("jdbc:derby:memory:${dbName};create=true", APP_USER, APP_PASSWORD, version)
      case MODE_GENERIC_FALLBACK:
        return MatrixSqlFactory.create("jdbc:derby:memory:${dbName};create=true", APP_USER, APP_PASSWORD)
      case MODE_DEDICATED_EXPLICIT:
        return MatrixSqlFactory.createDerby("memory:${dbName}", version)
      case MODE_DEDICATED_FALLBACK:
        return MatrixSqlFactory.createDerby("memory:${dbName}")
      default:
        throw new IllegalArgumentException('Unknown probe mode: ' + mode)
    }
  }

  private static void verifyConnectionSqlAndClosure(MatrixSql ms) {
    Connection con = ms.connect()
    try (Statement st = con.createStatement()) {
      st.executeUpdate('CREATE TABLE ' + TABLE_NAME + ' (id INT PRIMARY KEY, label VARCHAR(40))')
      st.executeUpdate('INSERT INTO ' + TABLE_NAME + " VALUES (1, 'alpha')")
      try (ResultSet rs = st.executeQuery('SELECT label FROM ' + TABLE_NAME + ' WHERE id = 1')) {
        if (!rs.next() || rs.getString(1) != 'alpha') {
          throw new IllegalStateException('Unexpected query result from Derby')
        }
      }
    }
    ms.close()
    if (!con.isClosed()) {
      throw new IllegalStateException('MatrixSql.close() did not close underlying Derby connection')
    }
  }

  private static void assertParentCannotLoadDriver() {
    Class<?> probeClass = DerbyEmbeddedProbeMain
    ClassLoader cl = probeClass.classLoader
    while (cl != null) {
      if (cl.getResource(DRIVER_RESOURCE) != null) {
        throw new IllegalStateException('EmbeddedDriver unexpectedly visible on classloader ' + cl)
      }
      try {
        cl.loadClass(EMBEDDED_DRIVER_CLASS)
        throw new IllegalStateException('EmbeddedDriver unexpectedly loadable on classloader ' + cl)
      } catch (ClassNotFoundException expected) {
        // Expected: Derby jars are resolved only by dbConnect.
      }
      cl = cl.parent
    }
    if (ClassLoader.getPlatformClassLoader().getResource(DRIVER_RESOURCE) != null) {
      throw new IllegalStateException('EmbeddedDriver unexpectedly visible on platform classloader')
    }
  }

  private static ArtifactLookup failingLookup() {
    return new ArtifactLookup() {
      @Override
      String fetchLatestVersion(String g, String a) throws Exception {
        throw new IOException('Simulated latest-version lookup failure')
      }
    }
  }
}
