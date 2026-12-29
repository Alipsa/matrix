import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue

import org.junit.jupiter.api.Test
import support.TestDbVersions

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory
import se.alipsa.mavenutils.ArtifactLookup

import java.nio.file.Files
import java.sql.Connection
import java.sql.ResultSet
import java.sql.Statement
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit

class DerbyFactoryTest {

  private static final String EMBEDDED_DRIVER_RESOURCE = 'org/apache/derby/jdbc/EmbeddedDriver.class'
  private static final String PROBE_MAIN = 'DerbyEmbeddedProbeMain'
  private static final String SERVER_MAIN = 'DerbyServerMain'
  private static final String H2_VERSION_PROP = 'matrix.sql.test.h2.version'
  private static final String DERBY_VERSION_PROP = 'matrix.sql.test.derby.version'

  @Test
  void testGenericEmbeddedDerbyCreateInIsolatedFreshJvms() {
    assertWorkerParentHierarchyHasNoEmbeddedDriver()
    String cp = SqlFactoryTestSupport.forkedTestClasspath()
    assertFalse(hasDerbyJarOnClasspath(cp), 'Forked test classpath must not contain Derby jars: ' + cp)

    String dv = TestDbVersions.derbyVersion()
    File dbHome = Files.createTempDirectory('derby-generic-home').toFile()
    try {
      runProbe(dbHome, cp, 'genericExplicit', dv, TestDbVersions.derbyEmbeddedDependency())
      runProbe(dbHome, cp, 'genericFallback', 'NULL', TestDbVersions.derbyEmbeddedDependency())
    } finally {
      dbHome.deleteDir()
    }
  }

  @Test
  void testDedicatedCreateDerbyInIsolatedFreshJvms() {
    assertWorkerParentHierarchyHasNoEmbeddedDriver()
    String cp = SqlFactoryTestSupport.forkedTestClasspath()
    assertFalse(hasDerbyJarOnClasspath(cp), 'Forked test classpath must not contain Derby jars')

    File dbHome = Files.createTempDirectory('derby-dedicated-home').toFile()
    try {
      runProbe(dbHome, cp, 'dedicatedExplicit', TestDbVersions.derbyVersion(), TestDbVersions.derbyEmbeddedDependency())
      runProbe(dbHome, cp, 'dedicatedFallback', 'NULL', TestDbVersions.derbyEmbeddedDependency())
    } finally {
      dbHome.deleteDir()
    }
  }

  @Test
  void testDerbyNetworkClientEndToEndOverForkedServer() {
    File tempHome = Files.createTempDirectory('derby-server-home').toFile()
    ForkedDerbyServer server = null
    try {
      server = ForkedDerbyServer.start(tempHome)
      int port = server.port
      assertTrue(port > 0 && port != 1527)
      String url = "jdbc:derby://localhost:${port}/memory:sqlnetdb_${System.nanoTime()};create=true"
      String v = TestDbVersions.derbyVersion()
      MatrixSql ms = MatrixSqlFactory.create(url, 'APP', 'app', v)
      try {
        assertEquals('org.apache.derby:derbyclient:' + v + ';org.apache.derby:derbyshared:' + v, ms.connectionInfo.dependency)
        assertEquals('org.apache.derby.client.ClientAutoloadedDriver', ms.connectionInfo.driver)
        Connection con = ms.connect()
        try (Statement st = con.createStatement()) {
          assertEquals(0, st.executeUpdate('CREATE TABLE net_items (id INT PRIMARY KEY, label VARCHAR(50))'))
          assertEquals(1, st.executeUpdate("INSERT INTO net_items VALUES (1, 'network-ok')"))
        }
        def rows = ms.select('SELECT id, label FROM net_items')
        assertEquals(1, rows.rowCount())
        assertEquals('network-ok', rows[0, 1])
        ms.close()
        assertTrue(con.isClosed(), 'matrixSql.close() must close network client connection')
      } finally {
        ms.close()
      }

      verifyNetworkClientFallbackConnection(port)

      Map<String, Object> stopped = server.stop()
      server = null
      assertTrue(stopped.exited as boolean, 'Server should exit after stdin EOF; stderr: ' + stopped.stderr)
      assertEquals(0, stopped.exitCode, 'Server stderr: ' + stopped.stderr)
    } finally {
      if (server != null) {
        server.stop()
      }
      tempHome.deleteDir()
    }
  }

  @Test
  void testBindFailureLogDetectionAndAsyncCapture() {
    assertTrue(DerbyServerMain.isBindFailureLogLine(
        'Could not listen on port 1527: java.net.BindException: Address already in use'))
    assertTrue(DerbyServerMain.isBindFailureLogLine('java.net.BindException: Address already in use (Bind failed)'))
    assertFalse(DerbyServerMain.isBindFailureLogLine(
        'Apache Derby Network Server - 10.17.1.0 started and ready to accept connections'))
    assertFalse(DerbyServerMain.isBindFailureLogLine(null))

    DerbyServerMain.LogCapture capture = new DerbyServerMain.LogCapture()
    PrintWriter writer = new PrintWriter(capture, true)
    writer.println('Apache Derby Network Server starting on loopback address')
    assertFalse(capture.hasBindFailure())
    // Simulate Derby's asynchronous log line arriving after start() has already returned.
    Thread asyncLogger = new Thread({ Thread.sleep(20L); writer.print('Could not listen on port 55555: java.net.BindException: Address already in use') })
    asyncLogger.start()
    asyncLogger.join(2000L)
    assertTrue(capture.bindFailed)
    assertTrue(capture.hasBindFailure())
  }

  private static void verifyNetworkClientFallbackConnection(int port) {
    String fallbackVersion = MatrixSqlFactory.FALLBACK_VERSIONS[DataBaseProvider.DERBY]
    assertEquals(TestDbVersions.derbyVersion(), fallbackVersion)
    ArtifactLookup original = MatrixSqlFactory.artifactLookup
    MatrixSqlFactory.artifactLookup = new ArtifactLookup() {
      @Override
      String fetchLatestVersion(String g, String a) throws Exception {
        throw new IOException('Simulated network failure for client fallback')
      }
    }
    try {
      String url = "jdbc:derby://localhost:${port}/memory:sqlnetfb_${System.nanoTime()};create=true"
      MatrixSql ms = MatrixSqlFactory.create(url, 'APP', 'app')
      try {
        String expectedDep = "org.apache.derby:derbyclient:${fallbackVersion};org.apache.derby:derbyshared:${fallbackVersion}"
        assertEquals(expectedDep, ms.connectionInfo.dependency)
        assertEquals('org.apache.derby.client.ClientAutoloadedDriver', ms.connectionInfo.driver)
        try (Connection con = ms.connect(); Statement st = con.createStatement()) {
          st.executeUpdate('CREATE TABLE fb_items (id INT PRIMARY KEY)')
          st.executeUpdate('INSERT INTO fb_items VALUES (7)')
          try (ResultSet rs = st.executeQuery('SELECT id FROM fb_items')) {
            assertTrue(rs.next())
            assertEquals(7, rs.getInt(1))
          }
        }
      } finally {
        ms.close()
      }
    } finally {
      MatrixSqlFactory.artifactLookup = original
    }
  }

  private static void runProbe(File dbHome, String cp, String mode, String versionArg, String expectedDependency) {
    List<String> cmd = [
        SqlFactoryTestSupport.javaExecutable(),
        '-D' + H2_VERSION_PROP + '=' + TestDbVersions.h2Version(),
        '-D' + DERBY_VERSION_PROP + '=' + TestDbVersions.derbyVersion(),
        '-Dderby.system.home=' + dbHome.absolutePath,
        '-cp', cp,
        PROBE_MAIN, mode, versionArg, expectedDependency
    ]
    Map<String, Object> result = SqlFactoryTestSupport.runJava(cmd, 240L)
    assertFalse(result.timedOut as boolean, 'Probe timed out: ' + mode + '\n' + result.output)
    assertEquals(0, result.exitCode, 'Probe failed for ' + mode + '\n' + result.output)
    assertTrue((result.output as String).contains('PROBE_OK'), 'Expected PROBE_OK from ' + mode + ': ' + result.output)
  }

  private static boolean hasDerbyJarOnClasspath(String cp) {
    return cp.split(File.pathSeparator).any { String entry ->
      String name = new File(entry).name.toLowerCase(Locale.ROOT)
      name.startsWith('derby') && name.endsWith('.jar')
    }
  }

  private static void assertWorkerParentHierarchyHasNoEmbeddedDriver() {
    Class<?> testClass = DerbyFactoryTest
    ClassLoader parent = testClass.classLoader.parent
    assertNull(parent?.getResource(EMBEDDED_DRIVER_RESOURCE), 'Parent classloader must not see EmbeddedDriver')
    assertNull(ClassLoader.getPlatformClassLoader().getResource(EMBEDDED_DRIVER_RESOURCE))
  }

  private static ThreadFactory daemonThreadFactory() {
    return { Runnable r ->
      Thread t = new Thread(r, 'derby-net-test-io')
      t.daemon = true
      return t
    } as ThreadFactory
  }

  /**
   * Manages one forked Derby network server process and its bounded READY handshake.
   */
  static class ForkedDerbyServer {

    final Process process
    final int port
    final File tempHome
    private final StringBuilder stderr
    private final ExecutorService ioPool
    private boolean stopped = false

    private ForkedDerbyServer(Process process, int port, File tempHome, ExecutorService ioPool, StringBuilder stderr) {
      this.process = process
      this.port = port
      this.tempHome = tempHome
      this.ioPool = ioPool
      this.stderr = stderr
    }

    static ForkedDerbyServer start(File tempHome) {
      String serverCp = SqlFactoryTestSupport.derbyServerClasspath()
      Process p = new ProcessBuilder(
          SqlFactoryTestSupport.javaExecutable(),
          '-Dderby.system.home=' + tempHome.absolutePath,
          '-cp', serverCp,
          DerbyFactoryTest.SERVER_MAIN
      ).start()
      ExecutorService pool = Executors.newFixedThreadPool(2, daemonThreadFactory())
      StringBuilder err = new StringBuilder()
      Callable<Object> stderrDrain = {
        BufferedReader br = new BufferedReader(new InputStreamReader(p.errorStream, 'UTF-8'))
        try {
          String line
          while ((line = br.readLine()) != null) {
            synchronized (err) { err.append(line).append('\n') }
          }
        } finally {
          br.close()
        }
        return null
      } as Callable
      pool.submit(stderrDrain)
      Callable<String> readReady = {
        return new BufferedReader(new InputStreamReader(p.inputStream, 'UTF-8')).readLine()
      } as Callable
      Future<String> readyFuture = pool.submit(readReady)
      try {
        String line = readyFuture.get(45, TimeUnit.SECONDS)
        String snapshot
        synchronized (err) { snapshot = err.toString() }
        if (line == null || !line.startsWith('READY ')) {
          p.destroyForcibly()
          pool.shutdownNow()
          throw new AssertionError('Derby server did not report READY, first stdout line was: ' + line + '; stderr: ' + snapshot)
        }
        int port = Integer.parseInt(line.substring('READY '.length()).trim())
        return new ForkedDerbyServer(p, port, tempHome, pool, err)
      } catch (Exception e) {
        p.destroyForcibly()
        p.waitFor(5, TimeUnit.SECONDS)
        pool.shutdownNow()
        String snapshot
        synchronized (err) { snapshot = err.toString() }
        throw new AssertionError('Failed to receive READY from Derby server within timeout. Cause: ' + e.message + '\nstderr: ' + snapshot, e)
      }
    }

    Map<String, Object> stop() {
      if (stopped) {
        return [exited: process.exitValue() == 0, exitCode: process.exitValue(), stderr: stderrSnapshot()]
      }
      stopped = true
      try {
        process.outputStream.close()
      } catch (IOException ignored) {
        // Stream may already be closed after process failure.
      }
      boolean exited = false
      try {
        exited = process.waitFor(30, TimeUnit.SECONDS)
        if (!exited) {
          process.destroyForcibly()
          process.waitFor(10, TimeUnit.SECONDS)
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt()
        process.destroyForcibly()
      } finally {
        process.destroy()
        ioPool.shutdownNow()
      }
      int code = process.isAlive() ? -999 : process.exitValue()
      return [exited: exited && code == 0, exitCode: code, stderr: stderrSnapshot()]
    }

    String stderrSnapshot() {
      synchronized (stderr) { return stderr.toString() }
    }
  }
}
