package ttest

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows

import org.junit.jupiter.api.Test

import se.alipsa.matrix.stats.ttest.Student
import se.alipsa.matrix.stats.ttest.Welch

class TTestReferenceTest {

  @Test
  void tinyWelchSamples() {
    // R 4.6.1: t.test(c(1e-7,2e-7,3e-7,4e-7), c(2e-7,3e-7,5e-7,6e-7))
    def result = Welch.tTest([1e-7, 2e-7, 3e-7, 4e-7], [2e-7, 3e-7, 5e-7, 6e-7])
    assertEquals(-1.341640786d, result.tVal as double, 1e-8d)
    assertEquals(5.4d, result.df as double, 1e-10d)
    assertEquals(0.23337d, result.pVal as double, 1e-5d)
  }

  @Test
  void nullSamplesAndExtremeTail() {
    // R 4.6.1: t.test(c(1.2,NA,2.4,3.1),c(2,2.9,3.8,4.1),var.equal=TRUE)
    def result = Student.tTest([1.2, null, 2.4, 3.1], [2.0, 2.9, 3.8, 4.1], true)
    assertEquals(5, result.df as int)
    assertEquals(-1.327262397d, result.tVal as double, 1e-8d)
    assertEquals(0.241796067d, result.pVal as double, 1e-8d)
    // R 4.6.1: a=seq(0,1,length.out=51); t.test(a+0.6,a,var.equal=TRUE)
    List<BigDecimal> a = (0..50).collect { it / 50.0 }
    def tail = Student.tTest(a.collect { it + 0.6 }, a, true)
    assertEquals(3.785949246e-17d, tail.pVal as double, 4e-23d)
  }

  @Test
  void incompletePairsAreDroppedAndConstantSamplesFail() {
    // R 4.6.1: t.test(c(1,NA,3,5),c(0,2,1,2),paired=TRUE)
    def result = Student.pairedTTest([1, null, 3, 5], [0, 2, 1, 2])
    assertEquals(2, result.df as int)
    assertEquals(0.074179900d, result.pVal as double, 1e-8d)
    assertThrows(IllegalArgumentException) { Student.tTest([1, 1], [2, 2], true) }
    assertThrows(IllegalArgumentException) { Welch.tTest([1, 1], [2, 2]) }
    assertThrows(IllegalArgumentException) { Student.pairedTTest([1, 2], [0, 1]) }
  }

  @Test
  void allTTestsPreserveInferenceAcrossUnits() {
    List<BigDecimal> first = [1G, 2G, 3G]
    List<BigDecimal> second = [2G, 4G, 5G, 7G]
    def single = Student.tTest(first, 0G)
    def pooled = Student.tTest(first, second, true)
    def welch = Welch.tTest(first, second)
    def paired = Student.pairedTTest([1G, 4G, 9G], [0G, 1G, 3G])
    // Analytic t = 2 sqrt(3), df = 2; two-sided p = 1 - sqrt(6/7).
    assertEquals(Math.sqrt(12d), single.t as double, 1e-12d)
    assertEquals(1d - Math.sqrt(6d / 7d), single.p as double, 1e-12d)
    [1e-17G, 3.7G, 3.7e-17G].each { BigDecimal scale ->
      def scaledFirst = first.collect { it * scale }
      def scaledSecond = second.collect { it * scale }
      def results = [Student.tTest(scaledFirst, 0G),
          Student.tTest(scaledFirst, scaledSecond, true), Welch.tTest(scaledFirst, scaledSecond),
          Student.pairedTTest([1G, 4G, null, 9G].collect { it == null ? null : it * scale },
              [0G, 1G, 99G, 3G].collect { it * scale })]
      [single, pooled, welch, paired].eachWithIndex { reference, int i ->
        def actual = results[i]
        assertRelative(reference.t, actual.t)
        assertRelative(reference.df, actual.df)
        assertRelative(reference.p, actual.p)
      }
      assertEquals(3, results[3].n1)
      assertRelative(paired.sd * scale, results[3].sd)
      assertRelative(2G * scale, results[0].mean)
      assertRelative(scale * scale, results[0].var)
      assertRelative(pooled.mean1 * scale, results[1].mean1)
      assertRelative(welch.var2 * scale * scale, results[2].var2)
    }
    // Public explicitly rounded accessors retain their fixed decimal places.
    assertEquals('2.000', single.getMean(3).toString())
    assertEquals(0G, Student.tTest([-1G, 0G, 1G], 0G).t)
  }

  @Test
  void pairedResultReportsSampleSdRatherThanStandardError() {
    def paired = Student.pairedTTest([1G, 4G, 9G], [0G, 1G, 3G])
    assertEquals(Math.sqrt(19d / 3d), paired.sd as double, 1e-12d)
    assertEquals(2.517G, paired.getSd(3))
    assertEquals(10d / Math.sqrt(19d), paired.t as double, 1e-12d)
    assertEquals(1d - 10d / Math.sqrt(138d), paired.p as double, 1e-12d)
  }

  private static void assertRelative(Number expected, Number actual) {
    BigDecimal reference = expected as BigDecimal
    BigDecimal difference = ((actual as BigDecimal) - reference).abs()
    assert difference <= reference.abs() * 1e-12G
  }

  @Test
  void nonFiniteObservationsAreRejectedBeforeAnySampleCounting() {
    List<Number> invalidValues = [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
        Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY]
    invalidValues.each { Number invalid ->
      List<Number> sample = [1d, 2d, invalid]
      List<Closure> calls = [
          { Student.tTest(sample, 0G) },
          { Student.tTest(sample, [3d, 4d, 5d], true) },
          { Welch.tTest(sample, [3d, 4d, 5d]) },
          { Student.pairedTTest(sample, [0d, 1d, 3d]) },
          { Student.tTest([3d, 4d, 5d], sample, true) },
          { Welch.tTest([3d, 4d, 5d], sample) },
          { Student.pairedTTest([3d, 4d, 5d], sample) },
          { Student.pairedTTest(sample, [0d, 1d, null]) }
      ]
      calls.each { Closure call ->
        IllegalArgumentException error = assertThrows(IllegalArgumentException) { call() }
        assert error.message.contains('value at index 2 must be finite')
      }
    }
    IllegalArgumentException comparison = assertThrows(IllegalArgumentException) {
      Student.tTest([1G, 2G, 3G], Double.NaN)
    }
    assertEquals('Comparison must be finite', comparison.message)
  }

  @Test
  void pairedStandardErrorAccessorUsesTheCompletePairCount() {
    def result = Student.pairedTTest([1G, 4G, null, 9G], [0G, 1G, 20G, 3G])
    assertEquals(3, result.n1)
    assertEquals(Math.sqrt(19d) / 3d, result.standardError as double, 1e-12d)
    assertEquals(1.453G, result.getStandardError(3))
    assertRelative(result.t, 10.0G.divide(3.0G, java.math.MathContext.DECIMAL128)
        .divide(result.standardError, java.math.MathContext.DECIMAL128))
    assert result.toString().contains('se diff = 1.453')
  }
}
