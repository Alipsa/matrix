package regression

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test
import util.ReferenceFixtures

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.regression.*

class QuantileMethodTest {

  @Test
  void matchesMtcarsAndStacklossQuartilesAndKeepsNamesInCoefficientOrder() {
    Matrix cars = ReferenceFixtures.numericMatrix('quantile-mtcars.csv')
    ReferenceFixtures.numericRows('quantile-mtcars-reference.csv').each { row ->
      def result = new QuantileMethod().fit(ModelFrame.of('y ~ x', cars).evaluate(), new QuantileOptions(row[0]))
      assertArrayEquals(row.drop(1)*.doubleValue() as double[], result.coefficients, 1e-8d)
      assertEquals(['(Intercept)', 'x'], result.predictorNames)
      assertEquals(result.coefficients.length, result.predictorNames.size())
    }
    Matrix stack = ReferenceFixtures.numericMatrix('quantile-stackloss.csv')
    ReferenceFixtures.numericRows('quantile-stackloss-reference.csv').each { row ->
      def frame = ModelFrame.of('stack.loss ~ .', stack).evaluate()
      def result = FitRegistry.instance().get('rq').fit(frame, new QuantileOptions(row[0]))
      assertArrayEquals(row.drop(1)*.doubleValue() as double[], result.coefficients, 1e-8d)
      def standalone = QuantileRegression.fit((0..<stack.rowCount()).collect { i ->
        [stack[i, 'Air.Flow'], stack[i, 'Water.Temp'], stack[i, 'Acid.Conc.']]
      }, stack['stack.loss'], row[0])
      assertArrayEquals(result.coefficients, standalone.coefficients, 1e-8d)
      assertEquals(['(Intercept)', 'Air.Flow', 'Water.Temp', 'Acid.Conc.'], result.predictorNames)
    }
  }

  @Test
  void factorsDslPredictionAndUnavailableInferenceAreExplicit() {
    Matrix raw = ReferenceFixtures.numericMatrix('quantile-mtcars-factor.csv')
    Matrix cars = Matrix.builder().columns(wt: raw['wt'], cyl: raw['cyl'].collect { it.toBigInteger().toString() },
      mpg: raw['mpg']).types(BigDecimal, String, BigDecimal).build()
    ReferenceFixtures.numericRows('quantile-factor-reference.csv').each { row ->
      def result = FitDsl.rq(cars, new QuantileOptions(row[0])) { mpg | wt + cyl }
      assertArrayEquals(row.drop(1)*.doubleValue() as double[], result.coefficients, 1e-8d)
      assertEquals(['(Intercept)', 'wt', 'cyl_6', 'cyl_8'], result.predictorNames)
      assertEquals(result.coefficients.length, result.predictorNames.size())
      assertEquals(0, result.standardErrors.length)
      assertEquals([], result.standardErrorList)
      assertTrue(Double.isNaN(result.rSquared))
      assertEquals('R-squared is undefined for quantile regression',
        assertThrows(IllegalStateException) { result.RSquaredValue }.message)
      assertEquals(cars.rowCount(), result.predict(cars).size())
      assertThrows(UnsupportedOperationException) { result.predictorNames.add('bad') }
    }
    def noIntercept = new QuantileMethod().fit(ModelFrame.of('mpg ~ 0 + wt + cyl', cars).evaluate())
    assertFalse(noIntercept.predictorNames.contains('(Intercept)'))
    assertEquals(noIntercept.coefficients.length, noIntercept.predictorNames.size())
    def interaction = new QuantileMethod().fit(ModelFrame.of('mpg ~ wt * cyl', cars).evaluate())
    assertEquals(interaction.coefficients.length, interaction.predictorNames.size())
  }

  @Test
  @CompileStatic
  void factoryGeneratedArityWorksUnderStaticCompilationAndCopiesCoefficients() {
    def rows = [[1, 4], [2, 2], [3, 7], [4, 6], [5, 1]]
    def y = rows.collect { row -> 2 + 3*row[0] + 4*row[1] }
    QuantileRegression fit = QuantileRegression.fit(rows, y, 0.5)
    assertArrayEquals([2d, 3d, 4d] as double[], fit.coefficients, 1e-10d)
    assertEquals(48d, fit.predictRow([6, 7]).doubleValue(), 1e-10d)
    assertEquals('x1, x2', fit.x)
    double[] beta = fit.coefficients
    beta[0] = 100d
    assertEquals(2d, fit.coefficients[0], 1e-10d)
    assertThrows(IllegalStateException) { fit.slope }
    assertThrows(IllegalStateException) { fit.getSlope(3) }
    assertThrows(IllegalStateException) { fit.predict(6) }
    assertThrows(IllegalStateException) { fit.predict([6, 7]) }
    assertTrue(fit.toString().contains('x2'))
    assertFalse(QuantileRegression.declaredConstructors.any { it.parameterTypes.toList() == [List, List, Number, Boolean.TYPE] })
  }

  @Test
  void immutableNamesLegacyScalarBatchAndNoInterceptContracts() {
    def legacy = new QuantileRegression([1, 2, 3], [3, 5, 7], 0.5)
    assertEquals('X', legacy.x)
    assertEquals('Y', legacy.y)
    assertArrayEquals([9d, 11d] as double[], legacy.predict([4, 5])*.doubleValue() as double[], 1e-12d)
    ['tau', 'x', 'y', 'slope', 'intercept'].each { String property ->
      assertThrows(ReadOnlyPropertyException) { legacy.setProperty(property, 0G) }
    }
    def noIntercept = QuantileRegression.fit([[1], [2], [3]], [2, 4, 6], 0.5, false)
    assertEquals('x1', noIntercept.x)
    assertEquals(8d, noIntercept.predictRow([4]).doubleValue(), 1e-12d)
    assertThrows(IllegalStateException) { noIntercept.intercept }
    assertThrows(IllegalStateException) { noIntercept.getIntercept(2) }
    assertTrue(noIntercept.toString().contains('x1'))
    assertThrows(IllegalArgumentException) { QuantileRegression.fit([[1], [2]], [1, 2], 1) }
    assertThrows(IllegalArgumentException) { QuantileRegression.fit([[1, 2], [2, 4], [3, 6]], [1, 2, 3], 0.5) }
  }

  @Test
  void rejectsWeightsOffsetsAndSmoothsAndKeepsSubsetNaAlignment() {
    Matrix data = Matrix.builder().columns(x: [1, 2, null, 4, 5, 6], y: [3, 5, 7, 9, 11, 13],
      w: [1, 1, 1, 1, 1, 1]).types(Integer, Integer, Integer).build()
    def frame = ModelFrame.of('y ~ x', data).subset([true, false, true, true, true, true]).evaluate()
    def result = new QuantileMethod().fit(frame)
    assertEquals(frame.response.size(), result.fittedValues.length)
    assertArrayEquals([0d, 0d, 0d, 0d] as double[], result.residuals, 1e-10d)
    assertThrows(UnsupportedOperationException) { new QuantileMethod().fit(ModelFrame.of('y ~ x', data).weights('w').evaluate()) }
    assertThrows(UnsupportedOperationException) { new QuantileMethod().fit(ModelFrame.of('y ~ x', data).offset('w').evaluate()) }
    def smoothFrame = ModelFrame.of('y ~ s(x, k=3, bs="cr")', data).evaluate()
    assertThrows(IllegalArgumentException) { new QuantileMethod().fit(smoothFrame) }
    assertThrows(IllegalArgumentException) { FitDsl.rq(data) { y | smooth(x, k: 3, bs: 'cr') } }
  }
  @Test
  void brPreservesFitsAcrossPredictorUnitsWithoutMutatingInputs() {
    List<List<Number>> rows = (1..31).collect { int i -> [i, (i * 7) % 13] }
    List<Number> y = rows.collect { row -> -0.7d + 2.0d * row[0] - 0.3d * row[1] + Math.sin(row[0] as double) }
    [0.25, 0.5, 0.9].each { Number tau ->
      def reference = QuantileRegression.fit(rows, y, tau)
      [1e-12d, 1e-8d, 1e8d, 1e12d].each { double scale ->
        def scaledRows = rows.collect { row -> [row[0] * scale, row[1] / scale] }
        def fit = QuantileRegression.fit(scaledRows, y, tau)
        assertEquals(reference.coefficients[0], fit.coefficients[0], 1e-8d)
        assertEquals(reference.coefficients[1], fit.coefficients[1] * scale, 1e-8d)
        assertEquals(reference.coefficients[2], fit.coefficients[2] / scale, 1e-8d)
        assertArrayEquals(reference.predictRows(rows)*.doubleValue() as double[],
          fit.predictRows(scaledRows)*.doubleValue() as double[], 1e-8d)
        assertEquals(rows[0][0] * scale, scaledRows[0][0])
      }
    }
  }

}
