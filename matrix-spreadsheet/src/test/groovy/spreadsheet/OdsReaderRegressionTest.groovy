package spreadsheet

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNull

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetFormatProvider
import se.alipsa.matrix.spreadsheet.fastods.FOdsImporter
import se.alipsa.matrix.spreadsheet.fastods.Sheet
import se.alipsa.matrix.spreadsheet.fastods.reader.OdsDataReader

class OdsReaderRegressionTest {

  @Test
  void testSparseRowIsPaddedToHeaderWidth() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>y</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 1, 2, true)
    assertEquals(['x', 'y'], m.columnNames())
    assertEquals(1, m.rowCount())
    assertEquals('a', m[0, 0])
    assertNull(m[0, 1])
  }

  @Test
  void testMixedRowWidthsKeepFullSchema() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>y</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>b</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>c</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 3, 1, 2, true)
    assertEquals(['x', 'y'], m.columnNames())
    assertEquals(2, m.rowCount())
    assertEquals(['a', null], m.row(0).toList())
    assertEquals(['b', 'c'], m.row(1).toList())
  }

  @Test
  void testCompletelyEmptyDataRowIsPaddedWithNulls() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>y</text:p></table:table-cell>
        </table:table-row>
        <table:table-row/>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>b</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 3, 1, 2, true)
    assertEquals(2, m.rowCount())
    assertEquals([null, null], m.row(0).toList())
    assertEquals(['a', 'b'], m.row(1).toList())
  }

  @Test
  void testShortHeaderFollowedByWiderData() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>b</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 1, 2, true)
    assertEquals(2, m.columnCount())
    assertEquals('x', m.columnNames()[0])
    assertEquals('a', m[0, 0])
    assertEquals('b', m[0, 1])
  }

  @Test
  void testHeaderOnlySelectionKeepsSchema() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>y</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 1, 1, 2, true)
    assertEquals(0, m.rowCount())
    assertEquals(2, m.columnCount())
    assertEquals(['x', 'y'], m.columnNames())
  }

  @Test
  void testEmptySelectionKeepsRequestedColumnSchema() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>y</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
          <table:table-cell office:value-type="float" office:value="2"/>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="3"/>
          <table:table-cell office:value-type="float" office:value="4"/>
        </table:table-row>
      </table:table>'''))
    [true, false].each { boolean firstRowAsColNames ->
      Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 6, 8, 'A', 'B', firstRowAsColNames)
      assertEquals(0, m.rowCount(), "rowCount for firstRowAsColNames=${firstRowAsColNames}")
      assertEquals(2, m.columnCount(), "columnCount for firstRowAsColNames=${firstRowAsColNames}")
      assertEquals(['c1', 'c2'], m.columnNames())
      // column lookup by position must work on the empty matrix
      assertEquals(0, m.column(0).size())
      assertEquals(0, m.column(1).size())
    }
  }

  @Test
  void testHeaderlessSparseRowsUseGeneratedNames() {    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>b</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>c</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 1, 2, false)
    assertEquals(['c1', 'c2'], m.columnNames())
    assertEquals(['a', null], m.row(0).toList())
    assertEquals(['b', 'c'], m.row(1).toList())
  }

  @Test
  void testSubrangeStartingAfterColumnAPadsCorrectly() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>skip</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>y</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>skip</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 'B', 'C', true)
    assertEquals(['x', 'y'], m.columnNames())
    assertEquals(1, m.rowCount())
    assertEquals(['a', null], m.row(0).toList())
  }

  @Test
  void testSparseRowsThroughFormatProvider() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>y</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>a</text:p></table:table-cell>
        </table:table-row>
      </table:table>'''))
    Matrix m = new SpreadsheetFormatProvider().read(ods,
        [sheetName: 'Sheet1', startRow: 1, endRow: 2, startColumn: 'A', endColumn: 'B', firstRowAsColNames: true])
    assertEquals(['x', 'y'], m.columnNames())
    assertEquals(1, m.rowCount())
    assertEquals('a', m[0, 0])
    assertNull(m[0, 1])
  }

  @Test
  void testDuplicateOdsHeadersAreUniquifiedWithoutHidingValues() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>x</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>x1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
          <table:table-cell office:value-type="float" office:value="2"/>
          <table:table-cell office:value-type="float" office:value="3"/>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 1, 3, true)
    // the duplicate gets x2 because the real x1 header keeps its name
    assertEquals(['x', 'x2', 'x1'], m.columnNames())
    assertEquals(['1', '2', '3'], m.row(0)*.toPlainString())
    assertEquals(2G, m[0, 'x2'])
    assertEquals(3G, m[0, 'x1'])
  }

  @Test
  void testBlankAndWhitespaceOdsHeadersGetRelativeGeneratedNames() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell/><table:table-cell/>
          <table:table-cell office:value-type="string"><text:p>  </text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>keep</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell/><table:table-cell/>
          <table:table-cell office:value-type="float" office:value="1"/>
          <table:table-cell office:value-type="float" office:value="2"/>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 3, 4, true)
    assertEquals(['c1', 'keep'], m.columnNames())

    Matrix headerless = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 3, 4, false)
    assertEquals(['c1', 'c2'], headerless.columnNames())
  }

  @Test
  void testGeneratedOdsNamesDoNotCollideWithExplicitHeaders() {
    File ods = OdsTestUtil.createOds(OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell/>
          <table:table-cell office:value-type="string"><text:p>c1</text:p></table:table-cell>
        </table:table-row>
        <table:table-row>
          <table:table-cell office:value-type="float" office:value="1"/>
          <table:table-cell office:value-type="float" office:value="2"/>
        </table:table-row>
      </table:table>'''))
    Matrix m = FOdsImporter.create().importSpreadsheet(ods.absolutePath, 'Sheet1', 1, 2, 1, 2, true)
    // the real 'c1' header keeps its name; the generated name for the blank skips past it
    assertEquals(['c2', 'c1'], m.columnNames())
    assertEquals(1G, m[0, 'c2'])
    assertEquals(2G, m[0, 'c1'])
  }

  @Test
  void testAnnotationsDoNotLeakIntoCellTextAndHeadingsAreRetained() {
    String xml = OdsTestUtil.contentXml('''
      <table:table table:name="Sheet1">
        <table:table-row>
          <table:table-cell office:value-type="string"><office:annotation><dc:creator>per</dc:creator><text:p>a comment</text:p></office:annotation><text:p>value</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:p>line1</text:p><text:p>line2</text:p></table:table-cell>
          <table:table-cell office:value-type="string" xmlns:ext="urn:example:ext"><ext:annotation><text:p>kept</text:p></ext:annotation><text:p>v</text:p></table:table-cell>
          <table:table-cell office:value-type="string"><text:h>heading</text:h></table:table-cell>
        </table:table-row>
      </table:table>''')
    OdsTestUtil.createOds(xml).withInputStream { InputStream input ->
      Sheet sheet = OdsDataReader.create().readOds(input, 'Sheet1', 1, 1, 1, 4)
      assertEquals('value', sheet[0][0])
      assertEquals('line1\nline2', sheet[0][1])
      assertEquals('kept\nv', sheet[0][2])
      assertEquals('heading', sheet[0][3])
    }
  }

}
