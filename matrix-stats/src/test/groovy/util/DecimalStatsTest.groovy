package util

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Stat
import se.alipsa.matrix.stats.util.DecimalStats
import se.alipsa.matrix.stats.util.NumericConversion

class DecimalStatsTest {

  @Test
  void momentsUseSignificantPrecisionAtEveryScale() {
    [1G, 1e-17G, 3.7e-17G, 1e-170G].each { BigDecimal scale ->
      List<BigDecimal> values = [1G, 2G, 3G].collect { it * scale }
      assertEquals(2G * scale, DecimalStats.mean(values))
      assertEquals(scale * scale, DecimalStats.variance(values))
      assertEquals(scale, DecimalStats.sd(values))
      BigDecimal population = DecimalStats.variance(values, false)
      assertTrue((population.divide(scale * scale, DecimalStats.CONTEXT) - 2.0G.divide(3.0G, DecimalStats.CONTEXT)).abs() < 1e-32G)
      assertEquals(population.sqrt(DecimalStats.CONTEXT), DecimalStats.sd(values, false))
    }
    assertNull(DecimalStats.mean([]))
    assertNull(DecimalStats.variance([1G]))
    assertNull(DecimalStats.sd([null]))
    assertEquals(2G, DecimalStats.mean([1G, null, 3G]))
    assertEquals(2G, DecimalStats.variance([1G, null, 3G]))
  }

  @Test
  void squareRootsAndDivisionsRetainDecimal128SignificantDigits() {
    BigDecimal rootTwo = 1.414213562373095048801688724209698G
    assertEquals(rootTwo, DecimalStats.sd([1G, 3G]))
    assertEquals(0.3333333333333333333333333333333333G, DecimalStats.mean([0G, 0G, 1G]))
    assertEquals(rootTwo, DecimalStats.standardError(4G, 2))
  }

  @Test
  void momentsOmitNonFiniteValuesLikeCoreWithoutDiscardingHugeFiniteDecimals() {
    List<Number> observations = [1G, null, 3G, Double.NaN, Double.POSITIVE_INFINITY,
        Double.NEGATIVE_INFINITY, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY]
    assertEquals(2G, DecimalStats.mean(observations))
    assertEquals(Stat.mean(observations), DecimalStats.mean(observations))
    [false, true].each { boolean sample ->
      assertEquals(Stat.variance(observations, sample), DecimalStats.variance(observations, sample))
      assertEquals(DecimalStats.sd([1G, 3G], sample), DecimalStats.sd(observations, sample))
      assertEquals(DecimalStats.sd(observations, sample), DecimalStats.sd(observations, 2G, sample))
    }
    assertNull(DecimalStats.mean([Double.NaN, null, Float.POSITIVE_INFINITY]))
    assertNull(DecimalStats.variance([Double.NaN, 1G]))
    assertNull(DecimalStats.sd([Double.NaN, Float.POSITIVE_INFINITY]))
    assertEquals(1e400G, DecimalStats.mean([1e400G, Double.POSITIVE_INFINITY]))
    assertEquals(Stat.mean([0.1f, 0.2f]), DecimalStats.mean([0.1f, 0.2f]))
    assertTrue(NumericConversion.isFinite(1e400G))
    assertFalse(NumericConversion.isFinite(null))
    assertFalse(NumericConversion.isFinite(Double.NaN))
    assertFalse(NumericConversion.isFinite(Float.POSITIVE_INFINITY))
  }
}
