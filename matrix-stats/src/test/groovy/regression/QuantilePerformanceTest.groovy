package regression

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import util.ReferenceFixtures

import se.alipsa.matrix.stats.regression.QuantileRegression

@Tag('slow')
class QuantilePerformanceTest {

  @Test
  void recordsWarmMedianForSeededTwoThousandAndTwentyThousandRows() {
    [2000, 20000].each { int size ->
      def rows = ReferenceFixtures.numericRows("quantile-${size}.csv")
      List<Number> x = rows.collect { it[0] }
      List<Number> y = rows.collect { it[1] }
      3.times { new QuantileRegression(x, y, 0.5) }
      List<Double> seconds = []
      5.times {
        long started = System.nanoTime()
        def fit = new QuantileRegression(x, y, 0.5)
        seconds << (System.nanoTime() - started) / 1e9d
        double[] expected = size == 2000 ? [1.9763733772976639d, 3.0034060563179610d] as double[] :
          [1.9885457007499252d, 3.0036171579540096d] as double[]
        assertArrayEquals(expected, fit.coefficients, 1e-8d)
      }
      seconds.sort()
      println "BR n=${size}, 3 warmups, median of 5=${seconds[2]} seconds; ${System.getProperty('os.name')}/${System.getProperty('os.arch')}, Java ${System.getProperty('java.version')}"
    }
  }
}
