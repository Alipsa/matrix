package regression

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import util.ReferenceFixtures

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.regression.*

class LoessSurfaceTest {

  @Test
  void fullFittedVectorsAndPredictionsMatchBothRSurfaces() {
    Matrix data = ReferenceFixtures.numericMatrix('loess-2000.csv')
    def references = ReferenceFixtures.numericRows('loess-2000-reference.csv')
    def frame = ModelFrame.of('y ~ x', data).evaluate()
    ['interpolate', 'direct'].eachWithIndex { String name, int column ->
      def fit = new LoessMethod().fit(frame, new LoessOptions(0.3, 2, name))
      double[] actual = fit.fittedValues
      references.eachWithIndex { row, int i ->
        double expected = row[column].doubleValue()
        assertEquals(expected, actual[i], 1e-8d + 1e-6d*Math.abs(expected))
      }
      double expected = column == 0 ? -0.94456083373810562d : -0.94569099788647304d
      assertEquals(expected, fit.predict(Matrix.builder().columns(x: [5]).types(Integer).build())[0].doubleValue(), 1e-8d)
    }
    def defaultFit = FitDsl.loess(data) { y | x }
    def explicitFit = new LoessMethod().fit(frame, new LoessOptions(0.75, 2, 'interpolate'))
    assertArrayEquals(explicitFit.fittedValues, defaultFit.fittedValues, 0d)
  }

  @Test
  void gridMatchesRAndTinyCellsRespectVertexCap() {
    def rows = ReferenceFixtures.numericRows('loess-2000.csv')
    double[] x = rows.collect { it[0].doubleValue() } as double[]
    double[] y = rows.collect { it[1].doubleValue() } as double[]
    double[] weights = ([1d] * x.length) as double[]
    def surface = new LoessSurface(x, y, weights, 0.3d, 2, true, 0.2d)
    double[] expected = ReferenceFixtures.numericRows('loess-2000-vertices.csv').collect { it[0].doubleValue() } as double[]
    assertArrayEquals(expected, surface.vertices, 1e-12d)
    def limited = ReferenceFixtures.numericRows('loess-vertex-cap.csv')
    def cap = new LoessSurface(limited.collect { it[0].doubleValue() } as double[],
      limited.collect { it[1].doubleValue() } as double[], ([1d] * limited.size()) as double[], 0.75d, 2, true, 1e-6d)
    assertTrue(cap.vertexCapReached)
    assertEquals(251, cap.vertices.length)
    limited.each { row -> assertEquals(row[2].doubleValue(), cap.predict(row[0].doubleValue()), 1e-8d) }
  }

  @Test
  void publicDomainUsesFilteredRowsIncludingZeroWeightsAndFreezesTrainingState() {
    List<Number> x = (-2..24).toList()
    List<Number> y = x.collect { Math.sin(it.doubleValue()/4d)+0.1d*Math.cos(it.doubleValue()) }
    y[1] = null
    y[25] = null
    List<Number> weights = x.collect { it in [0, 22] ? 0 : 1 }
    Matrix data = Matrix.builder().columns(x: x, y: y, w: weights).types(Integer, BigDecimal, Integer).build()
    def frame = ModelFrame.of('y ~ x', data).weights('w').subset(x.collect { it >= -1 && it <= 23 }).evaluate()
    def fit = new LoessMethod().fit(frame)
    Matrix query = Matrix.builder().columns(x: [-1, 0, 0.5, 1, 21, 21.5, 22, 23]).types(BigDecimal).build()
    def predictions = fit.predict(query)
    assertNull(predictions[0])
    assertNull(predictions[7])
    assertTrue(predictions[1..6].every { it != null })
    assertThrows(UnsupportedOperationException) { predictions.add(null) }
    data[2, 'y'] = 999G
    data[2, 'w'] = 100
    assertEquals(predictions, fit.predict(query))
    def direct = new LoessMethod().fit(frame, new LoessOptions(0.75, 2, 'direct'))
    assertTrue(direct.predict(query).every { it != null })
  }

  @Test
  void zeroCellAndExpandedInternalBoxDoNotExpandPublicPredictionDomain() {
    double[] x = (1..6).collect { it as double } as double[]
    double[] y = [3.2d, 4.8d, 7.3d, 8.7d, 11.2d, 12.9d] as double[]
    def surface = new LoessSurface(x, y, ([1d]*6) as double[], 0.75d, 2, true, 0.2d)
    assertEquals(0, surface.cellSize)
    assertEquals(8, surface.vertices.length)
    assertNull(surface.predict(0.975d))
    assertNull(surface.predict(6.025d))
    assertEquals(3.2d, surface.predict(1d), 1e-10d)
    assertEquals(12.9d, surface.predict(6d), 1e-10d)
  }

  @Test
  @CompileStatic
  void generatedConstructorAritiesInitializeEveryOption() {
    List<LoessOptions> options = [new LoessOptions(), new LoessOptions(0.6), new LoessOptions(0.6, 1),
      new LoessOptions(0.6, 1, 'direct'), new LoessOptions(0.6, 1, 'direct', 0.3)]
    options.eachWithIndex { LoessOptions item, int arity ->
      assertNotNull(item.surface)
      assertEquals(arity == 4 ? 0.3G : 0.2G, item.cell)
    }
    assertEquals('interpolate', options[0].surface)
    assertEquals(2, options[0].degree)
    assertEquals('interpolate', options[2].surface)
    assertEquals('direct', options[3].surface)
    assertThrows(IllegalArgumentException) { new LoessOptions(0.75, 2, null) }
    assertThrows(IllegalArgumentException) { new LoessOptions(0.75, 2, 'interpolate', 0) }
    assertThrows(IllegalArgumentException) { new LoessOptions(Double.NaN) }
  }

  @Test
  @Tag('slow')
  void recordsBothSurfaceTimingsAtTwoThousandAndTwentyThousandRows() {
    [2000, 20000].each { int size ->
      def rows = ReferenceFixtures.numericRows("loess-${size}.csv")
      double[] x = rows.collect { it[0].doubleValue() } as double[]
      double[] y = rows.collect { it[1].doubleValue() } as double[]
      [true, false].each { boolean interpolate ->
        long started = System.nanoTime()
        def surface = new LoessSurface(x, y, ([1d]*size) as double[], 0.3d, 2, interpolate, 0.2d)
        x.each { assertNotNull(surface.predict(it)) }
        println "Loess n=${size}, interpolate=${interpolate}, construct+training predictions (one run)=${(System.nanoTime()-started)/1e9d} seconds"
      }
    }
  }
}
