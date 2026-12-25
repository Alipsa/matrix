package timeseries

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.stats.timeseries.DurbinWatson
import se.alipsa.matrix.stats.timeseries.DurbinWatsonOptions

/**
 * Tests for the Durbin-Watson test.
 */
class DurbinWatsonTest {

  @Test
  void testNoAutocorrelation() {
    // Random residuals with no autocorrelation
    // DW should be close to 2
    List<Double> residuals = [0.5, -0.3, 0.8, -0.2, 0.1, -0.6, 0.4, -0.1, 0.3, -0.4]

    def result = DurbinWatson.test(residuals)

    assertNotNull(result, 'Result should not be null')
    assertTrue(result.statistic >= 0 && result.statistic <= 4, 'DW statistic should be in [0, 4]')
    assertEquals(10, result.sampleSize, 'Sample size')
  }

  @Test
  void testPositiveAutocorrelation() {
    // Residuals with positive autocorrelation
    // DW should be < 2
    List<Double> residuals = [1.0, 1.1, 1.2, 1.3, 1.4, 1.5, 1.6, 1.7, 1.8, 1.9]

    def result = DurbinWatson.test(residuals)

    assertNotNull(result, 'Result should not be null')
    assertTrue(result.statistic < 2.0, 'DW statistic should be < 2 for positive autocorrelation')
    assertTrue(result.autocorrelation > 0, 'Autocorrelation should be positive')
  }

  @Test
  void testNegativeAutocorrelation() {
    // Residuals with negative autocorrelation (alternating pattern)
    // DW should be > 2
    List<Double> residuals = [1.0, -1.0, 1.0, -1.0, 1.0, -1.0, 1.0, -1.0, 1.0, -1.0]

    def result = DurbinWatson.test(residuals)

    assertNotNull(result, 'Result should not be null')
    assertTrue(result.statistic > 2.0, 'DW statistic should be > 2 for negative autocorrelation')
    assertTrue(result.autocorrelation < 0, 'Autocorrelation should be negative')
  }

  @Test
  void testValidation() {
    // Null residuals
    assertThrows(IllegalArgumentException) {
      DurbinWatson.test(null)
    }

    // Empty residuals
    assertThrows(IllegalArgumentException) {
      DurbinWatson.test([])
    }

    // Too few observations
    assertThrows(IllegalArgumentException) {
      DurbinWatson.test([1.0, 2.0])
    }

    // Null values in residuals
    assertThrows(IllegalArgumentException) {
      DurbinWatson.test([1.0, null, 3.0, 4.0])
    }
  }

  @Test
  void testAlternativeHypothesis() {
    List<Number> y = [2, 3, 5, 4, 8, 7]
    def design = (1..6).collect { [it] }
    def greater = DurbinWatson.test(y, design)
    def less = DurbinWatson.test(y, design, new DurbinWatsonOptions('less'))
    def twoSided = DurbinWatson.test(y, design, new DurbinWatsonOptions('two.sided'))
    assertEquals('greater', greater.alternative)
    assertEquals('less', less.alternative)
    assertEquals('two.sided', twoSided.alternative)
    assertEquals(1d, (greater.pValue + less.pValue).doubleValue(), 1e-12d)
    assertEquals(2d * Math.min(greater.pValue.doubleValue(), less.pValue.doubleValue()), twoSided.pValue.doubleValue(), 1e-12d)
    assertThrows(IllegalArgumentException) { new DurbinWatsonOptions('invalid') }
    assertFalse(DurbinWatson.declaredMethods.any { it.parameterTypes.toList() == [List, String] })
  }

  @Test
  void testResultToString() {
    List<Double> residuals = [1.0, 2.0, 3.0, 4.0, 5.0]

    def result = DurbinWatson.test(residuals)

    String str = result
    assertTrue(str.contains('Durbin-Watson Test'), 'Should contain test name')
    assertTrue(str.contains('Sample size'), 'Should contain sample size')
    assertTrue(str.contains('Test statistic'), 'Should contain test statistic')
    assertTrue(str.contains('Autocorrelation'), 'Should contain autocorrelation')
  }

  @Test
  void testInterpretation() {
    List<Double> residuals = [1.0, 1.1, 1.2, 1.3, 1.4, 1.5]

    def result = DurbinWatson.test(residuals)

    String interpretation = result.interpret()
    assertNotNull(interpretation, 'Interpretation should not be null')
    assertTrue(interpretation.length() > 0, 'Interpretation should not be empty')
  }

  @Test
  void interpretBoundariesMatchTheHalfOpenComparisons() {
    def at = { double dw ->
      new DurbinWatson.DurbinWatsonResult(BigDecimal.valueOf(dw), null, 20, null, null, 'statistic only').interpret()
    }
    assertEquals('Strong positive autocorrelation (DW < 1.5)', at(1.49))
    assertEquals('Moderate positive autocorrelation (1.5 ≤ DW < 1.8)', at(1.5))
    assertEquals('Moderate positive autocorrelation (1.5 ≤ DW < 1.8)', at(1.79))
    assertEquals('No pronounced autocorrelation (1.8 ≤ DW < 2.2)', at(1.8))
    assertEquals('No pronounced autocorrelation (1.8 ≤ DW < 2.2)', at(2.19))
    assertEquals('Moderate negative autocorrelation (2.2 ≤ DW < 2.5)', at(2.2))
    assertEquals('Moderate negative autocorrelation (2.2 ≤ DW < 2.5)', at(2.49))
    assertEquals('Strong negative autocorrelation (DW ≥ 2.5)', at(2.5))
  }

  @Test
  void testEvaluate() {
    List<Double> residuals = [1.0, 1.1, 1.2, 1.3, 1.4, 1.5]

    def result = DurbinWatson.test(residuals)

    String evaluation = result.evaluate()
    assertNotNull(evaluation, 'Evaluation should not be null')
    assertEquals('Inference not computed', evaluation)
  }

  @Test
  void testStatisticFormula() {
    // Test with known values
    // Residuals: [1, 2, 3]
    // Numerator: (2-1)² + (3-2)² = 1 + 1 = 2
    // Denominator: 1² + 2² + 3² = 1 + 4 + 9 = 14
    // DW = 2/14 = 0.142857...
    List<Double> residuals = [1.0, 2.0, 3.0]

    def result = DurbinWatson.test(residuals)

    assertEquals(2.0 / 14.0, result.statistic, 0.001, 'DW statistic calculation')
  }

  @Test
  void testAutocorrelationFormula() {
    // DW = 2 should give ρ ≈ 0
    List<Double> residuals = [0.5, -0.3, 0.8, -0.2, 0.1, -0.6, 0.4, -0.1]

    def result = DurbinWatson.test(residuals)

    // ρ ≈ 1 - (DW / 2)
    double expectedRho = 1.0 - (result.statistic / 2.0)
    assertEquals(expectedRho, result.autocorrelation, 0.001, 'Autocorrelation calculation')
  }

  @Test
  void testZeroResiduals() {
    List<Double> residuals = [0.0, 0.0, 0.0, 0.0]

    def result = DurbinWatson.test(residuals)
    assertNull(result.statistic)
    assertNull(result.autocorrelation)
    assertNull(result.pValue)
    assertNull(result.alternative)
    assertEquals('not computed (perfect fit)', result.method)
    assertEquals('Statistic not computed', result.interpret())
    assertEquals('Inference not computed', result.evaluate())
    assertTrue(result.toString().contains('not computed'))
  }
}
