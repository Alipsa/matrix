package formula

import static org.junit.jupiter.api.Assertions.*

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
}
