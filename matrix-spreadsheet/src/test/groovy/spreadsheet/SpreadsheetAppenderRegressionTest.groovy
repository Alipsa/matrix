package spreadsheet

import static org.junit.jupiter.api.Assertions.assertArrayEquals
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetImporter
import se.alipsa.matrix.spreadsheet.SpreadsheetReader
import se.alipsa.matrix.spreadsheet.SpreadsheetWriter

import javax.xml.parsers.DocumentBuilderFactory

class SpreadsheetAppenderRegressionTest {

  private static final Matrix DATA = Matrix.builder().data(a: [1, 2], b: ['x', 'y']).build()

  @Test
  void testAppendMatchesSheetNamesIgnoringCase() {
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-case', extension)
      file.delete()
      file.deleteOnExit()
      SpreadsheetWriter.write(DATA, file, 'Sheet1')
      assertEquals('Sheet1', SpreadsheetWriter.write(DATA, file, 'SHEET1'))
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals(['Sheet1'], reader.sheetNames)
      }
    }
  }

  @Test
  void testXlsxReplacementRemovesCalcChain() {
    File source = XlsxTestUtil.createXlsx { ws -> ws.value(0, 0, 'h'); ws.value(1, 0, 42) }
    String types = OdsTestUtil.readEntry(source, '[Content_Types].xml').replace('</Types>',
        '<Override PartName="/xl/calcChain.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.calcChain+xml"/></Types>')
    String relationships = OdsTestUtil.readEntry(source, 'xl/_rels/workbook.xml.rels').replace('</Relationships>',
        '<Relationship Id="rId99" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/calcChain" Target="calcChain.xml"/></Relationships>')
    File file = XlsxTestUtil.rewriteEntries(source, [
        '[Content_Types].xml': types,
        'xl/_rels/workbook.xml.rels': relationships,
        'xl/calcChain.xml': '<?xml version="1.0"?><calcChain/>'
    ])
    SpreadsheetWriter.write(DATA, file, 'Sheet1')
    new java.util.zip.ZipFile(file).withCloseable { zip -> assertNull(zip.getEntry('xl/calcChain.xml')) }
    assertFalse(OdsTestUtil.readEntry(file, '[Content_Types].xml').contains('calcChain'))
    assertFalse(OdsTestUtil.readEntry(file, 'xl/_rels/workbook.xml.rels').contains('calcChain'))
  }

  @Test
  void testAppendTwoNamesDifferingOnlyByCaseAreSuffixedNotCollapsed() {
    Matrix replacement = Matrix.builder().data(a: [3, 4], b: ['p', 'q']).build()
    Matrix extra = Matrix.builder().data(c: [5, 6]).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-case2', extension)
      file.delete()
      file.deleteOnExit()
      SpreadsheetWriter.write(DATA, file, 'Foo')
      List<String> names = SpreadsheetWriter.writeSheets([replacement, extra], file, ['foo', 'FOO'])
      assertEquals(['Foo', 'FOO1'], names, extension)
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals(['Foo', 'FOO1'], reader.sheetNames, extension)
      }
      assertEquals(['a', 'b'], SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'Foo', true).columnNames(), extension)
      assertEquals(['c'], SpreadsheetImporter.importSpreadsheet(file.absolutePath, 'FOO1', true).columnNames(), extension)
    }
  }

  @Test
  void testOdsAppendDoesNotNestNewTableInsideSheetWithTableLocalNamedExpressions() {
    String xml = OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row><table:table-cell office:value-type="string"><text:p>h</text:p></table:table-cell></table:table-row>
        <table:named-expressions><table:named-range table:name="local" table:base-cell-address="$Sheet1.$A$1" table:cell-range-address="$Sheet1.$A$1:.$A$1"/></table:named-expressions>
      </table:table>''')
    File file = OdsTestUtil.createOds(xml)
    SpreadsheetWriter.write(DATA, file, 'Added')
    String content = OdsTestUtil.readEntry(file, 'content.xml')
    int added = content.indexOf('table:name="Added"')
    int firstTableEnd = content.indexOf('</table:table>')
    assertTrue(added > 0 && firstTableEnd > 0, 'both elements present')
    assertTrue(added > firstTableEnd, 'new table must not be nested inside the existing sheet')
    SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
      assertEquals(['Sheet1', 'Added'], reader.sheetNames)
    }
  }

  @Test
  void testOdsAddsTablesBeforeNamedExpressions() {
    String xml = OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1"><table:table-row><table:table-cell office:value-type="string"><text:p>h</text:p></table:table-cell></table:table-row></table:table>
      <table:named-expressions><table:named-range table:name="MyRange" table:base-cell-address="$Sheet1.$A$1" table:cell-range-address="$Sheet1.$A$1:.$A$1"/></table:named-expressions>''')
    File file = OdsTestUtil.createOds(xml)
    SpreadsheetWriter.write(DATA, file, 'Added')
    String content = OdsTestUtil.readEntry(file, 'content.xml')
    assertTrue(content.indexOf('table:name="Added"') < content.indexOf('<table:named-expressions'))
  }
  @Test
  void testAppendAndReplaceDropForbiddenControlCharsFromText() {
    Matrix dirty = Matrix.builder()
        .rows([['x\u0002y', 'keep']])
        .columnNames(['a\u0001b', 'ok'])
        .types([Object, String])
        .build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-app-clean', extension)
      file.delete()
      file.deleteOnExit()
      SpreadsheetWriter.write(DATA, file, 'Sheet1')

      // append a new sheet
      SpreadsheetWriter.writeSheets([dirty], file, ['d\u0001rty'])
      Matrix appended = SpreadsheetImporter.importSpreadsheet(file, 'drty')
      assertEquals(['ab', 'ok'], appended.columnNames())
      assertEquals(['xy', 'keep'], appended.row(0).toList())
      // existing sheet untouched
      assertEquals(['a', 'b'], SpreadsheetImporter.importSpreadsheet(file, 'Sheet1').columnNames())

      // replace the existing sheet with control-laden text
      SpreadsheetWriter.writeSheets([dirty], file, ['sheet1'])
      Matrix replaced = SpreadsheetImporter.importSpreadsheet(file, 'Sheet1')
      assertEquals(['ab', 'ok'], replaced.columnNames())
      assertEquals(['xy', 'keep'], replaced.row(0).toList())
      assertWorkbookXmlValid(file)
    }
  }

  @Test
  void testUnpairedSurrogatesAreDroppedConsistentlyAcrossPaths() {
    Matrix dirty = Matrix.builder()
        .rows([['x\uD800y', 'keep'], ['\uD83D\uDE00', 'pair']])
        .columnNames(['h\uDC00x', 'ok'])
        .types([Object, String])
        .build()
    ['.xlsx', '.ods'].each { String extension ->
      // create
      File created = File.createTempFile('matrix-surrogate', extension)
      created.delete()
      created.deleteOnExit()
      SpreadsheetWriter.write(dirty, created, 'Sheet1')
      Matrix back = SpreadsheetImporter.importSpreadsheet(created, 'Sheet1')
      assertEquals(['hx', 'ok'], back.columnNames())
      assertEquals(['xy', 'keep'], back.row(0).toList())
      assertEquals('😀', back[1, 0], 'complete surrogate pairs must survive')

      // append a new sheet
      File appended = File.createTempFile('matrix-surrogate', extension)
      appended.delete()
      appended.deleteOnExit()
      SpreadsheetWriter.write(DATA, appended, 'Sheet1')
      SpreadsheetWriter.writeSheets([dirty], appended, ['surrogates'])
      Matrix appendedBack = SpreadsheetImporter.importSpreadsheet(appended, 'surrogates')
      assertEquals(['hx', 'ok'], appendedBack.columnNames())
      assertEquals(['xy', 'keep'], appendedBack.row(0).toList())
      assertEquals('😀', appendedBack[1, 0])

      // replace an existing sheet
      SpreadsheetWriter.writeSheets([dirty], appended, ['sheet1'])
      Matrix replacedBack = SpreadsheetImporter.importSpreadsheet(appended, 'Sheet1')
      assertEquals(['hx', 'ok'], replacedBack.columnNames())
      assertEquals(['xy', 'keep'], replacedBack.row(0).toList())
      assertWorkbookXmlValid(appended)
    }
  }

  @Test
  void testCleanedRequestedNamesDriveCaseInsensitiveReplaceMatching() {
    Matrix spaced = Matrix.builder().data(ab: [1, 2]).build()
    Matrix ab = Matrix.builder().data(other: [7]).build()
    Matrix xy = Matrix.builder().data(third: [8]).build()
    Matrix sentinel = Matrix.builder().data(s: [5]).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-match', extension)
      file.delete()
      file.deleteOnExit()
      List<String> names = SpreadsheetWriter.writeSheets([spaced, ab, xy, sentinel], file, ['a b', 'AB', 'XY', 'sentinel'])
      assertEquals(['a b', 'AB', 'XY', 'sentinel'], names)

      // 'a' + U+0000 + 'b' cleans to 'ab' which case-insensitively matches existing 'AB',
      // retaining its stored spelling; 'a b' and the other sheets are untouched
      SpreadsheetWriter.write(DATA, file, 'a\u0000b')
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals(['a b', 'AB', 'XY', 'sentinel'], reader.sheetNames)
      }
      assertEquals(['a', 'b'], SpreadsheetImporter.importSpreadsheet(file, 'AB').columnNames())
      assertEquals([1, 2], SpreadsheetImporter.importSpreadsheet(file, 'a b')['ab']*.asType(Integer))

      // 'x' + U+0001 + 'y' cleans to 'xy' and replaces 'XY'
      SpreadsheetWriter.write(DATA, file, 'x\u0001y')
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals(['a b', 'AB', 'XY', 'sentinel'], reader.sheetNames)
      }
      assertEquals(['a', 'b'], SpreadsheetImporter.importSpreadsheet(file, 'XY').columnNames())

      // an absent cleaned name adds a new sheet and preserves every existing sheet
      SpreadsheetWriter.write(DATA, file, 'new\u0003name')
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals(['a b', 'AB', 'XY', 'sentinel', 'newname'], reader.sheetNames)
      }
      assertWorkbookXmlValid(file)
    }
  }

  @Test
  void testWriteFailureLeavesOriginalWorkbookBytesUnchanged() {
    // xlsx: corrupt workbook.xml fails the append before any bytes are replaced
    File xlsx = File.createTempFile('matrix-fail', '.xlsx')
    xlsx.delete()
    xlsx.deleteOnExit()
    SpreadsheetWriter.write(DATA, xlsx, 'Sheet1')
    File xlsxCorrupt = XlsxTestUtil.rewriteEntries(xlsx, ['xl/workbook.xml': 'this is not xml at all'])
    byte[] xlsxCorruptBytes = xlsxCorrupt.bytes
    assertThrows(Exception) {
      SpreadsheetWriter.write(DATA, xlsxCorrupt, 'Sheet1')
    }
    assertArrayEquals(xlsxCorruptBytes, xlsxCorrupt.bytes, 'original xlsx must be unchanged after failed append')

    // ods: corrupt content.xml fails the streaming rewrite; the original file must survive
    File ods = File.createTempFile('matrix-fail', '.ods')
    ods.delete()
    ods.deleteOnExit()
    SpreadsheetWriter.write(DATA, ods, 'Sheet1')
    File odsCorrupt = XlsxTestUtil.rewriteEntries(ods, ['content.xml': 'this is not xml at all'])
    byte[] odsCorruptBytes = odsCorrupt.bytes
    assertThrows(Exception) {
      SpreadsheetWriter.write(DATA, odsCorrupt, 'Sheet1')
    }
    assertArrayEquals(odsCorruptBytes, odsCorrupt.bytes, 'original ods must be unchanged after failed append')
  }

  @Test
  void testExactSpacedSheetNamesRoundTrip() {
    Matrix data = Matrix.builder().data(v: [42]).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-spaced', extension)
      file.delete()
      file.deleteOnExit()
      String returned = SpreadsheetWriter.write(data, file, ' Metrics ')
      assertEquals(' Metrics ', returned)
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals([' Metrics '], reader.sheetNames)
      }
      Matrix byName = SpreadsheetImporter.importSpreadsheet(file, ' Metrics ')
      assertEquals(' Metrics ', byName.matrixName)
      Matrix byNumber = SpreadsheetImporter.importSpreadsheet(file, 1)
      assertEquals(' Metrics ', byNumber.matrixName)
      assertEquals(42G, byName[0, 'v'])
    }
  }

  @Test
  void testWhitespaceOnlySheetNameRoundTripsThroughLibrary() {
    Matrix data = Matrix.builder().data(v: [7]).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-wsname', extension)
      file.delete()
      file.deleteOnExit()
      String returned = SpreadsheetWriter.write(data, file, ' ')
      assertEquals(' ', returned)
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals([' '], reader.sheetNames)
      }
      assertEquals(7G, SpreadsheetImporter.importSpreadsheet(file, ' ')[0, 'v'])
    }
  }

  @Test
  void testMissingSpacedSheetThrowsPerFormatException() {
    Matrix data = Matrix.builder().data(v: [1]).build()
    File ods = File.createTempFile('matrix-miss', '.ods')
    ods.delete()
    ods.deleteOnExit()
    SpreadsheetWriter.write(data, ods, ' Metrics ')
    assertThrows(se.alipsa.matrix.spreadsheet.fastods.FastOdsException) {
      SpreadsheetImporter.importSpreadsheet(ods, 'Metrics')
    }

    File xlsx = File.createTempFile('matrix-miss', '.xlsx')
    xlsx.delete()
    xlsx.deleteOnExit()
    SpreadsheetWriter.write(data, xlsx, ' Metrics ')
    assertThrows(NoSuchElementException) {
      SpreadsheetImporter.importSpreadsheet(xlsx, 'Metrics', 1, 2, 1, 1, true)
    }
  }

  @Test
  void testReplacingSpacedSheetUpdatesExistingTableBothFormats() {
    Matrix original = Matrix.builder().data(v: [1]).build()
    Matrix replacement = Matrix.builder().data(v: [2]).build()
    Matrix other = Matrix.builder().data(o: ['x']).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-replace-spaced', extension)
      file.delete()
      file.deleteOnExit()
      SpreadsheetWriter.writeSheets([original, other], file, [' Metrics ', 'Other'])

      // a case-varied request matches case-insensitively and retains the stored spelling
      List<String> returned = SpreadsheetWriter.writeSheets([replacement], file, [' metrics '])
      assertEquals([' Metrics '], returned)

      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals([' Metrics ', 'Other'], reader.sheetNames)
      }
      assertEquals(2G, SpreadsheetImporter.importSpreadsheet(file, ' Metrics ')[0, 'v'])
      assertEquals('x', SpreadsheetImporter.importSpreadsheet(file, 'Other')[0, 'o'])
      if (extension == '.ods') {
        assertEquals([' Metrics ', 'Other'], odsTableNames(file))
      }
    }
  }

  @Test
  void testReplacingUnspacedNameLeavesSpacedSiblingUntouched() {
    Matrix unspaced = Matrix.builder().data(v: [1]).build()
    Matrix spaced = Matrix.builder().data(w: [10]).build()
    Matrix replacement = Matrix.builder().data(v: [99]).build()
    ['.xlsx', '.ods'].each { String extension ->
      File file = File.createTempFile('matrix-siblings', extension)
      file.delete()
      file.deleteOnExit()
      SpreadsheetWriter.writeSheets([unspaced, spaced], file, ['Metrics', ' Metrics '])

      SpreadsheetWriter.writeSheets([replacement], file, ['metrics'])
      SpreadsheetReader.Factory.create(file).withCloseable { SpreadsheetReader reader ->
        assertEquals(['Metrics', ' Metrics '], reader.sheetNames)
      }
      assertEquals(99G, SpreadsheetImporter.importSpreadsheet(file, 'Metrics')[0, 'v'])
      assertEquals(10G, SpreadsheetImporter.importSpreadsheet(file, ' Metrics ')[0, 'w'])
      if (extension == '.ods') {
        assertEquals(['Metrics', ' Metrics '], odsTableNames(file))
      }
    }
  }

  private static List<String> odsTableNames(File file) {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance()
    factory.setNamespaceAware(true)
    se.alipsa.matrix.spreadsheet.XmlSecurityUtil.configureDocumentBuilderFactory(factory)
    org.w3c.dom.Document doc = factory.newDocumentBuilder()
        .parse(new org.xml.sax.InputSource(new StringReader(OdsTestUtil.readEntry(file, 'content.xml'))))
    org.w3c.dom.NodeList tables = doc.getElementsByTagNameNS('urn:oasis:names:tc:opendocument:xmlns:table:1.0', 'table')
    List<String> names = []
    for (int i = 0; i < tables.length; i++) {
      names.add(((org.w3c.dom.Element) tables.item(i)).getAttributeNS('urn:oasis:names:tc:opendocument:xmlns:table:1.0', 'name'))
    }
    names
  }

  private static void assertWorkbookXmlValid(File file) {
    if (file.name.endsWith('.ods')) {
      assertXmlValid(OdsTestUtil.readEntry(file, 'content.xml'))
      return
    }
    new java.util.zip.ZipFile(file).withCloseable { java.util.zip.ZipFile zip ->
      zip.entries().each { java.util.zip.ZipEntry entry ->
        if (entry.name.startsWith('xl/worksheets/') && entry.name.endsWith('.xml')) {
          assertXmlValid(new String(zip.getInputStream(entry).bytes, java.nio.charset.StandardCharsets.UTF_8))
        }
      }
    }
  }

  private static void assertXmlValid(String xml) {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance()
    factory.setNamespaceAware(true)
    se.alipsa.matrix.spreadsheet.XmlSecurityUtil.configureDocumentBuilderFactory(factory)
    factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new StringReader(xml)))
  }
}
