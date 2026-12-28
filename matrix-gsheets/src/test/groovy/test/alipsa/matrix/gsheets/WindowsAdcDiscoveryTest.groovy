package test.alipsa.matrix.gsheets

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

import javax.tools.ToolProvider

/** Native Windows fresh-JVM ADC discovery, without OAuth or metadata-server access. */
@EnabledOnOs(OS.WINDOWS)
class WindowsAdcDiscoveryTest {
  @TempDir
  Path temporary

  @Test
  void discoversPersistedUserAdcThroughAppdataAndConfigurationOverride() {
    Path directory = asciiDirectory()
    try {
      createProbeClasspath(directory)
      Path java = Path.of(System.getProperty('java.home'), 'bin', 'java.exe')
      AdcProbeLauncher.run(java, directory, 'launch-check', isolatedEnvironment())
      AdcProbeLauncher.run(java, directory, 'persist', isolatedEnvironment())
      assertTrue(Files.exists(temporary.resolve('appdata/gcloud/application_default_credentials.json')))
      AdcProbeLauncher.run(java, directory, 'discover', isolatedEnvironment())
      Map<String, String> override = isolatedEnvironment() + [CLOUDSDK_CONFIG: temporary.resolve('custom config 日本').toString()]
      AdcProbeLauncher.run(java, directory, 'persist', override)
      assertTrue(Files.exists(temporary.resolve('custom config 日本/application_default_credentials.json')))
      AdcProbeLauncher.run(java, directory, 'discover', override)
    } finally {
      directory.toFile().deleteDir()
    }
  }

  @Test
  void missingAppdataDoesNotBreakClassInitializationOrExplicitCredentials() {
    Path directory = asciiDirectory()
    try {
      createProbeClasspath(directory)
      AdcProbeLauncher.run(Path.of(System.getProperty('java.home'), 'bin', 'java.exe'), directory,
          'missing-appdata', isolatedEnvironment() + [APPDATA: null])
    } finally {
      directory.toFile().deleteDir()
    }
  }

  private Map<String, String> isolatedEnvironment() {
    [APPDATA: temporary.resolve('appdata').toString(), CLOUDSDK_CONFIG: null,
     GOOGLE_APPLICATION_CREDENTIALS: null, NO_GCE_CHECK: 'true']
  }

  private Path asciiDirectory() {
    def roots = [Path.of('build/tmp').toAbsolutePath(), Path.of(System.getProperty('java.io.tmpdir'))]
    Path root = roots.find { it.toString().chars().allMatch { c -> c < 128 } }
    assertNotNull(root, 'Windows ADC tests require a writable ASCII temporary root')
    Files.createDirectories(root)
    Files.createTempDirectory(root, 'adc-probe-')
  }

  private void createProbeClasspath(Path directory) {
    Path source = temporary.resolve('日本 🧪 fixtures')
    Files.createDirectories(source)
    def compiler = ToolProvider.systemJavaCompiler
    assertNotNull(compiler, 'ADC subprocess tests require JDK 21')
    ['DirectorySentinel', 'JarSentinel'].each { name ->
      Path file = source.resolve("${name}.java")
      Files.writeString(file, "package fixture; public class ${name} {}")
      assertEquals(0, compiler.run(null, null, null, '-d', source.toString(), file.toString()))
    }
    Path jar = temporary.resolve('日本 🧪 dependency.jar')
    new JarOutputStream(Files.newOutputStream(jar)).withCloseable { output ->
      output.putNextEntry(new JarEntry('fixture/JarSentinel.class'))
      Files.copy(source.resolve('fixture/JarSentinel.class'), output)
      output.closeEntry()
    }
    Files.delete(source.resolve('fixture/JarSentinel.class'))
    def runtime = TestClasspathFiles.read(System.getProperty('gsheetsTestRuntimeClasspathFile'))
    List<String> entries = runtime + [source.toString(), jar.toString()]
    while (entries.join(File.pathSeparator).length() <= 32767) {
      entries << directory.resolve('unused-' + 'x' * 70 + entries.size()).toString()
    }
    assertTrue(entries.join(File.pathSeparator).length() > 32767)
    AdcProbeLauncher.pathingJar(directory, entries)
  }
}
