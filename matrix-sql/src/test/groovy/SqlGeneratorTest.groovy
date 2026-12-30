import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertThrows

import org.junit.jupiter.api.Test

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.sql.SqlDialect
import se.alipsa.matrix.sql.SqlGenerator

class SqlGeneratorTest {

  @Test
  void testDeprecatedPreparedUpdateSqlOverloadPreservesQuoteChoice() {
    assertEquals(
        'update people set "name" = ? where "id" = ?',
        SqlGenerator.createPreparedUpdateSql('people', ['name'], ['id'], true)
    )
    assertEquals(
        'update people set name = ? where id = ?',
        SqlGenerator.createPreparedUpdateSql('people', ['name'], ['id'], false)
    )
  }

  @Test
  void testStoredColumnMapReportsMissingRowColumn() {
    Row row = Matrix.builder('row').data([id: [1], name: ['Alice']]).types(int, String).build().row(0)

    IllegalArgumentException exception = assertThrows(IllegalArgumentException) {
      SqlGenerator.createPreparedUpdate('people', row, ['id'] as String[], [id: 'ID'])
    }
    assertEquals('No stored column name mapping for row column: name', exception.message)
  }

  @Test
  void testPreparedUpdateReportsMatchColumnMissingFromRow() {
    Row row = Matrix.builder('row').data([id: [1], name: ['Alice']]).types(int, String).build().row(0)

    IllegalArgumentException exception = assertThrows(IllegalArgumentException) {
      SqlGenerator.createPreparedUpdate('people', row, ['nosuchcol'] as String[])
    }
    assertEquals('No row column found for match column: nosuchcol', exception.message)
  }

  @Test
  void testPreparedUpdateCarriesItsParameterColumnOrder() {
    Row row = Matrix.builder('row').data([name: ['Alice'], id: [1], status: ['active']])
        .types(String, int, String)
        .build()
        .row(0)

    SqlGenerator.PreparedUpdate prepared = SqlGenerator.createPreparedUpdate(
        'people', row, ['id'] as String[]
    )

    assertEquals(['name', 'status'], prepared.updateColumns)
    assertEquals(['id'], prepared.matchColumns)
    assertEquals(['Alice', 'active', 1], prepared.values)
  }

  @Test
  void testPreparedUpdateResolvesStoredMatchColumnSpelling() {
    Row row = Matrix.builder('row').data([id: [1], name: ['Alice']]).types(int, String).build().row(0)

    SqlGenerator.PreparedUpdate prepared = SqlGenerator.createPreparedUpdate(
        'PEOPLE', row, ['ID'] as String[], [id: 'ID', name: 'NAME']
    )

    assertEquals('update "PEOPLE" set "NAME" = ? where "ID" = ?', prepared.sql)
    assertEquals(['name'], prepared.updateColumns)
    assertEquals(['id'], prepared.matchColumns)
    assertEquals(['Alice', 1], prepared.values)
  }

  @Test
  void testPreparedUpdateRejectsDuplicateResolvedMatchColumns() {
    Row row = Matrix.builder('row').data([id: [1], name: ['Alice']]).types(int, String).build().row(0)

    IllegalArgumentException exception = assertThrows(IllegalArgumentException) {
      SqlGenerator.createPreparedUpdate(
          'PEOPLE', row, ['id', 'ID'] as String[], [id: 'ID', name: 'NAME']
      )
    }

    assertEquals('Match columns resolve to duplicate row column(s): id', exception.message)
  }

  @Test
  void testInsertSqlWithDialectAndAddQuotes() {
    SqlDialect mysql = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    Matrix table = Matrix.builder('with').data(['id': [1], 'name': ['A']]).types(int, String).build()

    assertEquals('insert into `with` ( `id`, `name` ) values ( ?, ? ) ',
        SqlGenerator.createPreparedInsertSql('with', table, mysql))
    assertEquals('insert into `with` ( `id`, `name` ) values ( ?, ? ) ',
        SqlGenerator.createPreparedInsertSql('with', table, true, mysql))
    assertEquals('insert into with ( id, name ) values ( ?, ? ) ',
        SqlGenerator.createPreparedInsertSql('with', table, false, mysql))

    Row row = table.row(0)
    assertEquals('insert into `with` ( `id`, `name` ) values ( ?, ? ) ',
        SqlGenerator.createPreparedInsertSql('with', row, mysql))
    assertEquals('insert into `with` ( `id`, `name` ) values ( ?, ? ) ',
        SqlGenerator.createPreparedInsertSql('with', row, true, mysql))
    assertEquals('insert into with ( id, name ) values ( ?, ? ) ',
        SqlGenerator.createPreparedInsertSql('with', row, false, mysql))
  }

  @Test
  void testStoredInsertSqlQuotesExactStoredNamesInOrder() {
    SqlDialect mysql = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    String sql = SqlGenerator.createPreparedStoredInsertSql('My`Table', ['COL_B', 'COL A'], mysql)
    assertEquals('insert into `My``Table` ( `COL_B`, `COL A` ) values ( ?, ? ) ', sql)

    String stdSql = SqlGenerator.createPreparedStoredInsertSql('MiXeD', ['B', 'A'], null)
    assertEquals('insert into "MiXeD" ( "B", "A" ) values ( ?, ? ) ', stdSql)
  }

  @Test
  void testUpdateSqlWithDialectAndStoredMappingsPreservesPlaceholderOrder() {
    SqlDialect mysql = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    Row row = Matrix.builder('row').data([id: [1], name: ['Alice'], extra: ['x']])
        .types(int, String, String).build().row(0)

    SqlGenerator.PreparedUpdate stored = SqlGenerator.createPreparedUpdate(
        'PEOPLE', row, ['ID'] as String[], [id: 'ID', name: 'NAME', extra: 'EXTRA'], mysql)
    assertEquals('update `PEOPLE` set `NAME` = ?, `EXTRA` = ? where `ID` = ?', stored.sql)
    assertEquals(['name', 'extra', 'id'], stored.updateColumns + stored.matchColumns)
    assertEquals(['Alice', 'x', 1], stored.values)

    assertEquals('update people set `name` = ? where `id` = ?',
        SqlGenerator.createPreparedUpdateSql('people', ['name'], ['id'], true, mysql))
    assertEquals('update people set name = ? where id = ?',
        SqlGenerator.createPreparedUpdateSql('people', ['name'], ['id'], false, mysql))
    assertEquals('update people set `name` = ? where `id` = ?',
        SqlGenerator.createPreparedUpdateSql('people', ['name'], ['id'], mysql))

    SqlGenerator.PreparedUpdate plainDialect = SqlGenerator.createPreparedUpdate(
        'with', row, ['id'] as String[], mysql)
    assertEquals('update `with` set `name` = ?, `extra` = ? where `id` = ?', plainDialect.sql)
  }
}
