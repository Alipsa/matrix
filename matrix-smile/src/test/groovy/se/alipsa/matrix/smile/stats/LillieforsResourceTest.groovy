package se.alipsa.matrix.smile.stats

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.nio.charset.StandardCharsets

/** Verify packaged-resource failures without changing the normal test classpath. */
@CompileStatic
class LillieforsResourceTest {

  @Test
  void testMissingAndMalformedCalibrationOnlyAffectTableProbabilities() {
    [false, true].each { boolean malformed ->
      new CalibrationClassLoader(malformed).withCloseable { CalibrationClassLoader loader ->
        Class<?> lilliefors = loader.loadClass(Lilliefors.name)
        Method statistic = lilliefors.getDeclaredMethod('statistic', double[].class)
        Method simulate = lilliefors.getDeclaredMethod('simulate', Double.TYPE, Integer.TYPE, Integer.TYPE, Long.TYPE)
        Method probability = lilliefors.getDeclaredMethod('probability', Double.TYPE, Integer.TYPE)
        [statistic, simulate, probability].each { Method method -> method.accessible = true }
        Class<?> stats = loader.loadClass(SmileStats.name)
        Method normality = stats.getMethod('ksTestNormality', double[].class, Integer.TYPE, Long.TYPE)
        double[] sample = [1d, 4d, 3d, 2d, 7d] as double[]
        // Retry after failure to ensure no class is poisoned by static initialization.
        2.times {
          double distance = statistic.invoke(null, (Object) sample) as double
          assertTrue(distance > 0d)
          assertTrue((simulate.invoke(null, distance, sample.length, 9, 42L) as double) > 0d)
          assertNotNull(normality.invoke(null, sample, 9, 42L))
          assertTrue((probability.invoke(null, 0.5d, 100) as double) < 0.001d)
          InvocationTargetException failure = assertThrows(InvocationTargetException) {
            probability.invoke(null, 0.001d, 100)
          }
          assertInstanceOf(IllegalStateException, failure.cause)
          assertTrue(failure.cause.message.contains('normal-table.csv'))
        }
      }
    }
  }

  private static class CalibrationClassLoader extends URLClassLoader {

    private final boolean malformed

    CalibrationClassLoader(boolean malformed) {
      super([Lilliefors.protectionDomain.codeSource.location] as URL[], LillieforsResourceTest.classLoader)
      this.malformed = malformed
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) {
      if (name.startsWith('se.alipsa.matrix.smile.stats.')) {
        Class<?> type = findLoadedClass(name)
        if (type == null) { type = findClass(name) }
        if (resolve) { resolveClass(type) }
        return type
      }
      super.loadClass(name, resolve)
    }

    @Override
    InputStream getResourceAsStream(String name) {
      if (name.endsWith('/lilliefors/normal-table.csv')) {
        return malformed ? new ByteArrayInputStream('invalid header'.getBytes(StandardCharsets.UTF_8)) : null
      }
      super.getResourceAsStream(name)
    }
  }
}
