package test.alipsa.groovy.matrix.tablesaw

import static org.junit.jupiter.api.Assertions.assertThrows

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tech.tablesaw.api.ColumnType
import tech.tablesaw.api.IntColumn
import tech.tablesaw.api.StringColumn
import tech.tablesaw.api.Table
import tech.tablesaw.io.RuntimeIOException
import tech.tablesaw.io.ods.OdsReadOptions
import tech.tablesaw.io.ods.OdsWriteOptions
import tech.tablesaw.io.xml.XmlReadOptions
import tech.tablesaw.io.xml.XmlWriteOptions

import java.nio.charset.StandardCharsets
import java.nio.file.Path

class IoPolishTest {

  private static final String LATIN1 = 'ISO-8859-1'

  @TempDir
  Path tempDir

  private File file(String name) {
    tempDir.resolve(name).toFile()
  }

  private static byte[] xml(String declaration, String value, String encoding) {
    "$declaration<table><tr><td name=\"s\">$value</td></tr></table>".toString().getBytes(encoding)
  }

  private static Object firstValue(XmlReadOptions.Builder builder) {
    Table.read().usingOptions(builder.build()).column(0).get(0)
  }

  @Test
  void odsWithoutTableNameUsesSheet1() {
    [null, '', '  '].eachWithIndex { String name, int i ->
      File target = file("n${i}.ods")
      Table table = Table.create(IntColumn.create('x', [1] as int[]))
      table.setName(name)
      table.write().toFile(target)
      assert new com.github.miachm.sods.SpreadSheet(target).sheets*.name == ['Sheet1']
    }
  }

  @Test
  void odsHeaderOnlySheetKeepsColumns() {
    File target = file('empty.ods')
    Table.create('t', IntColumn.create('i'), StringColumn.create('s')).write().toFile(target)

    Table plain = Table.read().file(target)
    assert plain.rowCount() == 0
    assert plain.columnNames() == ['i', 's']
    assert plain.types().toList() == [ColumnType.STRING, ColumnType.STRING]

    def all = OdsReadOptions.builder(target).columnTypes([ColumnType.INTEGER, ColumnType.STRING] as ColumnType[])
    assert Table.read().usingOptions(all.build()).types().toList() == [ColumnType.INTEGER, ColumnType.STRING]
    def byName = OdsReadOptions.builder(target).columnTypesPartial([i: ColumnType.LONG])
    assert Table.read().usingOptions(byName.build()).types().toList() == [ColumnType.LONG, ColumnType.STRING]
  }

  @Test
  void xmlZeroRowTableStaysColumnless() {
    File target = file('empty.xml')
    Table.create('t', IntColumn.create('i')).write().toFile(target)
    assert Table.read().file(target).columnCount() == 0
  }

  @Test
  void xmlByteSourcesHonourDeclaredEncoding() {
    byte[] bytes = xml("<?xml version=\"1.0\" encoding=\"$LATIN1\"?>", 'Åsa', LATIN1)
    File target = file('latin.xml')
    target.bytes = bytes
    assert firstValue(XmlReadOptions.builder(target)) == 'Åsa'
    assert firstValue(XmlReadOptions.builder(new ByteArrayInputStream(bytes))) == 'Åsa'
    assert firstValue(XmlReadOptions.builder(target.toURI().toURL())) == 'Åsa'
  }

  @Test
  void xmlCharsetOverridesUndeclaredEncoding() {
    File target = file('undeclared.xml')
    target.bytes = xml('', 'Åsa', LATIN1)
    assert firstValue(XmlReadOptions.builder(target).charset(StandardCharsets.ISO_8859_1)) == 'Åsa'
    File bom = file('bom.xml')
    bom.bytes = xml('\uFEFF', 'Åsa', 'UTF-8')
    assert firstValue(XmlReadOptions.builder(bom)) == 'Åsa'
    assert firstValue(XmlReadOptions.builder(bom).charset(StandardCharsets.UTF_8)) == 'Åsa'
  }

  @Test
  void xmlCharsetOverrideRejectsMalformedBytes() {
    // 0xC3 0x28 is not valid UTF-8, early in the document and far beyond the first decoder buffer
    byte[] invalid = [0xC3 as byte, 0x28 as byte]
    ['', 'x' * 100_000].each { padding ->
      def bytes = new ByteArrayOutputStream()
      bytes.write("<table><tr><td name=\"s\">$padding".toString().getBytes('UTF-8'))
      bytes.write(invalid)
      bytes.write('</td></tr></table>'.getBytes('UTF-8'))
      def builder = XmlReadOptions.builder(new ByteArrayInputStream(bytes.toByteArray()))
          .charset(StandardCharsets.UTF_8)
      assertThrows(RuntimeIOException) { Table.read().usingOptions(builder.build()) }
    }
  }

  @Test
  void xmlCharsetCannotBeCombinedWithReader() {
    def builder = XmlReadOptions.builder(new StringReader('<table/>')).charset(StandardCharsets.UTF_8)
    assertThrows(IllegalArgumentException) { builder.build() }
  }

  @Test
  void xmlWriteRejectsCharactersXmlCannotHold() {
    File target = file('invalid.xml')
    [
        'table name': Table.create('a\u0001', StringColumn.create('s', ['x'] as String[])),
        'column 0': Table.create('t', StringColumn.create('a\u0002b', ['x'] as String[])),
        "column 's' at row 1": Table.create('t', StringColumn.create('s', ['x', 'y\u0000'] as String[])),
        "column 's' at row 0": Table.create('t', StringColumn.create('s', [String.valueOf(0xD800 as char)] as String[]))
    ].each { where, table ->
      def error = assertThrows(IllegalArgumentException, {
        table.write().usingOptions(XmlWriteOptions.builder(target).build())
      }, where)
      assert error.message.contains(where): error.message
      assert !target.exists()
    }
    Table valid = Table.create('t', StringColumn.create('s', ['a\t\n b \uD83D\uDE00'] as String[]))
    valid.write().toFile(target)
    assert Table.read().file(target).column(0).get(0) == 'a\t\n b \uD83D\uDE00'
  }

  @Test
  void odsWriteRejectsCharactersXmlCannotHold() {
    File target = file('invalid.ods')
    [
        'table name': Table.create('a\u0001', StringColumn.create('s', ['x'] as String[])),
        'column 0': Table.create('t', StringColumn.create('a\u0002b', ['x'] as String[])),
        "column 's' at row 1": Table.create('t', StringColumn.create('s', ['x', 'y\u0000'] as String[]))
    ].each { where, table ->
      def error = assertThrows(IllegalArgumentException, {
        table.write().usingOptions(OdsWriteOptions.builder(target).build())
      }, where)
      assert error.message.contains(where): error.message
      assert !target.exists()
    }
  }
}
