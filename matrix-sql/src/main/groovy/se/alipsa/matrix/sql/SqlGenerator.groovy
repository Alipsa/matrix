package se.alipsa.matrix.sql

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row

/**
 * Generates prepared SQL statements (INSERT, UPDATE) for {@link Matrix} and {@link Row} data.
 * Methods without a {@link SqlDialect} argument default to {@link SqlDialect#standard()}.
 */
class SqlGenerator {

  private static final String COMMA_SEP = ', '
  private static final String PLACEHOLDER = '?'
  private static final String VALUES_CLAUSE = ' ) values ( '
  private static final String CLOSE_PAREN = ' ) '
  private static final String INSERT_INTO = 'insert into '
  private static final String UPDATE_SET = 'update '
  private static final String WHERE_CLAUSE = ' where '
  private static final String AND_SEPARATOR = ' and '

  /**
   * Prepared update statement details.
   */
  static class PreparedUpdate {

    final String sql
    final List<Object> values
    final List<String> updateColumns
    final List<String> matchColumns

    /**
     * Create prepared update details with the row column order used for parameter binding.
     *
     * @param sql the SQL statement
     * @param values the ordered parameter values
     * @param updateColumns row columns used by the SET clause, in placeholder order
     * @param matchColumns row columns used by the WHERE clause, in placeholder order
     */
    PreparedUpdate(
        String sql,
        List<Object> values,
        List<String> updateColumns,
        List<String> matchColumns
    ) {
      this.sql = sql
      this.values = values
      this.updateColumns = updateColumns.asImmutable()
      this.matchColumns = matchColumns.asImmutable()
    }

  }

  /**
   * Create a prepared update statement (with placeholders) and parameter values using standard dialect.
   *
   * @param tableName the table name
   * @param row the row containing the values to update and match on
   * @param matchColumnName the row column(s) to match in the WHERE clause, matched case-insensitively
   * @return a PreparedUpdate with sql and values
   */
  static PreparedUpdate createPreparedUpdate(String tableName, Row row, String[] matchColumnName) {
    createPreparedUpdate(tableName, row, matchColumnName, SqlDialect.standard())
  }

  /**
   * Create a prepared update statement (with placeholders) and parameter values using a dialect.
   *
   * @param tableName the table name
   * @param row the row containing the values to update and match on
   * @param matchColumnName the row column(s) to match in the WHERE clause, matched case-insensitively
   * @param dialect the SQL dialect for identifier quoting and escaping; null defaults to standard
   * @return a PreparedUpdate with sql and values
   */
  static PreparedUpdate createPreparedUpdate(
      String tableName,
      Row row,
      String[] matchColumnName,
      SqlDialect dialect
  ) {
    Map<String, String> columnNames = row.columnNames().collectEntries { String column -> [(column): column] }
    createPreparedUpdateInternal(tableName, row, matchColumnName, columnNames, false, dialect)
  }

  /**
   * Create a prepared update statement using database-resolved identifier spellings and standard dialect.
   *
   * @param tableName the stored table name
   * @param row the row containing the values to update and match on
   * @param matchColumnName the row or stored column name(s) to match in the WHERE clause,
   *                        matched case-insensitively
   * @param storedColumnNames row column names mapped to their stored database spellings
   * @return a PreparedUpdate with sql and values
   */
  static PreparedUpdate createPreparedUpdate(
      String tableName,
      Row row,
      String[] matchColumnName,
      Map<String, String> storedColumnNames
  ) {
    createPreparedUpdate(tableName, row, matchColumnName, storedColumnNames, SqlDialect.standard())
  }

  /**
   * Create a prepared update statement using database-resolved identifier spellings and a dialect.
   * Stored table and column names are quoted with the dialect's quote character so mixed-case and
   * folded spellings match exactly. Placeholder and parameter order follows the row column order.
   *
   * @param tableName the stored table name
   * @param row the row containing the values to update and match on
   * @param matchColumnName the row or stored column name(s) to match in the WHERE clause,
   *                        matched case-insensitively
   * @param storedColumnNames row column names mapped to their stored database spellings
   * @param dialect the SQL dialect supplying the quote character; null defaults to standard dialect
   * @return a PreparedUpdate with sql and values
   */
  static PreparedUpdate createPreparedUpdate(
      String tableName,
      Row row,
      String[] matchColumnName,
      Map<String, String> storedColumnNames,
      SqlDialect dialect
  ) {
    createPreparedUpdateInternal(tableName, row, matchColumnName, storedColumnNames, true, dialect)
  }

  private static PreparedUpdate createPreparedUpdateInternal(
      String tableName,
      Row row,
      String[] matchColumnName,
      Map<String, String> storedColumnNames,
      boolean storedTableName,
      SqlDialect dialect
  ) {
    if (matchColumnName == null || matchColumnName.length == 0) {
      throw new IllegalArgumentException('matchColumnName is required')
    }
    if (storedColumnNames == null) {
      throw new IllegalArgumentException('storedColumnNames is required')
    }
    SqlDialect effectiveDialect = dialect ?: SqlDialect.standard()
    List<String> matchColumns = resolveMatchColumns(row.columnNames(), matchColumnName.toList(), storedColumnNames)
    List<String> updateColumns = updateColumnNames(row.columnNames(), matchColumns)
    if (updateColumns.isEmpty()) {
      throw new IllegalArgumentException('No columns left to update after excluding match columns')
    }
    (row.columnNames() + matchColumns).unique().each { String column ->
      if (!storedColumnNames.containsKey(column) || storedColumnNames[column] == null || storedColumnNames[column].isBlank()) {
        throw new IllegalArgumentException("No stored column name mapping for row column: $column")
      }
    }
    List<String> storedUpdateColumns = updateColumns.collect { storedColumnNames[it] }
    List<String> storedMatchColumns = matchColumns.collect { storedColumnNames[it] }
    String sql = createPreparedUpdateSqlInternal(
        tableName, storedUpdateColumns, storedMatchColumns, true, storedTableName, effectiveDialect)
    List<Object> values = updateValues(row, updateColumns, matchColumns)
    new PreparedUpdate(sql, values, updateColumns, matchColumns)
  }

  private static List<String> resolveMatchColumns(
      List<String> rowColumnNames,
      List<String> requestedMatchColumns,
      Map<String, String> storedColumnNames
  ) {
    List<String> resolvedMatchColumns = requestedMatchColumns.collect { String requestedColumn ->
      String exactMatch = rowColumnNames.find { it == requestedColumn }
      if (exactMatch != null) {
        return exactMatch
      }
      List<String> matches = rowColumnNames.findAll { String rowColumn ->
        rowColumn.equalsIgnoreCase(requestedColumn)
            || storedColumnNames[rowColumn]?.equalsIgnoreCase(requestedColumn)
      }
      if (matches.isEmpty()) {
        throw new IllegalArgumentException("No row column found for match column: $requestedColumn")
      }
      if (matches.size() > 1) {
        throw new IllegalArgumentException(
            "Match column $requestedColumn is ambiguous; matches row columns: ${matches.join(COMMA_SEP)}")
      }
      matches.first()
    }
    Map<String, List<String>> groupedMatchColumns = resolvedMatchColumns.groupBy { String column -> column }
    List<String> duplicates = groupedMatchColumns.findAll { String column, List<String> matches ->
      matches.size() > 1
    }.keySet().toList()
    if (!duplicates.isEmpty()) {
      throw new IllegalArgumentException(
          "Match columns resolve to duplicate row column(s): ${duplicates.join(COMMA_SEP)}")
    }
    resolvedMatchColumns
  }

  /**
   * Create a prepared update statement (with placeholders), quoting columns and rendering simple table names unquoted.
   *
   * @param tableName the table name
   * @param updateColumns columns to update in the SET clause
   * @param matchColumns columns to match in the WHERE clause
   * @return the SQL update statement with placeholders
   */
  static String createPreparedUpdateSql(String tableName, List<String> updateColumns, List<String> matchColumns) {
    createPreparedUpdateSql(tableName, updateColumns, matchColumns, true, SqlDialect.standard())
  }

  /**
   * Create a prepared update statement (with placeholders) using a dialect, quoting columns and
   * rendering simple table names unquoted unless they are keywords.
   *
   * @param tableName the table name
   * @param updateColumns columns to update in the SET clause
   * @param matchColumns columns to match in the WHERE clause
   * @param dialect the SQL dialect for quoting; null defaults to standard dialect
   * @return the SQL update statement with placeholders
   */
  static String createPreparedUpdateSql(
      String tableName,
      List<String> updateColumns,
      List<String> matchColumns,
      SqlDialect dialect
  ) {
    createPreparedUpdateSql(tableName, updateColumns, matchColumns, true, dialect)
  }

  /**
   * Create a prepared update statement (with placeholders), optionally quoting identifiers with standard dialect.
   *
   * @param tableName the table name
   * @param updateColumns columns to update in the SET clause
   * @param matchColumns columns to match in the WHERE clause
   * @param addQuotes whether to quote identifiers
   * @return the SQL update statement with placeholders
   * @deprecated Prefer {@link #createPreparedUpdateSql(String, List, List)}, which always quotes identifiers
   */
  @Deprecated
  static String createPreparedUpdateSql(
      String tableName,
      List<String> updateColumns,
      List<String> matchColumns,
      boolean addQuotes
  ) {
    createPreparedUpdateSql(tableName, updateColumns, matchColumns, addQuotes, SqlDialect.standard())
  }

  /**
   * Create a prepared update statement (with placeholders), optionally quoting identifiers with a dialect.
   *
   * @param tableName the table name
   * @param updateColumns columns to update in the SET clause
   * @param matchColumns columns to match in the WHERE clause
   * @param addQuotes whether to quote identifiers
   * @param dialect the SQL dialect for quoting; null defaults to standard dialect
   * @return the SQL update statement with placeholders
   */
  static String createPreparedUpdateSql(
      String tableName,
      List<String> updateColumns,
      List<String> matchColumns,
      boolean addQuotes,
      SqlDialect dialect
  ) {
    createPreparedUpdateSqlInternal(tableName, updateColumns, matchColumns, addQuotes, false, dialect)
  }

  private static String createPreparedUpdateSqlInternal(
      String tableName,
      List<String> updateColumns,
      List<String> matchColumns,
      boolean addQuotes,
      boolean quoteTableUnconditionally,
      SqlDialect dialect
  ) {
    SqlDialect effectiveDialect = dialect ?: SqlDialect.standard()
    String renderedTableName = quoteTableUnconditionally
        ? effectiveDialect.quote(tableName)
        : SqlIdentifier.renderTable(tableName, addQuotes, effectiveDialect)
    StringBuilder sql = new StringBuilder(UPDATE_SET).append(renderedTableName).append(' set ')
    sql.append(updateColumns.collect { String column ->
      "${SqlIdentifier.render(column, addQuotes, effectiveDialect)} = $PLACEHOLDER"
    }.join(COMMA_SEP))
    sql.append(WHERE_CLAUSE)
    sql.append(matchColumns.collect { String column ->
      "${SqlIdentifier.render(column, addQuotes, effectiveDialect)} = $PLACEHOLDER"
    }.join(AND_SEPARATOR))
    sql.toString()
  }

  /**
   * Determine the columns to update, excluding match columns.
   *
   * @param columnNames all column names
   * @param matchColumns columns to exclude from updates
   * @return update column names
   */
  static List<String> updateColumnNames(List<String> columnNames, List<String> matchColumns) {
    List<String> updateColumns = [] + columnNames
    updateColumns.removeAll(matchColumns)
    updateColumns
  }

  /**
   * Build the ordered parameter values for an update statement.
   *
   * @param row the row containing values
   * @param updateColumns columns to update
   * @param matchColumns columns to match
   * @return ordered list of parameter values
   */
  static List<Object> updateValues(Row row, List<String> updateColumns, List<String> matchColumns) {
    List<Object> values = []
    updateColumns.each { values.add(row[it]) }
    matchColumns.each { values.add(row[it]) }
    values
  }

  /**
   * Create a prepared INSERT statement for a Matrix using standard dialect double quotes.
   *
   * @param tableName the target table name
   * @param table the Matrix whose column names and order define placeholders
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Matrix table) {
    createPreparedInsertSql(tableName, table, true, SqlDialect.standard())
  }

  /**
   * Create a prepared INSERT statement for a Matrix, optionally quoting identifiers with standard dialect.
   *
   * @param tableName the target table name
   * @param table the Matrix whose column names and order define placeholders
   * @param addQuotes true to quote identifiers, false to render them unquoted
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Matrix table, boolean addQuotes) {
    createPreparedInsertSql(tableName, table, addQuotes, SqlDialect.standard())
  }

  /**
   * Create a prepared INSERT statement for a Matrix quoted with a dialect (addQuotes defaults to true).
   *
   * @param tableName the target table name
   * @param table the Matrix whose column names and order define placeholders
   * @param dialect the SQL dialect for quoting; null defaults to standard dialect
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Matrix table, SqlDialect dialect) {
    createPreparedInsertSql(tableName, table, true, dialect)
  }

  /**
   * Create a prepared INSERT statement for a Matrix with dialect and quote choice.
   *
   * @param tableName the target table name
   * @param table the Matrix whose column names and order define placeholders
   * @param addQuotes true to quote identifiers, false to render them unquoted (never quotes when false)
   * @param dialect the SQL dialect for quoting; null defaults to standard dialect
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Matrix table, boolean addQuotes, SqlDialect dialect) {
    createPreparedInsertSql(tableName, table.columnNames(), addQuotes, dialect)
  }

  /**
   * Create a prepared INSERT statement for a Row using standard dialect double quotes.
   *
   * @param tableName the target table name
   * @param row the Row whose column names and order define placeholders
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Row row) {
    createPreparedInsertSql(tableName, row, true, SqlDialect.standard())
  }

  /**
   * Create a prepared INSERT statement for a Row, optionally quoting identifiers with standard dialect.
   *
   * @param tableName the target table name
   * @param row the Row whose column names and order define placeholders
   * @param addQuotes true to quote identifiers, false to render them unquoted
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Row row, boolean addQuotes) {
    createPreparedInsertSql(tableName, row, addQuotes, SqlDialect.standard())
  }

  /**
   * Create a prepared INSERT statement for a Row quoted with a dialect (addQuotes defaults to true).
   *
   * @param tableName the target table name
   * @param row the Row whose column names and order define placeholders
   * @param dialect the SQL dialect for quoting; null defaults to standard dialect
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Row row, SqlDialect dialect) {
    createPreparedInsertSql(tableName, row, true, dialect)
  }

  /**
   * Create a prepared INSERT statement for a Row with dialect and quote choice.
   *
   * @param tableName the target table name
   * @param row the Row whose column names and order define placeholders
   * @param addQuotes true to quote identifiers, false to render them unquoted (never quotes when false)
   * @param dialect the SQL dialect for quoting; null defaults to standard dialect
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(String tableName, Row row, boolean addQuotes, SqlDialect dialect) {
    createPreparedInsertSql(tableName, row.columnNames(), addQuotes, dialect)
  }

  /**
   * Create a prepared INSERT statement from an explicit column-name list using a dialect.
   * Placeholders are emitted in the order of {@code columnNames}.
   *
   * @param tableName the target table name
   * @param columnNames column names in placeholder order
   * @param addQuotes true to quote identifiers with the dialect, false to render them unquoted
   * @param dialect the SQL dialect for quoting; null defaults to standard dialect
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedInsertSql(
      String tableName,
      List<String> columnNames,
      boolean addQuotes,
      SqlDialect dialect
  ) {
    SqlDialect effectiveDialect = dialect ?: SqlDialect.standard()
    String renderedColumns = SqlIdentifier.renderAll(columnNames, addQuotes, effectiveDialect).join(COMMA_SEP)
    buildInsertSql(SqlIdentifier.renderTable(tableName, addQuotes, effectiveDialect), renderedColumns, columnNames.size())
  }

  /**
   * Create a prepared INSERT statement using exact database-stored table and column spellings,
   * always quoting them with the dialect's quote character so case-folded or mixed-case stored names
   * match exactly. Values must be bound in the order of {@code storedColumnNames}.
   *
   * @param storedTableName exact stored table name from metadata
   * @param storedColumnNames exact stored column names in placeholder order
   * @param dialect the SQL dialect supplying quote character and escaping; null defaults to standard
   * @return the SQL insert statement with placeholders
   */
  static String createPreparedStoredInsertSql(
      String storedTableName,
      List<String> storedColumnNames,
      SqlDialect dialect
  ) {
    SqlDialect effectiveDialect = dialect ?: SqlDialect.standard()
    String renderedColumns = storedColumnNames.collect { String column ->
      effectiveDialect.quote(column)
    }.join(COMMA_SEP)
    buildInsertSql(effectiveDialect.quote(storedTableName), renderedColumns, storedColumnNames.size())
  }

  private static String buildInsertSql(String renderedTable, String renderedColumns, int columnCount) {
    String placeholders = ([PLACEHOLDER] * columnCount).join(COMMA_SEP)
    "${INSERT_INTO}${renderedTable} ( ${renderedColumns}${VALUES_CLAUSE}${placeholders}${CLOSE_PAREN}"
  }
}
