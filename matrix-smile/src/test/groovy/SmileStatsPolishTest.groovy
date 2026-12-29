import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.stats.SmileStats

class SmileStatsPolishTest {

  @Test
  void testNormalityUsesFittedParameterCalibration() {
    // statsmodels 0.14.6 kstest_fit(pvalmethod='approx'), sample sd ddof=1.
    double[] data = (0..<5).collect { Math.sin(it * 0.37d) + 0.4d * Math.cos(it * 0.11d) } as double[]
    def result = SmileStats.ksTestNormality(data)
    assertEquals(0.19377499681910038d, result.d(), 1e-10d)
    assertEquals(0.7995608335515696d, result.pvalue(), 1e-6d)
  }

  @Test
  void testTwoSampleKsDoesNotMutateOrAliasInputs() {
    double[] x = [4d, 1d, 3d, 2d] as double[]
    double[] y = [8d, 3d, 6d, 5d] as double[]
    double[] beforeX = x.clone()
    double[] beforeY = y.clone()
    SmileStats.ksTestTwoSample(x, y)
    assertArrayEquals(beforeX, x)
    assertArrayEquals(beforeY, y)
    assertEquals(0d, SmileStats.ksTestTwoSample(x, x).d())
    assertArrayEquals(beforeX, x)
  }

  @Test
  void testNormalityRequiresFiveRetainedObservations() {
    (0..<5).each { int count ->
      assertThrows(IllegalArgumentException) { SmileStats.ksTestNormality(new double[count]) }
    }
    Matrix data = Matrix.builder().data(x: [1d, 2d, 3d, 4d, null, Double.NaN]).types(Double).build()
    assertThrows(IllegalArgumentException) { SmileStats.ksTestNormality(data, 'x') }
  }

  @Test
  void testPoissonOverloadsRequireTwoObservations() {
    [null, [] as int[], [3] as int[]].each { int[] values ->
      def error = assertThrows(IllegalArgumentException) { SmileStats.poissonFit(values) }
      int count = values == null ? 0 : values.length
      assertEquals("poissonFit on array data requires at least 2 values, but found $count.", error.message)
    }
    Matrix data = Matrix.builder().data(x: [1, 3]).types(Integer).build()
    assertEquals(SmileStats.poissonFit([1, 3] as int[]).mean(), SmileStats.poissonFit(data, 'x').mean())
  }

  @Test
  void testPoissonRequiresValidIntegerObservations() {
    [[], [null, null], [null, 3]].each { List<?> values ->
      Matrix data = Matrix.builder().data(x: values).types(Object).build()
      def error = assertThrows(IllegalArgumentException) { SmileStats.poissonFit(data, 'x') }
      assertTrue(error.message.contains("poissonFit on column 'x'"))
      assertTrue(error.message.contains('Use SmileFeatures.dropna() or fillna()'))
    }
    [2.7d, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
        '3', 'abc', 2147483648L].each { invalid ->
      Matrix data = Matrix.builder().data(x: [1, invalid, 3]).types(Object).build()
      def error = assertThrows(IllegalArgumentException) { SmileStats.poissonFit(data, 'x') }
      assertTrue(error.message.contains('x') && error.message.contains('1'))
    }
    Matrix valid = Matrix.builder().data(x: [1, null, 2.0, 3]).types(Object).build()
    assertEquals(2d, SmileStats.poissonFit(valid, 'x').mean(), 1e-12d)
  }

}
