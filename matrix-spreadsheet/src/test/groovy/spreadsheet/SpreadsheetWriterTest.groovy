package spreadsheet

import static org.junit.jupiter.api.Assertions.*
import static se.alipsa.matrix.core.ListConverter.*

import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.xml.sax.InputSource

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetImporter
import se.alipsa.matrix.spreadsheet.SpreadsheetReader
import se.alipsa.matrix.spreadsheet.SpreadsheetUtil
import se.alipsa.matrix.spreadsheet.SpreadsheetWriter
import se.alipsa.matrix.spreadsheet.XmlSecurityUtil

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.regex.Pattern
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

import javax.xml.parsers.DocumentBuilderFactory

class SpreadsheetWriterTest {

  static Matrix table
  static Matrix table2
  static Matrix table3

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
    table = Matrix.builder().data(matrix).types(Integer, String, LocalDate, LocalDateTime, BigDecimal, Boolean).build()

    def stats = [
        id : [null, 2, 3, 4, -5],
        jan: toBigDecimals([1123.1234, 2341.234, 1010.00122, 991, 1100.1]),
        feb: [1111.1235, 2312.235, 1001.00121, 999, 1200.7]
    ]
    table2 = Matrix.builder().data(stats).types(Integer, BigDecimal, BigDecimal).build()

    table3 = Matrix.builder()
        .data(id: [1, 2, 3], name: ['Alice', 'Bob', 'Charlie'])
        .build()
  }

  @Test
  void testWriteExcelBasic() {
    def file = File.createTempFile('matrix-writer', '.xlsx')
    String sheetName = SpreadsheetWriter.write(table, file)

    assertNotNull(sheetName, 'Sheet name should not be null')
    assertTrue(file.exists(), 'File should exist')

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(1, reader.sheetNames.size(), 'Should have one sheet')
    }
  }

  @Test
  void testWriteExcelWithSheetName() {
    def file = File.createTempFile('matrix-writer-named', '.xlsx')
    String sheetName = SpreadsheetWriter.write(table, file, 'MySheet')

    assertNotNull(sheetName)
    assertEquals('MySheet', sheetName)
    assertTrue(file.exists())

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(1, reader.sheetNames.size())
      assertEquals('MySheet', reader.sheetNames[0])
    }
  }

  @Test
  void testWriteExcelWithStartPosition() {
    def file = File.createTempFile('matrix-writer-offset', '.xlsx')
    if (file.exists()) {
      file.delete()
    }

    String sheetName = SpreadsheetWriter.write(table, file, 'Offset', 'B3')
    SpreadsheetUtil.CellPosition position = SpreadsheetUtil.parseCellPosition('B3')
    int endRow = position.row + table.rowCount()
    int endCol = position.column + table.columnCount() - 1
    Matrix imported = SpreadsheetImporter.importSpreadsheet(file.absolutePath, sheetName, position.row, endRow, position.column, endCol, true)

    assertTrue(table.equals(imported, false, true, true), 'Imported matrix should match written data')
  }

  @Test
  void testWriteMultipleSheets() {
    def file = File.createTempFile('matrix-writer-multi', '.xlsx')
    if (file.exists()) {
      file.delete()
    }

    List<String> sheetNames = SpreadsheetWriter.writeSheets([table, table2, table3], file, ['Sheet1', 'Sheet2', 'Sheet3'])

    assertNotNull(sheetNames)
    assertEquals(3, sheetNames.size())
    assertTrue(file.exists())

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(3, reader.sheetNames.size(), 'Should have three sheets')
      assertEquals(['Sheet1', 'Sheet2', 'Sheet3'], reader.sheetNames)
    }
  }

  @Test
  void testWriteMultipleSheetsUsingMatrixNames() {
    Matrix named = Matrix.builder('Named').data(id: [1, 2], name: ['A', 'B']).build()
    def file = File.createTempFile('matrix-writer-names', '.xlsx')
    if (file.exists()) {
      file.delete()
    }

    List<String> sheetNames = SpreadsheetWriter.writeSheets([named], file)

    assertEquals(['Named'], sheetNames)
    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(['Named'], reader.sheetNames)
    }
    assertEquals(named.columnNames(), SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Named', true).columnNames())
  }

  @Test
  void testWriteSheetsUsesMatrixNamesWhenPositionMapIsNull() {
    Matrix named = Matrix.builder('Named').data(id: [1]).build()
    File file = File.createTempFile('matrix-writer-null-map', '.xlsx')
    file.delete()
    file.deleteOnExit()

    List<String> sheetNames = SpreadsheetWriter.writeSheets([named], file, (Map<String, String>) null)

    assertEquals(['Named'], sheetNames)
  }

  @Test
  void testWriteMultipleSheetsWithPositionsMap() {
    def file = File.createTempFile('matrix-writer-map-pos', '.xlsx')
    if (file.exists()) {
      file.delete()
    }

    Map<String, String> positions = ['First': 'B2', 'Second': 'D4']
    List<String> sheetNames = SpreadsheetWriter.writeSheets([table2, table3], file, positions)

    assertNotNull(sheetNames)
    assertEquals(['First', 'Second'], sheetNames)

    SpreadsheetUtil.CellPosition pos1 = SpreadsheetUtil.parseCellPosition('B2')
    SpreadsheetUtil.CellPosition pos2 = SpreadsheetUtil.parseCellPosition('D4')
    Matrix imported1 = SpreadsheetImporter.importSpreadsheet(
        file.absolutePath,
        'First',
        pos1.row,
        pos1.row + table2.rowCount(),
        pos1.column,
        pos1.column + table2.columnCount() - 1,
        true
    )
    Matrix imported2 = SpreadsheetImporter.importSpreadsheet(
        file.absolutePath,
        'Second',
        pos2.row,
        pos2.row + table3.rowCount(),
        pos2.column,
        pos2.column + table3.columnCount() - 1,
        true
    )

    assertTrue(table2.equals(imported1, false, true, true), 'First sheet should match written data')
    assertTrue(table3.equals(imported2, false, true, true), 'Second sheet should match written data')
  }

  @Test
  void testWriteMultipleSheetsWithMap() {
    def file = File.createTempFile('matrix-writer-map', '.xlsx')
    if (file.exists()) {
      file.delete()
    }

    List<String> sheetNames = SpreadsheetWriter.writeSheets([
        file: file,
        data: [table, table2],
        sheetNames: ['Data1', 'Data2']
    ])

    assertNotNull(sheetNames)
    assertEquals(2, sheetNames.size())
    assertTrue(file.exists())

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(2, reader.sheetNames.size())
    }
  }

  @Test
  void testWriteSheetsMapWithPositions() {
    def file = File.createTempFile('matrix-writer-map-positions', '.xlsx')
    if (file.exists()) {
      file.delete()
    }

    List<String> sheetNames = SpreadsheetWriter.writeSheets([
        file: file,
        data: [table2, table3],
        sheetNamesAndPositions: ['First': 'B2', 'Second': 'D4']
    ])

    assertNotNull(sheetNames)
    assertEquals(['First', 'Second'], sheetNames)
    assertTrue(file.exists())

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(2, reader.sheetNames.size())
      assertEquals(['First', 'Second'], reader.sheetNames)
    }
  }

  @Test
  void testWriteOds() {
    File odsFile = File.createTempFile('matrix-writer-ods', '.ods')
    if (odsFile.exists()) {
      odsFile.delete()
    }

    String sheetName = SpreadsheetWriter.write(table, odsFile, 'Sheet 1')
    assertNotNull(sheetName)
    assertTrue(odsFile.exists())

    try (def reader = SpreadsheetReader.Factory.create(odsFile)) {
      assertEquals(1, reader.sheetNames.size())
    }
  }

  @Test
  void testWriteOdsWithStartPosition() {
    File odsFile = File.createTempFile('matrix-writer-ods-offset', '.ods')
    if (odsFile.exists()) {
      odsFile.delete()
    }

    String sheetName = SpreadsheetWriter.write(table, odsFile, 'Sheet 1', 'C2')
    SpreadsheetUtil.CellPosition position = SpreadsheetUtil.parseCellPosition('C2')
    int endRow = position.row + table.rowCount()
    int endCol = position.column + table.columnCount() - 1
    Matrix imported = SpreadsheetImporter.importSpreadsheet(odsFile.absolutePath, sheetName, position.row, endRow, position.column, endCol, true)

    assertTrue(table.equals(imported, false, true, true), 'Imported ODS data should match written data')
  }

  @Test
  void testWriteOdsMultipleSheets() {
    File odsFile = File.createTempFile('matrix-writer-ods-multi', '.ods')
    if (odsFile.exists()) {
      odsFile.delete()
    }

    List<String> sheetNames = SpreadsheetWriter.writeSheets([table, table2], odsFile, ['Sheet1', 'Sheet2'])

    assertNotNull(sheetNames)
    assertTrue(odsFile.exists())

    try (def reader = SpreadsheetReader.Factory.create(odsFile)) {
      assertEquals(2, reader.sheetNames.size())
    }
  }

  @Test
  void testWriteNullMatrixThrows() {
    def file = File.createTempFile('matrix-writer-null', '.xlsx')
    assertThrows(IllegalArgumentException, () -> {
      SpreadsheetWriter.write(null, file)
    }, 'Should throw on null matrix')
  }

  @Test
  void testWriteNullFileThrows() {
    assertThrows(IllegalArgumentException, () -> {
      SpreadsheetWriter.write(table, (File) null)
    }, 'Should throw on null file')
  }

  @Test
  void testWriteNullSheetNameThrows() {
    def file = File.createTempFile('matrix-writer-nullsheet', '.xlsx')
    assertThrows(IllegalArgumentException, () -> {
      SpreadsheetWriter.write(table, file, null)
    }, 'Should throw on null sheet name')
  }

  @Test
  void testWriteSheetsMismatchedSizesThrows() {
    def file = File.createTempFile('matrix-writer-mismatch', '.xlsx')
    assertThrows(IllegalArgumentException, () -> {
      SpreadsheetWriter.writeSheets([table, table2], file, ['Sheet1'])
    }, 'Should throw when lists have different sizes')
  }

  @Test
  void testDeprecatedExporterStillWorks() {
    // Verify deprecated class still delegates correctly
    def file = File.createTempFile('matrix-deprecated', '.xlsx')
    String sheetName = se.alipsa.matrix.spreadsheet.SpreadsheetExporter.exportSpreadsheet(file, table)

    assertNotNull(sheetName)
    assertTrue(file.exists())
  }

  @Test
  void testWriteXlsThrows() {
    def file = File.createTempFile('matrix-writer-xls', '.xls')
    assertThrows(IllegalArgumentException, () -> {
      SpreadsheetWriter.write(table, file)
    }, 'Should throw on unsupported .xls format')
  }

  @Test
  void testAppendXlsxPreservesExistingSheet() {
    File file = copyResourceToTempFile('Book3.xlsx', '.xlsx')
    Matrix before = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Sheet1', 1, 3, 1, 3, true)
    Matrix newSheet = Matrix.builder().data(id: [1, 2], name: ['a', 'b']).build()
    SpreadsheetWriter.write(newSheet, file, 'Appended')
    Matrix after = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Sheet1', 1, 3, 1, 3, true)
    assertEquals(before, after)
    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertTrue(reader.sheetNames.contains('Appended'))
    }
  }

  @Test
  void testAppendXlsxWithDatesUsesReadableDateCells() {
    File file = File.createTempFile('matrix-append-dates', '.xlsx')
    Matrix original = Matrix.builder().data(id: [1], name: ['existing']).build()
    SpreadsheetWriter.write(original, file, 'Existing')

    Matrix dates = Matrix.builder()
        .data(
            id: [1, 2],
            day: [LocalDate.parse('2024-01-01'), LocalDate.parse('2024-02-02')],
            timestamp: [
                LocalDateTime.parse('2024-01-01T10:15:30'),
                LocalDateTime.parse('2024-02-02T11:16:31')
            ]
        )
        .types(Integer, LocalDate, LocalDateTime)
        .build()

    SpreadsheetWriter.write(dates, file, 'Dates')

    String sheetXml = readXlsxSheetXml(file, 'Dates')
    assertFalse(sheetXml.contains('t="d"'), 'Appended date cells must use numeric date serials')

    Matrix imported = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Dates', 1, 3, 1, 3, true)
    assertEquals(LocalDate.parse('2024-01-01'), imported[0, 'day'])
    assertEquals(LocalDateTime.parse('2024-02-02T11:16:31'), imported[1, 'timestamp'])
  }

  @Test
  void testAppendXlsxInheritsBaseFormatting() {
    File file = copyResourceToTempFile('Book3.xlsx', '.xlsx')
    SpreadsheetWriter.write(table3, file, 'Appended')

    String baseXml = readXlsxSheetXml(file, 'Sheet1')
    String appendedXml = readXlsxSheetXml(file, 'Appended')

    String baseRowHeight = extractSheetFormatAttribute(baseXml, 'defaultRowHeight')
    String appendedRowHeight = extractSheetFormatAttribute(appendedXml, 'defaultRowHeight')
    assertNotNull(baseRowHeight)
    assertEquals(baseRowHeight, appendedRowHeight)

    String baseColWidth = extractFirstColumnWidth(baseXml)
    String appendedColWidth = extractFirstColumnWidth(appendedXml)
    assertNotNull(baseColWidth)
    assertEquals(baseColWidth, appendedColWidth)

    String baseLeftMargin = extractPageMargin(baseXml, 'left')
    String appendedLeftMargin = extractPageMargin(appendedXml, 'left')
    assertNotNull(baseLeftMargin)
    assertEquals(baseLeftMargin, appendedLeftMargin)

    Matrix imported = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Appended', 1, 4, 1, 2, true)
    assertEquals(table3, imported)
  }

  @Test
  void testReplaceXlsxSheet() {
    File file = File.createTempFile('matrix-replace', '.xlsx')
    Matrix original = Matrix.builder().data(id: [1], name: ['a']).build()
    SpreadsheetWriter.write(original, file, 'Data')
    Matrix replacement = Matrix.builder().data(id: [2], name: ['b']).build()
    SpreadsheetWriter.write(replacement, file, 'Data')
    Matrix imported = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Data', 1, 2, 1, 2, true)
    assertEquals(replacement, imported)
  }

  @Test
  void testAppendOdsPreservesExistingSheet() {
    File file = copyResourceToTempFile('Book3.ods', '.ods')
    Matrix before = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Sheet1', 1, 3, 1, 3, true)
    Matrix newSheet = Matrix.builder().data(id: [1, 2], name: ['a', 'b']).build()
    SpreadsheetWriter.write(newSheet, file, 'Appended')
    Matrix after = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Sheet1', 1, 3, 1, 3, true)
    assertEquals(before, after)
    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertTrue(reader.sheetNames.contains('Appended'))
    }
  }

  @Test
  void testAppendOdsInheritsTableStyle() {
    File file = copyResourceToTempFile('Book3.ods', '.ods')
    SpreadsheetWriter.write(table3, file, 'Appended')

    String contentXml = readZipEntry(file, 'content.xml')
    String baseStyle = extractOdsTableStyle(contentXml, 'Sheet1')
    String appendedStyle = extractOdsTableStyle(contentXml, 'Appended')
    assertNotNull(baseStyle)
    assertEquals(baseStyle, appendedStyle)

    String baseColumnStyle = extractOdsFirstColumnStyle(contentXml, 'Sheet1')
    String appendedColumnStyle = extractOdsFirstColumnStyle(contentXml, 'Appended')
    assertNotNull(baseColumnStyle)
    assertEquals(baseColumnStyle, appendedColumnStyle)
  }

  @Test
  void testOdsStopsAtTrailingEmptyRows() {
    File odsFile = createOdsWithTrailingEmptyRows()
    try (def reader = SpreadsheetReader.Factory.create(odsFile)) {
      assertEquals(2, reader.findLastRow('Sheet1'))
    }
  }

  @Test
  void testReplaceOdsSheet() {
    File file = File.createTempFile('matrix-replace', '.ods')
    Matrix original = Matrix.builder().data(id: [1], name: ['a']).build()
    SpreadsheetWriter.write(original, file, 'Data')
    Matrix replacement = Matrix.builder().data(id: [2], name: ['b']).build()
    SpreadsheetWriter.write(replacement, file, 'Data')
    Matrix imported = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Data', 1, 2, 1, 2, true)
    assertEquals(replacement, imported)
  }

  @Test
  void testSheetNameCollisionHandlingXlsx() {
    // Test that duplicate sheet names after sanitization are handled
    def file = File.createTempFile('matrix-collision', '.xlsx')
    if (file.exists()) { file.delete() }

    Matrix m1 = Matrix.builder().data(id: [1]).build()
    Matrix m2 = Matrix.builder().data(id: [2]).build()
    Matrix m3 = Matrix.builder().data(id: [3]).build()

    // Names that become identical after sanitization (A/B, A?B, A*B all become "A B")
    List<String> sheetNames = SpreadsheetWriter.writeSheets([m1, m2, m3], file, ['A/B', 'A?B', 'A*B'])

    assertNotNull(sheetNames)
    assertEquals(3, sheetNames.size())
    // Should be de-duplicated with numeric suffixes
    assertEquals('A B', sheetNames[0])
    assertEquals('A B1', sheetNames[1])
    assertEquals('A B2', sheetNames[2])

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(3, reader.sheetNames.size(), 'Should have three unique sheets')
    }
  }

  @Test
  void testSheetNameCollisionHandlingOds() {
    // Test that duplicate sheet names after sanitization are handled for ODS
    def file = File.createTempFile('matrix-collision', '.ods')
    if (file.exists()) { file.delete() }

    Matrix m1 = Matrix.builder().data(id: [1]).build()
    Matrix m2 = Matrix.builder().data(id: [2]).build()

    // Duplicate names
    List<String> sheetNames = SpreadsheetWriter.writeSheets([m1, m2], file, ['Data', 'Data'])

    assertNotNull(sheetNames)
    assertEquals(2, sheetNames.size())
    assertEquals('Data', sheetNames[0])
    assertEquals('Data1', sheetNames[1])

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(2, reader.sheetNames.size(), 'Should have two unique sheets')
    }
  }

  @Test
  void testMaxSheetNameLength() {
    // Test that long sheet names are truncated to 31 characters
    def file = File.createTempFile('matrix-longname', '.xlsx')
    if (file.exists()) { file.delete() }

    String longName = 'A' * 50  // 50 characters
    String sheetName = SpreadsheetWriter.write(table3, file, longName)

    assertEquals(31, sheetName.length(), 'Sheet name should be truncated to 31 chars')

    try (def reader = SpreadsheetReader.Factory.create(file)) {
      assertEquals(31, reader.sheetNames[0].length())
    }
  }

  @Test
  void testSingleCellMatrix() {
    // Test writing and reading a single-cell matrix
    def file = File.createTempFile('matrix-singlecell', '.xlsx')
    if (file.exists()) { file.delete() }

    Matrix singleCell = Matrix.builder().data(value: [42]).build()
    SpreadsheetWriter.write(singleCell, file, 'Single')

    Matrix imported = SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Single', 1, 2, 1, 1, true)
    assertEquals(1, imported.rowCount())
    assertEquals(1, imported.columnCount())
    assertEquals(42, imported[0, 0, Integer])
  }

  private static File copyResourceToTempFile(String resourceName, String suffix) {
    File file = File.createTempFile('matrix-resource', suffix)
    InputStream is = SpreadsheetWriterTest.getResourceAsStream("/${ resourceName }")
    assertNotNull(is, "Missing test resource ${ resourceName }")
    Files.copy(is, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    is.close()
    file
  }

  private static File createOdsWithTrailingEmptyRows() {
    File file = File.createTempFile('matrix-trailing-empty', '.ods')
    String contentXml = '''<?xml version="1.0" encoding="UTF-8"?>
<office:document-content xmlns:office='urn:oasis:names:tc:opendocument:xmlns:office:1.0'
  xmlns:table='urn:oasis:names:tc:opendocument:xmlns:table:1.0'
  xmlns:text='urn:oasis:names:tc:opendocument:xmlns:text:1.0' office:version='1.2'>
  <office:body>
    <office:spreadsheet>
      <table:table table:name='Sheet1'>
        <table:table-row>
          <table:table-cell office:value-type='string'><text:p>col1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type='string'><text:p>val1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row table:number-rows-repeated='2000'/>
      </table:table>
    </office:spreadsheet>
  </office:body>
</office:document-content>
'''
    try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(file))) {
      ZipEntry mimetype = new ZipEntry('mimetype')
      zos.putNextEntry(mimetype)
      zos.write('application/vnd.oasis.opendocument.spreadsheet'.getBytes(StandardCharsets.UTF_8))
      zos.closeEntry()

      ZipEntry content = new ZipEntry('content.xml')
      zos.putNextEntry(content)
      zos.write(contentXml.getBytes(StandardCharsets.UTF_8))
      zos.closeEntry()
    }
    file
  }

  private static String readXlsxSheetXml(File file, String sheetName) {
    try (ZipFile zip = new ZipFile(file)) {
      String workbookXml = readZipEntry(zip, 'xl/workbook.xml')
      String relsXml = readZipEntry(zip, 'xl/_rels/workbook.xml.rels')
      String relId = extractSheetRelId(workbookXml, sheetName)
      assertNotNull(relId, "Missing sheet ${ sheetName }")
      String target = extractRelationshipTarget(relsXml, relId)
      assertNotNull(target, "Missing relationship ${ relId }")
      String path = target.startsWith('xl/') ? target : "xl/${ target }"
      return readZipEntry(zip, path)
    }
  }

  private static String readZipEntry(File file, String path) {
    try (ZipFile zip = new ZipFile(file)) {
      return readZipEntry(zip, path)
    }
  }

  private static String readZipEntry(ZipFile zip, String path) {
    def entry = zip.getEntry(path)
    assertNotNull(entry, "Missing zip entry ${ path }")
    return new String(zip.getInputStream(entry).bytes, 'UTF-8')
  }

  private static String extractSheetFormatAttribute(String xml, String attribute) {
    Pattern pattern = Pattern.compile("<sheetFormatPr[^>]*\\b${ attribute }=\"([^\"]+)\"")
    def matcher = pattern.matcher(xml)
    return matcher.find() ? matcher.group(1) : null
  }

  private static String extractFirstColumnWidth(String xml) {
    Pattern pattern = Pattern.compile('<col[^>]*\\bwidth="([^"]+)"')
    def matcher = pattern.matcher(xml)
    return matcher.find() ? matcher.group(1) : null
  }

  private static String extractPageMargin(String xml, String attribute) {
    Pattern pattern = Pattern.compile("<pageMargins[^>]*\\b${ attribute }=\"([^\"]+)\"")
    def matcher = pattern.matcher(xml)
    return matcher.find() ? matcher.group(1) : null
  }

  private static String extractOdsTableStyle(String contentXml, String sheetName) {
    String escapedName = Pattern.quote(sheetName)
    Pattern tablePattern = Pattern.compile("<table:table\\b[^>]*table:name=\"${ escapedName }\"[^>]*>")
    def tableMatcher = tablePattern.matcher(contentXml)
    if (!tableMatcher.find()) {
      return null
    }
    String tableTag = tableMatcher.group()
    Pattern stylePattern = Pattern.compile('table:style-name="([^"]+)"')
    def styleMatcher = stylePattern.matcher(tableTag)
    return styleMatcher.find() ? styleMatcher.group(1) : null
  }

  private static String extractSheetRelId(String workbookXml, String sheetName) {
    String escapedName = Pattern.quote(sheetName)
    Pattern sheetPattern = Pattern.compile("<sheet\\b[^>]*\\bname=\"${ escapedName }\"[^>]*>")
    def sheetMatcher = sheetPattern.matcher(workbookXml)
    if (!sheetMatcher.find()) {
      return null
    }
    String sheetTag = sheetMatcher.group()
    Pattern relPattern = Pattern.compile('\\br:id="([^"]+)"')
    def relMatcher = relPattern.matcher(sheetTag)
    return relMatcher.find() ? relMatcher.group(1) : null
  }

  private static String extractRelationshipTarget(String relsXml, String relId) {
    String escapedId = Pattern.quote(relId)
    Pattern relPattern = Pattern.compile("<Relationship\\b[^>]*\\bId=\"${ escapedId }\"[^>]*>")
    def relMatcher = relPattern.matcher(relsXml)
    if (!relMatcher.find()) {
      return null
    }
    String relTag = relMatcher.group()
    Pattern targetPattern = Pattern.compile('\\bTarget="([^"]+)"')
    def targetMatcher = targetPattern.matcher(relTag)
    return targetMatcher.find() ? targetMatcher.group(1) : null
  }

  private static String extractOdsFirstColumnStyle(String contentXml, String sheetName) {
    String escapedName = Pattern.quote(sheetName)
    Pattern tablePattern = Pattern.compile("(?s)<table:table\\b[^>]*table:name=\"${ escapedName }\"[^>]*>(.*?)</table:table>")
    def tableMatcher = tablePattern.matcher(contentXml)
    if (!tableMatcher.find()) {
      return null
    }
    String tableBody = tableMatcher.group(1)
    Pattern columnPattern = Pattern.compile('<table:table-column\\b[^>]*>')
    def columnMatcher = columnPattern.matcher(tableBody)
    if (!columnMatcher.find()) {
      return null
    }
    String columnTag = columnMatcher.group()
    Pattern stylePattern = Pattern.compile('table:style-name="([^"]+)"')
    def styleMatcher = stylePattern.matcher(columnTag)
    return styleMatcher.find() ? styleMatcher.group(1) : null
  }

  @Test
  void testWriteDropsForbiddenControlCharsFromCellAndHeaderText() {
    Matrix dirty = Matrix.builder()
        .rows([['x\u0002y', 'keep'], ['c\u0001d', 'a\tb\nc']])
        .columnNames(['a\u0001b', 'ok'])
        .types([Object, String])
        .build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-clean', extension)
      file.delete()
      file.deleteOnExit()
      SpreadsheetWriter.write(dirty, file, 'Sheet1')

      Matrix back = SpreadsheetImporter.importSpreadsheet(file, 'Sheet1')
      assertEquals(['ab', 'ok'], back.columnNames())
      assertEquals(['xy', 'keep'], back.row(0).toList())
      assertEquals(['cd', 'a\tb\nc'], back.row(1).toList(), 'tab/newline/carriage return must be preserved')
      assertWorkbookXmlValid(file)
    }
  }

  @Test
  void testWriteSanitizesSheetNameAndReturnedNameMatchesEnumeration() {
    Matrix data = Matrix.builder().data(a: [1]).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-name', extension)
      file.delete()
      file.deleteOnExit()
      String returned = SpreadsheetWriter.write(data, file, 'x\u0001y')
      assertEquals('xy', returned)
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals(['xy'], reader.sheetNames)
      }
      assertEquals(1, SpreadsheetImporter.importSpreadsheet(file, 'xy').rowCount())
      assertWorkbookXmlValid(file)
    }
  }

  @Test
  void testWriteSanitizesAllControlSheetNameToEmptyFallback() {
    Matrix data = Matrix.builder().data(a: [1]).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-name2', extension)
      file.delete()
      file.deleteOnExit()
      String returned = SpreadsheetWriter.write(data, file, '\u0001\u0002')
      assertEquals('empty', returned)
      assertEquals(1, SpreadsheetImporter.importSpreadsheet(file, 'empty').rowCount())
    }
  }

  private static void assertWorkbookXmlValid(File file) {
    if (file.name.endsWith('.ods')) {
      assertXmlValid(OdsTestUtil.readEntry(file, 'content.xml'))
      return
    }
    new ZipFile(file).withCloseable { ZipFile zip ->
      zip.entries().each { ZipEntry entry ->
        if (entry.name.startsWith('xl/worksheets/') && entry.name.endsWith('.xml')) {
          assertXmlValid(new String(zip.getInputStream(entry).bytes, StandardCharsets.UTF_8))
        }
      }
    }
  }

  private static void assertXmlValid(String xml) {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance()
    factory.setNamespaceAware(true)
    XmlSecurityUtil.configureDocumentBuilderFactory(factory)
    factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)))
  }
}
