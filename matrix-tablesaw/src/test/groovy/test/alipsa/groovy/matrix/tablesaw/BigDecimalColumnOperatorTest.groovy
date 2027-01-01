package test.alipsa.groovy.matrix.tablesaw

import static org.junit.jupiter.api.Assertions.assertThrows

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test
import tech.tablesaw.api.BigDecimalAggregateFunctions
import tech.tablesaw.api.BigDecimalColumn
import tech.tablesaw.api.DoubleColumn
import tech.tablesaw.api.IntColumn
import tech.tablesaw.api.NumericColumn
import tech.tablesaw.api.StringColumn
import tech.tablesaw.api.Table

// The operator methods are called by name where the operator would not compile or would bind elsewhere
@SuppressWarnings(['ExplicitCallToMultiplyMethod', 'ExplicitCallToPlusMethod',
    'ExplicitCallToMinusMethod', 'ExplicitCallToDivMethod'])
class BigDecimalColumnOperatorTest {

  private static BigDecimalColumn col(Object... values) {
    BigDecimalColumn.create('c', values.collect { it as BigDecimal } as BigDecimal[])
  }

  @Test
  void columnOperators() {
    def a = col(5.0, 7.0, null)
    def b = col(2.0, 2.0, 2.0)
    assert (a - b).asList() == [3.0, 5.0, null]
    assert (a / b).asList() == [2.5, 3.5, null]
    assert (-a).asList() == [-5.0, -7.0, null]
  }

  @Test
  void scalarOperators() {
    def a = col(6.0, null)
    assert (a + 1).asList() == [7.0, null]
    assert (a - 1).asList() == [5.0, null]
    assert (a / 4).asList() == [1.5, null]
    [2 as byte, 2 as short, 2, 2L, 2.0f, 2.0d, 2G, 2.0].each { Number n ->
      def product = a * n
      assert product instanceof BigDecimalColumn: n.class.simpleName
      assert product.asList() == [12.0, null]
    }
    assert a.asList() == [6.0, null]
  }

  @Test
  void scalarEdgeCases() {
    def a = col(6.0, null)
    [Double.NaN, Float.NaN].each { nan ->
      assert (a + nan).asList() == [null, null]
      assert (a - nan).asList() == [null, null]
      assert (a * nan).asList() == [null, null]
      assert (a / nan).asList() == [null, null]
    }
    [Double.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY].each { inf ->
      assertThrows(IllegalArgumentException) { a + inf }
      assertThrows(IllegalArgumentException) { a * inf }
      assertThrows(IllegalArgumentException) { a / inf }
    }
    assert (a * 1.1f).get(0) == 6.6
    assertThrows(ArithmeticException) { a / 0 }
    assert (col([null] as Object[]) / 0).asList() == [null]
    assert (col(1.0) / 3).get(0) == 0.3333333333333333G
  }

  @Test
  void uncastNullsFromDynamicCode() {
    def a = col(6.0, 1.0)
    def plus = a + null
    def minus = a - null
    def div = a / null
    [plus, minus, div].each {
      assert it instanceof BigDecimalColumn
      assert it.asList() == [null, null]
    }
    assertThrows(IllegalArgumentException) { a * null }
    assertThrows(IllegalArgumentException) { a.multiply(null) }
  }

  @Test
  void otherOperandsKeepGroovyCollectionBehaviour() {
    def a = col(6.0, 1.0)
    assert a + 'x' == [6.0, 1.0, 'x']
    def array = ['y'] as Object[]
    def appended = a + array
    assert appended.size() == 3
    assert appended[2].is(array)
    assert a - 'x' == [6.0, 1.0]
    assert a - [6.0] == [1.0]
  }

  @Test
  @CompileStatic
  void staticallyCompiledCalls() {
    BigDecimalColumn a = col(6.0, null)
    assert (a + 1).asList() == [7.0, null]
    assert (a - 1L).asList() == [5.0, null]
    assert (a * 2).asList() == [12.0, null]
    assert (a / 2.0d).asList() == [3.0, null]
    assert a.plus((Number) null).asList() == [null, null]
    assert a.minus((Number) null).asList() == [null, null]
    assert a.div((Number) null).asList() == [null, null]
    DoubleColumn product = times(a, 2)
    assert product.getDouble(0) == 12.0d
    assert a.multiply((Number) null).countMissing() == 2
    assertThrows(IllegalArgumentException) { a.multiply((NumericColumn) null) }
  }

  // A parameter is used since flow typing would give a Number local the type of its value
  @CompileStatic
  private static DoubleColumn times(BigDecimalColumn column, Number factor) {
    column.multiply(factor)
  }

  @Test
  void tableSortsAreExactAndKeepMissingPlacement() {
    BigDecimal low = 10000000000000000001G
    BigDecimal high = 10000000000000000002G
    def table = Table.create('t', col(high, null, low))
    assert table.sortAscendingOn('c').column(0).asList() == [low, high, null]
    assert table.sortDescendingOn('c').column(0).asList() == [null, high, low]
    def column = col(high, null, low)
    column.sortAscending()
    assert column.asList() == [null, low, high]
  }

  @Test
  void lagBeyondSizeIsAllMissing() {
    def a = col(1.0, 2.0)
    [2, -2, 5, -5, Integer.MAX_VALUE, Integer.MIN_VALUE].each {
      assert a.lag(it).asList() == [null, null]: it
    }
    assert a.lag(1).asList() == [null, 1.0]
    assert a.lag(-1).asList() == [2.0, null]
  }

  @Test
  void scalarResultsHaveDistinctNames() {
    def a = col(6.0)
    def results = [a + 2, a - 2, a * 2, a / 2, -a]
    assert results*.name() == ['c + 2', 'c - 2', 'c * 2', 'c / 2', '-c']
    assert Table.create('t', [a, *results]).columnCount() == 6
    assert a.name() == 'c'
  }

  @Test
  void otherNumericColumnsAreElementWise() {
    def a = col(10.0, 20.0)
    [IntColumn.create('i', [1, 2] as int[]), DoubleColumn.create('i', [1.0, 2.0] as double[])].each { other ->
      assert (a + other).asList() == [11.0d, 22.0d]
      assert (a - other).asList() == [9.0d, 18.0d]
      assert (a * other).asList() == [10.0d, 40.0d]
      assert (a / other).asList() == [10.0d, 10.0d]
    }
  }

  @Test
  @CompileStatic
  void bigDecimalColumnsHeldAsNumericColumnStayExact() {
    BigDecimalColumn a = col(10000000000000000001G)
    NumericColumn<?> other = col(1.0)
    assert (a.plus(other) as BigDecimalColumn).get(0) == 10000000000000000002G
    assert (a.minus(other) as BigDecimalColumn).get(0) == 10000000000000000000G
    // Division rounds to DECIMAL64, but must still be the BigDecimal division
    assert (a.div(other) as BigDecimalColumn).get(0) == a.divide(other as BigDecimalColumn).get(0)
  }

  @Test
  void supportedSummaryFormsKeepPrecision() {
    BigDecimal big = 10000000000000000001G
    def values = col(big, 1.0)
    def table = Table.create('t', StringColumn.create('g', ['x', 'x'] as String[]), values)
    assert BigDecimalAggregateFunctions.sum.summarize(values) == big + 1
    assert table.summarize('c', BigDecimalAggregateFunctions.sum).by('g').column(1).get(0) == big + 1
  }
}
