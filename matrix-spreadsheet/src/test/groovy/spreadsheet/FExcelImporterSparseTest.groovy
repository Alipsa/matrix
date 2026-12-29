package spreadsheet

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetImporter
import se.alipsa.matrix.spreadsheet.SpreadsheetReader

class FExcelImporterSparseTest {

  @Test
  void boundedReadTerminatesBeforeUnselectedLaterRows() {
    File source = XlsxTestUtil.createXlsx { ws ->
      ws.with {
        value(0, 0, 'a')
        value(1, 0, 1)
        value(2, 0, 2)
      }
    }
    // inject malformed XML at row 4: any full-sheet parse must fail on it
    String sheetXml = OdsTestUtil.readEntry(source, 'xl/worksheets/sheet1.xml')
    String broken = sheetXml.replace('</sheetData>',
        '<row r="4"><c r="A4" t="inlineStr"><is><t>oops</c></row></sheetData>')
    assertTrue(broken != sheetXml)
    File file = XlsxTestUtil.rewriteEntries(source, ['xl/worksheets/sheet1.xml': broken])

    // bounded import of rows 1..2 must not parse the broken row
    Matrix bounded = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 2, 1, 1, true)
    assertEquals(['a'], bounded.columnNames())
    assertEquals(['1'], bounded.row(0)*.toPlainString())

    // sanity: importing the broken row still fails, proving the fixture is genuinely invalid
    assertThrows(Exception) {
      SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 4, 1, 1, true)
    }
  }

  @Test
  void boundedReadPreservesInteriorGapsAndClosesTheStream() {
    File file = XlsxTestUtil.createXlsx { ws ->
      ws.with {
        value(0, 0, 'a')
        value(1, 0, 1)
        value(3, 0, 4)
        value(4, 0, 5)
      }
    }
    CloseTrackingInputStream input = new CloseTrackingInputStream(file)
    Matrix matrix = se.alipsa.matrix.spreadsheet.fastexcel.FExcelImporter.create()
        .importSpreadsheet(input, 'Sheet1', 2, 4, 1, 1, false)
    assertEquals(['1', null, '4'], matrix.column('c1').collect { it == null ? null : it.toPlainString() })
    assertTrue(input.closed, 'stream must be closed after the bounded import completes')
  }

  @Test
  void boundedReadBeyondExistingDataReturnsEmptySelection() {
    File file = XlsxTestUtil.createXlsx { ws ->
      ws.with {
        value(0, 0, 'a')
        value(1, 0, 1)
      }
    }
    Matrix matrix = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 10, 12, 1, 1, true)
    assertEquals(0, matrix.rowCount())
  }

  /** FileInputStream that records whether it has been closed. */
  private static class CloseTrackingInputStream extends FileInputStream {

    boolean closed = false

    CloseTrackingInputStream(File file) throws FileNotFoundException {
      super(file)
    }

    @Override
    void close() throws IOException {
      closed = true
      super.close()
    }
  }

  @Test
  void blankHeaderCellsAndShortHeadersGetGeneratedNames() {
    File gapped = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'a'); ws.value(0, 2, 'c')
      ws.value(1, 0, 1); ws.value(1, 1, 2); ws.value(1, 2, 3)
    }
    Matrix gappedMatrix = SpreadsheetImporter.importSpreadsheet(gapped.absolutePath, 1, 1, 2, 1, 3, true)
    assertEquals(['a', 'c2', 'c'], gappedMatrix.columnNames())
    def actualRow = gappedMatrix.row(0) as List
    assertTrue(actualRow.every { it == null || it instanceof BigDecimal })
    assertEquals([1, 2, 3]*.toBigDecimal(), actualRow*.toBigDecimal())

    File shortHeader = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'a')
      ws.value(1, 0, 1); ws.value(1, 1, 2); ws.value(1, 2, 3)
    }
    Matrix shortMatrix = SpreadsheetImporter.importSpreadsheet(shortHeader.absolutePath, 1, 1, 2, 1, 3, true)
    assertEquals(['a', 'c2', 'c3'], shortMatrix.columnNames())
  }

  @Test
  void generatedColumnNamesDoNotCollideWithHeaders() {
    File file = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'a'); ws.value(0, 2, 'c2')
      ws.value(1, 0, 1); ws.value(1, 1, 2); ws.value(1, 2, 3)
    }
    Matrix matrix = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 2, 1, 3, true)
    // the real 'c2' header keeps its name; the generated name for the blank skips past it
    assertEquals(['a', 'c3', 'c2'], matrix.columnNames())
  }

  @Test
  void duplicateHeaderSuffixesDoNotRenameRealHeaders() {
    File file = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'x'); ws.value(0, 1, 'x'); ws.value(0, 2, 'x1')
      ws.with {
        value(1, 0, 1)
        value(1, 1, 2)
        value(1, 2, 3)
      }
    }
    Matrix matrix = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 2, 1, 3, true)
    // the duplicate gets x2 because the real x1 header must keep its name
    assertEquals(['x', 'x2', 'x1'], matrix.columnNames())
    assertEquals([1, 2, 3]*.toBigDecimal(), matrix.row(0)*.toBigDecimal())
  }

  @Test
  void sparseRowsUseTheirSheetNumbersAndPreserveInteriorGaps() {
    File file = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'a'); ws.value(1, 0, 1); ws.value(3, 0, 4); ws.value(4, 0, 5)
    }
    SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
      assertEquals(5, reader.findLastRow(1))
      assertEquals(5, reader.findLastRow('Sheet1'))
    }
    Matrix matrix = SpreadsheetImporter.importSpreadsheet(file)
    def columnA = matrix.column('a')
    assertTrue(columnA.every { it == null || it instanceof BigDecimal })
    assertEquals([1, null, 4, 5].collect { it == null ? null : it.toBigDecimal() },
        columnA.collect { it == null ? null : it.toBigDecimal() })
  }

  @Test
  void blankHeaderNamesAreRelativeToTheSelectedRange() {
    File file = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 1, 'b')
      ws.value(1, 1, 1); ws.value(1, 2, 2); ws.value(1, 3, 3)
    }
    Matrix withHeader = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 2, 2, 4, true)
    assertEquals(['b', 'c2', 'c3'], withHeader.columnNames())

    Matrix headerless = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 2, 2, 4, false)
    assertEquals(['c1', 'c2', 'c3'], headerless.columnNames())
  }

  @Test
  void duplicateHeadersAreUniquifiedWithoutHidingValues() {
    File file = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'x'); ws.value(0, 1, 'x'); ws.value(0, 2, 'x1')
      ws.with {
        value(1, 0, 1)
        value(1, 1, 2)
        value(1, 2, 3)
      }
    }
    Matrix matrix = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 2, 1, 3, true)
    // the duplicate gets x2 because the real x1 header must keep its name
    assertEquals(['x', 'x2', 'x1'], matrix.columnNames())
    assertEquals([1, 2, 3]*.toBigDecimal(), matrix.row(0)*.toBigDecimal())
  }

  @Test
  void blankFirstRowIsRetainedWhenItIsNotTheHeader() {    File file = XlsxTestUtil.createXlsx { ws ->
      ws.value(1, 0, 'x'); ws.value(1, 1, 'y')
    }
    Matrix matrix = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 1, 1, 2, 1, 2, false)
    assertEquals(['c1', 'c2'], matrix.columnNames())
    assertEquals([[null, null], ['x', 'y']], matrix.rows())
  }

}
