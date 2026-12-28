package test.alipsa.matrix.gsheets

import static org.junit.jupiter.api.Assertions.*
import static org.mockito.ArgumentMatchers.*
import static org.mockito.Mockito.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.jar.JarFile

/** OS-independent checks of launcher failure handling and classpath serialization. */
class AdcProbeLauncherTest {
  @TempDir
  Path temporary

  @Test
  void pathingManifestPreservesLongUnicodeClasspathWithoutCommandExpansion() {
    def paths = (0..<450).collect { temporary.resolve('日本 🧪 é ' + 'x' * 65 + it).toString() }
    assertTrue(paths.join(File.pathSeparator).length() > 32767)
    def jar = AdcProbeLauncher.pathingJar(temporary, paths)
    new JarFile(jar.toFile()).withCloseable { file ->
      def entries = file.manifest.mainAttributes.getValue('Class-Path').split(' ')
      assertEquals(paths.collect { Path.of(it).toUri().toASCIIString() }, entries.toList())
    }
    def cp = temporary.resolve('日本 🧪 é.json')
    cp.toFile().setText(groovy.json.JsonOutput.toJson(paths), 'UTF-8')
    assertEquals(paths, TestClasspathFiles.read(cp.toString()))
    assertThrows(IOException) { TestClasspathFiles.read(temporary.resolve('missing').toString()) }
  }

  @Test
  void startupFailureAndUnsuccessfulAdcResultAreNeverRetriedOrAborted() {
    int calls = 0
    assertThrows(IOException) {
      AdcProbeLauncher.run(Path.of('java'), temporary, 'discover', [:], { builder ->
        calls++
        throw new IOException('startup failed')
      }, 30)
    }
    assertEquals(1, calls)
    [1, 0].each { code ->
      Process child = mock(Process)
      when(child.waitFor(anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true)
      when(child.exitValue()).thenReturn(code)
      assertThrows(AssertionError) {
        AdcProbeLauncher.run(Path.of('java'), temporary, 'discover', [:], { builder ->
          temporary.resolve('discover.log').toFile().text = code == 0 ? 'wrong marker' : 'ADC assertion failed'
          child
        }, 30)
      }
    }
  }

  @Test
  void successfulChildUsesSmallArgumentsAndTimeoutKillsChild() {
    Process child = mock(Process)
    when(child.waitFor(anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true)
    when(child.exitValue()).thenReturn(0)
    def output = AdcProbeLauncher.run(Path.of('java'), temporary, 'launch-check', [CLOUDSDK_CONFIG: null], { builder ->
      assertEquals(['java', '-cp', AdcProbeLauncher.JAR_NAME, AdcProbeLauncher.PROBE, 'launch-check'], builder.command())
      assertFalse(builder.environment().containsKey('CLOUDSDK_CONFIG'))
      temporary.resolve('launch-check.log').toFile().text = 'GSHEETS_LAUNCH_OK\n'
      child
    }, 30)
    assertTrue(output.contains('GSHEETS_LAUNCH_OK'))
    Process timedOut = mock(Process)
    when(timedOut.waitFor(anyLong(), eq(TimeUnit.SECONDS))).thenReturn(false)
    assertThrows(AssertionError) {
      AdcProbeLauncher.run(Path.of('java'), temporary, 'discover', [:], { builder -> timedOut }, 1)
    }
    verify(timedOut).destroyForcibly()
  }
}
