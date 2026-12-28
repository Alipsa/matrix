package se.alipsa.matrix.smile.stats

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import smile.stat.distribution.GaussianDistribution
import smile.stat.hypothesis.KSTest

import se.alipsa.matrix.core.Matrix

/** Independent statsmodels 0.14.6 references; sample variance always uses ddof=1. */
@CompileStatic
class LillieforsTest {

  @Test
  void testCalibrationMatchesReferenceAcrossKnotsAndAsymptoticRange() {
    references('calibration-reference.csv').each { double[] row ->
      assertEquals(row[2], Lilliefors.probability(row[1], row[0] as int), 1e-6d)
    }
  }

  @Test
  void testSampleStatisticsAndProbabilitiesMatchIndependentReference() {
    references('sample-reference.csv').each { double[] row ->
      int n = row[0] as int
      double[] data = (0..<n).collect { int i -> Math.sin(i * 0.37d) + 0.4d * Math.cos(i * 0.11d) } as double[]
      double[] before = data.clone()
      KSTest result = SmileStats.ksTestNormality(data)
      assertEquals(row[1], result.d(), 1e-10d)
      assertEquals(row[2], result.pvalue(), 1e-6d)
      assertArrayEquals(before, data)
    }
    assertEquals(0.990d, Lilliefors.probability(0.001d, 100))
    assertTrue(Lilliefors.probability(0.5d, 100) < 0.001d)
  }

  @Test
  void testStableLargeOffsetAndPositiveScaling() {
    double[] data = [-0.20d, -0.10d, 0d, 0.05d, 0.15d, 0.30d] as double[]
    double[] shifted = data.collect { double x -> 1e9d + x } as double[]
    double[] scaled = data.collect { double x -> 2d * x } as double[]
    KSTest baseline = SmileStats.ksTestNormality(data)
    assertEquals(baseline.d(), SmileStats.ksTestNormality(shifted).d(), 1e-6d)
    assertEquals(baseline.pvalue(), SmileStats.ksTestNormality(shifted).pvalue(), 1e-5d)
    assertEquals(baseline.d(), SmileStats.ksTestNormality(scaled).d(), 1e-12d)
    assertThrows(IllegalArgumentException) { SmileStats.ksTestNormality([1e9d] * 5 as double[]) }
    [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY].each { double invalid ->
      assertThrows(IllegalArgumentException) { SmileStats.ksTestNormality([1d, 2d, 3d, 4d, invalid] as double[]) }
    }
  }

  @Test
  void testSimulationIsOptInRepeatableAndMatrixCompactionMatches() {
    double[] data = [1d, 4d, 3d, 2d, 7d] as double[]
    double[] before = data.clone()
    KSTest first = SmileStats.ksTestNormality(data, 99, 42L)
    assertEquals(first, SmileStats.ksTestNormality(data, 99, 42L))
    assertTrue(first.pvalue() >= 0.01d && first.pvalue() <= 1d)
    assertEquals(Math.rint(first.pvalue() * 100d), first.pvalue() * 100d, 1e-10d)
    assertArrayEquals(before, data)
    // NumPy default_rng(42), 20,000 N(0,1) resamples, refitted mean/sd ddof=1:
    // independent Monte Carlo p=0.7911604419779011. Different RNGs need tolerance.
    assertEquals(0.7911604419779011d, SmileStats.ksTestNormality(data, 999, 42L).pvalue(), 0.06d)
    Matrix matrix = Matrix.builder().data(x: [1d, null, 4d, Double.NaN, 3d, 2d, 7d]).types(Double).build()
    assertEquals(first, SmileStats.ksTestNormality(matrix, 'x', 99, 42L))
    assertEquals(SmileStats.ksTestNormality(data), SmileStats.ksTestNormality(matrix, 'x'))
    assertThrows(IllegalArgumentException) { SmileStats.ksTestNormality(data, 0, 42L) }
  }

  @Test
  void testBothMatrixNormalityPathsNameColumnForTooFewObservations() {
    Matrix data = Matrix.builder().data(reading: [1d, null, Double.NaN, 2d]).types(Double).build()
    IllegalArgumentException approximate = assertThrows(IllegalArgumentException) {
      SmileStats.ksTestNormality(data, 'reading')
    }
    IllegalArgumentException simulated = assertThrows(IllegalArgumentException) {
      SmileStats.ksTestNormality(data, 'reading', 99, 42L)
    }
    assertEquals(approximate.message, simulated.message)
    assertTrue(simulated.message.contains('reading'))
    assertTrue(simulated.message.contains('5'))
  }

  @Test
  @Tag('slow')
  void testNormalityBenchmark() {
    [1000, 10000, 100000].each { int size ->
      double[] data = new double[size]
      Random random = new Random(42L)
      for (int i = 0; i < size; i++) { data[i] = random.nextGaussian() }
      5.times {
        SmileStats.ksTestNormality(data)
        KSTest.test(data.clone(), GaussianDistribution.fit(data))
      }
      long start = System.nanoTime()
      5.times { KSTest.test(data.clone(), GaussianDistribution.fit(data)) }
      long baseline = System.nanoTime() - start
      start = System.nanoTime()
      5.times { SmileStats.ksTestNormality(data) }
      long elapsed = System.nanoTime() - start
      println "Normality n=$size baseline=${baseline / 5e6d}ms approximation=${elapsed / 5e6d}ms"
      if (size == 1000) {
        start = System.nanoTime()
        SmileStats.ksTestNormality(data, 99, 42L)
        println "Normality simulation n=$size resamples=99 elapsed=${(System.nanoTime() - start) / 1e6d}ms"
      }
    }
  }

  private static List<double[]> references(String name) {
    LillieforsTest.getResourceAsStream("/lilliefors/$name").withCloseable { InputStream stream ->
      stream.readLines('UTF-8').drop(1).collect { String line -> line.split(',').collect { it as double } as double[] }
    }
  }

}
