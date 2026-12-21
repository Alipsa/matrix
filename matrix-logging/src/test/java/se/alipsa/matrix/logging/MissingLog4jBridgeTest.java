package se.alipsa.matrix.logging;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Proves the routing assertion detects the fallback logger's false positive. */
class MissingLog4jBridgeTest {

  @Test
  void verifiesPositiveAndNegativeLaunchClasspaths() {
    assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
      String classpath = System.getProperty("matrix.logging.testClasspath");
      assertNotNull(classpath, "Gradle must provide the configured test runtime classpath");
      runProbe(classpath, true);
      String filtered = Arrays.stream(classpath.split(java.util.regex.Pattern.quote(File.pathSeparator)))
          .filter(entry -> !Path.of(entry).getFileName().toString().startsWith("log4j-to-slf4j-"))
          .collect(Collectors.joining(File.pathSeparator));
      assertNotEquals(classpath, filtered, "Expected the full classpath to contain log4j-to-slf4j");
      runProbe(filtered, false);
    });
  }

  private void runProbe(String classpath, boolean positive) throws Exception {
    String binary = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
    Path javaBinary = Path.of(System.getProperty("java.home"), "bin", binary);
    Path output = java.nio.file.Files.createTempFile("logging-probe-", ".txt");
    Process child = null;
    try {
      child = new ProcessBuilder(javaBinary.toString(), "-cp", classpath,
          Log4jRoutingProbe.class.getName()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
      if (!child.waitFor(30, TimeUnit.SECONDS)) {
        fail("Routing probe timed out");
      }
      String text = java.nio.file.Files.readString(output);
      assertTrue(text.contains(Log4jRoutingProbe.MARKER), text);
      assertFalse(text.contains("NoClassDefFoundError"), text);
      assertFalse(text.contains("ClassNotFoundException"), text);
      if (positive) {
        assertEquals(0, child.exitValue(), text);
      } else {
        assertNotEquals(0, child.exitValue(), text);
        assertTrue(text.contains("Expected Log4j SLF4J bridge context"), text);
      }
    } finally {
      if (child != null && child.isAlive()) {
        child.destroyForcibly();
        child.waitFor();
      }
      java.nio.file.Files.deleteIfExists(output);
    }
  }
}
