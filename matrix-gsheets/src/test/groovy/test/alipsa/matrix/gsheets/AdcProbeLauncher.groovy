package test.alipsa.matrix.gsheets

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

/** Test-only pathing-JAR launcher with injectable process startup for portable harness tests. */
class AdcProbeLauncher {
  static final String JAR_NAME = 'adc-probe-classpath.jar'
  static final String PROBE = 'se.alipsa.matrix.gsheets.AdcDiscoveryProbe'

  static Path pathingJar(Path directory, List<String> entries) {
    Files.createDirectories(directory)
    Manifest manifest = new Manifest()
    manifest.mainAttributes.put(Attributes.Name.MANIFEST_VERSION, '1.0')
    manifest.mainAttributes.put(Attributes.Name.CLASS_PATH,
        entries.collect { Path.of(it).toUri().toASCIIString() }.join(' '))
    Path jar = directory.resolve(JAR_NAME)
    new JarOutputStream(Files.newOutputStream(jar), manifest).withCloseable { }
    jar
  }

  static String run(Path executable, Path directory, String mode, Map<String, String> environment,
                    Closure<Process> starter = { ProcessBuilder builder -> builder.start() }, long timeoutSeconds = 30) {
    Path log = directory.resolve("${mode}.log")
    ProcessBuilder builder = new ProcessBuilder(executable.toString(), '-cp', JAR_NAME, PROBE, mode)
        .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile())
    environment.each { key, value ->
      if (value == null) { builder.environment().remove(key) } else { builder.environment().put(key, value) }
    }
    Process process = starter.call(builder)
    if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
      process.destroyForcibly()
      process.waitFor(5, TimeUnit.SECONDS)
      throw new AssertionError("ADC probe ${mode} timed out")
    }
    String output = Files.exists(log) ? log.toFile().getText('UTF-8') : ''
    String marker = mode == 'launch-check' ? 'GSHEETS_LAUNCH_OK' : "GSHEETS_${mode.toUpperCase(Locale.ROOT).replace('-', '_')}_OK"
    if (process.exitValue() != 0 || !output.readLines().contains(marker)) {
      throw new AssertionError("ADC probe ${mode} failed (exit ${process.exitValue()}): ${output}")
    }
    output
  }
}
