package test.alipsa.groovy.matrix.tablesaw

import static org.junit.jupiter.api.Assertions.assertThrows

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test
import tech.tablesaw.aggregate.AggregateFunctions
import tech.tablesaw.api.ColumnType
import tech.tablesaw.column.numbers.BigDecimalColumnType

import se.alipsa.matrix.tablesaw.gtable.Gtable

import java.time.LocalDate

class GtablePolishTest {

  private static ColumnType infer(Object... values) {
    Gtable.create([c: values.toList()]).column(0).type()
  }

  @Test
  void infersTypesFromAllValues() {
    def n = 1
    def bigDecimal = BigDecimalColumnType.instance()
    assert infer("a${n}", 'b') == ColumnType.STRING
    assert infer(1 as byte, 2 as short) == ColumnType.SHORT
    assert infer(1 as byte, 2) == ColumnType.INTEGER
    assert infer(1, 2L, 3 as short) == ColumnType.LONG
    assert infer(1, 2.5) == bigDecimal
    assert infer(1.5d, 2G) == bigDecimal
    assert infer(1.5f, null, 2f) == ColumnType.FLOAT
    assert infer(1, 2.5d) == ColumnType.DOUBLE
    assert infer(1.5f, 2.5d) == ColumnType.DOUBLE
    assert infer(1, 2.5f) == ColumnType.DOUBLE
    assert infer(9007199254740993L, 1.5d) == bigDecimal
    assert infer(9007199254740992L, 1.5d) == ColumnType.DOUBLE
    assert infer(true, null) == ColumnType.BOOLEAN
    assert infer(LocalDate.now()) == ColumnType.LOCAL_DATE
    assert infer(null, null) == ColumnType.STRING
    assert Gtable.create([c: [1, null, 2.5]]).column(0).asList() == [1.0, null, 2.5]
  }

  @Test
  void incompatibleMixesNameColumnAndTypes() {
    [[LocalDate.now(), 1], ['a', 1], [true, 1], [LocalDate.now(), 'a']].each { values ->
      def error = assertThrows(IllegalArgumentException, { Gtable.create([mix: values]) }, values.toString())
      assert error.message.contains("'mix'")
      values.each { assert error.message.contains(it.class.name): error.message }
    }
    assertThrows(IllegalArgumentException) { Gtable.create([c: [new Object()]]) }
    assertThrows(IllegalArgumentException) { Gtable.create([c: [1, new Object()]]) }
  }

  @Test
  @CompileStatic
  void rowMethodsReturnGtable() {
    Gtable table = Gtable.create([x: [3, 1, 2], g: ['a', 'b', 'a'], h: ['c', 'c', 'd']] as LinkedHashMap<String, List<?>>)
    List<Gtable> results = [
        table.emptyCopy(),
        table.emptyCopy(5),
        table.where(table.intColumn('x').isGreaterThan(1)),
        table.where { t -> t.numberColumn('x').isGreaterThan(1) },
        table.dropWhere(table.intColumn('x').isGreaterThan(1)),
        table.dropWhere { t -> t.numberColumn('x').isGreaterThan(1) },
        table.rows(0, 1),
        table.dropRows(0),
        table.inRange(2),
        table.inRange(0, 2),
        table.dropRange(1),
        table.dropRange(0, 1),
        table.first(2),
        table.last(2),
        table.sampleN(2),
        table.sampleX(0.5d),
        table.sortOn(0),
        table.sortOn('x'),
        table.sortOn(tech.tablesaw.sorting.Sort.on('x', tech.tablesaw.sorting.Sort.Order.ASCEND)),
        table.sortOn({ a, b -> a.getInt('x') <=> b.getInt('x') } as Comparator<tech.tablesaw.api.Row>),
        table.sortAscendingOn('x'),
        table.sortDescendingOn('x'),
        table.pivot('g', 'h', 'x', AggregateFunctions.sum),
        table.pivot(table.stringColumn('g'), table.stringColumn('h'), table.intColumn('x'), AggregateFunctions.sum)
    ]
    Gtable[] split = table.sampleSplit(0.5d)
    Gtable[] stratified = table.stratifiedSampleSplit(table.stringColumn('g'), 0.5d)
    results.addAll(split)
    results.addAll(stratified)
    assert results.every { it.getClass() == Gtable }
  }

  @Test
  void narrowedMethodsKeepTheirResults() {
    def table = Gtable.create([x: [3, 1, 2]])
    assert table.sortAscendingOn('x')[0].asList() == [1, 2, 3]
    assert table.first(1)[0].asList() == [3]
    assert table.emptyCopy().columnNames() == ['x']
    assert table.emptyCopy().rowCount() == 0
    assert Gtable.create().emptyCopy().columnCount() == 0
  }
}
