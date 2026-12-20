package util

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.Accuracy
import se.alipsa.matrix.stats.Normalize
import se.alipsa.matrix.stats.distribution.TDistribution
import se.alipsa.matrix.stats.regression.DecisionTree

class SmallScaleCallSitesTest {

  @Test
  void accuracyRSquaredIsIndependentOfMeasurementUnits() {
    [1G, 1e-17G, 3.7e-17G].each { BigDecimal scale ->
      assertEquals(0G, Accuracy.r2([scale, 2G * scale, 3G * scale], [2G * scale] * 3))
    }
  }

  @Test
  void normalizationUsesUnroundedMoments() {
    [1G, 1e-17G, 3.7e-17G].each { BigDecimal scale ->
      List<BigDecimal> values = [1G, 2G, 3G].collect { it * scale }
      assert Normalize.meanNorm(values) == [-0.5G, 0G, 0.5G]
      assert Normalize.stdScaleNorm(values) == [-1G, 0G, 1G]
      BigDecimal[] array = values as BigDecimal[]
      assert Normalize.meanNorm(array) == [-0.5G, 0G, 0.5G]
      assert Normalize.stdScaleNorm(array) == [-1G, 0G, 1G]
      Matrix matrix = Matrix.builder().columnNames(['x']).rows(values.collect { [it] }).types([BigDecimal]).build()
      assert Normalize.meanNorm(matrix, 'x') == [-0.5G, 0G, 0.5G]
      assert Normalize.stdScaleNorm(matrix, 'x') == [-1G, 0G, 1G]
      assert [-1G, null, 1G] == Normalize.stdScaleNorm([scale, null, 3G * scale]).collect {
        it == null ? null : (it as BigDecimal).setScale(0, java.math.RoundingMode.HALF_UP)
      }
    }
  }

  @Test
  void directDistributionHelpersRejectNullsConsistently() {
    double expectedSingle = 1d - Math.sqrt(6d / 7d)
    // Welch samples with equal variances: t = -sqrt(6), df = 4.
    double expectedWelch = TDistribution.pValue(-Math.sqrt(6d), 4d)
    [1G, 1e-17G, 3.7e-17G].each { BigDecimal scale ->
      BigDecimal[] first = [1G, 2G, 3G].collect { it * scale } as BigDecimal[]
      BigDecimal[] second = [3G, 4G, 5G].collect { it * scale } as BigDecimal[]
      assertEquals(expectedSingle, TDistribution.oneSampleTTest(0G, first) as double, 1e-12d)
      assertEquals(expectedWelch, TDistribution.twoSampleTTest(first, second) as double, 1e-12d)
      assertEquals(expectedSingle, TDistribution.oneSampleTTest(0G, first.toList()) as double, 1e-12d)
      assertEquals(expectedWelch, TDistribution.twoSampleTTest(first.toList(), second.toList()) as double, 1e-12d)
    }
    assertThrows(IllegalArgumentException) {
      TDistribution.oneSampleTTest(0G, [1G, null, 3G] as BigDecimal[])
    }
    assertThrows(IllegalArgumentException) {
      TDistribution.twoSampleTTest([1G, null] as BigDecimal[], [2G, 3G] as BigDecimal[])
    }
    // Unlike Student/Welch's list APIs, the distribution list adapters reject null observations.
    assertThrows(IllegalArgumentException) { TDistribution.oneSampleTTest(0G, [1G, null, 3G]) }
    assertThrows(IllegalArgumentException) { TDistribution.twoSampleTTest([1G, null], [2G, 3G]) }
  }

  @Test
  void treeLeafMeansAndTrainingRSquaredAreScaleIndependent() {
    [1G, 1e-17G, 3.7e-17G].each { BigDecimal scale ->
      def tree = new DecisionTree([1G, 2G, 3G, 4G], [1G, 2G, 3G, 4G].collect { it * scale }, 1, 1)
      assertEquals(1.5G * scale, tree.predict(1G))
      assertEquals(3.5G * scale, tree.predict(4G))
      assertEquals(0.8d, tree.RSquared as double, 1e-12d)
      assertEquals(1, tree.depth)
      assertEquals(2, tree.leafCount)
      def constant = new DecisionTree([1G, 2G, 3G], [scale, scale, scale])
      assertEquals(scale, constant.predict(2G))
      assertEquals(0, constant.depth)
      assertEquals(1, constant.leafCount)
    }
    BigDecimal precise = 0.333333333333333333333333333333G
    assertEquals(precise, new DecisionTree([1G, 2G], [precise, precise]).predict(1G))
  }

  @Test
  void trainingRSquaredUsesTheUnroundedOverallMeanWhenLeafValuesAlreadyAreExact() {
    // Minimum leaf size forces the optimal split after observation 2. Both leaf means
    // (0 and 2e-16) survive the old fixed scale; the overall mean 1.2e-16 does not.
    def tree = new DecisionTree([1G, 2G, 3G, 4G, 5G], [-1e-16G, 1e-16G, 2e-16G, 2e-16G, 2e-16G], 1, 2)
    assertEquals(0G, tree.predict(1G))
    assertEquals(2e-16G, tree.predict(5G))
    assertEquals(12d / 17d, tree.RSquared as double, 1e-12d)
  }

  @Test
  void decimalDistributionOverloadsGiveNamedErrorsForInvalidSamples() {
    List<Closure> shortSamples = [
        { TDistribution.oneSampleTTest(0G, [] as BigDecimal[]) },
        { TDistribution.oneSampleTTest(0G, [1G] as BigDecimal[]) },
        { TDistribution.oneSampleTTest(0G, []) },
        { TDistribution.oneSampleTTest(0G, [1G]) },
        { TDistribution.twoSampleTTest([] as BigDecimal[], [1G, 2G] as BigDecimal[]) },
        { TDistribution.twoSampleTTest([1G, 2G] as BigDecimal[], [1G] as BigDecimal[]) },
        { TDistribution.twoSampleTTest([], [1G, 2G]) },
        { TDistribution.twoSampleTTest([1G, 2G], [1G]) },
    ]
    shortSamples.each { Closure call ->
      IllegalArgumentException error = assertThrows(IllegalArgumentException) { call() }
      assert error.message.contains('requires at least 2 observations')
    }
    Map<String, List<Closure>> nullSamples = [
        'Sample cannot be null': [
            { TDistribution.oneSampleTTest(0G, (BigDecimal[]) null) },
            { TDistribution.oneSampleTTest(0G, (List<Number>) null) }],
        'Sample1 cannot be null': [
            { TDistribution.twoSampleTTest((BigDecimal[]) null, [1G, 2G] as BigDecimal[]) },
            { TDistribution.twoSampleTTest((List<Number>) null, [1G, 2G]) }],
        'Sample2 cannot be null': [
            { TDistribution.twoSampleTTest([1G, 2G] as BigDecimal[], (BigDecimal[]) null) },
            { TDistribution.twoSampleTTest([1G, 2G], (List<Number>) null) }]
    ]
    nullSamples.each { String message, List<Closure> calls ->
      calls.each { Closure call ->
        IllegalArgumentException error = assertThrows(IllegalArgumentException) { call() }
        assertEquals(message, error.message)
      }
    }
    IllegalArgumentException arrayNull = assertThrows(IllegalArgumentException) {
      TDistribution.oneSampleTTest(0G, [1G, null] as BigDecimal[])
    }
    IllegalArgumentException listNull = assertThrows(IllegalArgumentException) {
      TDistribution.oneSampleTTest(0G, [1G, null])
    }
    assertEquals('Sample value at index 1 cannot be null', arrayNull.message)
    assertEquals(arrayNull.message, listNull.message)
    IllegalArgumentException secondNull = assertThrows(IllegalArgumentException) {
      TDistribution.twoSampleTTest([1G, 2G] as BigDecimal[], [1G, null] as BigDecimal[])
    }
    assertEquals('Sample2 value at index 1 cannot be null', secondNull.message)
    assertThrows(IllegalArgumentException) { TDistribution.oneSampleTTest(0G, [1G, Double.NaN]) }
    assertThrows(IllegalArgumentException) { TDistribution.twoSampleTTest([1G, 2G], [1G, Double.POSITIVE_INFINITY]) }
  }

  @Test
  void decimalDistributionTestsRejectZeroStandardErrorButAllowOneConstantWelchSample() {
    List<BigDecimal> constant = [2G, 2G, 2G]
    List<BigDecimal> different = [3G, 3G, 3G]
    List<Closure> calls = [
        { TDistribution.oneSampleTTest(0G, constant) },
        { TDistribution.oneSampleTTest(2G, constant) },
        { TDistribution.oneSampleTTest(0G, constant as BigDecimal[]) },
        { TDistribution.oneSampleTTest(2G, constant as BigDecimal[]) },
        { TDistribution.twoSampleTTest(constant, constant) },
        { TDistribution.twoSampleTTest(constant, different) },
        { TDistribution.twoSampleTTest(constant as BigDecimal[], constant as BigDecimal[]) },
        { TDistribution.twoSampleTTest(constant as BigDecimal[], different as BigDecimal[]) }
    ]
    calls.each { Closure call ->
      IllegalArgumentException error = assertThrows(IllegalArgumentException) { call() }
      assertEquals('data are essentially constant', error.message)
    }
    // One zero variance is valid for Welch: |t| = sqrt(12), df = 2.
    double expected = 1d - Math.sqrt(6d / 7d)
    assertEquals(expected, TDistribution.twoSampleTTest([0G, 0G], [1G, 2G, 3G]) as double, 1e-12d)
    assertEquals(expected, TDistribution.twoSampleTTest([1G, 2G, 3G], [0G, 0G]) as double, 1e-12d)
    assertEquals(expected, TDistribution.twoSampleTTest([0G, 0G] as BigDecimal[],
        [1G, 2G, 3G] as BigDecimal[]) as double, 1e-12d)
  }

}
