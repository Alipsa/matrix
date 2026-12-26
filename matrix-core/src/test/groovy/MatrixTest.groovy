import static org.junit.jupiter.api.Assertions.*
import static se.alipsa.matrix.core.ListConverter.*
import static se.alipsa.matrix.core.ValueConverter.asLocalDate
import static se.alipsa.matrix.core.ValueConverter.asYearMonth

import org.junit.jupiter.api.*
import org.junit.jupiter.api.function.Executable

import se.alipsa.matrix.core.Column
import se.alipsa.matrix.core.Converter
import se.alipsa.matrix.core.Grid
import se.alipsa.matrix.core.JoinType
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.core.Stat

import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.TemporalAccessor

@SuppressWarnings(['ClassSize', 'UnnecessaryGString', 'ClosureAsLastMethodParameter', 'UnnecessaryBigDecimalInstantiation', 'UnnecessaryCollectCall', 'UnnecessaryDotClass'])
class MatrixTest {

  @Test
  void propertyAssignmentPreservesColumnsAndRegularProperties() {
    Matrix matrix = Matrix.builder().data(a: [1, 2]).build()
    matrix.a = [3, 4]
    matrix.b = [5, 6]
    matrix.matrixName = 'renamed'
    assertEquals([3, 4], matrix.a)
    assertEquals([5, 6], matrix.b)
    assertEquals('renamed', matrix.matrixName)
    assertThrows(MissingPropertyException) { matrix.unknownScalar = 42 }
  }

  @Test
  void testMatrixConstructors() {
    def empData = Matrix.builder()
        .matrixName('empData')
        .data(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27")
        )
        .types([int, String, Number, LocalDate])
        .build()
    assertEquals('empData', empData.getMatrixName())
    assertEquals(1, empData[0, 0])
    assertEquals("Dan", empData[1, 1])
    assertEquals(611.0, empData[2, 2])
    assertEquals(LocalDate.of(2015, 3, 27), empData[4, 3])
    assertIterableEquals([Integer, String, Number, LocalDate], empData.types())

    def dims = empData.dimensions()
    assertEquals(5, dims.observations)
    assertEquals(4, dims.variables)

    def ed = Matrix.builder().
        matrixName("ed")
        .columnNames(['id', 'name', 'salary', 'start'])
        .columns(
            1..5,
            ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            [623.3, 515.2, 611.0, 729.0, 843.25],
            toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27")
        ).build()
    assertEquals('ed', ed.getMatrixName())
    assertEquals(1, ed[0, 0])
    assertEquals("Dan", ed[1, 1])
    assertEquals(611.0, ed[2, 2])
    assertEquals(LocalDate.of(2015, 3, 27), ed[4, 3])
    assertIterableEquals([Object] * 4, ed.types())

    def e = Matrix.builder().columns([
        1..5,
        ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
        [623.3, 515.2, 611.0, 729.0, 843.25],
        toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27")
    ]).build()
    assertNull(e.getMatrixName())
    assertEquals(1, e[0, 0])
    assertEquals("Dan", e[1, 1])
    assertEquals(611.0, e[2, 2])
    assertEquals(LocalDate.of(2015, 3, 27), e[4, 3])
    assertIterableEquals([Object] * 4, ed.types())
  }

  @Test
  void testAddRow() {
    Matrix m = Matrix.builder()
        .matrixName("years")
        .columnNames((1..5).collect { "Y" + it })
        .build()
    m.addRow([1, 2, 3, 4, 5])
    m = m + [10, 20, 30, 40, 50]
    m.addRow(0, m.columnNames())
    assertIterableEquals(['Y1', 'Y2', 'Y3', 'Y4', 'Y5'], m.columnNames())
    assertIterableEquals(['Y1', 'Y2', 'Y3', 'Y4', 'Y5'], m.row(0))
    assertIterableEquals([1, 2, 3, 4, 5], m.row(1))
    assertIterableEquals([10, 20, 30, 40, 50], m.row(2))

    def m2 = m + ['Foo', 3, 4, 5, 6]
    assertIterableEquals(['Foo', 3, 4, 5, 6], m2.row(m2.lastRowIndex()))

    // test add row mutable with <<
    m << [3, 4, 5, 6, 7]
    assertIterableEquals([3, 4, 5, 6, 7], m.row(m.lastRowIndex()))

    Matrix n = Matrix.builder().columns(
        Y1: [10, 11],
        Y2: [12, 13],
        Y3: [14, 15],
        Y4: [16, 17],
        Y5: [18, 19]
    ).build()
    m << n
    assertIterableEquals([11, 13, 15, 17, 19], m.row(m.lastRowIndex()))
  }

  @Test
  void testTransposing() {
    def report = [
        "Year"            : [1, 2, 3, 4],
        "Full Funding"    : [4563.153, 380.263, 4.938, 101.1],
        "Baseline Funding": [3385.593, 282.133, 3.664, 123.123],
        "Current Funding" : [2700, 225, 2.922, 1010.12]
    ]
    def table = Matrix.builder().data(report).build()
    def tr = table.transpose(['y1', 'y2', 'y3', 'y4'])
    assertEquals(["y1", "y2", "y3", "y4"], tr.columnNames())
    assertEquals([
        [1, 2, 3, 4],
        [4563.153, 380.263, 4.938, 101.1],
        [3385.593, 282.133, 3.664, 123.123],
        [2700, 225, 2.922, 1010.12]
    ], tr.rows(), table.content())
    assertEquals(4, tr.types().size(), "Column types")

    assertEquals([
        [1, 2, 3, 4],
        [4563.153, 380.263, 4.938, 101.1],
        [3385.593, 282.133, 3.664, 123.123],
        [2700, 225, 2.922, 1010.12]
    ], tr.rowList(), table.content())

    def tr2 = table.transpose(true)
    assertEquals([
        ["Year", 1, 2, 3, 4],
        ["Full Funding", 4563.153, 380.263, 4.938, 101.1],
        ["Baseline Funding", 3385.593, 282.133, 3.664, 123.123],
        ["Current Funding", 2700, 225, 2.922, 1010.12]
    ], tr2.rows())
    assertEquals(5, tr2.types().size(), tr2.content() + "\nColumn types: " + tr2.typeNames())

    def t3 = table.transpose('Year', true)
    assertEquals([
        ["Year", 1, 2, 3, 4],
        ["Full Funding", 4563.153, 380.263, 4.938, 101.1],
        ["Baseline Funding", 3385.593, 282.133, 3.664, 123.123],
        ["Current Funding", 2700, 225, 2.922, 1010.12]
    ], t3.rows(), t3.content())
    assertEquals(['', '1', '2', '3', '4'], t3.columnNames())
    assertEquals(5, t3.types().size(), t3.content() + "\nColumn types: " + t3.typeNames())

    def t4 = table.transpose('Year', [String, Number, Number, Number, Number], true)
    assertEquals([
        ["Year", 1, 2, 3, 4],
        ["Full Funding", 4563.153, 380.263, 4.938, 101.1],
        ["Baseline Funding", 3385.593, 282.133, 3.664, 123.123],
        ["Current Funding", 2700, 225, 2.922, 1010.12]
    ], t4.rows(), t4.content())
    assertEquals(['', '1', '2', '3', '4'], t4.columnNames())
    assertEquals(5, t4.types().size(), t4.content() + "\nColumn types: " + t4.typeNames())
  }

  @Test
  void testTransposeWithHeaderColumnUsesSameShapeForTypedAndUntypedOverloads() {
    Matrix table = Matrix.builder()
        .data([
            label: ['r1', 'r2', 'r3'],
            q1   : [10, 20, 30],
            q2   : [11, 21, 31],
            q3   : [12, 22, 32]
        ])
        .types(String, Integer, Integer, Integer)
        .build()

    Matrix untyped = table.transpose('label', true)
    Matrix typed = table.transpose('label', [String, Integer, Integer, Integer], true)

    assert untyped.columnNames() == typed.columnNames()
    assert untyped.rows() == typed.rows()
    assertIterableEquals([String, Integer, Integer, Integer], typed.types())
  }

  @Test
  void testStr() {
    def empData = Matrix.builder().data(
        emp_id: 1..5,
        emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
        salary: [623.3, 515.2, 611.0, 729.0, 843.25],
        start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27")
    ).types(int, String, Number, LocalDate)
        .build()

    def struct = Stat.str(empData)
    assertEquals(['5 observations of 4 variables'], struct['Matrix'])
    assertIterableEquals(['Integer', '1', '2', '3', '4'], struct['emp_id'])
    assertIterableEquals(['LocalDate', '2012-01-01', '2013-09-23', '2014-11-15', '2014-05-11'], struct['start_date'])
  }

  @Test
  void testConvert() {
    def data = [
        'place'    : ['1', '2', '3', ','],
        'firstname': ['Lorena', 'Marianne', 'Lotte', 'Chris'],
        'start'    : ['2021-12-01', '2022-07-10', '2023-05-27', '2023-01-10'],
        'end'      : ['2022-12-01 10:00:00', '2023-07-10 00:01:00', '2024-05-27 00:00:30', '2042-01-10 00:00:00']
    ]
    def table = Matrix.builder().data(data).types([String] * 4).build()

    def table2 = table.clone().convert(place: Integer, start: LocalDate)
    table2.convert(end: LocalDateTime,
        'yyyy-MM-dd HH:mm:ss')
    assertEquals(Integer, table2.type('place'))
    assertEquals(Integer, table2[0, 0].class)

    assertEquals(LocalDate, table2.type('start'))
    assertEquals(LocalDate, table2[0, 2].class)
    assertEquals(LocalDateTime.parse('2022-12-01T10:00:00.000'), table2['end'][0])

    def table3 = table.clone().convert('place', Integer, { Object it ->
      String val = String.valueOf(it).trim()
      if (val == 'null' || val == ',' || val.isBlank()) {
        return null
      }
      return Integer.valueOf(val)
    })
    assertEquals(Integer, table3.type('place'))
    assertEquals(3, table3['place'][2])

    def table4 = table.clone().convert([
        new Converter('place', Integer, { try { Integer.parseInt(it) } catch (NumberFormatException ignore) { null } }),
        new Converter('start', LocalDate, { LocalDate.parse(it) })
    ] as Converter[])

    //println table.content()
    //println table4.content()
    assertEquals(Integer, table4.type('place'))
    assertEquals(Integer, table4[0, 0].class)
    assertEquals(3, table4[2, 0])

    assertEquals(LocalDate, table4.type('start'))
    assertEquals(LocalDate, table4[0, 2].class)
    assertEquals(LocalDate.of(2023, 5, 27), table4[2, 2])

    def table5 = table.clone().convert(
        [Integer, String, LocalDate, String]
    )
    assertEquals(table4, table5, table4.diff(table5))

    table2[3, 0] = ',' // We lost the comma when converted to Integer, restore so we can compare
    def table6 = table2
        .convert(0..2, String, 'yyyy-MM-dd')
        .convert(3, String, 'yyyy-MM-dd HH:mm:ss')
    assertEquals(table, table6, table.diff(table6))
  }

  @Test
  void testConvertIndexedColumnInvalidatesIndex() {
    def m = Matrix.builder().data(
        place: ['1', '2', '1'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('place')
    assertEquals([0, 2], m.lookupIndices('1'))

    m.convert('place', Integer, { Object it -> Integer.valueOf(String.valueOf(it)) })

    assertEquals([0, 2], m.lookupIndices(1))
    assertEquals(2, m.lookup(1).rowCount())
  }

  @Test
  void testGetRowsForCriteria() {
    def data = [
        'place'    : [1, 2, 3],
        'firstname': ['Lorena', 'Marianne', 'Lotte'],
        'start'    : ['2021-12-01', '2022-07-10', '2023-05-27']
    ]
    Matrix table = Matrix.builder().data(data).types([int, String, String]).build()
    List<Row> rows = table.rows(table['place'].findIndexValues { it > 1 })
    assertEquals(2, rows.size())

    // Same thing using subset
    def subSet = table.subset({ it.place > 1 })
    assertIterableEquals(table.rows(1..2), subSet.rows(), subSet.content())

    def subSet2 = table.subset { it[0] > 1 }
    assertIterableEquals(table.rows(1..2), subSet2.rows())

    def subSet3 = table.subset {
      !it.firstname.startsWith('Ma')
          && asLocalDate(it.start).isBefore(LocalDate.of(2022, 10, 1))
    }
    assertEquals(table[0, 1], subSet3[0, 1])

    def subset4 = table.subset(0..1)
    assertEquals(2, subset4.rowCount())
    assertIterableEquals([1, 'Lorena', '2021-12-01'], subset4.row(0))
    assertIterableEquals([2, 'Marianne', '2022-07-10'], subset4.row(1))
  }

  @Test
  void testFilterAliasesSubsetClosure() {
    Matrix table = Matrix.builder('people')
        .data(
            place: [1, 2, 3],
            firstname: ['Lorena', 'Marianne', 'Lotte'],
            start: ['2021-12-01', '2022-07-10', '2023-05-27']
        )
        .types(Integer, String, String)
        .build()

    Matrix subsetResult = table.subset { it.place > 1 }
    Matrix filterResult = table.filter { it.place > 1 }

    assertEquals(subsetResult, filterResult)
    assertEquals('people', filterResult.matrixName)
    assertIterableEquals(table.columnNames(), filterResult.columnNames())
    assertIterableEquals(table.types(), filterResult.types())
    assertIterableEquals([[2, 'Marianne', '2022-07-10'], [3, 'Lotte', '2023-05-27']], filterResult.rows())
  }

  @Test
  void testFilterSupportsRowIndexAndEmptyResults() {
    Matrix table = Matrix.builder('people')
        .data(
            place: [1, 2, 3],
            firstname: ['Lorena', 'Marianne', 'Lotte'],
            start: ['2021-12-01', '2022-07-10', '2023-05-27']
        )
        .types(Integer, String, String)
        .build()

    Matrix filterResult = table.filter { it[0] > 1 && !it.firstname.startsWith('M') }
    Matrix empty = table.filter { it.place > 10 }

    assertIterableEquals([[3, 'Lotte', '2023-05-27']], filterResult.rows())
    assertEquals('people', empty.matrixName)
    assertIterableEquals(table.columnNames(), empty.columnNames())
    assertIterableEquals(table.types(), empty.types())
    assertEquals(0, empty.rowCount())
  }

  @Test
  void testFilterMatchesSubsetFailureMode() {
    Matrix table = Matrix.builder()
        .data(
            place: [1, 2, 3],
            firstname: ['Lorena', 'Marianne', 'Lotte']
        )
        .types(Integer, String)
        .build()

    Exception subsetError = assertThrows(Exception) {
      table.subset { it.unknownColumn == 2 }
    }
    Exception filterError = assertThrows(Exception) {
      table.filter { it.unknownColumn == 2 }
    }

    assertEquals(subsetError.class, filterError.class)
    assertEquals(subsetError.message, filterError.message)
  }

  @Test
  void testRowDetach() {
    Matrix m = Matrix.builder().rows([
        [1, 'Abc'],
        [2, 'Def']
    ]).build()
    def firstRow = m.row(0)
    firstRow[1] = 'Ghi'
    assertEquals(m[0, 1], 'Ghi')
    firstRow.detach()
    firstRow[1] = 'Jkl'
    assertEquals(m[0, 1], 'Ghi', 'Matrix should be unchanged')
    assertEquals('Jkl', firstRow[1])
  }

  @Test
  void testHeadAndTail() {
    def table = Matrix.builder()
        .data([
            'place'    : [1, 20, 3],
            'firstname': ['Lorena', 'Marianne', 'Lotte'],
            'start'    : ['2021-12-01', '2022-07-10', '2023-05-27']
        ])
        .types([int, String, String])
        .build()

    def head = table.head(1, false)
    assertEquals(' 1\tLorena  \t2021-12-01\n', head, head)
    def tail = table.tail(2, false)
    assertEquals('20\tMarianne\t2022-07-10\n 3\tLotte   \t2023-05-27\n', tail, tail)
    String[] content = table.content(includeHeader: false, includeTitle: false, maxColumnLength: 7).split('\n')
    assertEquals(' 1\tLorena \t2021-12', content[0])

  }

  @Test
  void testTailPadsHeaderLikeHead() {
    def table = Matrix.builder()
        .data([
            'place'    : [1, 20, 3],
            'firstname': ['Lorena', 'Marianne', 'Lotte'],
            'start'    : ['2021-12-01', '2022-07-10', '2023-05-27']
        ])
        .types([int, String, String])
        .build()

    def tail = table.tail(2, true)

    assertTrue(tail.startsWith('place\tfirstname\tstart     \n'), tail)
  }

  @Test
  void testSelectRows() {
    def data = [
        'place'    : [1, 2, 3],
        'firstname': ['Lorena', 'Marianne', 'Lotte'],
        'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27')
    ]
    def table = Matrix.builder().data(data).types([int, String, LocalDate]).build()
    def selection = table.rowIndices {
      return it[2, LocalDate].isAfter(LocalDate.of(2022, 1, 1))
    }
    assertIterableEquals([1, 2], selection)

    def rows = table.rows {
      return it[2].isAfter(LocalDate.of(2022, 10, 1))
    }
    assertIterableEquals([[3, 'Lotte', LocalDate.of(2023, 5, 27)]], rows)
    // We can refer to a row column as a property
    def row = rows[0]
    assertEquals(3, row.place)
    assertEquals('Lotte', row.firstname)
    assertEquals(LocalDate.of(2023, 5, 27), row.start)
  }

  @Test
  void testApply() {
    def data = [
        'place'     : ['1', '2', '3', ','],
        'firstname' : ['Lorena', 'Marianne', 'Lotte', 'Chris'],
        'start'     : ['2021-12-01', '2022-07-10', '2023-05-27', '2023-01-10'],
        'bloodsugar': [5.23, 5.64, 4.22, 3.91]
    ]
    def table = Matrix.builder().columns(data).build()
        .convert(place: int, start: LocalDate)
    table.apply("start") { startDate ->
      startDate.plusDays(10)
    }
    assertEquals(LocalDate.of(2021, 12, 11), table["start"][0])
    assertEquals(LocalDate.of(2022, 7, 20), table["start"][1])
    assertEquals(LocalDate.of(2023, 6, 6), table["start"][2])
    assertEquals(LocalDate.of(2023, 1, 20), table["start"][3])
    assertEquals(LocalDate, table.type("start"))

    table.apply('bloodsugar') { BigDecimal v ->
      v.setScale(1, RoundingMode.HALF_UP)
    }
    assertIterableEquals([5.2, 5.6, 4.2, 3.9], table.bloodsugar, table.content())

    def nullable = Matrix.builder()
        .data(
            id: [1, 2, 3],
            value: ['a', 'b', 'c']
        )
        .types(Integer, String)
        .build()

    nullable.apply('value') { null }
    assertIterableEquals([null, null, null], nullable.value)
    assertEquals(String, nullable.type('value'))
  }

  @Test
  void testApplyByColumnIndexWithRowSelection() {
    def data = [
        'place'    : [1, 2, 3],
        'firstname': ['Lorena', 'Marianne', 'Lotte'],
        'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27')
    ]

    def table = Matrix.builder().columns(data).types([int, String, LocalDate]).build()

    def mutated = table.clone()
    mutated.apply(0, [0, 2]) { value -> value * 10 }

    assertEquals(10, mutated[0, 0])
    assertEquals(2, mutated[1, 0])
    assertEquals(30, mutated[2, 0])

    assertThrows(IndexOutOfBoundsException) {
      table.clone().apply(-1, [0]) { val -> val }
    }
  }

  @Test
  void testApplyChangeType() {
    def data = [
        'foo'      : [1, 2, 3],
        'firstname': ['Lorena', 'Marianne', 'Lotte'],
        'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27')
    ]

    def table = Matrix.builder().columns(data).types([int, String, LocalDate]).build()

    def foo = table.apply("start", { asYearMonth(it) })
    assertEquals(YearMonth.of(2021, 12), foo[0, 2])
    assertEquals(YearMonth, foo.type("start"))
  }

  @Test
  void testSelectRowsAndApply() {
    def data = [
        'place'    : [1, 2, 3],
        'firstname': ['Lorena', 'Marianne', 'Lotte'],
        'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27')
    ]
    def table = Matrix.builder()
        .columns(data)
        .types(int, String, LocalDate)
        .build()
    assertEquals(Integer, table.type(0), "place column type")
    def selection = table.rowIndices {
      def date = it[2] as LocalDate
      return date.isAfter(LocalDate.of(2022, 1, 1))
    }
    assertIterableEquals([1, 2], selection)
    def foo = table.clone().apply("place", selection, { it * 2 })
    assertEquals(3, foo.rowCount(), 'Number of rows should be unaffected by apply')
    assertEquals(3, foo.columnCount(), 'Number of columns should be unaffected by apply')
    assertEquals(4, foo[1, 0], foo.content())
    assertEquals(6, foo[2, 0])
    assertEquals(LocalDate, foo.type(2))
    assertEquals(Integer, foo.type(0), "place column type")

    def bar = table.clone().apply("place", {
      def date = it[2] as LocalDate
      return date.isAfter(LocalDate.of(2022, 1, 1))
    }, {
      it + 2
    })
    //println(bar.types())
    //println(bar.content())
    assertEquals(1, bar[0, 0])
    assertEquals(4, bar[1, 0])
    assertEquals(5, bar[2, 0])

    assertEquals(asLocalDate('2022-07-10'), bar[1, 'start'])
    assertEquals(LocalDate, bar.type(2), "start column type")
    assertEquals(String, bar.firstname.type, "firstname column type")
    assertEquals(Integer, bar.type(0), "place column type")

    def nullified = table.clone().apply('place', {
      def date = it[2] as LocalDate
      date.isAfter(LocalDate.of(2022, 1, 1))
    }, {
      null
    })
    assertIterableEquals([1, null, null], nullified.place)
    assertEquals(Integer, nullified.type('place'))

    def r = table.rows { row ->
      row['place'] == 2
    }
    assertEquals([2, 'Marianne', LocalDate.parse('2022-07-10')], r[0])

    // An item in a Row can also be referenced by the column name
    Row r2 = table.rows().find { row ->
      row['place'] == 3
    }
    assertIterableEquals([3, 'Lotte', LocalDate.parse('2023-05-27')], r2, String.valueOf(r2))
  }

  @Test
  void testApplyRows() {
    def data = [
        'place'    : [1, 2, 3],
        'firstname': ['Lorena', 'Marianne', 'Lotte'],
        'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27')
    ]
    def table = Matrix.builder().columns(data).types(int, String, LocalDate).build()
    table.applyRows('place') { Row row ->
      if (row.start.isBefore(LocalDate.of(2022, 8, 1))) {
        row.place + row.firstname.length()
      } else {
        row.place
      }
    }
    assert [7, 10, 3] == table.place
  }

  @Test
  void testApplyRowsInvalidatesIndex() {
    def table = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()
    table.createIndex('country')

    table.applyRows('country') { Row row ->
      (row.sales as int) >= 200 ? 'EMEA' : row.country
    }

    assertEquals([0], table.lookupIndices('USA'))
    assertEquals([1, 2], table.lookupIndices('EMEA'))
  }

  @Test
  void testAppendColumnValue() {
    String name = 'numbers'
    List<String> header = ['foo', 'bar']
    def table = Matrix.builder().matrixName(name).columnNames(header).build()
    table['foo'] << 1
    table[0] << 2
    assertEquals([1, 2], table.foo)
  }

  @Test
  void testAddColumn() {
    def empData = Matrix.builder().columns(
        emp_id: 1..5,
        emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
        salary: [623.3, 515.2, 611.0, 729.0, 843.25],
        start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27"))
        .types([int, String, Number, LocalDate]).build()
    def table = empData.clone().addColumn("yearMonth", YearMonth, toYearMonths(empData["start_date"]))
    assertEquals(5, table.columnCount())
    assertEquals("yearMonth", table.columnNames()[table.columnCount() - 1])
    assertEquals(YearMonth, table.type("yearMonth"))
    assertEquals(YearMonth.of(2012, 1), table[0, 4])
    assertEquals(YearMonth.of(2015, 3), table[4, 4])
    assertIterableEquals([Integer, String, Number, LocalDate, YearMonth], table.types())

    // Append a new column to the end
    Matrix table2 = empData.clone()
    assertIterableEquals([Integer, String, Number, LocalDate], table2.types())
    table2["yearMonth", YearMonth] = toYearMonths(table2["start_date"])
    assertEquals(empData.columnCount() + 1, table2.columnCount())
    assertEquals("yearMonth", table2.columnNames()[table2.columnCount() - 1])
    assertEquals(YearMonth, table2.type("yearMonth"))
    assertEquals(YearMonth.of(2012, 1), table2[0, 4])
    assertEquals(YearMonth.of(2015, 3), table2[4, 4])

    // Insert a new column first
    Matrix table3 = empData.clone()
    table3["yearMonth", YearMonth, 0] = toYearMonths(table3["start_date"])
    assertEquals(empData.columnCount() + 1, table3.columnCount())
    assertEquals("yearMonth", table3.columnNames()[0])
    assertEquals(YearMonth, table3.type("yearMonth"))
    assertEquals(YearMonth.of(2012, 1), table3[0, 0])
    assertEquals(YearMonth.of(2015, 3), table3[4, 0])

    // Use property notation
    Matrix table4 = empData.clone()
    table4.yearMonth = toYearMonths(table4["start_date"])
    assertEquals(empData.columnCount() + 1, table3.columnCount())
    assertEquals("yearMonth", table3.columnNames()[0])
    assertEquals(YearMonth, table3.type("yearMonth"))
    assertEquals(YearMonth.of(2012, 1), table3[0, 0])
    assertEquals(YearMonth.of(2015, 3), table3[4, 0])

    Matrix table5 = empData.clone()
    table5 & [vacation: [10, 15, 12, 20, 30]]
    assertIterableEquals([10, 15, 12, 20, 30], table5.vacation)

    def t5 = Matrix.builder()
        .columnNames('rv')
        .types(Integer)
        .columns([[5, 5, 1, 2, 22]])
        .build()
    table5 & t5
    assertIterableEquals([5, 5, 1, 2, 22], table5.rv)

    def duplicateName = assertThrows(IllegalArgumentException) {
      empData.clone().addColumn('emp_id', Integer, 0, [10, 20, 30, 40, 50])
    }
    assertEquals('Column names must be unique, emp_id already exists at index 0', duplicateName.message)

    def mismatchedRowCount = assertThrows(IllegalArgumentException) {
      empData.clone().addColumn('bonus', Integer, 1, [1, 2, 3])
    }
    assertEquals('Column size (3) does not match row count (5)', mismatchedRowCount.message)

    def upsertWithNullFirstValue = empData.clone()
    upsertWithNullFirstValue.optional_note = [null, 'late', 'ok', null, 'remote']
    assertEquals(Object, upsertWithNullFirstValue.type('optional_note'))
    assertIterableEquals([null, 'late', 'ok', null, 'remote'], upsertWithNullFirstValue.optional_note)
  }

  @Test
  void testAddColumns() {
    def empData = Matrix.builder().columns(
        emp_id: 1..5,
        emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
        salary: [623.3, 515.2, 611.0, 729.0, 843.25],
        start_date: toLocalDates("2019-01-01", "2019-01-23", "2019-05-15", "2019-05-11", "2019-03-27"))
        .types([int, String, Number, LocalDate]).build()

    def empData2 = Matrix.builder().columns(
        foo: [0, 1, 0, 0, 2],
        bar: ["Truman", "Schwartz", "Bowman", "Lawson", "Carlson"])
        .types([int, String]).build()

    def empData3 = Matrix.builder().columns(
        baz: [8, 9, 12.1, 3, 4],
        qui: [1.0, 1.5, 2.0, 2.5, 3.0])
        .types(Number, Number).build()

    def empd = empData.clone()
    empd.addColumns(empData2)
    empd.addColumns(empData3)

    //println empd.content()

    empData.addColumn("yearMonth", YearMonth, toYearMonths(empData["start_date"]))
    assertEquals(YearMonth, empData[0, 4].class, "type of the added column")
    assertEquals(YearMonth, empData.type("yearMonth"), "claimed type of the added column")

    def counts = Stat.countBy(empData, "yearMonth").orderBy('yearMonth')
    assertEquals(YearMonth, counts[0, 0].class, "type of the count column")
    assertEquals(YearMonth, counts.type("yearMonth"), "claimed type of the count column")

    assertEquals(2, counts.subset('yearMonth', { it == YearMonth.of(2019, 5) })[0, 1])
    assertEquals(1, counts.subset('yearMonth', { it == YearMonth.of(2019, 3) })['yearMonth_count'][0])
    assertEquals(2, counts[0, 'yearMonth_count'])

    def sums = Stat.sumBy(empData, "salary", "yearMonth")
        .orderBy("yearMonth", true)
    assertEquals(YearMonth, sums[0, 0].class, "type of the sums column")
    assertEquals(YearMonth, sums.type("yearMonth"), "claimed type of the sums column")
    assertEquals(611.0 + 729.0, sums[0, 1], sums.content())
    assertEquals(843.25, sums[1, 1], sums.content())
    assertEquals(623.3 + 515.2, sums[2, 1], sums.content())

    def salaryPerYearMonth = counts
        .orderBy("yearMonth", true)
        & sums.salary

    assertEquals(asYearMonth("2019-05"), salaryPerYearMonth[0, 0], salaryPerYearMonth.content())
    assertEquals(611.0 + 729.0, salaryPerYearMonth[0, 2], salaryPerYearMonth.content())
    assertEquals(2, salaryPerYearMonth[0, 1], salaryPerYearMonth.content())
    assertEquals(843.25, salaryPerYearMonth[1, 2], salaryPerYearMonth.content())
    assertEquals(1, salaryPerYearMonth[1, 1], salaryPerYearMonth.content())

    Matrix m = Matrix.builder().data(id: [1, 2, 3]).build()
    m & [salary: [10000, 9979, 8980]]
    assertIterableEquals([10000, 9979, 8980], m.salary)

    Matrix n = Matrix.builder().data(years: [2, 4, 3], vacation: [12, 20, 30]).build()
    m & n
    assertEquals(4, m.columnCount())
    assertIterableEquals(['id', 'salary', 'years', 'vacation'], m.columnNames())

    m.years = [3, 4, 5]
    assertEquals(3, m[0, 'years'])

    m.foo = ['jabba', 'dabba', 'doo']
    assertEquals(['jabba', 'dabba', 'doo'], m.column('foo'))

    def e = empData.clone()
    e & empData2[0..1]
    e.addColumns(empData3, 0..1)
    def expected = empData.columnNames() + empData2.columnNames()[0..1] + empData3.columnNames()[0..1]
    assertIterableEquals(expected, e.columnNames())
    assertIterableEquals(empData3.qui, e.qui)
    assertIterableEquals(empData2.bar, e.bar)

    def a = empData.clone()
    a.addColumns(empData2, 'foo', 'bar')
    assertIterableEquals(empData.columnNames() + ['foo', 'bar'], a.columnNames())
    assertIterableEquals(empData2.foo, a.foo)
    assertIterableEquals(empData2.bar, a.bar)

    // Test & with smaller matrix pads with nulls (not element-wise arithmetic)
    Matrix base = Matrix.builder().data(x: [1, 2, 3]).build()
    Matrix smaller = Matrix.builder().data(y: [10, 20]).build()
    base & smaller
    assertEquals(2, base.columnCount())
    assertIterableEquals([10, 20, null], base.column('y'))
  }

  @Test
  void testAddColumnsMetadataSizeValidation() {
    Matrix matrix = Matrix.builder().columns(id: [1, 2, 3]).types(Integer).build()

    def names = ['foo', 'bar']
    def columns = [[10, 20, 30], ['a', 'b', 'c']]
    def types = [Integer]

    IllegalArgumentException ex = assertThrows(IllegalArgumentException) {
      matrix.addColumns(names, columns, types)
    }
    assertEquals('List sizes of columns, names and types must match', ex.message)
  }

  @Test
  void testSort() {
    def empData = Matrix.builder().columns(
        emp_id: 1..5,
        emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
        salary: [623.3, 515.2, 611.0, 729.0, 843.25],
        start_date: toLocalDates("2013-01-01", "2012-03-27", "2013-01-01", "2014-11-15", "2014-05-11"))
        .types([Integer, String, Number, LocalDate])
        .build()
    def dateSorted = empData.orderBy("start_date")
    assertEquals(4, dateSorted[4, 0], "Last row should be the Ryan row: \n${dateSorted.content()}")
    assertEquals(asLocalDate("2012-03-27"), dateSorted[0, 3], "First row should be the Dan Row")

    //println(empData.content())
    def salarySorted = empData.orderBy(["salary": Matrix.DESC])
    assertEquals(843.25, salarySorted["salary"][0], "Highest salary: ${salarySorted.content()}")
    assertEquals(515.2, salarySorted["salary"][4], "Lowest salary: ${salarySorted.content()}")

    def dateSalarySorted = empData.orderBy(["start_date", "salary"])
    assertIterableEquals([2, 3, 1, 5, 4], dateSalarySorted['emp_id'], dateSalarySorted.content())
  }

  @Test
  void testDropColumns() {
    def empData = Matrix.builder().columns(
        emp_id: 1..5,
        emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
        salary: [623.3, 515.2, 611.0, 729.0, 843.25],
        start_date: toLocalDates("2013-01-01", "2012-03-27", "2013-09-23", "2014-11-15", "2014-05-11"))
        .types(int, String, Number, LocalDate)
        .build()
    def noId = empData.clone().drop('emp_id')
    assertEquals(3, noId.columnCount())
    assertIterableEquals(['emp_name', 'salary', 'start_date'], noId.columnNames())
    assertIterableEquals([String, Number, LocalDate], noId.types())

    def empList = empData.clone().drop("salary", "start_date")
    //println(empList.content())
    assertEquals(2, empList.columnCount(), "Number of columns after drop")
    assertEquals(5, empList.rowCount(), "Number of rows after drop")
    assertIterableEquals(["emp_id", "emp_name"], empList.columnNames(), "column names after drop")
    assertIterableEquals([Integer, String], empList.types(), "Column types after drop")

    def empRange = empData.clone().drop(2..3)
    assertEquals(empList, empRange, empList.diff(empRange))
  }

  @Test
  void testDropColumnsExcept() {
    def empData = Matrix.builder()
        .data(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2013-01-01", "2012-03-27", "2013-09-23", "2014-11-15", "2014-05-11")
        )
        .types(int, String, Number, LocalDate)
        .build()
    def empList = empData.dropExcept("emp_id", "start_date")
    //println(empList.content())
    assertEquals(2, empList.columnCount(), "Number of columns after drop")
    assertEquals(5, empList.rowCount(), "Number of rows after drop")
    assertIterableEquals(["emp_id", "start_date"], empList.columnNames(), "column names after drop")
    assertIterableEquals([Integer, LocalDate], empList.types(), "Column types after drop")
  }

  @Test
  void testDropColumnsExceptWithEmptyMatrix() {
    // Test dropExcept on empty matrix
    Matrix emptyMatrix = Matrix.builder().matrixName('Empty').build()
    Matrix result = emptyMatrix.dropExcept('')
    assertNotNull(result)
    assertEquals(0, result.columnCount())
    assertEquals(0, result.rowCount())

    // Test dropExcept on matrix with columns but no rows
    Matrix noRowsMatrix = Matrix.builder()
        .columnNames(['col1', 'col2', 'col3'])
        .types([String, Integer, Double])
        .build()
    result = noRowsMatrix.dropExcept('col1', 'col3')
    assertEquals(2, result.columnCount())
    assertEquals(0, result.rowCount())
    assertIterableEquals(['col1', 'col3'], result.columnNames())
  }

  @Test
  void testIteration() {
    def empData = Matrix.builder()
        .columns(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2013-01-01", "2012-03-27", "2013-09-23", "2014-11-15", "2014-05-11"))
        .types([int, String, Number, LocalDate])
        .build()

    int i = 1
    empData.each { row ->
      assertEquals(i, row[0], String.valueOf(row))
      assertEquals(empData[i - 1, 'emp_name'], row[1], String.valueOf(row))
      i++
    }

    for (row in empData) {
      if (row[2] > 600) {
        row[2] = row[2] - 600
      }
    }

    assertEquals(23.3, empData[0, 2], empData.toMarkdown())
    assertEquals(515.2, empData[1, 2], empData.toMarkdown())
    assertEquals(11.0, empData[2, 2], empData.toMarkdown())
    assertEquals(129.0, empData[3, 2], empData.toMarkdown())
    assertEquals(243.25, empData[4, 2], empData.toMarkdown())
  }

  @Test
  void testMatrixToGrid() {
    Map<String, List> report = [
        "Full Funding"    : [4563.153, 380.263, 4.938, 12.23],
        "Baseline Funding": [3385.593, 282.133, 3.664, 2.654],
        "Current Funding" : [2700, 225, 2.922, 1.871]
    ]
    Matrix table = Matrix.builder().data(report).types([BigDecimal] * 3).build()

    Grid grid = table.grid()
    assertEquals(3.664, grid[2, 1] as BigDecimal)
    Grid<BigDecimal> typedGrid = table.grid(BigDecimal)
    assertEquals(new BigDecimal("380.263"), typedGrid[1, 0])

    var report2 = [
        "Full Funding"    : toDoubles(4563.153, 380.263, 4.938, 12.23),
        "Baseline Funding": ['3385.593', '282.133', '3.664', '2.654'],
        "Current Funding" : [2700, 225, 2.922, 1.871]
    ]
    table = Matrix.builder().data(report2).types([Double, String, BigDecimal]).build()
    def error = assertThrows(IllegalArgumentException) { table.grid(BigDecimal) }
    assertEquals("Cannot create Grid<BigDecimal> without conversion because column 'Full Funding' has type Double", error.message)
    // explicit conversion, everything should check out
    Grid<BigDecimal> tg3 = table.grid(BigDecimal, true)
    assertEquals(new BigDecimal("12.23"), tg3[3, 0])
    assertEquals(new BigDecimal("3.664"), tg3[2, 1])
    assertEquals(new BigDecimal("380.263"), tg3[1, 0])
  }

  @Test
  void testSelectColumns() {
    def report = [
        "Full Funding"   : [4563.153, 380.263, 4.938, 12.23],
        "Base Funding"   : [3385.593, 282.133, 3.664, 2.654],
        "Current Funding": [2700, 225, 2.922, 1.871]
    ]
    Matrix table = Matrix.builder().data(report).types([BigDecimal] * 3).build()

    Matrix m = table.select("Base Funding", "Full Funding")

    assertEquals(3385.593, m[0, 0])
    assertEquals(12.23, m[3, 1])

    m.moveColumn("Base Funding", 1)
    Matrix m2 = table.select(0..1)
    assertEquals(m, m2, m.diff(m2))
  }

  @Test
  void testRenameColumns() {
    def empData = Matrix.builder().data(
        emp_id: 1..5,
        emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
        salary: [623.3, 515.2, 611.0, 729.0, 843.25],
        start_date: toLocalDates("2013-01-01", "2012-03-27", "2013-09-23", "2014-11-15", "2014-05-11"))
        .types([int, String, Number, LocalDate])
        .build()

    empData.rename('emp_id', 'id')
    empData.rename(1, 'name')

    assertEquals('id', empData.columnNames()[0])
    assertEquals('name', empData.columnNames()[1])

  }

  @Test
  void testBulkRename() {
    def table = Matrix.builder().data(
        emp_id: 1..3,
        emp_name: ['Rick', 'Dan', 'Michelle'],
        start_date: toLocalDates('2013-01-01', '2012-03-27', '2013-09-23')
    ).types(int, String, LocalDate).build()

    table.rename(emp_id: 'id', emp_name: 'name', start_date: 'started')

    assertIterableEquals(['id', 'name', 'started'], table.columnNames())
    assertEquals(3, table.rowCount())
    assertEquals(1, table[0, 0])
    assertEquals('Rick', table[0, 1])
  }

  @Test
  void testToMarkdown() {
    def report = [
        "YearMonth"       : toYearMonths(['2023-01', '2023-02', '2023-03', '2023-04']),
        "Full Funding"    : [4563.153, 380.263, 4.938, 12.23],
        "Baseline Funding": [3385.593, 282.133, 3.664, 2.654],
        "Current Funding" : [2700, 225, 2.922, 1.871]
    ]
    Matrix table = Matrix.builder().data(report).types(YearMonth, BigDecimal, BigDecimal, BigDecimal).build()

    def md = table.toMarkdown()
    def rows = md.split('\n')
    assertEquals(6, rows.length)
    assertEquals('| YearMonth | Full Funding | Baseline Funding | Current Funding |', rows[0])
    assertEquals('| --- | ---: | ---: | ---: |', rows[1])
    assertEquals('| 2023-01 | 4563.153 | 3385.593 | 2700 |', rows[2])
    assertEquals('| 2023-04 | 12.23 | 2.654 | 1.871 |', rows[5])

    md = table.toMarkdown(Map.of("class", "table"))
    rows = md.split('\n')
    assertEquals(7, rows.length)
    assertEquals('{class="table" }', rows[6])

    md = table.toMarkdown(2)
    rows = md.split('\n')
    assertEquals(4, rows.length)
    assertEquals('| YearMonth | Full Funding | Baseline Funding | Current Funding |', rows[0])
    assertEquals('| --- | ---: | ---: | ---: |', rows[1])
    assertEquals('| 2023-01 | 4563.153 | 3385.593 | 2700 |', rows[2])
    assertEquals('| 2023-02 | 380.263 | 282.133 | 225 |', rows[3])

    md = table.toMarkdown(2, false)
    rows = md.split('\n')
    assertEquals(4, rows.length)
    assertEquals(4, rows.length)
    assertEquals('| YearMonth | Full Funding | Baseline Funding | Current Funding |', rows[0])
    assertEquals('| --- | ---: | ---: | ---: |', rows[1])
    assertEquals('| 2023-03 | 4.938 | 3.664 | 2.922 |', rows[2])
    assertEquals('| 2023-04 | 12.23 | 2.654 | 1.871 |', rows[3])

    assert table.subset(0..1).toMarkdown() == table.toMarkdown(2)
    assert table.subset(2..3).toMarkdown() == table.toMarkdown(2, false)
    assertEquals('| YearMonth | Full Funding | Baseline Funding | Current Funding |\n| --- | ---: | ---: | ---: |\n', table.toMarkdown(0))
    assertEquals(table.toMarkdown(0), table.toMarkdown(-1))
    assertEquals(table.toMarkdown(), table.toMarkdown(10))

    Matrix indented = Matrix.builder()
        .data(note: ['  keep leading'])
        .types(String)
        .build()
    assertTrue(indented.toMarkdown().contains('|   keep leading |'))
  }

  @Test
  void testToCsvString() {
    def table = Matrix.builder()
        .data(
            name: ['A', 'B', 'C,k'],
            value: [1, null, 1.1]
        )
        .types(String, Number)
        .build()

    String csv = table.toCsvString()
    def rows = csv.split('\n')
    assertEquals(5, rows.length, csv)
    assertEquals('#types: String,Number', rows[0])
    assertEquals('name,value', rows[1])
    assertEquals('A,1', rows[2])
    assertEquals('B,', rows[3])
    assertEquals('"C,k",1.1', rows[4])

    String noHeader = table.toCsvString(false, false)
    assertEquals('A,1', noHeader.split('\n')[0])

    String withTypes = table.toCsvString(includeTypes: true)
    def typedRows = withTypes.split('\n')
    assertEquals('#types: String,Number', typedRows[0])
    assertEquals('name,value', typedRows[1])
    assertEquals(withTypes, table.toCsvString(true, true))

    String withCustomComment = table.toCsvString(includeTypes: true, lineComment: '--')
    assertTrue(withCustomComment.startsWith('--types: String,Number\n'))

    String custom = table.toCsvString(quoteString: "'", delimiter: '\t', rowDelimiter: '\r\n')
    assertEquals("name\tvalue\r\n'A'\t1\r\n'B'\t\r\n'C,k'\t1.1", custom)

    // Test that matrix name is preserved through serialization round-trip
    String csvWithName = table.withMatrixName('toCsvTest').toCsvString()
    Matrix restored = Matrix.builder().csvString(csvWithName).build()
    assertEquals('toCsvTest', restored.matrixName)
    assertIterableEquals(['name', 'value'], restored.columnNames())
    assertIterableEquals([String, Number], restored.types())

    // Test that metadata is preserved through serialization round-trip
    table.metaData.put('author', 'Per')
    table.metaData.put('version', 1)
    table.metaData.put('active', true)
    table.metaData.put('created', LocalDate.of(2024, 1, 15))
    table.metaData.put('modified', LocalDateTime.of(2024, 1, 15, 10, 30, 0))
    String csvWithMetadata = table.toCsvString()
    Matrix restoredWithMetadata = Matrix.builder().csvString(csvWithMetadata).build()
    assertEquals('Per', restoredWithMetadata.metaData.author)
    assertEquals(1, restoredWithMetadata.metaData.version)
    assertEquals(true, restoredWithMetadata.metaData.active)
    assertEquals(LocalDate.of(2024, 1, 15), restoredWithMetadata.metaData.created)
    assertEquals(LocalDateTime.of(2024, 1, 15, 10, 30, 0), restoredWithMetadata.metaData.modified)
  }

  @Test
  void testToHtml() {
    def empData = Matrix.builder()
        .columns(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2013-01-01", "2012-03-27", "2013-09-23", "2014-11-15", "2014-05-11"))
        .types([int, String, Number, LocalDate])
        .build()
    String html = empData.toHtml(id: 'mytable', class: 'table', align: 'emp_id: left, salary: right, start_date: center')
    assertTrue(html.contains(' id="mytable"'), 'table should have the id attribute set')
    assertTrue(html.contains("<th class='salary Number' style='text-align: right'>salary</th>"), 'table header for salary should be right aligned but was ' + html)
    assertTrue(html.contains("<td class='salary Number' style='text-align: right'>623.3</td>"), 'table row for salary should be right aligned but was ' + html)

    // no alignment so it should be auto aligned
    html = empData.toHtml(["class": "table"])
    assertTrue(html.contains(' class="table"'), 'table should have the class attribute set')
    assertTrue(html.contains("<th class='salary Number' style='text-align: right'>salary</th>"), 'table header for salary should be right aligned but was ' + html)
    assertTrue(html.contains("<td class='salary Number' style='text-align: right'>623.3</td>"), 'table row for salary should be right aligned but was ' + html)
    assertEquals(1, html.split('<tbody>', -1).length - 1)
    assertEquals(1, html.split('</tbody>', -1).length - 1)
    assertEquals(1, empData.toHtml([:], 0).split('<tr>', -1).length - 1)
    assertEquals(empData.toHtml([:], 0), empData.toHtml([:], -1))
    assertEquals(empData.toHtml(), empData.toHtml([:], 10))

  }

  @Test
  void testReplaceAllWithNullAndEmpty() {
    Matrix table = Matrix.builder()
        .rows([
            [null, '', 'x'],
            ['', null, 'y']
        ])
        .types(String, String, String)
        .build()

    table.replaceAll(null, '')
    assertEquals('', table[0, 0])
    assertEquals('', table[1, 1])

    table.replaceAll('', null)
    assertEquals(null, table[0, 0])
    assertEquals(null, table[0, 1])
    assertEquals(null, table[1, 0])
    assertEquals(null, table[1, 1])
    assertEquals('x', table[0, 2])
    assertEquals('y', table[1, 2])
  }

  @Test
  void testReplaceColumnWithNullAndEmpty() {
    Matrix table = Matrix.builder()
        .rows([
            [null, '', 'x'],
            ['', null, 'y']
        ])
        .types(String, String, String)
        .build()

    table.replace(0, null, '')
    table.replace(1, '', null)

    assertEquals('', table[0, 0])
    assertEquals(null, table[0, 1])
    assertEquals('', table[1, 0])
    assertEquals(null, table[1, 1])
    assertEquals('x', table[0, 2])
    assertEquals('y', table[1, 2])
  }

  @Test
  void testEquals() {
    def empData = Matrix.builder()
        .data(
            emp_id: [1, 2],
            emp_name: ["Rick", "Dan"],
            salary: [623.3, 515.2],
            start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types(int, String, Number, LocalDate)
        .build()

    assertEquals(empData, Matrix.builder()
        .data(
            emp_id: [1, 2],
            emp_name: ["Rick", "Dan"],
            salary: [623.3, 515.2],
            start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types(int, String, Number, LocalDate)
        .build())

    assertNotEquals(empData, Matrix.builder().columns(
        emp_id: [1, 2],
        emp_name: ["Rick", "Dan"],
        salary: [623.3, 515.1],
        start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types([int, String, Number, LocalDate]).build()
    )

    Matrix differentTypes = Matrix.builder()
        .columns(
            emp_id: [1, 2],
            emp_name: ["Rick", "Dan"],
            salary: [623.3, 515.2],
            start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types([Object] * 4)
        .build()
    assertTrue(empData.equals(differentTypes, false, true, true), empData.diff(differentTypes))
    assertNotEquals(empData, differentTypes.withMatrixName("differentTypes"), empData.diff(differentTypes))
  }

  @Test
  void testEqualsRejectsDifferentRowCounts() {
    Matrix shortMatrix = Matrix.builder()
        .data(id: [1], name: ['Rick'])
        .types(Integer, String)
        .build()
    Matrix longMatrix = Matrix.builder()
        .data(id: [1, 2], name: ['Rick', 'Dan'])
        .types(Integer, String)
        .build()

    assertNotEquals(shortMatrix, longMatrix)
    assertNotEquals(longMatrix, shortMatrix)
  }

  @Test
  void testEqualsCanIgnoreNumericStringTypeDifferences() {
    Matrix numeric = Matrix.builder()
        .data(id: [1], name: ['Rick'])
        .types(Integer, String)
        .build()
    Matrix stringy = Matrix.builder()
        .data(id: ['1'], name: ['Rick'])
        .types(String, String)
        .build()

    assertTrue(numeric.equals(stringy, false, true, true))
  }

  @Test
  void testParseGroovyMajorVersionAllowsQualifiedVersions() {
    def method = Matrix.getDeclaredMethod('parseGroovyMajorVersion', String)
    method.accessible = true

    assertEquals(5, method.invoke(null, '5.0.6'))
    assertEquals(6, method.invoke(null, '6.0.0-alpha-1'))
  }

  @Test
  void testDiff() {
    def empData = Matrix.builder().data(
        emp_id: [1, 2],
        emp_name: ["Rick", "Dan"],
        salary: [623.3, 515.2],
        start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types(int, String, Number, LocalDate).build()

    def d1 = Matrix.builder().data(
        emp_id: [1, 2],
        emp_name: ["Rick", "Dan"],
        salary: [623.3, 515.1],
        start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types([int, String, Number, LocalDate]).build()
    assertEquals('Row 1 differs: \n\tthis: 2, Dan, 515.2, 2012-03-27 \n\tthat: 2, Dan, 515.1, 2012-03-27',
        empData.diff(d1).trim())

    def d2 = Matrix.builder().data(
        emp_id: [1, 2],
        emp_name: ["Rick", "Dan"],
        salary: [623.3, 515.2],
        start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types([Object] * 4).build()
    assertEquals('Column types differ: \n\tthis: Integer, String, Number, LocalDate \n\tthat: Object, Object, Object, Object',
        empData.diff(d2))
  }

  @Test
  void testEqualsHashCodeContractIgnoresMatrixName() {
    Matrix left = Matrix.builder()
        .matrixName('left')
        .data(id: [1, 2], name: ['Rick', 'Dan'])
        .types(Integer, String)
        .build()
    Matrix right = Matrix.builder()
        .matrixName('right')
        .data(id: [1, 2], name: ['Rick', 'Dan'])
        .types(Integer, String)
        .build()

    assertEquals(left, right)
    assertEquals(left.hashCode(), right.hashCode())
  }

  @Test
  void testEqualsHashCodeContractWithDifferentBigDecimalScale() {
    Matrix left = Matrix.builder()
        .data(id: [1], amount: [new BigDecimal('1.0')])
        .types(Integer, BigDecimal)
        .build()
    Matrix right = Matrix.builder()
        .data(id: [1], amount: [new BigDecimal('1.00')])
        .types(Integer, BigDecimal)
        .build()

    assertEquals(left, right)
    assertEquals(left.hashCode(), right.hashCode())
  }

  @Test
  void testEqualsHashCodeContractWithDifferentNumberSubtypes() {
    Matrix left = Matrix.builder()
        .data(id: [1], amount: [1])
        .types(Integer, Number)
        .build()
    Matrix right = Matrix.builder()
        .data(id: [1], amount: [1.0d])
        .types(Integer, Number)
        .build()

    assertEquals(left, right)
    assertEquals(left.hashCode(), right.hashCode())
  }

  @Test
  void testHashCodeSupportsNonFiniteFloatingPointValues() {
    Matrix matrix = Matrix.builder()
        .data(value: [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                      Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY])
        .types(Number)
        .build()

    assertDoesNotThrow({ matrix.hashCode() } as Executable)
  }

  @Test
  void testNonFiniteFloatingPointValuesUseGroovyNumericEquality() {
    Matrix doubles = Matrix.builder()
        .data(value: [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY])
        .types(Number)
        .build()
    Matrix floats = Matrix.builder()
        .data(value: [Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY])
        .types(Number)
        .build()

    assertEquals(doubles, floats)
    assertEquals(doubles.hashCode(), floats.hashCode())
    assertEquals('', doubles.diff(floats))
  }

  @Test
  void testEqualsUsesExactNumericValuesBeyondDoublePrecision() {
    Matrix longValue = Matrix.builder()
        .data(value: [9_007_199_254_740_993L])
        .types(Number)
        .build()
    Matrix doubleValue = Matrix.builder()
        .data(value: [9_007_199_254_740_992.0d])
        .types(Number)
        .build()

    assertNotEquals(longValue, doubleValue)
    assertNotEquals('', longValue.diff(doubleValue))
  }

  @Test
  void testEqualsHashesGroovyEqualNonNumericValues() {
    GString gString = "value${''}"
    Matrix gStringValue = Matrix.builder()
        .data(value: [gString])
        .types(Object)
        .build()
    Matrix stringValue = Matrix.builder()
        .data(value: ['value'])
        .types(Object)
        .build()

    assertEquals(gStringValue, stringValue)
    assertEquals(gStringValue.hashCode(), stringValue.hashCode())
    assertEquals('', gStringValue.diff(stringValue))
  }

  @Test
  void testEqualsComparesCharactersAsNumbersInEitherOrder() {
    Matrix characterValue = Matrix.builder()
        .data(value: [('a' as Character)])
        .types(Object)
        .build()
    Matrix numberValue = Matrix.builder()
        .data(value: [97])
        .types(Object)
        .build()

    assertEquals(characterValue, numberValue)
    assertEquals(numberValue, characterValue)
    assertEquals(characterValue.hashCode(), numberValue.hashCode())
  }

  @Test
  void testEqualsUsesGroovyCharacterAndStringSemantics() {
    Matrix characterValue = Matrix.builder()
        .data(value: [('a' as Character)])
        .types(Object)
        .build()
    Matrix stringValue = Matrix.builder()
        .data(value: ['a'])
        .types(Object)
        .build()
    Matrix numberValue = Matrix.builder()
        .data(value: [97])
        .types(Object)
        .build()

    assertEquals(characterValue, stringValue)
    assertEquals(stringValue, characterValue)
    assertEquals(characterValue.hashCode(), stringValue.hashCode())
    assertEquals('', characterValue.diff(stringValue))
    assertEquals(stringValue, numberValue)
    assertEquals(numberValue, stringValue)
    assertEquals(stringValue.hashCode(), numberValue.hashCode())
  }

  @Test
  void testMapCellsKeepGroovyNumericKeySemantics() {
    Matrix integerKey = Matrix.builder()
        .data(value: [[1: 'value']])
        .types(Object)
        .build()
    Matrix decimalKey = Matrix.builder()
        .data(value: [[1.0d: 'value']])
        .types(Object)
        .build()

    assertNotEquals(integerKey, decimalKey)
    assertNotEquals('', integerKey.diff(decimalKey))
  }

  @Test
  void testEqualsIgnoreTypesUsesMatchingStringRepresentations() {
    Matrix numeric = Matrix.builder().data(value: [1]).types(Object).build()
    Matrix text = Matrix.builder().data(value: ['1']).types(Object).build()

    assertTrue(numeric.equals(text, true, true, true, BigDecimal.ZERO, false))
  }

  @Test
  void testEqualsAndDiffKeepSetSemantics() {
    Matrix listValue = Matrix.builder()
        .data(value: [[1, 2]])
        .types(Object)
        .build()
    Matrix firstSet = Matrix.builder()
        .data(value: [[1, 2] as LinkedHashSet])
        .types(Object)
        .build()
    Matrix secondSet = Matrix.builder()
        .data(value: [[2, 1] as LinkedHashSet])
        .types(Object)
        .build()

    assertNotEquals(listValue, firstSet)
    assertNotEquals('', listValue.diff(firstSet))
    assertEquals(firstSet, secondSet)
    assertEquals(firstSet.hashCode(), secondSet.hashCode())
    assertEquals('', firstSet.diff(secondSet))
  }

  @Test
  void testEqualsIgnoreTypesFalseStillComparesNumbersByMathematicalValue() {
    Matrix left = Matrix.builder()
        .data(id: [1], amount: [5])
        .types(Integer, Number)
        .build()
    Matrix right = Matrix.builder()
        .data(id: [1], amount: [5L])
        .types(Integer, Number)
        .build()

    // ignoreTypes=false guards declared *column* types (checked up front via types())
    // and non-numeric *cell* values; numeric cell comparisons are always done by
    // mathematical value regardless of runtime Number subtype. This is intentional —
    // see the Javadoc on the ignoreTypes parameter — and is locked in here so it is
    // not accidentally "fixed" into a breaking change for MatrixAssertions callers.
    assertTrue(left.equals(right, true, true, false, BigDecimal.ZERO, false))
  }

  @Test
  void testDiffForceRowComparingWithDifferentRowCounts() {
    Matrix left = Matrix.builder()
        .matrixName('left')
        .data(id: [1, 2, 3], name: ['Rick', 'Dan', 'Lisa'])
        .types(Integer, String)
        .build()
    Matrix right = Matrix.builder()
        .matrixName('left')
        .data(id: [1, 2], name: ['Rick', 'Dan'])
        .types(Integer, String)
        .build()

    String diff = left.diff(right, true)

    assertTrue(diff.contains('Number of rows differ: this: 3; that: 2'))
    assertFalse(diff.contains('Row 2 differs'))
  }

  @Test
  void removeRows() {
    def report = [
        "YearMonth"       : toYearMonths(['2023-01', '2023-02', '2023-03', '2023-04']),
        "Full Funding"    : [4563.153, 380.263, 4.938, 12.23],
        "Baseline Funding": [3385.593, 282.133, 3.664, 2.654],
        "Current Funding" : [2700, 225, 2.922, 1.871]
    ]
    Matrix table = Matrix.builder()
        .data(report)
        .types(YearMonth, BigDecimal, BigDecimal, BigDecimal)
        .build()
    table.removeRows([0, 2])
    assertEquals(2, table.rowCount())
    assertIterableEquals([asYearMonth('2023-02'), 380.263, 282.133, 225], table.row(0))
    assertIterableEquals([asYearMonth('2023-04'), 12.23, 2.654, 1.871], table.row(1))
  }

  @Test
  void testRemoveRowsDoesNotMutateCallerList() {
    Matrix table = Matrix.builder()
        .data(id: [1, 2, 3, 4], name: ['a', 'b', 'c', 'd'])
        .types(Integer, String)
        .build()
    List<Integer> indexes = [2, 0]

    table.removeRows(indexes)

    assertEquals([2, 0], indexes)
    assertEquals(2, table.rowCount())
    assertIterableEquals([2, 'b'], table.row(0))
    assertIterableEquals([4, 'd'], table.row(1))
  }

  @Test
  void testRemoveEmptyRows() {
    def empData = Matrix.builder()
        .data(
            emp_id: [1, 2],
            emp_name: ["Rick", "Dan"],
            salary: [623.3, 515.2],
            start_date: toLocalDates("2013-01-01", "2012-03-27"))
        .types([int, String, Number, LocalDate])
        .build()

    def d0 = Matrix.builder()
        .data(
            emp_id: [1, null, 2, null],
            emp_name: ["Rick", "", "Dan", " "],
            salary: [623.3, null, 515.2, null],
            start_date: toLocalDates("2013-01-01", null, "2012-03-27", null))
        .types([int, String, Number, LocalDate])
        .build()

    def row = d0.row(1)
    assertEquals(0, row['salary', Double, 0])
    def d0r = d0.removeEmptyRows()
    assertEquals(empData, d0r, empData.diff(d0r, true))

    def m = Matrix.builder().rows([
        [null, 'foo', 'bar', null],
        [null, 1, 2, null],
        [null, null, null, null],
        [0, 1, 2, null]
    ]).build()
    m.removeEmptyRows()
    assertEquals(3, m.rowCount())
    assertNull(m[0, 0])
    assertEquals('foo', m[0, 1])
    assertEquals('bar', m[0, 2])
    assertNull(m[0, 3])
    assertIterableEquals([0, 1, 2], m.row(2)[0..2])
    assertNull(m[2, 3])
    m.dropEmptyColumns()
    assertEquals(3, m.rowCount())
    assertEquals(3, m.columnCount())
  }

  @Test
  void testRemoveEmptyColumns() {
    def empData = Matrix.builder()
        .columns(
            emp_id: [1, 2],
            emp_name: [null, null],
            salary: [623.3, 515.2],
            start_date: [null, null],
            other: [null, null])
        .types(int, String, Number, LocalDate, String)
        .build()
    assertIterableEquals(['emp_id', 'emp_name', 'salary', 'start_date', 'other'], empData.columnNames())
    empData.dropEmptyColumns()
    assertEquals(2, empData.columnCount())
    assertIterableEquals(['emp_id', 'salary'], empData.columnNames())
  }

  @Test
  void testRemoveEmptyColumnsWithBlankStrings() {
    def empData = Matrix.builder()
        .columns(
            emp_id: [1, 2],
            emp_name: ['', ''],
            salary: [623.3, 515.2],
            start_date: ['  ', '  '],
            other: [null, ''])
        .types(int, String, Number, String, String)
        .build()
    assertIterableEquals(['emp_id', 'emp_name', 'salary', 'start_date', 'other'], empData.columnNames())
    empData.dropEmptyColumns()
    assertEquals(2, empData.columnCount())
    assertIterableEquals(['emp_id', 'salary'], empData.columnNames())
  }

  boolean deleteDirectory(File directoryToBeDeleted) {
    File[] allContents = directoryToBeDeleted.listFiles()
    if (allContents != null) {
      for (File file : allContents) {
        deleteDirectory(file)
      }
    }
    return directoryToBeDeleted.delete()
  }

  @Test
  void testWithColumns() {
    def table = Matrix.builder().data([
        a: [1, 2, 3, 4, 5],
        b: [1.2, 2.3, 0.7, 1.3, 1.9]
    ]).types([Integer, BigDecimal]).build()

    def aPlus = table.withColumn('a') { a ->
      a + 1
    }
    assertEquals([2, 3, 4, 5, 6], aPlus)

    def firstPlus = table.withColumn(0) { a ->
      a + 1
    }
    assertEquals([2, 3, 4, 5, 6], firstPlus)

    def m = table.withColumns(['a', 'b']) { x, y -> x - y }
    assertEquals([-0.2, -0.3, 2.3, 2.7, 3.1], m)

    def n = table.withColumns([0, 1] as Integer[]) { x, y -> x - y }
    assertEquals([-0.2, -0.3, 2.3, 2.7, 3.1], n)

    def o = table.withColumns(0..1) { x, y -> x - y }
    assertEquals([-0.2, -0.3, 2.3, 2.7, 3.1], o)
  }

  @Test
  void testPivot() {
    def m = Matrix.builder('deposits').data(
        customerId: [1, 1, 2, 2, 2, 3],
        amount: [100, 110, 100, 110, 120, 100],
        currency: ['SEK', 'DKK', 'SEK', 'USD', 'EUR', 'SEK'],
        name: ['Per', 'Per', 'Ian', 'Ian', 'Ian', 'John']
    ).types(int, int, String, String)
        .build()

    def pm = m.pivot('customerId', 'currency', 'amount')
    /*
     customerId	name	SEK	 DKK	 USD	 EUR
             1	Per 	100	 110	null	null
             2	Ian 	100	null	 110	 120
             3	John	100	null	null	null
     */
    assertEquals(3, pm.rowCount())
    assertEquals(6, pm.columnCount())
    assertEquals(100, pm[0, 'SEK'])
    assertEquals(110, pm[0, 'DKK'])
    assertNull(pm[0, 'USD'])
    assertNull(pm[0, 'EUR'])
    assertEquals(100, pm[1, 'SEK'])
    assertEquals(110, pm[1, 'USD'])
    assertEquals(120, pm[1, 'EUR'])
    assertNull(pm[1, 'DKK'])
    assertEquals(100, pm[2, 'SEK'])
    assertNull(pm[2, 'USD'])
    assertNull(pm[2, 'EUR'])
    assertNull(pm[2, 'DKK'])
  }

  @Test
  void testUnPivot() {
    Matrix orgMatrix = Matrix.builder('deposits').data(
        customerId: [1, 2, 3],
        name: ['Per', 'Ian', 'John'],
        SEK: [100, 100, 100],
        DKK: [110, null, null],
        USD: [null, 110, null],
        EUR: [null, 120, null]
    )
        .types(int, String, int, int, int, int)
        .build()
    Matrix unPivotedMatrix = orgMatrix.unPivot('amount', 'currency', ['SEK', 'DKK', 'USD', 'EUR'])
    //println unPivotedMatrix.content()
    /* customerId	name	amount	currency
              1	  Per	     100	SEK
              1	  Per	     110	DKK
              2	  Ian	     100	SEK
              2	  Ian	     110	USD
              2	  Ian	     120	EUR
              3	  John	   100	SEK
     */
    assertEquals(6, unPivotedMatrix.rowCount())
    assertEquals(4, unPivotedMatrix.columnCount())
    assertIterableEquals([1, 'Per', 100, 'SEK'], unPivotedMatrix.row(0))
    assertIterableEquals([1, 'Per', 110, 'DKK'], unPivotedMatrix.row(1))
    assertIterableEquals([2, 'Ian', 100, 'SEK'], unPivotedMatrix.row(2))
    assertIterableEquals([2, 'Ian', 110, 'USD'], unPivotedMatrix.row(3))
    assertIterableEquals([2, 'Ian', 120, 'EUR'], unPivotedMatrix.row(4))
    assertIterableEquals([3, 'John', 100, 'SEK'], unPivotedMatrix.row(5))
  }

  @Test
  void testPopulateColumn() {
    Matrix components = Matrix.builder().data([
        id  : [1, 2, 3, 4, 5],
        size: [1.2, 2.3, 0.7, 1.3, 1.9]
    ]).types([Integer, BigDecimal]).build()
    components['id'] = [10, 11, 12, 13, 14]
    assertEquals(10, components[0, 'id'])
    assertEquals(13, components[3, 'id'])
    assertEquals(14, components[4, 'id'])
    components.id = [10, 11, 12, 13, 14]
    assertEquals(10, components[0, 'id'])
    assertEquals(13, components[3, 'id'])
    assertEquals(14, components[4, 'id'])
    components.identity = [10, 11, 12, 13, 14]
    assertEquals(components.id[0], components[0, 'identity'])
    assertEquals(components.identity[3], components[3, 'id'])
    assertEquals(components.id[4], components.identity[4])
  }

  @Test
  void testMoveRow() {
    def table = Matrix.builder()
        .columns([
            'firstname': ['Lorena', 'Marianne', 'Lotte'],
            'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27'),
            'foo'      : [1, 2, 3]
        ])
        .types(String, LocalDate, int)
        .build()

    table.moveRow(2, 0)
    assertIterableEquals(['Lotte', asLocalDate('2023-05-27'), 3], table.row(0))
    assertIterableEquals(['Lorena', asLocalDate('2021-12-01'), 1], table.row(1))
    assertIterableEquals(['Marianne', asLocalDate('2022-07-10'), 2], table.row(2))
  }

  @Test
  void testMoveColumn() {
    def table = Matrix.builder()
        .columns([
            'firstname': ['Lorena', 'Marianne', 'Lotte'],
            'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27'),
            'foo'      : [1, 2, 3]
        ])
        .types(String, LocalDate, int)
        .build()

    table.moveColumn('foo', 0)
    assertIterableEquals(['foo', 'firstname', 'start'], table.columnNames())
    assertIterableEquals([1, 2, 3], table[0])
    assertIterableEquals([Integer, String, LocalDate], table.types())
  }

  @Test
  void testPutAt() {
    // putAt(String columnName, Class<?> type, Integer index = null, List<?> column)
    def table = Matrix.builder()
        .data([
            'firstname': ['Lorena', 'Marianne', 'Lotte'],
            'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27'),
            'foo'      : [1, 2, 3]
        ])
        .types(String, LocalDate, int)
        .build()
    table["yearMonth", YearMonth, 0] = toYearMonths(table["start"])
    assertEquals(4, table.columnCount())
    assertIterableEquals(['yearMonth', 'firstname', 'start', 'foo'], table.columnNames())
    assertIterableEquals(toYearMonths(['2021-12', '2022-07', '2023-05']), table[0])

    // putAt(List where, List<?> column)
    table = Matrix.builder()
        .data([
            'firstname': ['Lorena', 'Marianne', 'Lotte'],
            'start'    : toLocalDates('2021-12-01', '2022-07-10', '2023-05-27'),
            'foo'      : [1, 2, 3]
        ])
        .types(String, LocalDate, int)
        .build()
    table["start"] = table["start"].collect { it.plusDays(10) }
    assertEquals(3, table.columnCount())
    assertIterableEquals(['firstname', 'start', 'foo'], table.columnNames())
    // getAt and putAt should have the same semantics when referring to columns:
    assertIterableEquals(toLocalDates(['2021-12-11', '2022-07-20', '2023-06-06']), table[1])
    assertIterableEquals(table.column(2), table[2])
    assertIterableEquals(table.column("foo"), table["foo"])

    Matrix m = Matrix.builder().build()
    m['firstname'] = table['firstname']
    m['start'] = table['start']
    m['foo'] = table['foo']
    assertEquals(table, m, table.diff(m))

    m[2, 2] = 4
    m[0, 'firstname'] = 'Larry'
    m["yearMonth", YearMonth] = toYearMonths(m["start"])

    // Verify that we can also assign a value to the next element in the column
    m[3, 0] = 'Sven'
    m[3, 'start'] = asLocalDate('2024-01-10')
    m[3, 2] = 5
    m[3, 'yearMonth'] = asYearMonth('2024-01')
    assertIterableEquals(['firstname', 'start', 'foo', 'yearMonth'], m.columnNames())
    assertIterableEquals(['Larry', asLocalDate('2021-12-11'), 1, asYearMonth('2021-12')], m.row(0))
    assertIterableEquals(['Marianne', asLocalDate('2022-07-20'), 2, asYearMonth('2022-07')], m.row(1))
    assertIterableEquals(['Lotte', asLocalDate('2023-06-06'), 4, asYearMonth('2023-06')], m.row(2))
    assertIterableEquals(['Sven', asLocalDate('2024-01-10'), 5, asYearMonth('2024-01')], m.row(3))

    // verify that we can assign a null value
    m[1, 2] = null
    assertNull(m[1, 2], m.content())
    m[1, 'firstname'] = null
    assertNull(m[1, 'firstname'], m.content())
  }

  @Test
  void testGetAt() {
    def table = Matrix.builder()
        .columns(
            'firstname': ['Lorena', 'Marianne', 'Lotte'],
            'start': toLocalDates('2021-12-01', '2022-07-10', '2023-05-27'),
            'foo': [1, 2, 3])
        .types(String, LocalDate, int)
        .build()

    assertEquals(Integer, table.getAt(2, 2).class)
    assertEquals(3, table.getAt(2, 2))

    assertEquals(Integer, table[2, 2].class)
    assertEquals(3, table[2, 2])
    assertEquals(3, table.foo[2], "Get column property did not work")


    assertEquals(LocalDate, table[2, 'start'].class)
    assertEquals(LocalDate, table.start[2].class)
    assertEquals(asLocalDate('2023-05-27'), table[2, 'start'])
    assertEquals(asLocalDate('2023-05-27'), table.start[2])

    assertEquals(asLocalDate('2023-05-27'), table.getAt(2, 'start'))
    assertEquals(LocalDate, table.getAt(2, 'start').class)


    Row row = table.row(1)
    assertEquals(LocalDate, row['start'].class)
    assertEquals(LocalDate, row[1].class)
    assertEquals(LocalDate, row['start'].class)
    assertEquals(LocalDate, row.start.class)
    assertEquals(LocalDate.parse('2022-07-10'), row[1])
    assertEquals(LocalDate.parse('2022-07-10'), row['start'])
    assertEquals(LocalDate.parse('2022-07-10'), row.start)

    assertEquals(String, table[0, 1, String].class)
    assertEquals('2021-12-01', table[0, 1, String])

    assertEquals(String, table[0, 'foo', String].class)
    assertEquals('3', table[2, 'foo', String])

    assertEquals(2 as BigDecimal, row['foo', BigDecimal])
    assertEquals(2 as BigDecimal, row.getAt('foo', BigDecimal))
    assertEquals('2', row['foo', String])
    assertEquals(2 as BigDecimal, row[2, BigDecimal])
    assertEquals('2', row[2, String])
    assertEquals('2', row.getAt(2, String))

    assertIterableEquals([asLocalDate('2021-12-01'), 1], table[0, 1..2], "column intRange")
    assertIterableEquals(['Marianne', 'Lotte'], table[1..2, 0], "row intRange")
    table[3, 2] = Stat.sum(table[0..2, 2])
    assertEquals(6, table[3, 2])
    assertIterableEquals([1, 2, 3], table.getAt(0..2, 2))
  }

  @Test
  void testGetAtTypedDefaultsPreserveFalsyValues() {
    Matrix table = Matrix.builder()
        .columns(
            count: [0, null],
            active: [false, null],
            note: ['', null]
        )
        .types(Integer, Boolean, String)
        .build()

    assertEquals(0, table.getAt(0, 0, Integer, 99))
    assertEquals(false, table.getAt(0, 1, Boolean, true))
    assertEquals('', table.getAt(0, 2, String, 'fallback'))

    assertEquals(99, table.getAt(1, 0, Integer, 99))
    assertEquals(true, table.getAt(1, 1, Boolean, true))
    assertEquals('fallback', table.getAt(1, 2, String, 'fallback'))

    assertEquals(0, table.getAt(0, 'count', Integer, 99))
    assertEquals(false, table.getAt(0, 'active', Boolean, true))
    assertEquals('', table.getAt(0, 'note', String, 'fallback'))

    assertEquals(99, table.getAt(1, 'count', Integer, 99))
    assertEquals(true, table.getAt(1, 'active', Boolean, true))
    assertEquals('fallback', table.getAt(1, 'note', String, 'fallback'))
  }

  @Test
  void testGetAtReturnsNullForTypedNullCells() {
    Matrix table = Matrix.builder()
        .columns(
            count: [1, null],
            note: ['x', null]
        )
        .types(Integer, String)
        .build()

    assertNull(table.getAt(1, 0))
    assertNull(table.getAt(1, 'note'))
  }

  @Test
  void testColumnArithmetics() {
    Matrix m = Matrix.builder().columns(
        [id     : [1, 2, 3, 4],
         balance: [10000, 1000.23, 20122, 12.1]
        ]
    ).types(int, double)
        .build()

    Matrix r = Matrix.builder().columns(
        [id: [1, 2, 3, 4],
         ir: [0.041, 0.020, 0.035, 0.5]
        ])
        .types(int, double)
        .build()

    // verify individual parts
    def interest = [10000 * 0.041, 1000.23 * 0.020, 20122 * 0.035, 12.1 * 0.5]
    assert interest == m.balance * r.ir

    def balanceSum = 10000 + 1000.23 + 20122 + 12.1
    assert balanceSum == m.balance.sum()

    def weighted = interest.sum() / balanceSum
    assert weighted == 0.0366259560

    // now we arrive at the nice, compound syntax:
    assert weighted == (m.balance * r.ir).sum() / m.balance.sum()

    // verify that single number multiplication works
    assert [10000 * 0.05, 1000.23 * 0.05, 20122 * 0.05, 12.1 * 0.05] == m.balance * 0.05
  }

  @Test
  void testNamesForType() {
    def empData = Matrix.builder().data(
        emp_id: 1..3,
        name: ["Rick", "Dan", "Michelle"],
        salary: [623.3, 515.2, 611.0],
        start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15"))
        .types([int, String, Number, LocalDate])
        .build()
    assertIterableEquals(['start_date'], empData.columnNames(TemporalAccessor))
    assertIterableEquals(['emp_id', 'salary'], empData.columnNames(Number))
    assertIterableEquals([], empData.columnNames(float))
  }

  @Test
  void testColumnIndexFuzzy() {
    def empData = Matrix.builder().data(
        emp_id: 1..3,
        name: ["Rick", "Dan", "Michelle"],
        salary: [623.3, 515.2, 611.0],
        start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15"))
        .types([int, String, Number, LocalDate])
        .build()

    assertEquals(0, empData.columnIndexFuzzy('id'))
    assertEquals(3, empData.columnIndexFuzzy('start'))
    assertEquals(1, empData.columnIndexFuzzy('nam'))
    assertEquals(-1, empData.columnIndexFuzzy('am'))
  }

  @Test
  void testCast() {
    def empData = Matrix.builder()
        .matrixName('empData')
        .data(
            emp_id: 1..5,
            emp_name: ["Rick", "Dan", "Michelle", "Ryan", "Gary"],
            salary: [623.3, 515.2, 611.0, 729.0, 843.25],
            start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15", "2014-05-11", "2015-03-27")
        )
        .types([int, String, Number, LocalDate])
        .build()
    List list = empData as List
    assertEquals(5, list.size())
    assertEquals([1, "Rick", 623.3, asLocalDate("2012-01-01")], list[0])
    Map map = empData as Map
    assertEquals(4, map.size())
    assertEquals([623.3, 515.2, 611.0, 729.0, 843.25], map.salary)
    Grid grid = empData as Grid
    assertEquals(5, grid.dimensions().observations)
    assertEquals(4, grid.dimensions().variables)
  }

  @Test
  void testChunkSplit() {
    Matrix m = Matrix.builder().data(this.class.getResource("PlantGrowth.csv"), ',', '"', true).build()
    // PlantGrowth.csv has 30 rows, split(4) creates chunks of at most 4 rows.
    List<Matrix> chunks = m.split(4)
    assertEquals(8, chunks.size())
    assertEquals(m.subset(0..3).withMatrixName("${m.matrixName}_0"), chunks[0])
    assertEquals(m.subset(4..7).withMatrixName("${m.matrixName}_1"), chunks[1])
    assertEquals(m.subset(8..11).withMatrixName("${m.matrixName}_2"), chunks[2])
    assertEquals(m.subset(12..15).withMatrixName("${m.matrixName}_3"), chunks[3])
    assertEquals(m.subset(16..19).withMatrixName("${m.matrixName}_4"), chunks[4])
    assertEquals(m.subset(20..23).withMatrixName("${m.matrixName}_5"), chunks[5])
    assertEquals(m.subset(24..27).withMatrixName("${m.matrixName}_6"), chunks[6])
    assertEquals(m.subset(28..29).withMatrixName("${m.matrixName}_7"), chunks[7])
  }

  @Test
  void testOrderByUsesExplicitNullOrderingForMixedNumbers() {
    Matrix table = Matrix.builder()
        .columnNames('value')
        .rows([
            [2],
            [null],
            [1.5G],
            [1L],
            [-1]
        ])
        .types(Number)
        .build()

    assertEquals([null, -1, 1L, 1.5G, 2], table.orderBy('value').column('value'))
    assertEquals([2, 1.5G, 1L, -1, null], table.orderBy(['value': Matrix.DESC]).column('value'))
  }

  @Test
  void testChunkSplitRejectsInvalidChunkSize() {
    Matrix m = Matrix.builder().data(this.class.getResource("PlantGrowth.csv"), ',', '"', true).build()

    def zeroError = assertThrows(IllegalArgumentException) {
      m.split(0)
    }
    assertEquals('chunkSize must be greater than 0', zeroError.message)

    def negativeError = assertThrows(IllegalArgumentException) {
      m.split(-1)
    }
    assertEquals('chunkSize must be greater than 0', negativeError.message)
  }

  @Test
  void testSplitInto() {
    Matrix m = Matrix.builder().data(this.class.getResource("PlantGrowth.csv"), ',', '"', true).build()
    // PlantGrowth.csv has 30 rows, splitInto(4) creates exactly 4 chunks
    // 30/4 = 7 remainder 2, so first 2 chunks get 8 rows, last 2 get 7 rows
    List<Matrix> chunks = m.splitInto(4)
    assertEquals(4, chunks.size())
    assertEquals(m.subset(0..7).withMatrixName("${m.matrixName}_0"), chunks[0])
    assertEquals(m.subset(8..15).withMatrixName("${m.matrixName}_1"), chunks[1])
    assertEquals(m.subset(16..22).withMatrixName("${m.matrixName}_2"), chunks[2])
    assertEquals(m.subset(23..29).withMatrixName("${m.matrixName}_3"), chunks[3])
  }

  @Test
  void testSplitIntoEdgeCases() {
    Matrix m = Matrix.builder().data(this.class.getResource("PlantGrowth.csv"), ',', '"', true).build()
    // PlantGrowth.csv has 30 rows

    // Test numChunks < 1 (should throw IllegalArgumentException)
    assertThrows(IllegalArgumentException.class, { m.splitInto(0) })
    assertThrows(IllegalArgumentException.class, { m.splitInto(-1) })

    // Test numChunks > rowCount() (should throw IllegalArgumentException)
    assertThrows(IllegalArgumentException.class, { m.splitInto(31) })
    assertThrows(IllegalArgumentException.class, { m.splitInto(100) })

    // Test numChunks == rowCount() (each chunk gets 1 row)
    List<Matrix> oneRowChunks = m.splitInto(30)
    assertEquals(30, oneRowChunks.size())
    for (int i = 0; i < 30; i++) {
      assertEquals(1, oneRowChunks[i].rowCount())
      assertEquals(m.subset(i..i).withMatrixName("${m.matrixName}_${i}"), oneRowChunks[i])
    }

    // Test numChunks == 1 (single chunk with all rows)
    List<Matrix> singleChunk = m.splitInto(1)
    assertEquals(1, singleChunk.size())
    assertEquals(30, singleChunk[0].rowCount())
    assertEquals(m.withMatrixName("${m.matrixName}_0"), singleChunk[0])
  }

  @Test
  void testAnonymousHeaders() {
    assertIterableEquals(['c1', 'c2', 'c3'], Matrix.anonymousHeader(['a', 'b', 'c']))
    assertIterableEquals(['c1', 'c2', 'c3'], Matrix.anonymousHeader(3))
  }

  @Test
  void testRollingMeanUsesByOrderingAndPreservesOriginalRows() {
    Matrix table = Matrix.builder()
        .matrixName('series')
        .data(
            day: [3, 1, 2],
            label: ['c', 'a', 'b'],
            value: [30, 10, 20]
        )
        .types(Integer, String, Integer)
        .build()

    Matrix result = table.rolling(window: 2, minPeriods: 1, by: 'day').mean()

    assertEquals('series', result.matrixName)
    assertIterableEquals([3, 1, 2], result.day)
    assertIterableEquals(['c', 'a', 'b'], result.label)
    assert [25.0, 10.0, 15.0] == result.value
    assertEquals(BigDecimal, result.type('value'))
  }

  @Test
  void testRollingApplyReceivesWindowInByOrderAndRestoresOriginalOrder() {
    Matrix table = Matrix.builder()
        .data(
            day: [3, 1, 2],
            value: [30, 10, 20]
        )
        .types(Integer, Integer)
        .build()

    Column result = table.rolling(window: 2, minPeriods: 1, by: 'day').apply { Matrix window ->
      window.day.join('-')
    }

    assertIterableEquals(['2-3', '1', '1-2'], result)
    assertEquals(Object, result.type)
  }

  @Test
  void testRollingCenterAppliesToNumericColumnsOnly() {
    Matrix table = Matrix.builder()
        .data(
            id: ['a', 'b', 'c', 'd', 'e'],
            value: [1, 2, 3, 4, 5]
        )
        .types(String, Integer)
        .build()

    Matrix result = table.rolling(window: 3, minPeriods: 2, center: true).sum()

    assertIterableEquals(['a', 'b', 'c', 'd', 'e'], result.id)
    assert [3, 6, 9, 12, 9] == result.value
    assertEquals(BigDecimal, result.type('value'))
  }

  @Test
  void testRollingMinMaxAndSdCoverNumericMatrixAggregations() {
    Matrix table = Matrix.builder()
        .data(
            day: [3, 1, 2, 4],
            value: [30, null, 20, 50],
            volume: [300, 100, 200, 400]
        )
        .types(Integer, Integer, Integer)
        .build()

    Matrix minResult = table.rolling(window: 2, minPeriods: 1, by: 'day').min()
    Matrix maxResult = table.rolling(window: 2, minPeriods: 1, by: 'day').max()
    Matrix sdResult = table.rolling(window: 2, minPeriods: 2, by: 'day').sd()

    assertIterableEquals([3, 1, 2, 4], minResult.day)
    assert [20, null, 20, 30] == minResult.value
    assert [200, 100, 100, 300] == minResult.volume

    assert [30, null, 20, 50] == maxResult.value
    assert [300, 100, 200, 400] == maxResult.volume

    assertEquals(7.0710678118654755d, sdResult.value[0] as double, 1.0e-12d)
    assertNull(sdResult.value[1])
    assertNull(sdResult.value[2])
    assertEquals(14.142135623730951d, sdResult.value[3] as double, 1.0e-12d)

    assertEquals(70.71067811865476d, sdResult.volume[0] as double, 1.0e-12d)
    assertNull(sdResult.volume[1])
    assertEquals(70.71067811865476d, sdResult.volume[2] as double, 1.0e-12d)
    assertEquals(70.71067811865476d, sdResult.volume[3] as double, 1.0e-12d)
    assertEquals(BigDecimal, sdResult.type('value'))
    assertEquals(BigDecimal, sdResult.type('volume'))
  }

  @Test
  void testRollingRejectsUnknownByColumn() {
    Matrix table = Matrix.builder()
        .data(value: [1, 2, 3])
        .types(Integer)
        .build()

    assertThrows(IllegalArgumentException) {
      table.rolling(window: 2, by: 'day').mean()
    }
  }

  @Test
  void testCumsumAppliesToNumericColumnsOnly() {
    Matrix table = Matrix.builder()
        .data(label: ['a', 'b', 'c'], value: [1, 2, 3])
        .types(String, Integer)
        .build()

    Matrix result = table.cumsum()

    assert ['a', 'b', 'c'] == result.column('label') as List
    assert [1, 3, 6] == result.column('value') as List
    assert BigDecimal == result.type('value')
    assert String == result.type('label')
  }

  @Test
  void testCumprodAppliesToNumericColumnsOnly() {
    Matrix table = Matrix.builder()
        .data(label: ['a', 'b', 'c'], value: [1, 2, 3])
        .types(String, Integer)
        .build()

    Matrix result = table.cumprod()

    assert ['a', 'b', 'c'] == result.column('label') as List
    assert [1, 2, 6] == result.column('value') as List
    assert BigDecimal == result.type('value')
  }

  @Test
  void testCumminCummaxApplyToComparableColumns() {
    Matrix table = Matrix.builder()
        .data(label: ['c', 'a', 'b'], value: [3, 1, 4])
        .types(String, Integer)
        .build()

    Matrix minResult = table.cummin()
    assert ['c', 'a', 'a'] == minResult.column('label') as List
    assert [3, 1, 1] == minResult.column('value') as List

    Matrix maxResult = table.cummax()
    assert ['c', 'c', 'c'] == maxResult.column('label') as List
    assert [3, 3, 4] == maxResult.column('value') as List
  }

  @Test
  void testCumminCummaxPreserveColumnsWithNonComparableMixedValues() {
    Matrix table = Matrix.builder()
        .data(mixed: [1, 'a', 2], value: [3, 1, 4])
        .types(Object, Integer)
        .build()

    Matrix minResult = table.cummin()
    assert [1, 'a', 2] == minResult.column('mixed') as List
    assert [3, 1, 1] == minResult.column('value') as List

    Matrix maxResult = table.cummax()
    assert [1, 'a', 2] == maxResult.column('mixed') as List
    assert [3, 3, 4] == maxResult.column('value') as List
  }

  @Test
  void testCumsumPreservesMatrixName() {
    Matrix table = Matrix.builder('myData')
        .data(value: [1, 2, 3])
        .types(Integer)
        .build()

    Matrix result = table.cumsum()
    assert 'myData' == result.matrixName
  }

  @Test
  void testCumulativeWithNullsInMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [1, null, 3, 4])
        .types(Integer)
        .build()

    Matrix result = table.cumsum()
    assert [1, null, 4, 8] == result.column('value') as List
  }

  @Test
  void testShiftAppliesToAllColumns() {
    Matrix table = Matrix.builder()
        .data(label: ['a', 'b', 'c'], value: [1, 2, 3])
        .types(String, Integer)
        .build()

    Matrix result = table.shift(1)
    assert [null, 'a', 'b'] == result.column('label') as List
    assert [null, 1, 2] == result.column('value') as List
  }

  @Test
  void testShiftPreservesMatrixName() {
    Matrix table = Matrix.builder('myData')
        .data(value: [1, 2, 3])
        .types(Integer)
        .build()

    assert 'myData' == table.shift(1).matrixName
  }

  @Test
  void testLagLeadMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [1, 2, 3, 4])
        .types(Integer)
        .build()

    assert [null, 1, 2, 3] == table.lag(1).column('value') as List
    assert [2, 3, 4, null] == table.lead(1).column('value') as List
  }

  @Test
  void testDiffAppliesToNumericColumnsOnly() {
    Matrix table = Matrix.builder()
        .data(label: ['a', 'b', 'c'], value: [1, 3, 6])
        .types(String, Integer)
        .build()

    Matrix result = table.diff(1)
    assert ['a', 'b', 'c'] == result.column('label') as List
    assert [null, 2, 3] == result.column('value') as List
    assert BigDecimal == result.type('value')
    assert String == result.type('label')
  }

  @Test
  void testDiffUsesDefaultPeriods() {
    Matrix table = Matrix.builder()
        .data(value: [1, 3, 6])
        .types(Integer)
        .build()

    assert [null, 2, 3] == table.diff().column('value') as List
  }

  @Test
  void testDiffSupportsNegativePeriods() {
    Matrix table = Matrix.builder()
        .data(value: [1, 3, 6, 10])
        .types(Integer)
        .build()

    assert [-2, -3, -4, null] == table.diff(-1).column('value') as List
  }

  @Test
  void testDiffPreservesMatrixName() {
    Matrix table = Matrix.builder('myData')
        .data(value: [1, 2, 3])
        .types(Integer)
        .build()

    assert 'myData' == table.diff(1).matrixName
  }

  @Test
  void testDiffWithNullsInMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [1, null, 3, 4])
        .types(Integer)
        .build()

    Matrix result = table.diff(1)
    assert [null, null, null, 1] == result.column('value') as List
  }

  // --- 1.4 Edge-case tests: Rolling Matrix ---

  @Test
  void testRollingOnEmptyMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [])
        .types(Integer)
        .build()

    Matrix result = table.rolling(window: 2, minPeriods: 1).mean()
    assert 0 == result.rowCount()
  }

  @Test
  void testRollingOnSingleRowMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [5])
        .types(Integer)
        .build()

    Matrix result = table.rolling(window: 3, minPeriods: 1).mean()
    assert 1 == result.rowCount()
    assert 5.0 == result.column('value')[0]
  }

  @Test
  void testRollingOnMatrixWithNoNumericColumns() {
    Matrix table = Matrix.builder()
        .data(label: ['a', 'b', 'c'])
        .types(String)
        .build()

    Matrix result = table.rolling(window: 2, minPeriods: 1).sum()
    assert ['a', 'b', 'c'] == result.column('label') as List
  }

  @Test
  void testRollingMatrixApplyRejectsNullClosure() {
    Matrix table = Matrix.builder()
        .data(value: [1, 2, 3])
        .types(Integer)
        .build()

    assertThrows(IllegalArgumentException) { table.rolling(2).apply(null) }
  }

  @Test
  void testRollingMatrixIntShorthand() {
    Matrix table = Matrix.builder()
        .data(value: [1, 2, 3, 4, 5])
        .types(Integer)
        .build()

    assert table.rolling(3).mean().column('value') as List ==
        table.rolling(window: 3).mean().column('value') as List
  }

  // --- 1.4 Edge-case tests: Cumulative Matrix ---

  @Test
  void testCumulativeOnEmptyMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [])
        .types(Integer)
        .build()

    assert 0 == table.cumsum().rowCount()
    assert 0 == table.cumprod().rowCount()
    assert 0 == table.cummin().rowCount()
    assert 0 == table.cummax().rowCount()
  }

  @Test
  void testCumulativeOnSingleRowMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [5])
        .types(Integer)
        .build()

    assert [5] == table.cumsum().column('value') as List
    assert [5] == table.cumprod().column('value') as List
    assert [5] == table.cummin().column('value') as List
    assert [5] == table.cummax().column('value') as List
  }

  // --- 1.4 Edge-case tests: Shift/Lag/Lead/Diff Matrix ---

  @Test
  void testShiftOnEmptyMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [])
        .types(Integer)
        .build()

    assert 0 == table.shift(1).rowCount()
    assert 0 == table.lag(1).rowCount()
    assert 0 == table.lead(1).rowCount()
    assert 0 == table.diff(1).rowCount()
  }

  @Test
  void testShiftOnSingleRowMatrix() {
    Matrix table = Matrix.builder()
        .data(value: [5])
        .types(Integer)
        .build()

    assert [null] == table.shift(1).column('value') as List
    assert [null] == table.lag(1).column('value') as List
    assert [null] == table.lead(1).column('value') as List
    assert [null] == table.diff(1).column('value') as List
  }

  @Test
  void testAddRows() {
    Matrix m = Matrix.builder().columns(x: [1], y: ['a']).build()
    m.addRows([[2, 'b'], [3, 'c']])
    assertEquals(3, m.rowCount())
    assertIterableEquals([1, 2, 3], m.column('x'))
    assertIterableEquals(['a', 'b', 'c'], m.column('y'))
  }

  @Test
  void testLeftShiftAppendRow() {
    Matrix m = Matrix.builder().columns(x: [1, 2], y: ['a', 'b']).build()
    m << [3, 'c']
    assertEquals(3, m.rowCount())
    assertIterableEquals([1, 2, 3], m.column('x'))

    Matrix n = Matrix.builder().columns(x: [4], y: ['d']).build()
    m << n
    assertEquals(4, m.rowCount())
    assertIterableEquals([1, 2, 3, 4], m.column('x'))
  }

  @Test
  void testAsType() {
    Matrix m = Matrix.builder().columns(x: [1, 2], y: ['a', 'b']).build()

    List list = m as List
    assertNotNull(list)
    assertEquals(2, list.size())

    Grid grid = m as Grid
    assertNotNull(grid)
    assertEquals(2, grid.size())

    Map map = m as Map
    assertNotNull(map)
    assertTrue(map.containsKey('x'))
    assertTrue(map.containsKey('y'))
  }

  @Test
  void testCloneEmpty() {
    Matrix m = Matrix.builder().columns(x: [1, 2], y: ['a', 'b']).types(Integer, String).build()
    Matrix empty = m.cloneEmpty()
    assertEquals(0, empty.rowCount())
    assertEquals(2, empty.columnCount())
    assertIterableEquals(['x', 'y'], empty.columnNames())
    assertIterableEquals([Integer, String], empty.types())
  }

  @Test
  void testColumnIndices() {
    Matrix m = Matrix.builder().columns(a: [1], b: [2], c: [3]).build()
    assertIterableEquals([0, 2], m.columnIndices(['a', 'c']))
    assertIterableEquals([1], m.columnIndices(['b']))
  }

  @Test
  void testIterator() {
    Matrix m = Matrix.builder().columns(x: [1, 2, 3]).build()
    int count = 0
    for (Row row : m) {
      count++
    }
    assertEquals(3, count)
  }

  // ---- Index API tests ----

  @Test
  void testCreateIndexAndLookup() {
    def m = Matrix.builder().data(
        country: ['USA', 'USA', 'UK', 'UK', 'USA'],
        quarter: ['Q1', 'Q2', 'Q1', 'Q2', 'Q1'],
        sales: [100, 200, 150, 250, 300]
    ).types(String, String, Integer).build()

    assertFalse(m.hasIndex())
    assertEquals([], m.indexedColumns())

    m.createIndex('country', 'quarter')
    assertTrue(m.hasIndex())
    assertEquals(['country', 'quarter'], m.indexedColumns())

    // Full key lookup
    Matrix usaQ1 = m.lookup('USA', 'Q1')
    assertEquals(2, usaQ1.rowCount())
    assertEquals([100, 300], usaQ1['sales'] as List)

    // Partial key lookup
    Matrix usa = m.lookup('USA')
    assertEquals(3, usa.rowCount())

    Matrix uk = m.lookup('UK')
    assertEquals(2, uk.rowCount())

    // Missing key returns empty matrix with index preserved
    Matrix de = m.lookup('DE')
    assertEquals(0, de.rowCount())
    assertEquals(['country', 'quarter', 'sales'], de.columnNames())
    assertTrue(de.hasIndex())
    assertEquals(['country', 'quarter'], de.indexedColumns())
  }

  @Test
  void testLookupIndices() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('country')
    assertEquals([0, 2], m.lookupIndices('USA'))
    assertEquals([1], m.lookupIndices('UK'))
    assertEquals([], m.lookupIndices('DE'))
  }

  @Test
  void testResetIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK'],
        sales: [100, 200]
    ).types(String, Integer).build()

    m.createIndex('country')
    assertTrue(m.hasIndex())

    m.resetIndex()
    assertFalse(m.hasIndex())
    assertEquals([], m.indexedColumns())
  }

  @Test
  void testIndexNoIndexThrows() {
    def m = Matrix.builder().data(
        x: [1, 2, 3]
    ).types(Integer).build()

    assertThrows(IllegalStateException) { m.lookup(1) }
    assertThrows(IllegalStateException) { m.lookupIndices(1) }
  }

  @Test
  void testIndexInvalidColumnThrows() {
    def m = Matrix.builder().data(
        x: [1, 2, 3]
    ).types(Integer).build()

    assertThrows(IllegalArgumentException) { m.createIndex('nonexistent') }
  }

  @Test
  void testIndexTooManyKeysThrows() {
    def m = Matrix.builder().data(
        x: [1, 2], y: ['a', 'b']
    ).types(Integer, String).build()

    m.createIndex('x')
    assertThrows(IllegalArgumentException) { m.lookup(1, 'a') }
    assertThrows(IllegalArgumentException) { m.lookupIndices(1, 'a') }
  }

  @Test
  void testLookupIndicesEmptyKeysThrows() {
    def m = Matrix.builder().data(
        x: [1, 2]
    ).types(Integer).build()

    m.createIndex('x')
    assertThrows(IllegalArgumentException) { m.lookupIndices() }
  }

  @Test
  void testLookupIndicesReturnsDefensiveCopyForFullKey() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('country')
    List<Integer> result = m.lookupIndices('USA')

    def indexMapField = Matrix.getDeclaredField('indexMap')
    indexMapField.accessible = true
    Map<List<?>, List<Integer>> indexMap = indexMapField.get(m) as Map<List<?>, List<Integer>>

    assertEquals([0, 2], result)
    assertNotSame(indexMap[['USA']], result)
    assertThrows(UnsupportedOperationException) { result.add(99) }
  }

  @Test
  void testIndexDirtyAfterAddRow() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK'],
        sales: [100, 200]
    ).types(String, Integer).build()

    m.createIndex('country')
    assertEquals([0], m.lookupIndices('USA'))

    // Mutate — index should auto-rebuild on next lookup
    m.addRow(['USA', 500])
    assertEquals([0, 2], m.lookupIndices('USA'))
  }

  @Test
  void testIndexDirtyAfterRemoveRows() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('country')
    assertEquals(2, m.lookup('USA').rowCount())

    m.removeRows(0)
    assertEquals(1, m.lookup('USA').rowCount())
    assertEquals([300], m.lookup('USA')['sales'] as List)
  }

  @Test
  void testIndexDirtyAfterOrderBy() {
    def m = Matrix.builder().data(
        country: ['UK', 'USA', 'UK'],
        sales: [200, 100, 300]
    ).types(String, Integer).build()

    m.createIndex('country')
    m.orderBy('sales')
    // After sorting, index should rebuild and still find correct rows
    assertEquals(2, m.lookup('UK').rowCount())
    assertEquals([200, 300], m.lookup('UK')['sales'] as List)
  }

  @Test
  void testClonePreservesIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK'],
        sales: [100, 200]
    ).types(String, Integer).build()

    m.createIndex('country')
    Matrix copy = m.clone()

    assertTrue(copy.hasIndex())
    assertEquals(['country'], copy.indexedColumns())
    assertEquals(1, copy.lookup('USA').rowCount())
  }

  @Test
  void testClonePreservesRowCountForZeroColumnMatrix() {
    Matrix matrix = Matrix.builder()
        .rows([[], []])
        .build()

    Matrix copy = matrix.clone()

    assertEquals(2, matrix.rowCount())
    assertEquals(2, copy.rowCount())
    assertEquals(0, copy.columnCount())
  }

  @Test
  void testSubsetPreservesIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('country')
    Matrix sub = m.subset { it['sales'] as int > 100 }

    assertTrue(sub.hasIndex())
    assertEquals(1, sub.lookup('USA').rowCount())
    assertEquals(1, sub.lookup('UK').rowCount())
  }

  @Test
  void testSubsetOverloadsPreserveIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA', 'UK'],
        sales: [100, 200, 300, 400]
    ).types(String, Integer).build()

    m.createIndex('country')

    // subset(IntRange)
    Matrix sub1 = m.subset(0..2)
    assertTrue(sub1.hasIndex())
    assertEquals(['country'], sub1.indexedColumns())

    // subset(List<Integer>)
    Matrix sub2 = m.subset([0, 1, 3])
    assertTrue(sub2.hasIndex())
    assertEquals(['country'], sub2.indexedColumns())

    // subset(Integer...)
    Matrix sub3 = m.subset(1, 2)
    assertTrue(sub3.hasIndex())
    assertEquals(['country'], sub3.indexedColumns())
  }

  @Test
  void testDropIndexedColumnClearsIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK'],
        quarter: ['Q1', 'Q2'],
        sales: [100, 200]
    ).types(String, String, Integer).build()

    m.createIndex('country', 'quarter')
    assertTrue(m.hasIndex())

    m.drop('country')
    assertFalse(m.hasIndex())
  }

  @Test
  void testDropInvalidColumnIndexPreservesIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('country')

    assertThrows(IndexOutOfBoundsException) {
      m.drop([2])
    }

    assertTrue(m.hasIndex())
    assertEquals(['country'], m.indexedColumns())
    assertEquals([0, 2], m.lookupIndices('USA'))
  }

  @Test
  void testDropDuplicateColumnIndicesThrowsWithoutMutation() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        quarter: ['Q1', 'Q2', 'Q3'],
        sales: [100, 200, 300]
    ).types(String, String, Integer).build()

    m.createIndex('country')

    assertThrows(IllegalArgumentException) {
      m.drop([1, 1])
    }

    assertTrue(m.hasIndex())
    assertEquals(['country'], m.indexedColumns())
    assertEquals(['country', 'quarter', 'sales'], m.columnNames())
    assertEquals([0, 2], m.lookupIndices('USA'))
  }

  @Test
  void testSelectColumnsPreservesIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK'],
        quarter: ['Q1', 'Q2'],
        sales: [100, 200]
    ).types(String, String, Integer).build()

    m.createIndex('country')

    // Select includes indexed column — index preserved
    Matrix sel = m.select('country', 'sales')
    assertTrue(sel.hasIndex())
    assertEquals(1, sel.lookup('USA').rowCount())

    // Select excludes indexed column — index dropped
    Matrix sel2 = m.select('quarter', 'sales')
    assertFalse(sel2.hasIndex())
  }

  @Test
  void testIndexCsvRoundTrip() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK'],
        sales: [100, 200]
    ).types(String, Integer).build()
    m.createIndex('country')

    String csv = m.toCsvString(includeTypes: true)
    assertTrue(csv.contains('#index: country'))

    // Round-trip: parse CSV back and verify index is restored
    Matrix restored = Matrix.builder().csvString(csv).build()
    assertTrue(restored.hasIndex())
    assertEquals(['country'], restored.indexedColumns())
    assertEquals(1, restored.lookup('USA').rowCount())
    assertEquals(1, restored.lookup('UK').rowCount())
  }

  @Test
  void testMatrixGroupBy() {
    def m = Matrix.builder().data(
        country: ['USA', 'USA', 'UK', 'UK'],
        sales: [100, 200, 150, 250]
    ).types(String, Integer).build()

    def grouped = m.groupBy('country')
    assertEquals(2, grouped.groupCount())
    assertEquals(2, grouped.get('USA').rowCount())
    assertEquals(2, grouped.get('UK').rowCount())
  }

  @Test
  void testLookupPreservesIndexOnResult() {
    def m = Matrix.builder().data(
        country: ['USA', 'USA', 'UK'],
        quarter: ['Q1', 'Q2', 'Q1'],
        sales: [100, 200, 150]
    ).types(String, String, Integer).build()

    m.createIndex('country', 'quarter')
    Matrix usa = m.lookup('USA')
    assertTrue(usa.hasIndex())
    assertEquals(['country', 'quarter'], usa.indexedColumns())
  }

  @Test
  void testRenameIndexedColumnPreservesIndexConfiguration() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('country')
    m.rename('country', 'nation')

    assertTrue(m.hasIndex())
    assertEquals(['nation'], m.indexedColumns())
    assertEquals([0, 2], m.lookupIndices('USA'))
    assertEquals(1, m.lookup('UK').rowCount())
  }

  @Test
  void testSubsetByColumnNamePreservesIndex() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        sales: [100, 200, 300]
    ).types(String, Integer).build()

    m.createIndex('country')
    Matrix subset = m.subset('country', { it == 'USA' })

    assertTrue(subset.hasIndex())
    assertEquals(['country'], subset.indexedColumns())
    assertEquals([0, 1], subset.lookupIndices('USA'))
  }

  @Test
  void testCreateIndexDefensivelyCopiesVarargsArray() {
    def m = Matrix.builder().data(
        country: ['USA', 'UK', 'USA'],
        quarter: ['Q1', 'Q2', 'Q3'],
        sales: [100, 200, 300]
    ).types(String, String, Integer).build()

    String[] indexColumns = ['country'] as String[]
    m.createIndex(indexColumns)
    indexColumns[0] = 'sales'

    assertEquals(['country'], m.indexedColumns())
    assertEquals([0, 2], m.lookupIndices('USA'))
  }

  @Test
  void testDropBlankRowsAndColumnsPreserveLiteralNullStringValues() {
    Matrix rows = Matrix.builder().data(
        label: ['null', '   ', null],
        amount: [null, null, null]
    ).types(String, Integer).build()

    Matrix rowsResult = rows.clone().removeEmptyRows()
    assertEquals(1, rowsResult.rowCount())
    assertEquals('null', rowsResult[0, 'label'])

    Matrix columns = Matrix.builder().data(
        keep: ['null', null],
        blank: [' ', null]
    ).types(String, String).build()

    Matrix columnsResult = columns.clone().dropEmptyColumns()
    assertEquals(['keep'], columnsResult.columnNames())
    assertIterableEquals(['null', null], columnsResult.keep)
  }

  @Test
  void testPipeBasic() {
    def m = Matrix.builder().data(
        a: [1, 2, 3],
        b: [4, 5, 6]
    ).types(Integer, Integer).build()

    def result = m.pipe { it.select('a') }
    assertEquals(['a'], result.columnNames())
    assertEquals(3, result.rowCount())
  }

  @Test
  void testPipeChained() {
    def m = Matrix.builder().data(
        a: [3, 1, 2],
        b: [6, 4, 5]
    ).types(Integer, Integer).build()

    def result = m.pipe { it.select('a') }
                  .pipe { it.orderBy('a') }
    assertEquals(['a'], result.columnNames())
    assertEquals([1, 2, 3], result.column('a') as List)
  }

  @Test
  void testOrOperatorBasic() {
    def m = Matrix.builder().data(
        a: [3, 1, 2],
        b: [6, 4, 5]
    ).types(Integer, Integer).build()

    def result = m | { it.orderBy('a') }
    assertEquals([1, 2, 3], result.column('a') as List)
  }

  @Test
  void testOrOperatorChained() {
    def m = Matrix.builder().data(
        a: [3, 1, 2],
        b: [6, 4, 5]
    ).types(Integer, Integer).build()

    def result = m | { it.select('a') } | { it.orderBy('a') }
    assertEquals(['a'], result.columnNames())
    assertEquals([1, 2, 3], result.column('a') as List)
  }

  @Test
  void testPipeMixedFilterAndMutate() {
    def m = Matrix.builder().data(
        a: [1, 2, 3],
        b: [10, 20, 30]
    ).types(Integer, Integer).build()

    def result = m | { it.subset('a', { it > 1 }) } | { it.apply('b') { it * 2 } }
    assertEquals(2, result.rowCount())
    assertEquals([40, 60], result.column('b') as List)
  }

  @Test
  void testPipeReturnsNonMatrix() {
    def m = Matrix.builder().data(
        a: [1, 2, 3]
    ).types(Integer).build()

    def result = m.pipe { it.rowCount() }
    assertEquals(3, result)
    assertTrue(result instanceof Integer)
  }

  @Test
  void testTop() {
    def m = Matrix.builder()
        .data(a: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10])
        .types(Integer)
        .build()

    // default 5
    def top = m.top()
    assertEquals(5, top.rowCount())
    assertEquals([1, 2, 3, 4, 5], top['a'] as List)

    // custom count
    top = m.top(3)
    assertEquals(3, top.rowCount())
    assertEquals([1, 2, 3], top['a'] as List)

    // fractional values are truncated
    top = m.top(2.7)
    assertEquals(2, top.rowCount())
    assertEquals([1, 2], top['a'] as List)

    // sub-unit fractional values truncate to zero
    top = m.top(0.9)
    assertEquals(0, top.rowCount())

    // exceeds row count — returns all
    top = m.top(20)
    assertEquals(10, top.rowCount())

    // zero returns empty
    top = m.top(0)
    assertEquals(0, top.rowCount())

    // negative throws
    assertThrows(IllegalArgumentException) { m.top(-1) }

    // null throws
    assertThrows(IllegalArgumentException) { m.top(null) }

    // n > 0 on empty matrix returns empty (clampedCount clamps to 0 rows)
    def emptyM = Matrix.builder().data(a: []).types(Integer).build()
    assertEquals(0, emptyM.top(3).rowCount())

    // n just above Long.MAX_VALUE wraps to Long.MIN_VALUE as long, which must clamp to row count
    def justAboveLongMax = new BigDecimal("9223372036854775808") // Long.MAX_VALUE + 1
    assertEquals(10, m.top(justAboveLongMax).rowCount())
  }

  @Test
  void testTopZeroPreservesMatrixNameAndIndex() {
    def m = Matrix.builder('sample')
        .data(id: [1, 2, 3], value: ['a', 'b', 'c'])
        .types(Integer, String)
        .build()
        .createIndex('id')

    def top = m.top(0)
    assertEquals('sample', top.matrixName)
    assertEquals([Integer, String], top.types())
    assertEquals(['id'], top.indexedColumns())
    assertTrue(top.hasIndex())
    assertEquals(0, top.lookup(1).rowCount())

    def nonEmptyTop = m.top(2)
    assertEquals('sample', nonEmptyTop.matrixName)
    assertEquals([Integer, String], nonEmptyTop.types())
    assertEquals(['id'], nonEmptyTop.indexedColumns())
    assertTrue(nonEmptyTop.hasIndex())
    assertEquals([1, 2], nonEmptyTop['id'] as List)
    assertEquals(['a'], nonEmptyTop.lookup(1)['value'] as List)
  }

  @Test
  void testBottom() {
    def m = Matrix.builder()
        .data(a: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10])
        .types(Integer)
        .build()

    // default 5
    def bottom = m.bottom()
    assertEquals(5, bottom.rowCount())
    assertEquals([6, 7, 8, 9, 10], bottom['a'] as List)

    // custom count
    bottom = m.bottom(3)
    assertEquals(3, bottom.rowCount())
    assertEquals([8, 9, 10], bottom['a'] as List)

    // fractional values are truncated
    bottom = m.bottom(1.1)
    assertEquals(1, bottom.rowCount())
    assertEquals([10], bottom['a'] as List)

    // sub-unit fractional values truncate to zero
    bottom = m.bottom(0.5)
    assertEquals(0, bottom.rowCount())

    // exceeds row count — returns all
    bottom = m.bottom(20)
    assertEquals(10, bottom.rowCount())

    // zero returns empty
    bottom = m.bottom(0)
    assertEquals(0, bottom.rowCount())

    // negative throws
    assertThrows(IllegalArgumentException) { m.bottom(-1) }

    // null throws
    assertThrows(IllegalArgumentException) { m.bottom(null) }

    // n > 0 on empty matrix returns empty (clampedCount clamps to 0 rows)
    def emptyM = Matrix.builder().data(a: []).types(Integer).build()
    assertEquals(0, emptyM.bottom(3).rowCount())
  }

  @Test
  void testBottomZeroPreservesMatrixNameAndIndex() {
    def m = Matrix.builder('sample')
        .data(id: [1, 2, 3], value: ['a', 'b', 'c'])
        .types(Integer, String)
        .build()
        .createIndex('id')

    def bottom = m.bottom(0)
    assertEquals('sample', bottom.matrixName)
    assertEquals([Integer, String], bottom.types())
    assertEquals(['id'], bottom.indexedColumns())
    assertTrue(bottom.hasIndex())
    assertEquals(0, bottom.lookup(1).rowCount())

    def nonEmptyBottom = m.bottom(2)
    assertEquals('sample', nonEmptyBottom.matrixName)
    assertEquals([Integer, String], nonEmptyBottom.types())
    assertEquals(['id'], nonEmptyBottom.indexedColumns())
    assertTrue(nonEmptyBottom.hasIndex())
    assertEquals([2, 3], nonEmptyBottom['id'] as List)
    assertEquals(['c'], nonEmptyBottom.lookup(3)['value'] as List)
  }

  @Test
  void testHeadStillReturnsString() {
    def m = Matrix.builder()
        .data(a: [1, 2, 3])
        .types(Integer)
        .build()
    def result = m.head(2)
    assertTrue(result instanceof String)
  }

  @Test
  void testTailStillReturnsString() {
    def m = Matrix.builder()
        .data(a: [1, 2, 3])
        .types(Integer)
        .build()
    def result = m.tail(2)
    assertTrue(result instanceof String)
  }

  @Test
  void testInfo() {
    def m = Matrix.builder('people')
        .data(
            name: ['Alice', 'Bob', null, 'Alice'],
            age: [30, null, 25, 30],
            score: [95.0, 87.5, null, 95.0],
            allNull: [null, null, null, null],
            code: ['a', 'b', 'c', 'd']
        )
        .types([String, Integer, BigDecimal, String, String])
        .build()

    def info = m.info()
    assertEquals('people.info', info.matrixName)
    assertEquals(5, info.rowCount())
    assertEquals(['name', 'age', 'score', 'allNull', 'code'], info['column'] as List)
    assertEquals(['String', 'Integer', 'BigDecimal', 'String', 'String'], info['type'] as List)
    assertEquals([3, 3, 3, 0, 4], info['nonNullCount'] as List)
    assertEquals([1, 1, 1, 4, 0], info['nullCount'] as List)
    assertEquals([2, 2, 2, 0, 4], info['unique'] as List)
  }

  @Test
  void testSampleInt() {
    def m = Matrix.builder('sample')
        .data(a: (1..20) as List)
        .types(Integer)
        .build()

    def sampled = m.sample(5, new Random(42))
    assertEquals('sample', sampled.matrixName)
    assertEquals([Integer], sampled.types())
    assertEquals(5, sampled.rowCount())
    // all sampled values should exist in the original
    sampled['a'].each { assert it in (1..20) }
    // no duplicates (without replacement)
    assertEquals(5, (sampled['a'] as Set).size())
    // same seed produces identical results (no global-state mutation in the shuffle)
    assertEquals(m.sample(5, new Random(99))['a'], m.sample(5, new Random(99))['a'])
  }

  @Test
  void testSampleFraction() {
    def m = Matrix.builder('sample')
        .data(a: (1..20) as List)
        .types(Integer)
        .build()

    def sampled = m.sampleFraction(0.25, new Random(42))
    assertEquals('sample', sampled.matrixName)
    assertEquals([Integer], sampled.types())
    assertEquals(5, sampled.rowCount()) // 0.25 * 20 = 5.0 → 5 rows
    sampled['a'].each { assert it in (1..20) }
    assertEquals(5, (sampled['a'] as Set).size())

    def m10 = Matrix.builder()
        .data(a: (1..10) as List)
        .types(Integer)
        .build()
    def sampled10 = m10.sampleFraction(0.3, new Random(42))
    assertEquals(3, sampled10.rowCount())

    def sampledMinimum = m10.sampleFraction(0.01, new Random(42))
    assertEquals(1, sampledMinimum.rowCount())

    def sampledAll = m10.sampleFraction(1.0, new Random(42))
    assertEquals(10, sampledAll.rowCount())
  }

  @Test
  void testInfoDefaultName() {
    def m = Matrix.builder()
        .data(a: [1, 2, 3])
        .types(Integer)
        .build()

    assertEquals('info', m.info().matrixName)
  }

  @Test
  void testInfoOnEmptyMatrix() {
    def m = Matrix.builder()
        .data(a: [], b: [])
        .types(Integer, String)
        .build()

    def info = m.info()
    assertEquals(2, info.rowCount())
    assertEquals(['a', 'b'], info['column'] as List)
    assertEquals([0, 0], info['nonNullCount'] as List)
    assertEquals([0, 0], info['nullCount'] as List)
    assertEquals([0, 0], info['unique'] as List)
  }

  @Test
  void testInfoUsesObjectForNullColumnType() {
    def m = Matrix.builder('untyped')
        .data(a: [1, 2, 3])
        .types([null])
        .build()

    def info = m.info()
    assertEquals(['Object'], info['type'] as List)
  }

  @Test
  void testSampleValidation() {
    def m = Matrix.builder()
        .data(a: [1, 2, 3])
        .types(Integer)
        .build()

    assertThrows(IllegalArgumentException) { m.sample(0) }
    assertThrows(IllegalArgumentException) { m.sample(-1) }
    assertThrows(IllegalArgumentException) { m.sample(4) }
    assertThrows(IllegalArgumentException) { m.sample(0.0) }
    assertThrows(IllegalArgumentException) { m.sample(4L) }
    def fracZeroEx = assertThrows(IllegalArgumentException) { m.sampleFraction(0.0) }
    assertTrue(fracZeroEx.message.contains('positive'), "Expected 'positive' in: ${fracZeroEx.message}")
    def fracOverEx = assertThrows(IllegalArgumentException) { m.sampleFraction(1.1) }
    assertTrue(fracOverEx.message.contains('exceed') || fracOverEx.message.contains('1.0'), "Expected 'exceed' or '1.0' in: ${fracOverEx.message}")
    // int boundary: n == rowCount() is valid
    assertEquals(3, m.sample(3, new Random(42)).rowCount())
    // non-int numeric values use row-count semantics
    assertEquals(1, m.sample(1.0, new Random(42)).rowCount())
    assertEquals(1, m.sample(1L, new Random(42)).rowCount())
    // Integer dispatches to sample(int) via unboxing preference — samples 1 row, not all rows
    assertEquals(1, m.sample(1 as Integer, new Random(42)).rowCount())
    // Number variables keep row-count semantics
    Number nAsNumber = 1L
    assertEquals(1, m.sample(nAsNumber, new Random(42)).rowCount())

    // sub-unit fractions truncate to 0 and must report the original value, not 0
    def truncEx = assertThrows(IllegalArgumentException) { m.sample(0.5) }
    assertTrue(truncEx.message.contains('0.5'), "Expected '0.5' in: ${truncEx.message}")
    def truncEx2 = assertThrows(IllegalArgumentException) { m.sample(0.9) }
    assertTrue(truncEx2.message.contains('0.9'), "Expected '0.9' in: ${truncEx2.message}")

    // 3.5 on a 3-row matrix must truncate to 3 and succeed (consistent with top()/bottom())
    assertEquals(3, m.sample(3.5, new Random(42)).rowCount())

    // NaN and Infinity must throw IllegalArgumentException, not NumberFormatException
    def nanEx = assertThrows(IllegalArgumentException) { m.sample(Double.NaN) }
    assertTrue(nanEx.message.toLowerCase().contains('finite') || nanEx.message.contains('NaN'),
        "Expected 'finite' or 'NaN' in: ${nanEx.message}")
    assertThrows(IllegalArgumentException) { m.sample(Double.POSITIVE_INFINITY) }

    // BigDecimal values that wrap via intValue() to a valid-looking positive int must still throw
    // 2^32 + 2 == 4294967298, intValue() wraps to 2, which is <= rows (3) — must throw, not sample 2 rows
    assertThrows(IllegalArgumentException) { m.sample(new BigDecimal("4294967298")) }

    // empty matrix throws consistent message for both overloads
    def empty = Matrix.builder().data(a: []).types(Integer).build()
    def emptyIntEx = assertThrows(IllegalArgumentException) { empty.sample(1) }
    assertTrue(emptyIntEx.message.contains('Cannot sample from an empty matrix'))
    def emptyFracEx = assertThrows(IllegalArgumentException) { empty.sampleFraction(0.5) }
    assertTrue(emptyFracEx.message.contains('Cannot sample from an empty matrix'))
  }

  @Test
  void testSamplePreservesColumnAlignment() {
    def m = Matrix.builder()
        .data(id: [1, 2, 3, 4, 5], name: ['a', 'b', 'c', 'd', 'e'], score: [10, 20, 30, 40, 50])
        .types(Integer, String, Integer)
        .build()

    def sampled = m.sample(3, new Random(42))
    assertEquals(3, sampled.rowCount())
    assertEquals(3, sampled.columnCount())
    // verify row alignment: score == id * 10 for every sampled row
    sampled.each { row ->
      assertEquals(row['id'] * 10, row['score'])
    }

    def fracSampled = m.sampleFraction(0.4, new Random(42))
    assertEquals(2, fracSampled.rowCount())
    fracSampled.each { row ->
      assertEquals(row['id'] * 10, row['score'])
    }
  }

  @Test
  void testMergeInstanceMethod() {
    Matrix x = Matrix.builder('left').data(
        id: [1, 2, 3],
        name: ['Alice', 'Bob', 'Carol']
    ).types(int, String).build()

    Matrix y = Matrix.builder('right').data(
        id: [2, 3, 4],
        salary: [100, 200, 300]
    ).types(int, int).build()

    Matrix inner = x.merge(y, 'id')
    assertEquals(2, inner.rowCount())
    assertIterableEquals(['id', 'name', 'salary'], inner.columnNames())
    assertEquals('Bob', inner[0, 'name'])
    assertEquals(100, inner[0, 'salary'])

    Matrix left = x.merge(y, 'id', JoinType.LEFT)
    assertEquals(3, left.rowCount())
    assertEquals('Alice', left[0, 'name'])
    assertNull(left[0, 'salary'])
  }

  @Test
  void testMergeInstanceMethodWithMap() {
    Matrix x = Matrix.builder().data(
        emp_id: [1, 2],
        name: ['Alice', 'Bob']
    ).types(int, String).build()

    Matrix y = Matrix.builder().data(
        person_id: [1, 2],
        dept: ['HR', 'Eng']
    ).types(int, String).build()

    Matrix result = x.merge(y, [x: 'emp_id', y: 'person_id'])
    assertEquals(2, result.rowCount())
    assertIterableEquals(['emp_id', 'name', 'dept'], result.columnNames())
  }

  @Test
  void testCrossJoinInstanceMethod() {
    Matrix x = Matrix.builder().data(color: ['red', 'blue']).types(String).build()
    Matrix y = Matrix.builder().data(size: ['S', 'M']).types(String).build()

    Matrix result = x.crossJoin(y)
    assertEquals(4, result.rowCount())
    assertIterableEquals(['color', 'size'], result.columnNames())
  }

  @Test
  void testConstructorPadsEmptyColumnsWithoutMutatingInput() {
    List<List> columns = []
    Matrix matrix = new Matrix('empty', ['a', 'b', 'c', 'd', 'e'], columns, [String] * 5)

    assertEquals(5, matrix.columnCount())
    assertEquals(['a', 'b', 'c', 'd', 'e'], matrix.columnNames())
    assertTrue(columns.isEmpty())

    Matrix rowsMatrix = Matrix.builder()
        .columnNames(['a', 'b', 'c', 'd', 'e'])
        .rows([])
        .types([String] * 5)
        .build()
    assertEquals(5, rowsMatrix.columnCount())
  }

  @Test
  void testConvertStringColumnToBoolean() {
    Matrix matrix = Matrix.builder().data(flag: ['false', 'no', 'yes', '0']).types(String).build()

    matrix.convert('flag', Boolean)

    assertEquals([false, false, true, false], matrix.column('flag'))
    assertEquals(Boolean, matrix.type('flag'))
  }

  @Test
  void testDescendingOrderByPreservesTieOrder() {
    Matrix single = Matrix.builder().data(k: [1, 1, 2], id: ['A', 'B', 'C']).build()
    Matrix mapped = single.clone()

    single.orderBy('k', true)
    mapped.orderBy(['k': Matrix.DESC] as LinkedHashMap<String, Boolean>)

    assertEquals(['C', 'A', 'B'], single.column('id'))
    assertEquals(mapped.rows(), single.rows())
  }

  @Test
  void testCriteriaApplyRejectsInvalidColumnIndices() {
    Matrix matrix = Matrix.builder().data(a: [1], b: [2]).build()

    assertThrows(IndexOutOfBoundsException) { matrix.apply(-1, { true }) { it } }
    assertThrows(IndexOutOfBoundsException) { matrix.apply(2, { true }) { it } }
  }

  @Test
  void testHtmlEscapesAttributeValues() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    String html = matrix.toHtml([id: 'x" onload="alert(1)'])

    assertTrue(html.startsWith('<table id="x&quot; onload=&quot;alert(1)">'))
    assertFalse(html.contains(' id="x" onload='))
  }

  @Test
  void testHtmlRejectsUnsafeAlignment() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    IllegalArgumentException error = assertThrows(IllegalArgumentException) {
      matrix.toHtml([align: "a: right' onmouseover='alert(1)"])
    }

    assertTrue(error.message.startsWith('Invalid HTML alignment:'))
  }

  @Test
  void testHtmlRejectsMalformedAlignment() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    IllegalArgumentException error = assertThrows(IllegalArgumentException) {
      matrix.toHtml([align: 'a right'])
    }

    assertEquals('Invalid HTML alignment entry: a right', error.message)
  }

  @Test
  void testMarkdownEscapesPipes() {
    Matrix matrix = Matrix.builder().data(['a|b': ['x|y', 'x\\|y']]).types(String).build()

    String markdown = matrix.toMarkdown()

    assertTrue(markdown.contains('| a\\|b |'))
    assertTrue(markdown.contains('| x\\|y |'))
    assertEquals('| x\\\\\\|y |', markdown.readLines()[3])
  }

  @Test
  void testMarkdownEscapesAttributeValuesAndRejectsInvalidNames() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    String markdown = matrix.toMarkdown([id: 'v"><b>'])

    assertTrue(markdown.endsWith('{id="v&quot;&gt;&lt;b&gt;" }\n'))
    assertThrows(IllegalArgumentException) {
      matrix.toMarkdown([('id"><script>x</script>'): 'value'])
    }
  }

  @Test
  void testHtmlAndMarkdownRejectEventHandlerAttributes() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    assertThrows(IllegalArgumentException) { matrix.toHtml([onmouseover: 'alert(1)']) }
    assertThrows(IllegalArgumentException) { matrix.toHtml([onClick: 'alert(1)']) }
    assertThrows(IllegalArgumentException) { matrix.toHtml([onfocusin: 'alert(1)']) }
    assertThrows(IllegalArgumentException) { matrix.toHtml([onmousewheel: 'alert(1)']) }
    assertThrows(IllegalArgumentException) { matrix.toMarkdown([onmouseover: 'alert(1)']) }
    assertThrows(IllegalArgumentException) { matrix.toMarkdown([onClick: 'alert(1)']) }
    assertThrows(IllegalArgumentException) { matrix.toMarkdown([onfocusin: 'alert(1)']) }
    assertThrows(IllegalArgumentException) { matrix.toMarkdown([onmousewheel: 'alert(1)']) }

    Map<String, String> ordinaryAttributes = [once: '1', only: '2', online: '3', 'data-x': '4']
    assertTrue(matrix.toHtml(ordinaryAttributes).startsWith('<table once="1" only="2" online="3" data-x="4">'))
    assertTrue(matrix.toMarkdown(ordinaryAttributes).endsWith('{once="1" only="2" online="3" data-x="4" }\n'))
  }

  @Test
  void testEmptyTransposeAndAnonymousHeaders() {
    assertEquals([], Matrix.anonymousHeader(0))
    assertEquals([], Matrix.anonymousHeader(-1))

    Matrix matrix = Matrix.builder().columnNames(['a', 'b']).rows([]).types(String, String).build()
    Matrix transposed = matrix.transpose()

    assertEquals(0, transposed.columnCount())
    assertEquals(0, transposed.rowCount())
  }

  @Test
  void testUnknownPropertyThrows() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    assertThrows(MissingPropertyException) { matrix.rowCont }
  }

  @Test
  void testMetaClassPropertyAccess() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    assertNotNull(matrix.metaClass)
    assertTrue(matrix.properties instanceof Map)
    assertThrows(MissingPropertyException) { matrix.zzz }
  }

  @Test
  void testOrderByNullDirectionSortsAscending() {
    Matrix matrix = Matrix.builder().data(a: [3, 1, 2]).build()

    matrix.orderBy('a', null)
    assertEquals([1, 2, 3], matrix.column('a'))

    Matrix mapped = Matrix.builder().data(a: [3, 1, 2]).build()
    mapped.orderBy(['a': null] as LinkedHashMap<String, Boolean>)
    assertEquals([1, 2, 3], mapped.column('a'))
  }

  @Test
  void testHtmlRejectsInvalidAttributeNames() {
    Matrix matrix = Matrix.builder().data(a: [1]).build()

    assertThrows(IllegalArgumentException) {
      matrix.toHtml(['x" onload="alert(1)': 'v'], matrix.rows(), false)
    }
  }

  @Test
  void testMarkdownEscapesNewlines() {
    Matrix matrix = Matrix.builder().data(a: ['line1\nline2', 'crlf\r\nend'], b: ['ok', 'ok']).types(String, String).build()

    String markdown = matrix.toMarkdown()

    assertTrue(markdown.contains('| line1<br>line2 |'))
    assertTrue(markdown.contains('| crlf<br>end |'))
  }
}
