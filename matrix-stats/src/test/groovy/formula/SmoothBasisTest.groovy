package formula

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.Formula
import se.alipsa.matrix.stats.formula.FormulaExpression
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.formula.SmoothBasis
import se.alipsa.matrix.stats.regression.LmMethod

import java.util.logging.Handler
import java.util.logging.LogRecord

class SmoothBasisTest {

  @Test
  void crUsesUniqueQuantileKnotsAndFrozenConstraint() {
    List<String> rows = getClass().getResource('/r-reference/mcycle.csv').readLines().drop(1)
    double[] x = rows.collect { it.split(',')[0] as double } as double[]
    SmoothBasis basis = SmoothBasis.fit(x, 10, 'cr')
    assertArrayEquals([2.4d, 9.066666666666666d, 14.733333333333333d, 17.8d, 22.4d,
      26.333333333333336d, 31.2d, 36.8d, 44.266666666666666d, 57.6d] as double[], basis.knots, 1e-12d)
    // mgcv 1.9.5 smoothCon(s(times,bs="cr",k=10), mcycle), before constraint absorption.
    assertEquals(0.19063358572969996d, basis.scale, 1e-11d)
    assertEquals(8, basis.rank)
    double[][] design = basis.evaluate(x)
    (0..<9).each { int column ->
      assertEquals(0d, design.sum { double[] row -> row[column] } as double, 1e-11d)
    }
    double[] knots = basis.knots
    knots[0] = 100d
    double[][] penalty = basis.penalty
    penalty[0][0] = 999d
    assertEquals(2.4d, basis.knots[0], 1e-12d)
    assertNotEquals(999d, basis.penalty[0][0])
    assertArrayEquals(basis.evaluate([5d, 20d, 40d] as double[])[1], basis.evaluate([20d] as double[])[0], 1e-13d)
    assertThrows(IllegalArgumentException) { SmoothBasis.fit([1d, 2d] as double[], 3, 'cr') }
  }

  @Test
  void normalizesAliasesAndDimensionsWithFrozenTp() {
    ['s', 'S', 'smooth', 'SmOoTh'].each { String alias ->
      assertEquals("${alias}(x)", Formula.parse("y ~ ${alias}(x)").predictors.asFormulaString())
      assertEquals('y ~ 1 + s(x, k=10, bs="tp")', Formula.normalize("y ~ ${alias}(x)").asFormulaString())
      assertEquals('y ~ 1 + s(x, k=7, bs="tp")', Formula.normalize("y ~ ${alias}(x, 6)").asFormulaString())
    }
    Matrix data = Matrix.builder().columns(x: (1..20).toList(), y: (1..20).toList()).types(Integer, Integer).build()
    ['s(x)', 'smooth(x, 6)', 'S(x, k=7)', 's(x, bs="tp")'].each { String term ->
      def tpFrame = ModelFrame.of("y ~ ${term}", data).evaluate()
      assertTrue(tpFrame.data.columnCount() >= 6)
    }
    def frame = ModelFrame.of('y ~ smooth(x, k=5, bs="cr")', data).evaluate()
    assertEquals(4, frame.data.columnCount())
    assertThrows(IllegalArgumentException) { new LmMethod().fit(frame) }
    Matrix batch = Matrix.builder().columns(x: [4, 8]).types(Integer).build()
    Matrix encoded = frame.fittedDesign.transform(batch)
    assertEquals(frame.data[3, 0], encoded[0, 0])
    assertEquals(frame.data[7, 0], encoded[1, 0])
  }

  @Test
  void quotesAndNamedArgumentsRoundTripAndInvalidOptionsFail() {
    FormulaExpression.StringLiteral literal = new FormulaExpression.StringLiteral('quote" and newline\n', 0, 0)
    def parsed = Formula.parse("y ~ s(x, bs=${literal.asFormulaString()})")
    assertEquals(literal.value, parsed.predictors.arguments[1].expression.value)
    String canonical = Formula.normalize("y ~ smooth(x, bs='cr', k=5)").asFormulaString()
    assertEquals('y ~ 1 + s(x, k=5, bs="cr")', canonical)
    assertEquals(canonical, Formula.normalize(canonical).asFormulaString())
    ['s(x, k=4, k=5)', 's(x, 4, k=5)', 's(x, invalid=2)', 's(x, k=0)',
      's(x, k=2.5)', 's(x, bs="unknown")', 'log(x, k=5)'].each { String term ->
      assertThrows(IllegalArgumentException) { Formula.normalize("y ~ ${term}") }
    }
    def stringLiteral = assertThrows(IllegalArgumentException) { Formula.normalize('y ~ log("x")') }
    assertTrue(stringLiteral.message.contains("'x'"), stringLiteral.message)
    assertTrue(stringLiteral.message.contains('position'), stringLiteral.message)
  }

  @Test
  void minimumDimensionWarnsOnceAndCanonicalRenormalizationAndBasisAreSilent() {
    java.util.logging.Logger logger = java.util.logging.Logger.getLogger('se.alipsa.matrix.stats.formula.FormulaSupport')
    List<LogRecord> records = []
    Handler handler = new Handler() {
      @Override
      void publish(LogRecord record) { records << record }
      @Override
      void flush() {}
      @Override
      void close() {}
    }
    logger.addHandler(handler)
    try {
      String canonical = Formula.normalize('y ~ s(x, 1) + s(z, k=2, bs="cr")').asFormulaString()
      assertEquals(1, records.size())
      Formula.normalize(canonical)
      assertEquals(1, records.size())
      def frame = ModelFrame.of('y ~ s(x, k=3, bs="cr")',
        Matrix.builder().columns(x: (1..6).toList(), y: (1..6).toList()).types(Integer, Integer).build()).evaluate()
      frame.fittedDesign.transform(Matrix.builder().columns(x: [2, 4]).types(Integer).build())
      assertEquals(1, records.size())
    } finally {
      logger.removeHandler(handler)
    }
  }

  @Test
  void topEigenvectorsMatchFullSymmetricDecomposition() {
    // Exercises the Lanczos path (n > 64 and n > 2k) against a dense reference decomposition.
    double[] points = (1..120)*.doubleValue()
    int n = points.length
    double[][] e = new double[n][n]
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < i; j++) {
        double r = Math.abs(points[i] - points[j])
        e[i][j] = e[j][i] = r * r * r / 12
      }
    }
    int k = 8
    double[][] u = SmoothBasis.topEigenvectors(e, k)
    def reference = new org.ejml.simple.SimpleMatrix(e).eig()
    List<Double> referenceMagnitudes = (0..<n).collect { Math.abs(reference.getEigenvalue(it).getReal()) }.sort()
    List<Double> rayleigh = (0..<k).collect { int col ->
      double[] vector = u*.getAt(col)
      double[] product = e.collect { row -> (0..<n).sum { row[it] * vector[it] } as double } as double[]
      double theta = (0..<n).sum { vector[it] * product[it] } as double
      double residual = Math.sqrt((0..<n).sum { (product[it] - theta * vector[it])**2 } as double)
      assertTrue(residual <= 1e-8 * Math.max(1, Math.abs(theta)), "residual $residual theta $theta")
      Math.abs(theta)
    }.sort { double a, double b -> b <=> a }
    (0..<k).each { int i ->
      assertEquals(referenceMagnitudes[n - 1 - i], rayleigh[i], 1e-8 * Math.max(1, referenceMagnitudes[n - 1 - i]))
    }
    (0..<k).each { int a ->
      (0..<k).each { int b ->
        double dot = (0..<n).sum { u[it][a] * u[it][b] } as double
        assertEquals(a == b ? 1 : 0, dot, 1e-8)
      }
    }
  }

  @Test
  void topEigenvectorsStayPerPairPreciseAtLargeK() {
    // The radial spectrum falls off steeply; per-pair convergence keeps the last of k=30
    // eigenpairs precise, where a largest-eigenvalue-scaled bound would leave ~4e-5 residuals.
    int n = 2000
    double[] points = (1..n)*.doubleValue()
    double[][] e = new double[n][n]
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < i; j++) {
        double r = Math.abs(points[i] - points[j])
        e[i][j] = e[j][i] = r * r * r / 12
      }
    }
    int k = 30
    double[][] u = SmoothBasis.topEigenvectors(e, k)
    (0..<k).each { int col ->
      double[] vector = u*.getAt(col)
      double[] product = e.collect { row -> (0..<n).sum { row[it] * vector[it] } as double } as double[]
      double theta = (0..<n).sum { vector[it] * product[it] } as double
      double residual = Math.sqrt((0..<n).sum { (product[it] - theta * vector[it])**2 } as double)
      assertTrue(residual <= 1e-8 * Math.max(1, Math.abs(theta)), "col $col theta $theta residual $residual")
    }
  }

  @Test
  @Tag('slow')
  void thinPlateBasisAtTwoThousandKnotsStaysInteractive() {
    // The default s(x) basis is tp; construction must stay cheap at the 2000-knot cap.
    // Records timings without a hard wall-clock assertion (slow-host CI may vary).
    double[] unique = (1..2000)*.doubleValue()
    double median = (1..3).collect {
      long start = System.nanoTime()
      SmoothBasis.fit(unique, 10, 'tp')
      (System.nanoTime() - start) / 1e6
    }.sort()[1]
    println "Thin-plate tp basis construction at 2000 knots, median of 3: ${median} ms"
    assertTrue(median < 5000, "Thin-plate basis construction took ${median} ms")
  }
  @Test
  void smoothDimensionsRejectIntegerOverflowAsInvalidInput() {
    ['s(x, k=99999999999)', 's(x, 99999999999)', 's(x, 2147483647)'].each { String term ->
      def ex = assertThrows(IllegalArgumentException) { Formula.normalize("y ~ ${term}") }
      assertTrue(ex.message.contains('s()'), ex.message)
    }
  }

  @Test
  void repeatedSmoothColumnsRemainUniqueAndFrozenForPrediction() {
    Matrix data = Matrix.builder().columns(x: (1..30).toList(),
      x_2: (1..30).collect { (it * 7) % 31 },
      s_x_1: (1..30).collect { it % 4 }, y: (1..30).toList()
    ).types(Integer, Integer, Integer, Integer).build()
    ['y ~ s(x) + s(x, k=5) + s(x_2) + s_x_1',
      'y ~ s(x_2) + s(x) + s(x, k=5) + s_x_1'].each { String formula ->
      def frame = ModelFrame.of(formula, data).evaluate()
      assertEquals(frame.predictorNames.size(), frame.predictorNames.toSet().size())
      assertEquals(frame.predictorNames.size(), frame.data.columnCount())
      assertEquals(frame.data.columnNames(), frame.fittedDesign.transform(data).columnNames())
      assertEquals(frame.data, frame.fittedDesign.transform(data))
      assertEquals(frame.predictorNames.toSet(), frame.terms.terms.collectMany { it.columns }.toSet())
    }
  }

}
