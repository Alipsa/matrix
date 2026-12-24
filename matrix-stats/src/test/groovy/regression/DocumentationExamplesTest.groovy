package regression

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.Formula
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.formula.SplineBasisExpander
import se.alipsa.matrix.stats.regression.FitDsl
import se.alipsa.matrix.stats.regression.FitRegistry
import se.alipsa.matrix.stats.regression.GamDiagnostics
import se.alipsa.matrix.stats.regression.GamOptions
import se.alipsa.matrix.stats.regression.LoessOptions
import se.alipsa.matrix.stats.regression.QuantileOptions
import se.alipsa.matrix.stats.regression.QuantileRegression
import se.alipsa.matrix.stats.timeseries.DurbinWatson

/**
 * Executes the documented 3.0 examples from matrix-stats/README.md
 * (sections "Regression and residual inference in 3.0" and "Gaussian GAM, fitted prediction,
 * and migration") so the documentation cannot drift from the shipped API.
 */
class DocumentationExamplesTest {

  @Test
  void basicInferencePredictionAndSurfaceExample() {
    Matrix data = Matrix.builder('Example')
        .columns(x: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12],
            y: [3.2, 4.8, 7.3, 8.7, 11.2, 12.9, 15.4, 16.8, 19.1, 20.7, 23.3, 24.9])
        .types(Integer, BigDecimal)
        .build()

    def frame = ModelFrame.of('y ~ x', data).evaluate()
    def dw = DurbinWatson.testModel(frame)
    assertNotNull(dw.pValue)

    def qr = QuantileRegression.fit((1..12).collect { [it] }, data['y'], 0.5)
    def prediction = qr.predictRow([13])
    assertInstanceOf(BigDecimal, prediction)

    def rqResult = FitDsl.rq(data, new QuantileOptions(0.5)) { y | x }
    def interpolated = FitDsl.loess(data) { y | x }
    def direct = FitDsl.loess(data, new LoessOptions(0.75, 2, 'direct', 0.2)) { y | x }
    Matrix future = Matrix.builder().columns(x: [13]).types(Integer).build()
    assertEquals(1, rqResult.predict(future).size())
    assertEquals([null], interpolated.predict(future))
    assertNotNull(direct.predict(future)[0])
  }

  @Test
  void gaussianGamFittedPredictionAndMigrationExample() {
    def rows = new File('src/test/resources/r-reference/mcycle.csv').readLines('UTF-8')
        .drop(1).collect { line -> line.split(',')*.toBigDecimal() }
    Matrix mcycle = Matrix.builder('mcycle').columnNames('times', 'accel')
        .rows(rows).types(BigDecimal, BigDecimal).build()
    def gam = FitRegistry.instance().get('gam')
    def defaultFrame = ModelFrame.of('accel ~ s(times)', mcycle).evaluate()
    def fit = gam.fit(defaultFrame)
    GamDiagnostics diagnostics = fit.diagnostics as GamDiagnostics
    assertEquals('REML', diagnostics.criterion)
    assertTrue(diagnostics.edf > 1)             // total EDF includes the intercept
    assertEquals(1, diagnostics.smoothEdf.size())
    assertTrue(diagnostics.scale > 0)           // RSS / (n - total EDF)
    assertTrue(diagnostics.remlScale > 0)       // profiled Dp / (n - Mp), used by REML
    Matrix query = Matrix.builder().columns(times: [5, 20, 40]).types(Integer).build()
    assertEquals(3, fit.predict(query).size())

    def crFrame = ModelFrame.of('accel ~ s(times, k=10, bs="cr")', mcycle).evaluate()
    gam.fit(crFrame)
    def gcv = gam.fit(crFrame, GamOptions.auto('GCV.Cp'))
    def fixed = gam.fit(crFrame, GamOptions.fixed(1.0))
    assertNull(gcv.diagnostics.remlScale)
    assertEquals('fixed', fixed.diagnostics.optimizer)
    assertEquals(0, fixed.diagnostics.iterations)
    assertNull(new GamOptions().lambda)

    assertEquals('accel ~ 1 + s(times, k=7, bs="tp")',
        Formula.normalize('accel ~ S(times, 6)').asFormulaString())
    double[][] legacy = SplineBasisExpander.naturalCubicSplineBasis(mcycle['times'], 6)
    assertEquals(6, legacy[0].length)
  }
}
