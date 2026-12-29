package spreadsheet

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertInstanceOf
import static org.junit.jupiter.api.Assertions.assertNull
import static se.alipsa.matrix.core.ListConverter.*

import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetImporter
import se.alipsa.matrix.spreadsheet.SpreadsheetUtil
import se.alipsa.matrix.spreadsheet.fastexcel.FExcelAppender
import se.alipsa.matrix.spreadsheet.fastexcel.FExcelExporter
import se.alipsa.matrix.spreadsheet.fastexcel.FExcelReader

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class FExportTest {

  static Matrix table
  static Matrix table2

  @BeforeAll
  static void init() {
    def matrix = [
        id     : [null, 2, 3, 4, -5],
        name   : ['foo', 'bar', 'baz', 'bla', null],
        start  : toLocalDates('2021-01-04', null, '2023-03-13', '2024-04-15', '2025-05-20'),
        end    : toLocalDateTimes(DateTimeFormatter.ofPattern('yyyy-MM-dd HH:mm:ss'), '2021-02-04 12:01:22', '2022-03-12 13:14:15', '2023-04-13 15:16:17', null, '2025-06-20 17:18:19'),
        measure: [12.45, null, 14.11, 15.23, 10.99],
        active : [true, false, null, true, false]
    ]
    table = Matrix.builder('table')
        .data(matrix)
        .types(int, String, LocalDate, LocalDateTime, BigDecimal, Boolean).build()
    def stats = [
        id : [null, 2, 3, 4, -5],
        // Normally it is best to ensure the data is actually what we say it is
        jan: toBigDecimals([1123.1234, 2341.234, 1010.00122, 991, 1100.1]),
        // No conversion here, this still works as getAt will type cast 999 which is an Integer
        feb: [1111.1235, 2312.235, 1001.00121, 999, 1200.7]
    ]
    table2 = Matrix.builder('table2').data(stats).types(int, BigDecimal, BigDecimal).build()
  }

  @Test
  void exportExcelTest() {
    // println(table.content())
    def file = File.createTempFile('matrix', '.xlsx')
    FExcelExporter.exportExcel(file, table)
    println("FExportTest.exportExcelTest: Wrote to $file")

    def file2 = File.createTempFile('matrix2', '.xlsx')
    FExcelExporter.exportExcelSheets(file2, [table, table2])
    println("FExportTest.exportExcelTest: Wrote 2 sheets to $file2")
    try (def reader = new FExcelReader(file2)) {
      assertEquals(2, reader.sheetNames.size(), 'number of sheets')
    }
  }

  @Test
  void testValidSheetNames() {
    assertEquals('abl rac adabra ', SpreadsheetUtil.createValidSheetName('abl\\rac[adabra]'))
    assertEquals(' Det var en gång ', SpreadsheetUtil.createValidSheetName("'Det var en gång'"))
    assertEquals('Det var en gång', SpreadsheetUtil.createValidSheetName('Det var en gång'))
  }

  @Test
  void testImportedObjectColumnPreservesNumericCellType() {
    File source = XlsxTestUtil.createXlsx { ws ->
      ws.value(0, 0, 'num')
      ws.value(1, 0, 42)
    }
    Matrix imported = SpreadsheetImporter.importSpreadsheet(source, 'Sheet1')
    assertEquals(BigDecimal, imported[0, 0].class)

    // 1. export to a new workbook
    File created = File.createTempFile('matrix-obj', '.xlsx')
    FExcelExporter.exportExcel(created, imported)
    Matrix reimported = SpreadsheetImporter.importSpreadsheet(created, 'Sheet1')
    assertInstanceOf(Number, reimported[0, 0])
    assertEquals(42G, reimported[0, 0])
    String sheetXml = OdsTestUtil.readEntry(created, 'xl/worksheets/sheet1.xml')
    assert !sheetXml.contains('inlineStr'), "numeric cell was written as text: ${sheetXml}"

    // 2. append as a new sheet to an existing workbook
    File appended = File.createTempFile('matrix-obj-app', '.xlsx')
    FExcelExporter.exportExcel(appended, table)
    FExcelAppender.appendOrReplaceSheets(appended, [imported], ['copy'])
    Matrix appendedBack = SpreadsheetImporter.importSpreadsheet(appended, 'copy')
    assertInstanceOf(Number, appendedBack[0, 0])
    assertEquals(42G, appendedBack[0, 0])

    // 3. replace an existing sheet
    File replaced = File.createTempFile('matrix-obj-rep', '.xlsx')
    FExcelExporter.exportExcel(replaced, table)
    FExcelAppender.appendOrReplaceSheets(replaced, [imported], ['Sheet1'])
    Matrix replacedBack = SpreadsheetImporter.importSpreadsheet(replaced, 'Sheet1')
    assertInstanceOf(Number, replacedBack[0, 0])
    assertEquals(42G, replacedBack[0, 0])
  }

  @Test
  void testMixedObjectColumnRoundTrip() {
    ZoneId zone = ZoneId.of('Europe/Stockholm')
    Matrix mixed = Matrix.builder('mixed')
        .data(
            val: [42,
                  true,
                  LocalDate.of(2024, 3, 15),
                  LocalDateTime.of(2024, 3, 15, 10, 30, 0),
                  Date.from(LocalDateTime.of(2024, 3, 15, 11, 45, 0).atZone(zone).toInstant()),
                  OffsetDateTime.of(2024, 3, 15, 12, 0, 0, 0, ZoneOffset.ofHours(1)),
                  ZonedDateTime.of(2024, 3, 15, 13, 15, 0, 0, zone),
                  '0012',
                  null]
        )
        .types([Object])
        .build()
    File file = File.createTempFile('matrix-mixed', '.xlsx')
    FExcelExporter.exportExcel(file, mixed)
    Matrix back = SpreadsheetImporter.importSpreadsheet(file, 'mixed')
    // the trailing all-null row has no cells to write and is omitted
    assertEquals(8, back.rowCount())
    assertInstanceOf(Number, back[0, 0])
    assertEquals(Boolean, back[1, 0].class)
    assertEquals(LocalDate, back[2, 0].class)
    assertEquals(LocalDate.of(2024, 3, 15), back[2, 0])
    assertEquals(LocalDateTime, back[3, 0].class)
    assertEquals(LocalDateTime.of(2024, 3, 15, 10, 30, 0), back[3, 0])
    assertEquals(LocalDateTime, back[4, 0].class)
    assertEquals(LocalDateTime.of(2024, 3, 15, 11, 45, 0), back[4, 0])
    assertEquals(LocalDateTime, back[5, 0].class)
    assertEquals(LocalDateTime.of(2024, 3, 15, 12, 0, 0), back[5, 0])
    assertEquals(LocalDateTime, back[6, 0].class)
    assertEquals('0012', back[7, 0])
    assertEquals(String, back[7, 0].class)
  }

  @Test
  void testMixedObjectColumnAppendRoundTrip() {
    Matrix mixed = Matrix.builder('mixed')
        .data(val: [42, LocalDate.of(2024, 3, 15), '0012', null])
        .types([Object])
        .build()
    File file = File.createTempFile('matrix-mixed-app', '.xlsx')
    FExcelExporter.exportExcel(file, table)
    FExcelAppender.appendOrReplaceSheets(file, [mixed], ['mixed'])
    Matrix back = SpreadsheetImporter.importSpreadsheet(file, 'mixed')
    // the appender writes explicit empty cells, so the null row survives
    assertEquals(4, back.rowCount())
    assertInstanceOf(Number, back[0, 0])
    assertEquals(LocalDate, back[1, 0].class)
    assertEquals('0012', back[2, 0])
    assertNull(back[3, 0])
  }

}
