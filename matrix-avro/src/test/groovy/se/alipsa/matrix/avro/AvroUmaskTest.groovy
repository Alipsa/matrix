package se.alipsa.matrix.avro

import static org.junit.jupiter.api.Assertions.*
import static org.junit.jupiter.api.Assumptions.assumeTrue

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Path
import java.util.concurrent.TimeUnit

class AvroUmaskTest {

  @TempDir
  Path directory

  @Test
  void restrictiveUmasksAllowStagingAndPreserveFinalPermissions() {
    assumeTrue(directory.fileSystem.supportedFileAttributeViews().contains('posix'))
    Set<String> classpath = System.getProperty('java.class.path').split(File.pathSeparator).toSet()
    ClassLoader loader = getClass().classLoader
    while (loader != null) {
      if (loader instanceof URLClassLoader) {
        classpath.addAll(loader.URLs.collect { URL url -> new File(url.toURI()).path })
      }
      loader = loader.parent
    }
    String java = Path.of(System.getProperty('java.home'), 'bin', 'java').toString()
    ['0277', '0477', '0777'].each { String mask ->
      File output = directory.resolve("probe-${mask}.log").toFile()
      Process child = new ProcessBuilder('sh', '-c', 'umask "$1"; shift; exec "$@"', 'avro-umask', mask,
          java, '-cp', classpath.join(File.pathSeparator), AvroUmaskProbe.name, directory.toString(), mask)
          .redirectErrorStream(true).redirectOutput(output).start()
      boolean finished = child.waitFor(60, TimeUnit.SECONDS)
      if (!finished) {
        child.destroyForcibly()
      }
      assertTrue(finished, "Umask ${mask} probe timed out: ${output.text}")
      assertEquals(0, child.exitValue(), "Umask ${mask} probe failed: ${output.text}")
    }
  }
}
