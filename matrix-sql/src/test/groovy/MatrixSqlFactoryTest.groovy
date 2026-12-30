import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNotNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

import org.junit.jupiter.api.Test
import support.TestDbVersions

import se.alipsa.groovy.datautil.ConnectionInfo
import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory
import se.alipsa.mavenutils.ArtifactLookup

import java.sql.Connection
import java.sql.ResultSet
import java.sql.Statement

class MatrixSqlFactoryTest {

  private static final String EMBEDDED_DRIVER = 'org.apache.derby.jdbc.EmbeddedDriver'
  private static final String CLIENT_DRIVER = 'org.apache.derby.client.ClientAutoloadedDriver'

  @Test
  void testEmbeddedDerbyResolvesAllThreeArtifactsAndEmbeddedDriver() {
    String url = 'jdbc:derby:memory:unit_embedded;create=true'
    assertEquals(['org.apache.derby:derby', 'org.apache.derby:derbytools', 'org.apache.derby:derbyshared'],
        MatrixSqlFactory.resolveModuleCoordinates(url))

    try (MatrixSql ms = MatrixSqlFactory.create(url, 'sa', '123', TestDbVersions.derbyVersion())) {
      assertEquals(TestDbVersions.derbyEmbeddedDependency(), ms.connectionInfo.dependency)
      assertEquals(EMBEDDED_DRIVER, ms.connectionInfo.driver)
    }
  }

  @Test
  void testDerbyNetworkClientResolvesClientModulesAndClientDriver() {
    String url = 'jdbc:derby://localhost:1527/unit_client'
    assertEquals(['org.apache.derby:derbyclient', 'org.apache.derby:derbyshared'],
        MatrixSqlFactory.resolveModuleCoordinates(url))

    try (MatrixSql ms = MatrixSqlFactory.create(url, 'APP', 'app', TestDbVersions.derbyVersion())) {
      assertEquals(derbyClientDependency(), ms.connectionInfo.dependency)
      assertEquals(CLIENT_DRIVER, ms.connectionInfo.driver)
    }

    ConnectionInfo blankDriver = new ConnectionInfo()
    blankDriver.setUrl(url)
    blankDriver.setDriver('  ')
    try (MatrixSql ms = MatrixSqlFactory.create(blankDriver, TestDbVersions.derbyVersion())) {
      assertEquals(CLIENT_DRIVER, ms.connectionInfo.driver)
    }

    ConnectionInfo explicitDriver = new ConnectionInfo()
    explicitDriver.setUrl(url)
    explicitDriver.setDriver('com.example.CustomClientDriver')
    try (MatrixSql ms = MatrixSqlFactory.create(explicitDriver, TestDbVersions.derbyVersion())) {
      assertEquals('com.example.CustomClientDriver', ms.connectionInfo.driver)
    }
  }

  @Test
  void testDerbyClientPrefixMatchIsCaseInsensitiveAndExplicitVersionAppliedEverywhere() {
    String upperPrefixUrl = 'JDBC:DERBY://localhost:1527/unit_client_case'
    assertEquals(['org.apache.derby:derbyclient', 'org.apache.derby:derbyshared'],
        MatrixSqlFactory.resolveModuleCoordinates(upperPrefixUrl))
    String dv = TestDbVersions.derbyVersion()
    try (MatrixSql ms = MatrixSqlFactory.create(upperPrefixUrl, 'APP', 'app', dv)) {
      assertEquals("org.apache.derby:derbyclient:${dv};org.apache.derby:derbyshared:${dv}".toString(), ms.connectionInfo.dependency)
      assertEquals(CLIENT_DRIVER, ms.connectionInfo.driver)
    }

    ConnectionInfo embeddedExplicitDriver = new ConnectionInfo()
    embeddedExplicitDriver.setUrl('jdbc:derby:memory:explicit_driver_case;create=true')
    embeddedExplicitDriver.setDriver('org.example.MyEmbeddedDriver')
    try (MatrixSql ms = MatrixSqlFactory.create(embeddedExplicitDriver, '10.15.2.0')) {
      assertEquals('org.example.MyEmbeddedDriver', ms.connectionInfo.driver)
      assertEquals('org.apache.derby:derby:10.15.2.0;org.apache.derby:derbytools:10.15.2.0;org.apache.derby:derbyshared:10.15.2.0',
          ms.connectionInfo.dependency)
    }
  }

  @Test
  void testH2CompatibilityModesMapToPrefixProviderArtifacts() {
    String h2v = TestDbVersions.h2Version()
    ['MySQL', 'Derby', 'MariaDB', 'PostgreSQL'].each { String mode ->
      String url = "jdbc:h2:mem:prefix_mode_${mode};MODE=${mode}"
      assertEquals(DataBaseProvider.H2, DataBaseProvider.findEnumMatch(url))
      assertEquals(['com.h2database:h2'], MatrixSqlFactory.resolveModuleCoordinates(url))
      assertEquals([groupId: 'com.h2database', artifactId: 'h2'], MatrixSqlFactory.getDependencyName(url))
      try (MatrixSql ms = MatrixSqlFactory.create(url, 'sa', '123', h2v)) {
        assertEquals('com.h2database:h2:' + h2v, ms.connectionInfo.dependency)
        assertEquals('org.h2.Driver', ms.connectionInfo.driver)
      }
    }
  }

  @Test
  void testGetDependencyNameAndUnknownUrlBehaviorPreserved() {
    Map<String, String> pg = MatrixSqlFactory.getDependencyName('jdbc:postgresql://localhost:5432/testdb')
    assertNotNull(pg)
    assertEquals(DataBaseProvider.POSTGRESQL.dependencyGroupId, pg.groupId)
    assertEquals(DataBaseProvider.POSTGRESQL.dependencyArtifactId, pg.artifactId)
    assertEquals([:], MatrixSqlFactory.getDependencyName(null))
    assertEquals([:], MatrixSqlFactory.getDependencyName('jdbc:nonexistent:db'))
    ConnectionInfo unknownCi = new ConnectionInfo()
    unknownCi.setDriver('custom.Driver')
    unknownCi.setUrl('jdbc:nonexistent:db')
    IllegalStateException ex = assertThrows(IllegalStateException) {
      MatrixSqlFactory.create(unknownCi, '1.0')
    }
    assertTrue(ex.message.contains('Failed to find a suitable dependency'))
  }

  @Test
  void testCreateDerbyDedicatedEmbeddedBehaviorPreserved() {
    try (MatrixSql ms = MatrixSqlFactory.createDerby('memory:unit_dedicated', TestDbVersions.derbyVersion())) {
      assertEquals('jdbc:derby:memory:unit_dedicated;create=true', ms.connectionInfo.url)
      assertEquals(EMBEDDED_DRIVER, ms.connectionInfo.driver)
      assertEquals(TestDbVersions.derbyEmbeddedDependency(), ms.connectionInfo.dependency)
    }
  }

  @Test
  void testExplicitVersionSkipsLatestLookupEverywhere() {
    ArtifactLookup original = MatrixSqlFactory.artifactLookup
    MatrixSqlFactory.artifactLookup = new ArtifactLookup() {
      @Override
      String fetchLatestVersion(String g, String a) throws Exception {
        throw new AssertionError('Latest lookup must not run for explicit version')
      }
    }
    try {
      String h2v = TestDbVersions.h2Version()
      String dv = TestDbVersions.derbyVersion()
      assertEquals('com.h2database:h2:' + h2v,
          MatrixSqlFactory.createH2('jdbc:h2:mem:explicit_skip_h2', 'sa', '123', null, h2v).connectionInfo.dependency)
      assertEquals(TestDbVersions.derbyEmbeddedDependency(),
          MatrixSqlFactory.createDerby('memory:explicit_skip_derby', dv).connectionInfo.dependency)
      assertEquals(TestDbVersions.derbyEmbeddedDependency(),
          MatrixSqlFactory.create('jdbc:derby:memory:explicit_skip_generic;create=true', dv).connectionInfo.dependency)
      assertEquals(derbyClientDependency(),
          MatrixSqlFactory.create('jdbc:derby://localhost:1527/skip_client', dv).connectionInfo.dependency)
    } finally {
      MatrixSqlFactory.artifactLookup = original
    }
  }

  @Test
  void testLatestLookupUsesPrimaryModuleAndVersionAppliedToAllArtifacts() {
    List<String> queried = []
    ArtifactLookup original = MatrixSqlFactory.artifactLookup
    MatrixSqlFactory.artifactLookup = new ArtifactLookup() {
      @Override
      String fetchLatestVersion(String g, String a) throws Exception {
        queried.add(g + ':' + a)
        return '99.99.99'
      }
    }
    try {
      assertEquals('org.apache.derby:derbyclient:99.99.99;org.apache.derby:derbyshared:99.99.99',
          MatrixSqlFactory.create('jdbc:derby://localhost:1527/latest_client', 'APP', 'app').connectionInfo.dependency)
      assertEquals('org.apache.derby:derby:99.99.99;org.apache.derby:derbytools:99.99.99;org.apache.derby:derbyshared:99.99.99',
          MatrixSqlFactory.create('jdbc:derby:memory:latest_embedded', 'APP', 'app').connectionInfo.dependency)
      assertEquals(['org.apache.derby:derbyclient', 'org.apache.derby:derby'], queried)
    } finally {
      MatrixSqlFactory.artifactLookup = original
    }
  }

  @Test
  void testOfflineFallbackH2CompatibilityModesConnectSuccessfully() {
    withFailingLookup {
      ['MySQL', 'Derby', 'MariaDB', 'PostgreSQL'].each { String mode ->
        String url = "jdbc:h2:mem:offline_${mode}_${System.nanoTime()};MODE=${mode}"
        try (MatrixSql ms = MatrixSqlFactory.create(url, 'sa', '123')) {
          assertEquals('com.h2database:h2:' + TestDbVersions.h2Version(), ms.connectionInfo.dependency)
          verifyH2DdlAndSelect(ms)
        }
      }
      try (MatrixSql ms = MatrixSqlFactory.createH2("jdbc:h2:mem:offline_h2_${System.nanoTime()}", 'sa', '123')) {
        assertEquals('com.h2database:h2:' + TestDbVersions.h2Version(), ms.connectionInfo.dependency)
        verifyH2DdlAndSelect(ms)
      }
    }
  }

  @Test
  void testOfflineFallbackDerbyCoordinatesEmbeddedAndNetwork() {
    withFailingLookup {
      String clientUrl = 'jdbc:derby://localhost:' + freeTcpPort() + '/memory:offline_client'
      try (MatrixSql ms = MatrixSqlFactory.create(clientUrl, 'APP', 'app')) {
        assertEquals(derbyClientDependency(), ms.connectionInfo.dependency)
        assertEquals(CLIENT_DRIVER, ms.connectionInfo.driver)
      }
      try (MatrixSql ms = MatrixSqlFactory.create('jdbc:derby:memory:offline_embedded_' + System.nanoTime(), 'APP', 'app')) {
        assertEquals(TestDbVersions.derbyEmbeddedDependency(), ms.connectionInfo.dependency)
        assertEquals(EMBEDDED_DRIVER, ms.connectionInfo.driver)
      }
      try (MatrixSql ms = MatrixSqlFactory.createDerby('memory:offline_dedicated_' + System.nanoTime())) {
        assertEquals(TestDbVersions.derbyEmbeddedDependency(), ms.connectionInfo.dependency)
      }
    }
  }

  @Test
  void testOfflineLookupWithoutFallbackStillThrowsWithCoordinates() {
    withFailingLookup {
      IllegalStateException ex = assertThrows(IllegalStateException) {
        MatrixSqlFactory.create('jdbc:postgresql://localhost:5432/no_fallback_test', 'user', 'pass')
      }
      assertTrue(ex.message.contains(DataBaseProvider.POSTGRESQL.dependencyGroupId))
      assertTrue(ex.message.contains(DataBaseProvider.POSTGRESQL.dependencyArtifactId))
      assertTrue(ex.message.contains('no fallback version is configured'))
    }
  }

  @Test
  void testLazyFallbackMapImplementsFullMapContract() {
    Map<DataBaseProvider, String> fallbacks = MatrixSqlFactory.FALLBACK_VERSIONS
    assertEquals(2, fallbacks.size())
    assertFalse(fallbacks.isEmpty())
    assertTrue(fallbacks.containsKey(DataBaseProvider.H2))
    assertTrue(fallbacks.containsKey(DataBaseProvider.DERBY))
    assertFalse(fallbacks.containsKey(DataBaseProvider.POSTGRESQL))
    assertEquals(TestDbVersions.h2Version(), fallbacks.get(DataBaseProvider.H2))
    assertEquals(TestDbVersions.derbyVersion(), fallbacks[DataBaseProvider.DERBY])
    assertTrue(fallbacks.containsValue(TestDbVersions.h2Version()))
    assertEquals(2, fallbacks.entrySet().size())
    assertEquals(fallbacks, new HashMap<>(fallbacks))
    assertEquals(fallbacks, fallbacks)
  }

  private static String derbyClientDependency() {
    String v = TestDbVersions.derbyVersion()
    return "org.apache.derby:derbyclient:${v};org.apache.derby:derbyshared:${v}"
  }

  private static void verifyH2DdlAndSelect(MatrixSql ms) {
    Connection con = ms.connect()
    try (Statement st = con.createStatement()) {
      st.executeUpdate('CREATE TABLE h2_fallback_check (id INT PRIMARY KEY, val VARCHAR(20))')
      st.executeUpdate("INSERT INTO h2_fallback_check VALUES (1, 'ok')")
      try (ResultSet rs = st.executeQuery('SELECT val FROM h2_fallback_check WHERE id = 1')) {
        assertTrue(rs.next())
        assertEquals('ok', rs.getString(1))
      }
    }
  }

  private static int freeTcpPort() {
    ServerSocket socket = new ServerSocket(0)
    try {
      return socket.getLocalPort()
    } finally {
      socket.close()
    }
  }

  private static void withFailingLookup(Closure body) {
    ArtifactLookup original = MatrixSqlFactory.artifactLookup
    MatrixSqlFactory.artifactLookup = new ArtifactLookup() {
      @Override
      String fetchLatestVersion(String g, String a) throws Exception {
        throw new IOException('Simulated network failure')
      }
    }
    try {
      body.call()
    } finally {
      MatrixSqlFactory.artifactLookup = original
    }
  }
}
