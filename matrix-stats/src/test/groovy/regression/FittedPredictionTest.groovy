package regression

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.regression.FitResult
import se.alipsa.matrix.stats.regression.FittedPredictor
import se.alipsa.matrix.stats.regression.LmMethod

class FittedPredictionTest {

  @Test
  void freezesFactorLevelsAndPredictsTransformsWithoutResponseOrRefitting() {
    Matrix data = Matrix.builder().columns(
      x: (1..8).toList(), group: ['A', 'B', 'A', 'B', 'A', 'B', 'A', 'B'],
      y: [5, 13, 11, 19, 17, 25, 23, 31]).types(Integer, String, Integer).build()
    def fit = new LmMethod().fit(ModelFrame.of('y ~ x + group + I(x^2)', data).evaluate())
    Matrix batch = Matrix.builder().columns(x: [9, 10], group: ['B', 'B']).types(Integer, String).build()
    List<BigDecimal> values = fit.predict(batch)
    assertEquals(34d, values[0].doubleValue(), 1e-10d)
    assertEquals(37d, values[1].doubleValue(), 1e-10d)
    data[0, 'x'] = 999
    assertEquals(values, fit.predict(batch))
    assertEquals(values[1], fit.predict(Matrix.builder().columns(x: [10], group: ['B']).types(Integer, String).build())[0])
    assertThrows(UnsupportedOperationException) { values.add(0G) }
    def unknown = assertThrows(IllegalArgumentException) {
      fit.predict(Matrix.builder().columns(x: [9], group: ['C']).types(Integer, String).build())
    }
    assertTrue(unknown.message.contains('Unknown factor level'))
  }

  @Test
  void aliasingIsRejectedBeforePredictionForNumericAndExpandedFactorColumns() {
    Matrix numeric = Matrix.builder().columns(x: [1, 2, 3, 4], x2: [2, 4, 6, 8], y: [1, 3, 4, 7]).types(Integer, Integer, Integer).build()
    def fit = new LmMethod().fit(ModelFrame.of('y ~ x + x2', numeric).evaluate())
    assertTrue(fit.coefficientList.contains(null))
    def failure = assertThrows(IllegalStateException) { fit.predict(numeric) }
    assertTrue(failure.message.contains('Aliased coefficients'))
    Matrix factors = Matrix.builder().columns(a: ['A', 'A', 'B', 'B', 'A', 'B'],
      b: ['X', 'Y', 'X', 'Y', 'X', 'Y'], y: [1, 2, 3, 4, 2, 5]).types(String, String, Integer).build()
    def interactionFit = new LmMethod().fit(ModelFrame.of('y ~ a:b', factors).evaluate())
    assertTrue(interactionFit.coefficientList.contains(null))
    assertThrows(IllegalStateException) { interactionFit.predict(factors) }
  }

  @Test
  void nonFiniteOrNonNumericPredictionValuesNameColumnAndRow() {
    Matrix data = Matrix.builder().columns(x: [1, 2, 3, 4, 5, 6], y: [2, 4, 5, 4, 5, 7]).types(Integer, Integer).build()
    def fit = new LmMethod().fit(ModelFrame.of('y ~ x', data).evaluate())

    def nan = assertThrows(IllegalArgumentException) {
      fit.predict(Matrix.builder().columns(x: [1.0, Double.NaN]).types(BigDecimal).build())
    }
    assertTrue(nan.message.contains("'x'"), nan.message)
    assertTrue(nan.message.contains('row 1'), nan.message)

    def infinity = assertThrows(IllegalArgumentException) {
      fit.predict(Matrix.builder().columns(x: [Double.POSITIVE_INFINITY, 2.0]).types(BigDecimal).build())
    }
    assertTrue(infinity.message.contains("'x'"), infinity.message)

    def stringNaN = assertThrows(IllegalArgumentException) {
      fit.predict(Matrix.builder().columns(x: ['NaN', '2.0']).build())
    }
    assertTrue(stringNaN.message.contains("'x'"), stringNaN.message)
    assertTrue(stringNaN.message.contains("value 'NaN'"), stringNaN.message)
  }

  @Test
  void predictionIgnoresUnusedExtraAndResponseColumns() {
    Matrix data = Matrix.builder().columns(x: [1, 2, 3, 4, 5, 6], y: [2, 4, 5, 4, 5, 7]).types(Integer, Integer).build()
    def fit = new LmMethod().fit(ModelFrame.of('y ~ x', data).evaluate())

    // Full test-set style batch: identifier column, missing/NaN response, unused measurement.
    Matrix batch = Matrix.builder()
        .columns(id: ['a', 'b'], x: [7, 8], y: [Double.NaN, Double.NaN], z: [Double.NaN, 1.5])
        .types(String, Integer, BigDecimal, BigDecimal).build()
    def predicted = fit.predict(batch)
    assertEquals(2, predicted.size())
    assertTrue(predicted.every { it != null })
  }

  @Test
  void preservesNoInterceptAndNullPreservingDefensivePredictionLists() {
    Matrix data = Matrix.builder().columns(x: [1, 2, 3], y: [2, 4, 6]).types(Integer, Integer).build()
    def fit = new LmMethod().fit(ModelFrame.of('y ~ 0 + x', data).evaluate())
    assertEquals(8d, fit.predict(Matrix.builder().columns(x: [4]).types(Integer).build())[0].doubleValue(), 1e-12d)
    List<BigDecimal> backing = [1G, null]
    FittedPredictor predictor = { Matrix ignored -> backing } as FittedPredictor
    def local = new FitResult([] as double[], [] as double[], [] as double[], [] as double[], 0d, [], predictor)
    def values = local.predict(data)
    backing[0] = 100G
    assertEquals([1G, null], values)
    assertThrows(UnsupportedOperationException) { values[0] = 0G }
    def legacy = new FitResult([] as double[], [] as double[], [] as double[], [] as double[], 0d, [])
    assertThrows(IllegalStateException) { legacy.predict(data) }
  }
}
