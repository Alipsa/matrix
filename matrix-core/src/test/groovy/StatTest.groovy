import static org.junit.jupiter.api.Assertions.*
import static se.alipsa.matrix.core.ListConverter.*
import static se.alipsa.matrix.core.Stat.*
import static se.alipsa.matrix.core.ValueConverter.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Column
import se.alipsa.matrix.core.Grid
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.core.Summary

import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

@SuppressWarnings('UnnecessaryGString')
class StatTest {

  @Test
  void testMean() {
    def matrix = [
        [1, 2, 3],
        [1.1, 1, 0.9],
        [null, 7, "2"]
    ]

    assertEquals(2.0g, mean(matrix[0], 1))
    def m = means(matrix, [1, 2])
    assertEquals(10.0G.divide(3.0G, java.math.MathContext.DECIMAL128), m[0])
    assertEquals(1.95g, m[1])

    Matrix table = Matrix.builder().columnNames(["v0", "v1", "v2"]).rows(matrix).build()
    List<BigDecimal> m2 = means(table, ["v1", "v2"])
    assertIterableEquals([mean(table.column('v1')), mean(table.column('v2'))], m2)

    Grid<Number> bar = new Grid<>([
        [12.0, 3.0, Math.PI],
        [1.9, 2, 3],
        [4.3, 2, 3]
    ])

    assertIterableEquals([6.07, 2.33, 3.05], means(bar, 2))
    assertNull(mean([null, null]))
    assertEquals(0.0g, mean([-1, 1], 1))
  }

  @Test
  void testMedian() {
    def matrix = [
        [1, 2, 3],
        [1.1, 1, 0.9],
        [null, 7, "2"]
    ]

    assertEquals(2 as BigDecimal, median(matrix[0]))
    def m = medians(matrix, [1, 2])
    assertEquals(2 as BigDecimal, m[0])
    assertEquals(1.95g, m[1])

    def table = Matrix.builder().columnNames(["v0", "v1", "v2"]).rows(matrix).build()
    def m2 = medians(table, ["v1", "v2"])
    assertIterableEquals(m, m2)
  }

  @Test
  void testMedians() {
    // Test medians(List<List<?>>, Integer) - single column variant
    def matrix = [
        [1, 2, 3],
        [1.1, 1, 0.9],
        [null, 7, "2"]
    ]

    def m1 = medians(matrix, 1)
    assertEquals(1, m1.size())
    assertEquals(2 as BigDecimal, m1[0])

    def m2 = medians(matrix, 2)
    assertEquals(1, m2.size())
    assertEquals(1.95g, m2[0])

    // Test medians(Matrix, String) - single column name variant
    def table = Matrix.builder().columnNames(["v0", "v1", "v2"]).rows(matrix).build()

    def m3 = medians(table, "v1")
    assertEquals(1, m3.size())
    assertEquals(2 as BigDecimal, m3[0])

    def m4 = medians(table, "v2")
    assertEquals(1, m4.size())
    assertEquals(1.95g, m4[0])
  }

  @Test
  void testMin() {
    def matrix = [
        [0.3, 2, 3],
        [1.1, 1, 0.9],
        [null, 7, "2"]
    ]

    assertEquals(0.3, min(matrix[0]))
    assertThrows(IllegalArgumentException) { min(matrix, 1..2) }
    def m = min(matrix, 1..2, true)
    assertEquals(1, m[0])
    assertEquals(0.9, m[1])

    def table = Matrix.builder().columnNames(["v0", "v1", "v2"]).rows(matrix).build()
    assertThrows(IllegalArgumentException) { min(table, ["v1", "v2"]) }
    def m2 = min(table, ["v1", "v2"], true)
    assertIterableEquals(m, m2)
  }

  @Test
  void testMax() {
    def matrix = [
        [0.3, 2, 3],
        [1.1, 1, 0.9],
        [null, 7, "2"]
    ]

    assertEquals(3, max(matrix[0]))
    def m = max(matrix, 1..2, true)
    assertEquals(7, m[0])
    assertEquals(3, m[1])

    def table = Matrix.builder().columnNames(["v0", "v1", "v2"]).rows(matrix).build()
    def m2 = max(table, ["v1", "v2"], true)
    assertIterableEquals(m, m2)
  }

  @Test
  void testMinMaxOnGridWithMultipleColumns() {
    Grid<Integer> grid = new Grid<>([
        [7, 4, 9],
        [2, 8, 3],
        [5, 1, 6]
    ])

    assertIterableEquals([2, 3], min(grid.rowList, [0, 2]))
    assertIterableEquals([7, 8], max(grid.rowList, [0, 1]))
  }

  @Test
  void testSd() {
    //
    def matrix = [
        [0.3, 2, 3],
        [1.1, 1, 0.9],
        [null, 7, "2"]
    ]

    assertEquals(1.365039681962885, sd(matrix[0]))
    assertEquals(1.365039681962885, sdSample([0.3, 2, 3]))
    def s = sd(matrix, [1, 2])
    assertEquals(3.214550253664318, s[0])
    assertEquals(1.484924240491750, s[1])

    def table = Matrix.builder().columnNames(["v0", "v1", "v2"]).rows(matrix).build()
    def s2 = sd(table, ["v1", "v2"])
    assertIterableEquals(s, s2)
  }

  @Test
  void testFrequency() {
    def values = [12.1, 23, 0, 12.1, 99, 0, 23, 12.1]
    def freq = frequency(values)
    assertEquals(2, freq.get(1, 1), "occurrences of 0")
    assertEquals(12.50, freq.get(3, 2), "occurrences of 99")
    assertEquals(23, freq.get(2, 0) as int, "occurrences of 23")
    assertEquals(37.50, freq.get(0, 2), "occurrences of 12.1")

    def table = Matrix.builder().data([id: 0..7, vals: values]).build()
    def freq2 = frequency(table, "vals")
    assertEquals(2, freq2.get(1, 1), "occurrences of 0 from table")
    assertEquals(12.50, freq2.get(3, 2), "occurrences of 99 from table")
    assertEquals(23, freq2.get(2, 0) as int, "occurrences of 23 from table")
    assertEquals(37.50, freq2.get(0, 2), "occurrences of 12.1 from table")

    def freq3 = frequency([null, 1,2,1,null])
    def row = freq3.findFirstRow(0, 'null')
    assertNotNull(row, freq3.content())
    assertEquals(2, row[FREQUENCY_FREQUENCY], freq3.content())
    assertEquals(2/5 * 100, row[FREQUENCY_PERCENT] as Double, freq3.content())

    def freq4 = frequency([null, 'Foo','Bar','Bar',null])
    Row nullRow = freq4.findFirstRow('Value', 'null')
    assertEquals(2, nullRow[FREQUENCY_FREQUENCY])
    assertEquals(2/5 * 100, nullRow[FREQUENCY_PERCENT] as Double)
  }

  @Test
  void testFrequencyTable() {
    def table = Matrix.builder().data([
        gear: [4, 4, 4, 3, 3, 3, 3, 4, 4, 4, 4, 3, 3, 3, 3, 3, 3, 4, 4, 4, 3, 3, 3, 3, 3, 4, 5, 5, 5, 5, 5, 4],
        vs  : [0, 0, 1, 1, 0, 1, 0, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 0, 0, 0, 0, 1, 0, 1, 0, 0, 0, 1]
    ]).types(Number, Number).build()

    def vsByGears = frequency(table, "gear", "vs")
    assertEquals(4, vsByGears.columnCount(), "column count\n" + vsByGears.content())
    assertEquals(2, vsByGears.rowCount(), "row count\n" + vsByGears.content())
    assertEquals(['0', '1'], vsByGears["vs"], vsByGears.content())
    assertEquals([12, 3], vsByGears["3"], vsByGears.content())
    assertEquals([2, 10], vsByGears["4"], vsByGears.content())
    assertEquals([4, 1], vsByGears["5"], vsByGears.content())
  }

  @Test
  void testSummary() {
    def table = Matrix.builder().data([
        v0: [0.3, 2, 3],
        v1: [1.1, 1, 0.9],
        v2: [null, 'Foo', "Foo"]
    ]).types([Number, double, String]).build()
    def sum = summary(table)
    //println summary
    assertEquals(0.3, sum['v0']["Min"])
    assertEquals(1.1, sum['v1']["Max"])
    assertEquals(2, sum['v2']["Number of unique values"])

    Summary colSum = summary(table.v1)
    assertEquals(1.1, colSum.v1["Max"])
    assertEquals(0.9, colSum['v1',"Min"])
  }

  @Test
  void testStr() {
    def table = Matrix.builder()
        .matrixName('Test')
        .data([
            v0: [0.3, 2, 3],
            v1: [1.1, 1, 0.9],
            v2: [null, 'Foo', "Foo"]
        ])
        .types([Number, double, String])
        .build()
    def structure = str(table)
    //println structure
    def rows = structure.toString().split('\n')
    assertEquals(5, rows.length)
    assertTrue(rows[0].startsWith('Matrix (Test'), 'First row')
    assertTrue(rows[1].startsWith('----'), 'second row')
    assertEquals(rows[0].length(), rows[1].length(), 'underline length')
    assertTrue(rows[4].startsWith('v2:'), 'Last row')
  }

  @Test
  void testQuartiles() {
    def data = [3, 6, 7, 8, 8, 10, 13, 15, 16, 20]
    def q = quartiles(data)
    assertIterableEquals([7, 15], q)

    data = [9, 9, 8, 9, 10, 9, 3, 5, 6, 8, 9, 10, 11, 12, 13, 11, 10]
    assertIterableEquals([8, 10], quartiles(data))
  }

  @Test
  void testSum() {
    def table = Matrix.builder()
        .matrixName('Test')
        .data(
            [
                v0: [0.3, 2, 3],
                v1: [1.1, 1, 0.9],
                v2: 1..3 as IntRange
            ])
        .types([Number, double, Integer])
        .build()
    [[expected: [5.3, 3, 6], actual: sum(table)],
     [expected: [3, 6], actual: sum(table, 'v1', 'v2')],
     [expected: [3, 6], actual: sum(table, 1..2)],
     [expected: [5.3, 6], actual: sum(table, [0, 2])]].each { Map example ->
      assertEquals(example.expected.size(), example.actual.size())
      example.expected.eachWithIndex { Number value, int i ->
        assertEquals(value, example.actual[i])
        assertInstanceOf(BigDecimal, example.actual[i])
      }
    }
  }

  @Test
  void testSumBy() {
    def empData = Matrix.builder()
        .data(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            department: ["IT", "OPS", "OPS", "IT", "Infra"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27"))
        .types([int, String, String, Number, LocalDate])
        .build()

    def sums = sumBy(empData, "salary", "department")
    def salaries = empData["salary"]

    assertEquals((salaries[0] + salaries[3]) as BigDecimal, sums.findFirstRow('department', "IT")[1])
    assertEquals((salaries[1] + salaries[2]) as BigDecimal, sums.findFirstRow('department', "OPS")[1])
    assertEquals(843.25g, sums.findFirstRow('department', "Infra")[1])
  }

  @Test
  void testMeanBy() {
    def empData = Matrix.builder()
        .data(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            department: ["IT", "OPS", "OPS", "IT", "Infra"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27"))
        .types(int, String, String, Number, LocalDate)
        .build()

    def sums = meanBy(empData, "salary", "department", 2)
    def salaries = empData["salary"]

    assertEquals(((salaries[0] + salaries[3]) / 2).setScale(2, RoundingMode.HALF_UP), sums.findFirstRow('department', "IT")[1])
    assertEquals(((salaries[1] + salaries[2]) / 2).setScale(2, RoundingMode.HALF_UP), sums.findFirstRow('department', "OPS")[1])
    assertEquals(843.25g, sums.findFirstRow('department', "Infra")[1])
  }

  @Test
  void testMedianBy() {
    def empData = Matrix.builder()
        .data(
            emp_id: 1..6,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary", "Stu"],
            department: ["IT", "OPS", "IT", "IT", "Infra", "OPS"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25, 611.0],
            start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27", "2020-01-15"))
        .types(int, String, String, Number, LocalDate)
        .build()

    Matrix sums = medianBy(empData, "salary", "department")
    Column salaries = empData["salary"]

    assertEquals(salaries[0] as BigDecimal,
        sums.findFirstRow('department', "IT")[1],
        "median for IT department"
    )
    assertEquals((salaries[1] + salaries[2]) / 2 as BigDecimal,
        sums.findFirstRow('department', "OPS")[1],
        "median for OPS department"
    )
    assertEquals(843.25g, sums.findFirstRow('department', "Infra")[1], "median for Infra department")
  }

  @Test
  void testMinMaxYearMonth() {
    def bp = toYearMonths(["2023-07", "2023-06", "2023-04", "2023-05"])
    assertEquals(bp.min(), min(bp))
    assertEquals(YearMonth.of(2023, 4), min(bp))
    assertEquals(bp.max(), max(bp))
    assertEquals(YearMonth.of(2023, 7), max(bp))
  }

  @Test
  void testMinMaxDates() {
    def expMin = asLocalDate("2023-04-10")
    def expMax = asLocalDate("2023-07-12")
    def bp = [
        expMax,
        asLocalDate("2023-06-01"),
        expMin,
        LocalDate.of(2023, 5, 1)
    ]
    assertEquals(bp.min(), min(bp))
    assertEquals(expMin, min(bp))
    assertEquals(bp.max(), max(bp))
    assertEquals(expMax, max(bp))
  }

  @Test
  void testMixedNumbers() {
    assertEquals(3.14d, min([6, 99g, 3.14d, 7 / 1.23, 5 as Short, (byte) 19, 787987987]) as double, 1e-12d)
    assertEquals(787987987, max([6, 99g, 3.14d, 7 / 1.23, 5 as Short, (byte) 19, 787987987]))
  }

  @Test
  void testApply() {
    List x = [0, 1, 2, 3]
    List y = [1, 2, 3, 4]
    def result = apply(x, y) { a, b ->
      a * b
    }
    assertIterableEquals([0, 2, 6, 12], result)
  }

  @Test
  void testMeanRows() {
    Matrix m = Matrix.builder().data(
        foo: [1.0,2.0,3.0],
        bar: [5.0,6.0,7.0],
        baz: [2.0, 3.0, 4.0],
        qux: [3.0, 1.0, 9.0]
    ).types([BigDecimal]*4)
    .build()
    assert [1.5, 2.5, 3.5] == meanRows(m, [0, 2])
    assert [3.0, 4.0, 5.0] == meanRows(m, 0..1)
    assert [3.0, 4.0, 5.0] == meanRows(m, 'foo', 'bar')
    assert [2.75, 3.0, 5.75] == meanRows(m, 0..3)
    assert [2.75, 3.0, 5.75] == meanRows(m)

    m.means = meanRows(m[0..3])
    assert [2.75, 3.0, 5.75] == m['means']
  }

  @Test
  void testSumRows() {
    Matrix m = Matrix.builder().data(
        foo: [1.0,2.0,3.0],
        bar: [5.0,6.0,7.0],
        baz: [2.0, 3.0, 4.0],
        qux: [3.0, 1.0, 9.0]
    ).types([BigDecimal]*4)
        .build()
    def sums = sumRows(m, [0, 2])
    assert [3.0, 5.0, 7.0] == sums
    assert [6.0, 8.0, 10.0] == sumRows(m, 0..1)
    assert [6.0, 8.0, 10.0] == sumRows(m, 'foo', 'bar')
    assert [11.0, 12.0, 23.0] == sumRows(m)

    m.addColumn('total', sumRows(m[0..2]))
    assertIterableEquals([8.0, 11.0, 14.0], m.total)
  }

  @Test
  void testMedianRows() {
    Matrix m = Matrix.builder().data(
        foo: [1.0,2.0,3.0],
        bar: [5.0,6.0,7.0],
        baz: [2.0, 3.0, 4.0],
        qux: [3.0, 1.0, 9.0]
    ).types([BigDecimal]*4)
        .build()

    //println m.content()
    assert [2.0, 2.0, 4.0] == medianRows(m, [0, 2, 3])
    assert [2.0, 3.0, 4.0] == medianRows(m, 0..2)
    assert [2.0, 3.0, 4.0] == medianRows(m, 'foo', 'bar', 'baz')
    assert [2.5, 2.5, 5.5] == medianRows(m, 0..3)
    assert [2.5, 2.5, 5.5] == medianRows(m)

    m['medians'] = medianRows(m[0..2])
    assert [2.0, 3.0, 4.0] == m.medians
  }

  @Test
  void testGroupBy() {
    def empData = Matrix.builder()
        .data(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            department: ["IT", "OPS", "OPS", "IT", "IT"],
            emp_type: ["Full-time", "Part-time", "Full-time", "Part-time", "Full-time"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27"))
        .types(int, String, String, String, Number, LocalDate)
        .build()

    def grouped = groupBy(empData, ['department', 'emp_type'])
    assertEquals(1, grouped.get('OPS', 'Full-time').rowCount())
    assertEquals(1, grouped.get('OPS', 'Part-time').rowCount())
    assertEquals(2, grouped.get('IT', 'Full-time').rowCount())
    assertEquals(1, grouped.get('IT', 'Part-time').rowCount())

    // Verify backward-compatible string key map
    def stringMap = grouped.toStringKeyMap()
    assertEquals(1, stringMap['OPS_Full-time'].rowCount())

    def ab = Matrix.builder().data(
        a: [1, 1, 2, 2, 2, 2, 2],
        b: ['A', 'B', 'A', 'B', 'B', 'A', 'B']
    )
        .types(int, String)
        .build()
    def grouped2 = groupBy(ab, 'a', 'b')
    assertEquals(1, grouped2.get(1, 'A').rowCount())
    assertEquals(1, grouped2.get(1, 'B').rowCount())
    assertEquals(2, grouped2.get(2, 'A').rowCount())
    assertEquals(3, grouped2.get(2, 'B').rowCount())
  }

  @Test
  void testStrWithEmptyMatrix() {
    // Test str() with completely empty matrix (no rows, no columns)
    Matrix emptyMatrix = Matrix.builder().matrixName('Empty').build()
    def structure = str(emptyMatrix)
    assertNotNull(structure)
    assertTrue(structure.toString().contains('Empty'))

    // Test str() with columns but no rows
    Matrix noRowsMatrix = Matrix.builder()
        .matrixName('NoRows')
        .columnNames(['col1', 'col2'])
        .types([String, Integer])
        .build()
    structure = str(noRowsMatrix)
    assertNotNull(structure)
    assertTrue(structure.toString().contains('NoRows'))
  }

  @Test
  void testStrWithSingleRowMatrix() {
    Matrix singleRowMatrix = Matrix.builder()
        .matrixName('SingleRow')
        .data([
            name: ['Ada'],
            score: [42]
        ])
        .types(String, Integer)
        .build()

    def structure = str(singleRowMatrix)
    assertEquals(['String', 'Ada'], structure['name'])
    assertEquals(['Integer', '42'], structure['score'])
  }

  @Test
  void testStatMethodsWithNullInput() {
    // Test mean with null/empty list
    assertNull(mean(null as List))
    assertNull(mean([]))

    // Test median with null/empty list
    assertNull(median(null as List))
    assertNull(median([]))

    // Test sd with null/empty list
    assertNull(sd(null as List))
    assertNull(sd([]))

    // Test variance with null/empty list
    assertNull(variance(null as List))
    assertNull(variance([]))
  }

  @Test
  void testStatMethodsWithSingleElement() {
    // Test median with single element
    def medianResult = median([5])
    assertNotNull(medianResult)
    assertEquals(new BigDecimal(5), medianResult)

    // Test sd with single element and bias correction (should return null for n-1=0 case)
    def result = sd([5.0], true)
    assertNull(result, "SD with single element and bias correction should return null")

    // Test sd with single element without bias correction (should work)
    def resultNoBias = sd([5.0], false)
    assertNotNull(resultNoBias)
    assertEquals(0.0, resultNoBias, 0.0001)

    def arrayVariance = variance([5.0g] as BigDecimal[], 5.0g)
    assertNull(arrayVariance)
  }

  @Test
  void testStatMethodsWithNoNumericValues() {
    // Test means with columns containing no numeric values (all nulls or non-numeric)
    def matrix = Matrix.builder()
        .columns(
            allNulls: [null, null, null],
            allStrings: ['a', 'b', 'c'],
            mixed: [null, 'x', null],
            hasNumbers: [1, 2, 3]
        )
        .types([String, String, String, Integer])
        .build()

    def meanResults = means(matrix, ['allNulls', 'allStrings', 'mixed', 'hasNumbers'])
    assertNull(meanResults[0], "Mean of all-null column should be null")
    assertNull(meanResults[1], "Mean of all-string column should be null")
    assertNull(meanResults[2], "Mean of mixed null/string column should be null")
    assertNotNull(meanResults[3], "Mean of numeric column should not be null")
    assertEquals(new BigDecimal(2), meanResults[3])

    // Test medians with same columns
    def medianResults = medians(matrix, ['allNulls', 'allStrings', 'mixed', 'hasNumbers'])
    assertNull(medianResults[0], "Median of all-null column should be null")
    assertNull(medianResults[1], "Median of all-string column should be null")
    assertNull(medianResults[2], "Median of mixed null/string column should be null")
    assertNotNull(medianResults[3], "Median of numeric column should not be null")
    assertEquals(new BigDecimal(2), medianResults[3])

    List rowList = [
        [1, null, 10],
        [3, null, 14],
        [5, null, null]
    ]
    assertIterableEquals([3.0g, null, 12.0g], means(rowList, [0, 1, 2]))
    assertIterableEquals([3 as BigDecimal, null, 12 as BigDecimal], medians(rowList, [0, 1, 2]))
  }

  @Test
  void testFrequencyTableFillsMissingCategories() {
    Matrix table = Matrix.builder().data(
        group: ['a', 'a', 'b', 'b', 'b'],
        value: ['x', 'y', 'y', 'z', 'z']
    ).types(String, String).build()

    Matrix result = frequency(table, 'group', 'value')

    assertEquals(['y', 'z', 'x'], result.column('value'))
    assertEquals([1, 0, 1], result.column('a'))
    assertEquals([1, 2, 0], result.column('b'))
  }

  @Test
  void testMeansUsesSamePrecisionAsMean() {
    Matrix table = Matrix.builder().data(
        doubles: [1.1d, 2.2d],
        mixed: [1, 2.2d]
    ).types(Double, Number).build()

    assertEquals([mean(table.column('doubles')), mean(table.column('mixed'))],
        means(table, ['doubles', 'mixed']))
  }

  @Test
  void testEmptyCategorySummaryReportsNoValues() {
    Column column = new Column('category', [], String)

    Summary result = summary(column)

    assertEquals(0, result.category['Number of unique values'])
    assertEquals('no values', result.category['Most frequent'])
  }

  @Test
  void testSumSkipsNonFiniteValues() {
    List<?> values = [1, Double.NaN, Double.POSITIVE_INFINITY, 2]

    assertEquals(3, sum(values))
    assertEquals(3L, sum(values, Long))
  }

  @Test
  void testMeanMedianSdSkipNonFiniteValues() {
    List<?> values = [1, Double.NaN, 2, Double.NEGATIVE_INFINITY, null]

    assertEquals(1.5, mean(values), 'mean')
    assertEquals(1.5, median(values), 'median')
    assertEquals(0.7071067811865476, sd(values) as double, 1e-15, 'sd')
    assertEquals(0.5, variance(values), 'variance')
  }

  @Test
  void testSelectedMeansExcludeNonfiniteAndStrings() {
    def data = [[1d, '5'], [Double.NaN, 3], [Float.NaN, null],
                [Double.POSITIVE_INFINITY, '7'], [Float.NEGATIVE_INFINITY, null]]
    assertEquals(1, means(data, [0, 1])[0])
    assertEquals(3, means(data, [0, 1])[1])
    assertEquals(1, means(data, 0..1)[0])
    assertEquals(3, means(data, 0..1)[1])
    assertIterableEquals([null], means([['5'], ['7']], [0]))
    assertIterableEquals([null], means([[Double.NaN], [Float.POSITIVE_INFINITY]], [0]))
    assertEquals(mean(['5', 3]), means([['5'], [3]], [0])[0])
    def table = Matrix.builder().columnNames(['a', 'b']).rows(data).types(Object, Object).build()
    means(data, [0, 1]).eachWithIndex { value, index ->
      assertEquals(mean(data.collect { it[index] }), value)
      assertEquals(means(table, ['a', 'b'])[index], value)
    }
  }

  @Test
  void testComparableGridMinima() {
    assertIterableEquals(['a'], min([['b'], ['a'], [null]], [0]))
    assertIterableEquals([null], min([['b'], ['a']], [0], true))
    assertIterableEquals([null], min([], [0]))
    assertIterableEquals([null], min([[null]], [0]))
    def dates = [[LocalDate.of(2026, 2, 1)], [LocalDate.of(2026, 1, 1)]]
    assertIterableEquals([LocalDate.of(2026, 1, 1)], min(dates, [0]))
    assertIterableEquals(min(dates, [0]), min(dates, 0))
    assertIterableEquals([new Date(0)], min([[new Date(1)], [new Date(0)]], [0]))
    [[1, 'NA', 3], ['NA', 1, 3], [new Date(0), 1], [1, new Date(0)]].each { values ->
      def rows = values.collect { [it] }
      assertThrows(IllegalArgumentException) { min(rows, [0]) }
      assertThrows(IllegalArgumentException) { min(rows, 0) }
      assertIterableEquals([1], min(rows, [0], true))
    }
  }


  @Test
  void testExtremaRejectMixedComparableClasses() {
    ['A', '-', '?', 'AB', 'A' as Character, new Date(0)].each { stray ->
      [[200, stray], [stray, 200]].each { values ->
        def grid = values.collect { [it] }
        def table = Matrix.builder().data(value: values).types(Object).build()
        assertThrows(IllegalArgumentException) { min(values) }
        assertThrows(IllegalArgumentException) { max(values) }
        assertThrows(IllegalArgumentException) { min(grid, [0]) }
        assertThrows(IllegalArgumentException) { min(grid, 0) }
        assertThrows(IllegalArgumentException) { max(grid, [0]) }
        assertThrows(IllegalArgumentException) { max(grid, 0) }
        assertThrows(IllegalArgumentException) { min(table, ['value']) }
        assertThrows(IllegalArgumentException) { max(table, ['value']) }
        assertThrows(IllegalArgumentException) { max(table, 'value') }
        assertEquals(200, min(values, true))
        assertEquals(200, max(values, true))
        assertIterableEquals([200], min(grid, [0], true))
        assertIterableEquals([200], max(grid, [0], true))
      }
    }
    assertEquals(1, min([2L, 1.0, 3]))
    assertEquals(3, max([2L, 1.0, 3]))
    assertEquals('A', min(['B', 'A']))
    assertEquals('B', max(['B', 'A']))
    assertEquals('A' as Character, min(['B' as Character, 'A' as Character]))
    assertEquals('A', min(['A', 'B' as Character]))
    assertEquals(new java.sql.Date(1), max([new Date(0), new java.sql.Date(1)]))
  }


  @Test
  void testExtremaPreserveGroovyComparableCompatibility() {
    int i = 2
    def examples = [
        ['a', "b$i"],
        [new Date(0), new java.sql.Timestamp(1000)],
        [Operation.MINUS, Operation.PLUS]]
    examples.each { values ->
      [values, values.reverse()].each { ordered ->
        def grid = ordered.collect { [it] }
        def table = Matrix.builder().data(value: ordered).types(Object).build()
        assertSame(values[0], min(ordered))
        assertSame(values[1], max(ordered))
        assertSame(values[0], min(grid, [0])[0])
        assertSame(values[1], max(grid, [0])[0])
        assertSame(values[0], min(grid, 0)[0])
        assertSame(values[1], max(grid, 0))
        assertSame(values[0], min(table, ['value'])[0])
        assertSame(values[1], max(table, ['value'])[0])
        assertSame(values[1], max(table, 'value'))
      }
    }
  }

  private enum Operation {
    MINUS {
      @Override
      int apply(int value) {
        -value
      }
    },
    PLUS {
      @Override
      int apply(int value) {
        value
      }
    }

    abstract int apply(int value)
  }
}
