package timeseries

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import util.ReferenceFixtures

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.timeseries.DurbinWatson
import se.alipsa.matrix.stats.timeseries.DurbinWatsonKernel
import se.alipsa.matrix.stats.timeseries.DurbinWatsonOptions

class DurbinWatsonDesignTest {

  @Test
  void exactAndApproximateMtcarsReferencesMatchLmtest() {
    // R 4.6.2/lmtest 0.9.40: dwtest(mpg~wt[, +hp], mtcars, alternative=..., exact=...).
    Matrix cars = ReferenceFixtures.numericMatrix('dw-mtcars.csv')
    [['mpg ~ wt', 1.2517267346174383d, 0.010200145358773298d, 0.010856093236292942d],
     ['mpg ~ wt + hp', 1.3623992729510057d, 0.020612549019672237d, 0.020676339996556523d]].each { row ->
      def frame = ModelFrame.of(row[0] as String, cars).evaluate()
      [true, false].each { boolean exact ->
        double greater = row[exact ? 2 : 3] as double
        ['greater', 'less', 'two.sided'].each { String alternative ->
          def result = DurbinWatson.testModel(frame, new DurbinWatsonOptions(alternative, exact))
          double expected = alternative == 'greater' ? greater : alternative == 'less' ? 1d-greater : 2d*greater
          assertEquals(row[1] as double, result.statistic.doubleValue(), 1e-10d)
          assertEquals(expected, result.pValue.doubleValue(), 1e-9d)
          assertEquals(exact ? 'exact (Pan)' : 'normal approximation', result.method)
          assertThrows(ReadOnlyPropertyException) { result.pValue = 0G }
        }
      }
    }
  }

  @Test
  void noInterceptZeroEigenvalueIsFilteredAndFrameInterceptIsAuthoritative() {
    List<Number> x = (1..8).collect { it - 4.5 }
    List<Number> y = [1.3, -0.8, 0.9, 2.1, -0.4, 1.7, -1.2, 0.6]
    def rows = x.collect { [it] }
    def kernel = new DurbinWatsonKernel(y*.doubleValue() as double[], rows.collect { it*.doubleValue() as double[] } as double[][])
    assertEquals(6, kernel.eigenvalues().length)
    def result = DurbinWatson.test(y, rows, new DurbinWatsonOptions('greater', true, false))
    assertEquals(2.558729066d, result.statistic.doubleValue(), 1e-9d)
    assertEquals(0.649541878d, result.pValue.doubleValue(), 1e-9d)
    Matrix data = Matrix.builder().columns(x: x, y: y).types(BigDecimal, BigDecimal).build()
    def frame = ModelFrame.of('y ~ 0 + x', data).evaluate()
    assertEquals(result.pValue.doubleValue(), DurbinWatson.testModel(frame).pValue.doubleValue(), 1e-12d)
    assertThrows(IllegalArgumentException) { DurbinWatson.testModel(frame, new DurbinWatsonOptions('greater', null, true)) }
    assertNotNull(DurbinWatson.testModel(frame, new DurbinWatsonOptions('greater', null, false)))
  }

  @Test
  void saturatedPerfectAndOneResidualDfCasesHaveExplicitNullContracts() {
    def saturated = DurbinWatson.test([2, 1, 7], [[1, 1], [2, 4], [3, 9]])
    assertEquals('not computed (saturated design)', saturated.method)
    assertNull(saturated.statistic)
    [2d, 1e4d, 1e6d, 1e8d].each { double offset ->
      def perfect = DurbinWatson.test((1..6).collect { offset + 3d*it }, (1..6).collect { [it] })
      assertEquals('not computed (perfect fit)', perfect.method)
      assertNull(perfect.statistic)
      assertNull(perfect.autocorrelation)
      assertNull(perfect.pValue)
      assertEquals('Statistic not computed', perfect.interpret())
    }
    assertEquals('not computed (perfect fit)', DurbinWatson.test([3, 3, 3, 3, 3, 3], (1..6).collect { [it] }).method)
    [true, false].each { boolean exact ->
      def single = DurbinWatson.test([1, 2], [[], []], new DurbinWatsonOptions('greater', exact))
      assertEquals(2d, single.statistic.doubleValue(), 1e-12d)
      assertNull(single.pValue)
      assertEquals('not computed (n − k = 1)', single.method)
      def cars = DurbinWatson.test([2, 10, 4], [[4], [4], [7]], new DurbinWatsonOptions('greater', exact))
      assertEquals(2.5d, cars.statistic.doubleValue(), 1e-12d)
      assertNull(cars.pValue)
    }
    assertEquals('not computed (saturated design)', DurbinWatson.test([1], [[]]).method)
    assertThrows(IllegalArgumentException) { DurbinWatson.test([1, 2], [[], []], new DurbinWatsonOptions('greater', null, false)) }
  }

  @Test
  void genuineNearPerfectNoiseStillGetsInferenceAndResidualOnlyDifferencesAreExplicit() {
    List<Number> x = (1..20).toList()
    List<Number> y = x.collect { 2d + 3d*it.doubleValue() + 2e-4d*Math.sin(it.doubleValue()) }
    def result = DurbinWatson.test(y, x.collect { [it] })
    assertEquals(0.856091206d, result.statistic.doubleValue(), 1e-8d)
    assertEquals(0.000751720d, result.pValue.doubleValue(), 1e-9d)
    def noiseOnly = DurbinWatson.test([1e-15, -2e-15, 1e-15])
    assertNotNull(noiseOnly.statistic)
    assertNull(noiseOnly.pValue)
    assertNull(noiseOnly.alternative)
    assertFalse(noiseOnly.interpret().contains('significant'))
    [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY].each { double invalid ->
      assertThrows(IllegalArgumentException) { DurbinWatson.test([1, invalid, 3]) }
      assertThrows(IllegalArgumentException) { DurbinWatson.test([1, invalid, 3], [[1], [2], [3]]) }
    }
  }

  @Test
  void modelConvenienceRejectsSmoothsWeightsAndOffsets() {
    Matrix data = Matrix.builder().columns(x: (1..8).toList(), y: [3, 4, 8, 7, 11, 12, 16, 15],
      w: [1, 1, 1, 1, 1, 1, 1, 1]).types(Integer, Integer, Integer).build()
    assertThrows(IllegalArgumentException) { DurbinWatson.testModel(ModelFrame.of('y ~ s(x, k=3, bs="cr")', data).evaluate()) }
    assertThrows(UnsupportedOperationException) { DurbinWatson.testModel(ModelFrame.of('y ~ x', data).weights('w').evaluate()) }
    assertThrows(UnsupportedOperationException) { DurbinWatson.testModel(ModelFrame.of('y ~ x', data).offset('w').evaluate()) }
    def frame = ModelFrame.of('y ~ x', data).evaluate()
    assertThrows(IllegalArgumentException) { DurbinWatson.testModel(frame, new DurbinWatsonOptions('greater', null, false)) }
  }
}
