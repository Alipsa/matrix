import se.alipsa.matrix.sql.MatrixSqlFactory

import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile
import java.util.jar.Manifest

/**
 * Shared helpers for forked-JVM SQL factory tests. Expands Gradle's worker jar manifest
 * classpath into a real classpath string so child JVMs inherit the complete test classpath.
 */
class SqlFactoryTestSupport {

  private static final String GRADLE_WORKER_JAR = 'gradle-worker.jar'

  /**
   * Full classpath for forked probe JVMs (main/test classes, resources, and test dependencies, no Derby jars).
   */
  static String forkedTestClasspath() {
    Set<String> entries = new LinkedHashSet<>()
    System.getProperty('java.class.path').split(File.pathSeparator).findAll { !it.isEmpty() }.each { String entry ->
      File f = new File(entry)
      if (f.name == GRADLE_WORKER_JAR) {
        entries.addAll(manifestClasspath(f))
      } else {
        entries.add(f.absolutePath)
      }
    }
    entries.add(new File(MatrixSqlFactory.protectionDomain.codeSource.location.toURI()).absolutePath)
    entries.add(new File('build/generated/fallbackVersions/resources').absolutePath)
    entries.add(new File(DerbyEmbeddedProbeMain.protectionDomain.codeSource.location.toURI()).absolutePath)
    return entries.join(File.pathSeparator)
  }

  /**
   * Server-only Derby classpath (resolved from the separate derbyNetworkServer configuration).
   */
  static String derbyServerClasspath() {
    String serverJars = System.getProperty('matrix.sql.derby.server.classpath')
    if (serverJars == null || serverJars.isBlank()) {
      throw new IllegalStateException('System property matrix.sql.derby.server.classpath is not set')
    }
    String serverClassesDir = new File(DerbyServerMain.protectionDomain.codeSource.location.toURI()).absolutePath
    String groovyJar = new File(GroovyObject.protectionDomain.codeSource.location.toURI()).absolutePath
    return [serverJars, serverClassesDir, groovyJar].join(File.pathSeparator)
  }

  /**
   * Runs a Java child process, captures combined output on a daemon reader thread, and waits with a timeout.
   */
  static Map<String, Object> runJava(List<String> command, long timeoutSeconds) {
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start()
    StringBuilder output = new StringBuilder()
    ExecutorService reader = Executors.newSingleThreadExecutor({ Runnable r ->
      Thread t = new Thread(r, 'probe-output-reader')
      t.daemon = true
      return t
    } as ThreadFactory)
    Callable<Object> drainOutput = {
      BufferedReader br = new BufferedReader(new InputStreamReader(process.inputStream, 'UTF-8'))
      try {
        String line
        while ((line = br.readLine()) != null) {
          synchronized (output) { output.append(line).append('\n') }
        }
      } finally {
        br.close()
      }
      return null
    } as Callable
    Future<Object> readFuture = reader.submit(drainOutput)
    try {
      boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
      if (!finished) {
        process.destroyForcibly()
        process.waitFor(10, TimeUnit.SECONDS)
      }
      readFuture.get(5, TimeUnit.SECONDS)
      String text
      synchronized (output) { text = output.toString() }
      return [exitCode: finished ? process.exitValue() : -999, timedOut: !finished, output: text]
    } catch (Exception e) {
      process.destroyForcibly()
      throw e
    } finally {
      reader.shutdownNow()
      process.destroy()
    }
  }

  static String javaExecutable() {
    return new File(new File(System.getProperty('java.home'), 'bin'), 'java').absolutePath
  }

  private static List<String> manifestClasspath(File workerJar) {
    List<String> result = []
    JarFile jar = new JarFile(workerJar)
    try {
      Manifest manifest = jar.manifest
      String classPathAttr = manifest?.mainAttributes?.getValue('Class-Path')
      if (classPathAttr != null) {
        classPathAttr.split(' ').findAll { !it.isBlank() }.each { String rel ->
          URL resolved = new URL(workerJar.toURI().toURL(), rel)
          result.add(new File(resolved.toURI()).absolutePath)
        }
      }
    } finally {
      jar.close()
    }
    return result
  }
}
