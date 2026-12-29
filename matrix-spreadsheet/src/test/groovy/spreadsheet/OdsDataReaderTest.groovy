package spreadsheet

import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.fastods.FOdsImporter
import se.alipsa.matrix.spreadsheet.fastods.FOdsReader
import se.alipsa.matrix.spreadsheet.fastods.Sheet
import se.alipsa.matrix.spreadsheet.fastods.reader.OdsDataReader

import java.time.Duration
import java.time.Instant

class OdsDataReaderTest {

  @Test
  void testDataReader() throws IOException {
    try (InputStream is = this.getClass().getResourceAsStream('/Book2.ods')) {
      List<List<?>> rows = OdsDataReader.create().readOds(is, 'Sheet1', 3, 11, 2, 6)
      /*
      if (rows != null) {
        for (List<?> row : rows) {
          println("$row (${ row.size() })")
        }
      } else {
        println('No data found')
      }*/
      assert rows.size() == 9
      for (List<?> row : rows) {
        assert 5 == row.size()
      }
      assert ['id', 'OB', 'IB', 'deferred_interest_amount', 'percentdiff'] == rows.get(0)
      assert [752810, 18609, ',', 0, '#VALUE!'] == rows[8]
    }
  }
  // 24300    WESTERN                      AV
  @Test
  void testPreserveSpace() throws IOException {
    try (InputStream is = this.getClass().getResourceAsStream('/Book2.ods')) {
      Sheet rows = OdsDataReader.create().readOds(is, 'Sheet3', 1, 1, 1, 1)
      Assertions.assertEquals('24300    WESTERN                      AV', rows [ 0][ 0])
    }
  }

  /** InputStream that returns at most {@code chunk} bytes per read(byte[],int,int) call. */
  private static class TricklingInputStream extends FilterInputStream {

    private final int chunk

    TricklingInputStream(InputStream input, int chunk) {
      super(input)
      this.chunk = chunk
    }

    @Override
    int read(byte[] b, int off, int len) throws IOException {
      super.read(b, off, Math.min(len, chunk))
    }
  }

  @Test
  void testMimetypeCheckSurvivesShortReads() {
    String xml = OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row><table:table-cell office:value-type="float" office:value="7"/></table:table-row>
      </table:table>''')
    File file = OdsTestUtil.createOds(xml)
    try (InputStream is = new TricklingInputStream(new FileInputStream(file), 5)) {
      Sheet sheet = OdsDataReader.create().readOds(is, 'Sheet1', 1, 1, 1, 1)
      Assertions.assertEquals(7G, sheet[0][0])
    }
  }

  private static File odsWithGap(int gapRepeat) {
    OdsTestUtil.createOds(OdsTestUtil.contentXml("""
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated="${gapRepeat}"/>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>d1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>d2</text:p></table:table-cell>
        </table:table-row>
      </table:table>"""))
  }

  @Test
  void testDataAfterThousandAndOneBlankRowsIsRetained() {
    // logical rows: 1 = header, 2..1002 empty (1001 rows), 1003 = d1, 1004 = d2
    File file = odsWithGap(1001)
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, Integer.MAX_VALUE, 1, 1)
    Assertions.assertEquals(1004, sheet.size())
    Assertions.assertNull(sheet[1001][0])
    Assertions.assertEquals('d1', sheet[1002][0])
    Assertions.assertEquals('d2', sheet[1003][0])
  }

  @Test
  void testDataAfterThousandBlankRowsIsRetained() {
    File file = odsWithGap(1000)
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, Integer.MAX_VALUE, 1, 1)
    Assertions.assertEquals(1003, sheet.size())
    Assertions.assertEquals('d1', sheet[1001][0])
    Assertions.assertEquals('d2', sheet[1002][0])
  }

  @Test
  void testRangeOfOnlyTrailingBlankRowsReturnsEmptyLikeXlsx() {
    // range 500..600 lies between data at row 1 and data at row 1003, which is outside
    // the requested range: the blanks are trailing to the last in-range row -> empty
    File file = odsWithGap(1001)
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 500, 600, 1, 1)
    Assertions.assertEquals(0, sheet.size())
  }

  @Test
  void testExplicitRangeSpanningBlankBlockEnd() {
    File file = odsWithGap(1001)
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1002, 1003, 1, 1)
    Assertions.assertEquals(2, sheet.size())
    Assertions.assertNull(sheet[0][0])
    Assertions.assertEquals('d1', sheet[1][0])
  }

  @Test
  void testExplicitRangeOnlyBlankRows() {
    File file = odsWithGap(1001)
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1003, 1004, 1, 1)
    Assertions.assertEquals(2, sheet.size())
    Assertions.assertEquals('d1', sheet[0][0])
    Assertions.assertEquals('d2', sheet[1][0])
  }

  @Test
  void testHugeTrailingBlankBlockIsBoundedAndDropped() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>d1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated="1048576"/>
      </table:table>'''))
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, Integer.MAX_VALUE, 1, 1)
    Assertions.assertEquals(2, sheet.size())
    Assertions.assertEquals('d1', sheet[1][0])
  }

  @Test
  void testGapBetweenPopulatedRowsIsRetained() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated="1500"/>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>b</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, Integer.MAX_VALUE, 1, 1)
    Assertions.assertEquals(1502, sheet.size())
    Assertions.assertEquals('a', sheet[0][0])
    Assertions.assertNull(sheet[750][0])
    Assertions.assertEquals('b', sheet[1501][0])
  }

  @Test
  void testFindLastRowAfterLargeGap() {
    File file = odsWithGap(1001)
    Assertions.assertEquals(1004, new FOdsReader(file).findLastRow('Sheet1'))
  }

  @Test
  void testRepeatedRowsWithEmptyAButPopulatedBCountAsContent() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>h2</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated="2000">
          <table:table-cell/>
          <table:table-cell office:value-type="string"><text:p>b</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Assertions.assertEquals(2001, new FOdsReader(file).findLastRow('Sheet1'))
  }

  @Test
  void testBoundedReadSkipsConversionFailuresInUnselectedLaterRows() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="date" office:date-value="not-a-date"/>
        </table:table-row>
      </table:table>'''))
    // bounded read of rows 1..2 must not extract the invalid date at row 3
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, 2, 1, 1)
    Assertions.assertEquals(2, sheet.size())
    Assertions.assertEquals('h1', sheet[0][0])

    // sanity: reading the invalid row still fails, proving the fixture is genuinely invalid
    Assertions.assertThrows(java.time.format.DateTimeParseException) {
      OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, 3, 1, 1)
    }
  }

  @Test
  void testBoundedReadBeyondExistingDataReturnsEmptySelection() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
        </table:table-row>
      </table:table>'''))
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 10, 12, 1, 1)
    Assertions.assertEquals(0, sheet.size())
  }

  @Test
  void testTrailingBlankRowsAreOmittedRegardlessOfFilePadding() {
    // identical data, but one file carries an explicit trailing blank-row element as
    // LibreOffice writes: bounded results must not depend on that element
    String dataRows = '''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="2"/>
        </table:table-row>
      </table:table>'''
    String padded = '''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="2"/>
        </table:table-row>
        <table:table-row table:number-rows-repeated="7"/>
      </table:table>'''
    [OdsTestUtil.createOds(OdsTestUtil.contentXml(dataRows)),
     OdsTestUtil.createOds(OdsTestUtil.contentXml(padded))].each { File file ->
      Sheet leading = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, 10, 1, 1)
      Assertions.assertEquals(3, leading.size(), 'rows 1..10 must return the 3 data rows only')
      Sheet middle = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 6, 8, 1, 1)
      Assertions.assertEquals(0, middle.size(), 'a range after the data must be empty, not blank rows')
      Sheet unbounded = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, Integer.MAX_VALUE, 1, 1)
      Assertions.assertEquals(3, unbounded.size(), 'trailing padding is omitted from unbounded reads')
    }
  }

  @Test
  void testInteriorBlankRangeIsReturnedEvenWhenOnlyBlankRowsAreRequested() {
    // blank rows between two populated rows that are BOTH inside the range are interior
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated="1000"/>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>last</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 2, 1002, 1, 1)
    Assertions.assertEquals(1001, sheet.size())
    Assertions.assertNull(sheet[0][0])
    Assertions.assertNull(sheet[999][0])
    Assertions.assertEquals('last', sheet[1000][0])
  }

  @Test
  void testRangeWhollyInsideRepeatedBlockSkipsPrecedingRepetitionsArithmetically() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated="5000">
          <table:table-cell/>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>tail</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    // range inside the repeated block but beyond any in-range populated row: trailing -> empty
    Sheet inside = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 100, 102, 1, 1)
    Assertions.assertEquals(0, inside.size())

    // reading the tail after the block positions it correctly
    Sheet tail = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, Integer.MAX_VALUE, 1, 1)
    Assertions.assertEquals(5002, tail.size())
    Assertions.assertEquals('tail', tail[5001][0])
  }

  @Test
  void testBoundedReadMatchesXlsxForTrailingBlanksAndOutOfRangeColumns() {
    // (a) reviewer scenario 1: content outside selected columns (Z12) must not turn
    // trailing blanks into interior nulls in columns A..B
    File odsZ = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated="3">
          <table:table-cell office:value-type="float" office:value="1"/>
        </table:table-row>
        <table:table-row table:number-rows-repeated="7"/>
        <table:table-row>
          <table:table-cell table:number-columns-repeated="25"/>
          <table:table-cell office:value-type="float" office:value="9"/>
        </table:table-row>
      </table:table>'''))
    [10, 12, 1_000_000].each { int endRow ->
      Matrix m = FOdsImporter.create().importSpreadsheet(odsZ.absolutePath, 'Sheet1', 1, endRow, 1, 2, true)
      Assertions.assertEquals(3, m.rowCount(), "ODS rows 1..${endRow} should return the 3 data rows")
    }

    // (b) reviewer scenario 2: header 1, data 2..4, blanks 5..10, data 11; range 1..7
    // ODS and XLSX must agree
    String bothData = '''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="2"/>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="3"/>
        </table:table-row>
        <table:table-row table:number-rows-repeated="6"/>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="11"/>
        </table:table-row>
      </table:table>'''
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml(bothData))
    File xlsx = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'h')
      ws.with {
        value(1, 0, 1)
        value(2, 0, 2)
        value(3, 0, 3)
        value(10, 0, 11)
      }
    }
    [7, 10].each { int endRow ->
      Matrix odsRows = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, endRow, 1, 1, true)
      Matrix xlsxRows = se.alipsa.matrix.spreadsheet.fastexcel.FExcelImporter.create()
          .importSpreadsheet(xlsx.absolutePath, 'Sheet1', 1, endRow, 1, 1, true)
      Assertions.assertEquals(3, odsRows.rowCount(), "ODS rows 1..${endRow}")
      Assertions.assertEquals(xlsxRows.rowCount(), odsRows.rowCount(), "ODS and XLSX must agree for rows 1..${endRow}")
    }
  }

  @Test
  void testFindLastRowIgnoresCoveredCellText() {
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>h1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
        </table:table-row>
        <table:table-row>
          <table:covered-table-cell office:value-type="string"><text:p>hidden</text:p></table:covered-table-cell>
        </table:table-row>
      </table:table>'''))
    Assertions.assertEquals(2, new FOdsReader(file).findLastRow('Sheet1'))
    Assertions.assertEquals(2, new FOdsReader(file).findLastRow(1))
  }

  @Test
  void testCustomReaderSubclassWithoutProcessLastRowOverrideStillWorks() {
    OdsDataReader streamReader = OdsDataReader.create()
    OdsDataReader custom = new OdsDataReader() {
      @Override
      Sheet processContent(InputStream is, Object sheet, Integer startRow, Integer endRow, Integer startCol, Integer endCol) {
        return streamReader.processContent(is, sheet, startRow, endRow, startCol, endCol)
      }
    }
    File file = odsWithGap(1001)
    Assertions.assertEquals(1004, custom.readLastRow(new FileInputStream(file), 'Sheet1'))
  }

  @Test
  void testStringValueAttributeTakesPrecedenceOverParagraphText() {
    // ODF 1.3 §19.911: office:string-value holds the stored value; text:p is display text
    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string" office:string-value="stored"/>
          <table:table-cell office:value-type="string" office:string-value=""><text:p>displayed</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>fallback</text:p></table:table-cell>
          <table:table-cell office:value-type="string" office:string-value="attr"><text:p>other display</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>next</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Sheet sheet = OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, 1, 1, 5)
    Assertions.assertEquals('stored', sheet[0][0])
    Assertions.assertEquals('', sheet[0][1])
    Assertions.assertEquals('fallback', sheet[0][2])
    Assertions.assertEquals('attr', sheet[0][3])
    Assertions.assertEquals('next', sheet[0][4])
  }

  @Test
  void testMalformedRepeatCountRejected() {    File file = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row table:number-rows-repeated="lots">
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    IllegalArgumentException e = Assertions.assertThrows(IllegalArgumentException) {
      OdsDataReader.create().readOds(new FileInputStream(file), 'Sheet1', 1, Integer.MAX_VALUE, 1, 1)
    }
    Assertions.assertTrue(e.message.contains('number-rows-repeated'), e.message)
  }

  @Test
  @Tag('slow')
  void testHugeFile() throws IOException {
    int nRows = 360131
    try (InputStream is = this.getClass().getResourceAsStream('/Crime_Data_from_2023.ods')) {
      Instant start = Instant.now()
      Sheet sheet = OdsDataReader.create().readOds(is, 'Sheet1', 1, nRows, 1, 28)
      Instant finish = Instant.now()
      System.out.println('Parsing time: ' + formatDuration(Duration.between(start, finish)))
      assert nRows == sheet.size()
      int ncols = 0
      for (int i = 0; i < 20; i++) {
        ncols = Math.max(ncols, sheet.get(i).size())
      }
      // println("Read " + ncols + " columns")
      assert ncols >= 28
    }
  }

  private static String formatDuration(Duration d) {
    long days = d.toDays()
    d = d.minusDays(days)
    long hours = d.toHours()
    d = d.minusHours(hours)
    long minutes = d.toMinutes()
    d = d.minusMinutes(minutes)
    long seconds = d.getSeconds()
    d = d.minusSeconds(seconds)
    long millis = d.toMillis()

    (days == 0 ? '' : days + ' days, ') +
        (hours == 0 ? '' : hours + ' hours, ') +
        (minutes == 0 ? '' : minutes + ' minutes, ') +
        (seconds == 0 ? '' : seconds + ' seconds, ') +
        (millis == 0 ? '' : millis + ' millis')
  }

}
