package spreadsheet

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileDynamic

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.ValueConverter
import se.alipsa.matrix.spreadsheet.fastexcel.FExcelImporter
import se.alipsa.matrix.spreadsheet.fastods.FOdsImporter

import java.math.RoundingMode
import java.time.LocalDate

class FOdsImporterTest {

  @Test
  void testOdsImport() {
    def table = FOdsImporter.create().importSpreadsheet(
        this.getClass().getResource('/Book1.ods'),
        'Sheet1',
        1, 12,
        1, 4,
        true)
    assert ['id', 'foo', 'bar', 'baz'] == table.columnNames()
    table = table.convert(id: Integer, bar: LocalDate, baz: BigDecimal, 'yyyy-MM-dd HH:mm:ss.SSS')
    // println(table.content())
    assertEquals(3, table[2, 0])
    assertEquals(LocalDate.parse('2023-05-06'), table[6, 2])
    assertEquals(17.4, table['baz'][table.rowCount() - 1])
    assertEquals(['id', 'foo', 'bar', 'baz'], table.columnNames())
  }

  @Test
  void testImportSection() {
    def table = FOdsImporter.create().importSpreadsheet(
        this.getClass().getResource('/positions.ods'), 1,
        2, 9,
        'B', 'E',
        false
    )
    // println(table.content())
    assert ['b2', 	'c2', 	'd2', 	'e2'] == table.row(0).toList()
    assert ['b2', 'b3', 'b4', 'b5', 'b6', 'b7', 'b8', 'b9'] == table[0]
  }

  @Test
  void testImportWithColnames() {
    def table = FOdsImporter.create().importSpreadsheet(
        this.getClass().getResource('/Book2.ods'), 2,
        6, 10,
        'AC', 'BH',
        false
    )
    assert 32 == table.columnCount()
    // println(table.content())
    assert ['Component', 'Roof', 'Door', 'Window', 'Side wall'] == table[0]
    assert [1, 2043, 2044, 2045, 2040] == table[1]
  }

  @Test
  void testImportFromStream() {
    try(InputStream is = this.getClass().getResourceAsStream('/Book1.ods')) {
      Matrix table = FOdsImporter.create().importSpreadsheet(
          is, 'Sheet1', 1, 12, 'A', 'D', true
      )
      assert ['id', 'foo', 'bar', 'baz'] == table.columnNames()
      // println(table.content())
      assertEquals(3, table[2, 0, Integer])
      def date = table[6, 2]
      assertEquals(LocalDate.parse('2023-05-06'), date)
      assertEquals(17.4, table['baz'][table.rowCount() - 1])
      assertEquals(['id', 'foo', 'bar', 'baz'], table.columnNames())
    }
  }

  @Test
  void testImportFromStreamOffset() {
    try(InputStream is = this.getClass().getResourceAsStream('/Book2.ods')) {
      Matrix m = FOdsImporter.create().importSpreadsheet(is, 'Sheet1', 3, 11, 2, 6, true)
      m.convert(id: Integer)
      // println m.content()
      assert 8 == m.rowCount()
      assert 5 == m.columnCount()
      assert ['id', 'OB', 'IB', 'deferred_interest_amount', 'percentdiff'] == m.columnNames()
      assert [710381,
              710792,
              712353,
              712472,
              712561,
              712835,
              713523,
              752810] == m['id']
    }
  }

  @Test
  @CompileDynamic
  void testImportMultipleSheets() {
    URL url = this.getClass().getResource('/Book2.ods')
    Map<Object, Matrix> sheets = FOdsImporter.create().importSpreadsheets(url,
     [
         [sheetNumber: 1, startRow: 3, endRow: 11, startCol: 2, endCol: 6, firstRowAsColNames: true],
         [sheetNumber: 2, startRow: 2, endRow: 12, startCol: 'A', endCol: 'D', firstRowAsColNames: false],
         ['key': 'comp', sheetNumber: 2, startRow: 6, endRow: 10, startCol: 'AC', endCol: 'BH', firstRowAsColNames: false],
         ['key': 'comp2', sheetNumber: 2, startRow: 6, endRow: 10, startCol: 'AC', endCol: 'BH', firstRowAsColNames: true]
     ])
    assertEquals(4, sheets.size())
    assert [1, 2, 'comp', 'comp2'] == sheets.keySet() as List
    sheets.each {
      println "$it.key = $it.value"
    }
    Matrix table2 = sheets[2]
    table2.columnNames(['id', 'foo', 'bar', 'baz'])
    assertEquals(3, table2[2, 0, Integer])
    def date = table2[6, 2, LocalDate]
    assertEquals(LocalDate.parse('2023-05-06'), date)
    assertEquals(BigDecimal, table2['baz'][table2.rowCount() - 1].class)
    assertEquals(17.4, table2['baz'][table2.rowCount() - 1].setScale(1, RoundingMode.HALF_UP))
    assertEquals(['id', 'foo', 'bar', 'baz'], table2.columnNames())

    Matrix table1 = sheets[1]
    assertEquals(710381, table1[0, 0, Integer])
    assertEquals(103599.04, table1[1, 1, BigDecimal].setScale(2, RoundingMode.HALF_UP))
    assertEquals(BigDecimal, table1[2, 2].class)
    assertEquals(66952.95, table1[2, 2])
    assertEquals(0.0G, table1[3, 3, BigDecimal].setScale(1, RoundingMode.HALF_UP))
    assertEquals(BigDecimal, table1[6, 'percentdiff'].class)
    assertEquals(-0.00982d, table1[6, 'percentdiff'] as double, 0.00001d)
    assertIterableEquals(['id', 	'OB', 	'IB', 	'deferred_interest_amount', 'percentdiff'], table1.columnNames())

    Matrix comp = sheets.comp.clone()
    // println comp.content()
    assertEquals('Component', comp[0, 0])
    assertEquals(5, comp.rowCount())
    assertEquals(32, comp.columnCount())
    assertEquals(31, comp[0, 31, Integer])

    def headerRow = comp.row(0)
    List<String> names = headerRow.collect {
      if (it == 'Component') {
        String.valueOf(it)
      } else {
        String.valueOf(ValueConverter.asDouble(it).intValue())
      }
    }
    assertEquals(32, names.size())
    comp.columnNames(names)
    comp.removeRows(0)
    comp = comp.convert([String] + [Integer] * 31 as List<Class<?>>)
    assertEquals(2043, comp[0, 1])
    assertEquals(2790, comp[3, 31])

    Matrix comp2 = sheets.comp2
    assertIterableEquals(sheets.comp.typeNames(), comp2.typeNames(), 'column types differ')
    comp2.columnNames(comp2.columnNames().collect {
      if (it == 'Component') {
        String.valueOf(it)
      } else {
        String.valueOf(ValueConverter.asDouble(it).intValue())
      }
    })
    assertIterableEquals(comp.columnNames(), comp2.columnNames(), 'column names differ')
    comp2 = comp2.convert([String] + [Integer] * 31 as List<Class<?>>)
    assertIterableEquals(comp.typeNames(), comp2.typeNames(), 'column types differ after column name setting')
  }

  @Test
  void testFormulas() {
    URL file = this.getClass().getResource('/Book3.ods')
    Matrix m = FOdsImporter.create().importSpreadsheet(file, 1, 2, 8, 'A', 'G', false)
        .convert('c3': LocalDate)
    // println m.content()
    assertEquals(21, m[6, 0, Integer])
    assertEquals(LocalDate.parse('2025-03-20'), m[5, 2])
    assertEquals(m['c4'].subList(0..5).average() as double, m[6, 'c4'] as double, 0.000001d)
    assertEquals('foobar1', m[0, 'c7'])
  }

  @Test
  void testStringValueAttributeThroughFacadeImport() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>h2</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string" office:string-value="stored"/>
          <table:table-cell office:value-type="string"><text:p>plain</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(file.absolutePath, 'Sheet1', 1, 2, 1, 2, true)
    assertEquals('stored', m[0, 0])
    assertEquals('plain', m[0, 1])
  }

  @Test
  void testImportSpreadsheetsClosesTheInputStream() {
    byte[] data = new File(this.getClass().getResource('/Book1.xlsx').toURI()).bytes
    TrackingInputStream input = new TrackingInputStream(new ByteArrayInputStream(data))
    Map<Object, Matrix> sheets = FExcelImporter.create().importSpreadsheets(input,
        [[sheetName: 'Sheet1', startRow: 1, endRow: 12, startCol: 1, endCol: 4, firstRowAsColNames: true]])
    assertEquals(['id', 'foo', 'bar', 'baz'], sheets.Sheet1.columnNames())
    assertTrue(input.closed, 'importSpreadsheets must close the caller stream')

    byte[] odsData = new File(this.getClass().getResource('/Book1.ods').toURI()).bytes
    TrackingInputStream odsInput = new TrackingInputStream(new ByteArrayInputStream(odsData))
    Map<Object, Matrix> odsSheets = FOdsImporter.create().importSpreadsheets(odsInput,
        [[sheetName: 'Sheet1', startRow: 1, endRow: 12, startCol: 1, endCol: 4, firstRowAsColNames: true]])
    assertEquals(['id', 'foo', 'bar', 'baz'], odsSheets.Sheet1.columnNames())
    assertTrue(odsInput.closed, 'importSpreadsheets must close the caller stream')
  }

  /** InputStream that records whether it has been closed. */
  private static class TrackingInputStream extends FilterInputStream {

    boolean closed = false

    TrackingInputStream(InputStream delegate) {
      super(delegate)
    }

    @Override
    void close() throws IOException {
      closed = true
      super.close()
    }
  }

  @Test
  void testInvalidSheetNumberThrows() {
    URL url = this.getClass().getResource('/Book1.ods')

    // Sheet number 0 should throw (via FastOdsException)
    assertThrows(Exception, () -> {
      FOdsImporter.create().importSpreadsheet(url, 0, 1, 12, 'A', 'D', true)
    }, 'Sheet number 0 should throw')

    // Non-existent sheet number should throw
    assertThrows(Exception, () -> {
      FOdsImporter.create().importSpreadsheet(url, 999, 1, 12, 'A', 'D', true)
    }, 'Non-existent sheet number should throw')
  }

  @Test
  void testInvalidSheetNameThrows() {
    URL url = this.getClass().getResource('/Book1.ods')

    // Non-existent sheet name should throw
    assertThrows(Exception, () -> {
      FOdsImporter.create().importSpreadsheet(url, 'NonExistentSheet', 1, 12, 'A', 'D', true)
    }, 'Non-existent sheet name should throw')
  }

}
