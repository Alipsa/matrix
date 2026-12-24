package se.alipsa.matrix.stats.timeseries

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import java.util.function.DoubleUnaryOperator

class DurbinWatsonFallbackTest {

  @Test
  void exactFailureFallsBackIncludingInsufficientApproximationSample() {
    List<Number> y = [3, 2, 5, 4, 8, 6]
    def x = (1..6).collect { [it] }
    def expected = DurbinWatson.test(y, x, new DurbinWatsonOptions('greater', false))
    [Double.NaN, 1.2d].each { double failed ->
      def result = DurbinWatson.testWithExactProbability(y, x, new DurbinWatsonOptions(),
        { double ignored -> failed } as DoubleUnaryOperator)
      assertEquals(expected.pValue.doubleValue(), result.pValue.doubleValue(), 1e-12d)
      assertEquals('normal approximation', result.method)
    }
    def small = DurbinWatson.testWithExactProbability(y.take(4), x.take(4), new DurbinWatsonOptions(),
      { double ignored -> 1.2d } as DoubleUnaryOperator)
    assertEquals(1G, small.pValue)
    assertEquals('normal approximation', small.method)
  }

  @Test
  void panEndpointBehaviorAndInteriorMatchLmtestFortranReferences() {
    double[] eigenvalues = (1..4).collect { 2d-2d*Math.cos(Math.PI*it/5d) } as double[]
    double maximum = eigenvalues.max()
    assertTrue(Double.isNaN(PanDistribution.cumulative(maximum, eigenvalues)))
    assertEquals(1d, PanDistribution.cumulative(maximum-1e-12d, eigenvalues), 1e-12d)
    assertEquals(0.5d, PanDistribution.cumulative(2d, eigenvalues), 1e-12d)
  }
}
