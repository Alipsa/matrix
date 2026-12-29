import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.sql.SqlDialect
import se.alipsa.matrix.sql.SqlIdentifier

class SqlIdentifierTest {

  @Test
  void testQuoteEscapesEmbeddedQuotes() {
    assertEquals('"quote "" col"', SqlIdentifier.quote('quote " col'))
  }

  @Test
  void testQuoteRequiresIdentifier() {
    assertThrows(IllegalArgumentException) {
      SqlIdentifier.quote(null)
    }
    assertThrows(IllegalArgumentException) {
      SqlIdentifier.quote('')
    }
    assertThrows(IllegalArgumentException) {
      SqlIdentifier.quote('  ')
    }
  }

  @Test
  void testConstraintNameNormalizesSpecialCharacters() {
    assertEquals('"pk_odd_table_name"', SqlIdentifier.constraintName('pk', 'odd table-name*'))
  }

  @Test
  void testRenderTableQuotesReservedWords() {
    [
        'SELECT',
        'user',
        'key',
        'constraint',
        'timestamp',
        'value'
    ].each { String keyword ->
      assertEquals("\"$keyword\"", SqlIdentifier.renderTable(keyword))
    }
  }

  @Test
  void testRenderTableKeepsSimpleNamesUnquotedForCompatibility() {
    assertEquals('plain_table', SqlIdentifier.renderTable('plain_table'))
  }

  @Test
  void testRenderTableQuotesNamesThatNeedQuoting() {
    assertEquals('"my table"', SqlIdentifier.renderTable('my table'))
    assertEquals('"quote "" table"', SqlIdentifier.renderTable('quote " table'))
  }

  @Test
  void testRenderTableCanBeForcedUnquoted() {
    assertEquals('select', SqlIdentifier.renderTable('select', false))
  }

  @Test
  void testBacktickDialectQuoteAndEscaping() {
    SqlDialect mysql = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    assertEquals('`plain`', SqlIdentifier.quote('plain', mysql))
    assertEquals('`a``b`', SqlIdentifier.quote('a`b', mysql))
    assertEquals('`a"b`', SqlIdentifier.quote('a"b', mysql))
    assertEquals('`a``b`', SqlIdentifier.render('a`b', mysql))
    assertEquals('`a``b`', SqlIdentifier.render('a`b', true, mysql))
    assertEquals('a`b', SqlIdentifier.render('a`b', false, mysql))
    assertEquals('`with`', SqlIdentifier.render('with', mysql))
    assertEquals('with', SqlIdentifier.render('with', false, mysql))
  }

  @Test
  void testDialectAwareRenderTableAndRenderAll() {
    SqlDialect mysql = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    SqlDialect standard = SqlDialect.standard()

    assertEquals('plainTable', SqlIdentifier.renderTable('plainTable', mysql))
    assertEquals('duration', SqlIdentifier.renderTable('duration', true, mysql))
    assertEquals('mtcars', SqlIdentifier.renderTable('mtcars', mysql))
    assertEquals('`WITH`', SqlIdentifier.renderTable('WITH', true, mysql))
    assertEquals('"with"', SqlIdentifier.renderTable('with', true, standard))
    assertEquals('with', SqlIdentifier.renderTable('with', false, mysql))
    assertEquals('`with`', SqlIdentifier.renderTable('with', true, mysql))
    assertEquals('with', SqlIdentifier.renderTable('with', false, standard))
    assertEquals('`my table`', SqlIdentifier.renderTable('my table', true, mysql))
    assertEquals('`a``b`', SqlIdentifier.renderTable('a`b', true, mysql))

    assertEquals(['`id`', '`name`'], SqlIdentifier.renderAll(['id', 'name'], mysql))
    assertEquals(['`id`', '`name`'], SqlIdentifier.renderAll(['id', 'name'], true, mysql))
    assertEquals(['id', 'name'], SqlIdentifier.renderAll(['id', 'name'], false, mysql))
    assertEquals(['id', 'name'], SqlIdentifier.renderAll(['id', 'name'], false, standard))
  }

  @Test
  void testDialectAwareConstraintName() {
    SqlDialect mysql = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    assertEquals('`pk_odd_table_name`', SqlIdentifier.constraintName('pk', 'odd table-name*', mysql))
    assertEquals('`pk_odd_table_name`', SqlIdentifier.constraintName('pk', 'odd table-name*', true, mysql))
    assertEquals('pk_odd_table_name', SqlIdentifier.constraintName('pk', 'odd table-name*', false, mysql))
    assertEquals('"pk_odd_table_name"', SqlIdentifier.constraintName('pk', 'odd table-name*', true, SqlDialect.standard()))
  }
}
