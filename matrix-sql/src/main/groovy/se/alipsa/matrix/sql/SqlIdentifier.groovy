package se.alipsa.matrix.sql

/**
 * Utility methods for rendering SQL identifiers in generated statements. Methods without an explicit
 * {@link SqlDialect} argument use {@link SqlDialect#standard()} (double quotes and the SQL-standard
 * keyword baseline); methods taking a {@link SqlDialect} use that dialect's quote string and keywords.
 */
class SqlIdentifier {

  /**
   * Quote an identifier with standard SQL double quotes, doubling embedded double quotes.
   *
   * @param identifier the identifier to quote
   * @return the quoted identifier
   */
  static String quote(String identifier) {
    quote(identifier, SqlDialect.standard())
  }

  /**
   * Quote an identifier with the given dialect's quote string, doubling embedded quote strings.
   *
   * @param identifier the identifier to quote
   * @param dialect the SQL dialect supplying the quote string; defaults to standard if null
   * @return the quoted identifier
   */
  static String quote(String identifier, SqlDialect dialect) {
    effectiveDialect(dialect).quote(identifier)
  }

  /**
   * Render an identifier, optionally quoted with standard double quotes.
   *
   * @param identifier the identifier to render
   * @param addQuotes true to quote the identifier (default true), false to render it unquoted
   * @return a rendered SQL identifier
   */
  static String render(String identifier, boolean addQuotes = true) {
    render(identifier, addQuotes, SqlDialect.standard())
  }

  /**
   * Render an identifier quoted with the given dialect (same as {@code render(identifier, true, dialect)}).
   *
   * @param identifier the identifier to render
   * @param dialect the SQL dialect; null falls back to standard dialect
   * @return a rendered SQL identifier
   */
  static String render(String identifier, SqlDialect dialect) {
    render(identifier, true, dialect)
  }

  /**
   * Render an identifier with this dialect's quoting rules. When {@code addQuotes} is false the
   * identifier is always rendered unquoted, even if it is a reserved keyword.
   *
   * @param identifier the identifier to render
   * @param addQuotes true to quote the identifier, false to render it unquoted
   * @param dialect the SQL dialect supplying quote character and escaping; null falls back to standard
   * @return a rendered SQL identifier
   */
  static String render(String identifier, boolean addQuotes, SqlDialect dialect) {
    effectiveDialect(dialect).render(identifier, addQuotes)
  }

  /**
   * Render a table identifier using standard SQL double quotes. Simple table names are intentionally
   * left unquoted for source compatibility with existing callers that create a table and later query
   * it with raw SQL such as {@code select * from myTable}. Table names containing spaces, punctuation,
   * reserved words, or embedded quotes are quoted.
   *
   * @param tableName the table name to render
   * @param addQuotes true to quote when needed (default true), false to always render unquoted
   * @return a rendered table identifier
   */
  static String renderTable(String tableName, boolean addQuotes = true) {
    renderTable(tableName, addQuotes, SqlDialect.standard())
  }

  /**
   * Render a table identifier with the given dialect (same as {@code renderTable(tableName, true, dialect)}).
   *
   * @param tableName the table name to render
   * @param dialect the SQL dialect supplying quote style and keyword set; null falls back to standard
   * @return a rendered table identifier
   */
  static String renderTable(String tableName, SqlDialect dialect) {
    renderTable(tableName, true, dialect)
  }

  /**
   * Render a table identifier with the given dialect. Simple names are left unquoted unless they are
   * keywords in the dialect's keyword set or contain characters requiring quotes. When {@code addQuotes}
   * is false, always renders unquoted.
   *
   * @param tableName the table name to render
   * @param addQuotes true to quote when needed, false to always render unquoted
   * @param dialect the SQL dialect supplying quote style and keyword set; null falls back to standard
   * @return a rendered table identifier
   */
  static String renderTable(String tableName, boolean addQuotes, SqlDialect dialect) {
    effectiveDialect(dialect).renderTable(tableName, addQuotes)
  }

  /**
   * Render multiple identifiers with standard double quotes.
   *
   * @param identifiers the identifiers to render
   * @param addQuotes true to quote identifiers (default true), false to render them unquoted
   * @return a list of rendered SQL identifiers
   */
  static List<String> renderAll(Collection<String> identifiers, boolean addQuotes = true) {
    renderAll(identifiers, addQuotes, SqlDialect.standard())
  }

  /**
   * Render multiple identifiers quoted with the given dialect (same as {@code renderAll(identifiers, true, dialect)}).
   *
   * @param identifiers the identifiers to render
   * @param dialect the SQL dialect; null falls back to standard dialect
   * @return a list of rendered SQL identifiers
   */
  static List<String> renderAll(Collection<String> identifiers, SqlDialect dialect) {
    renderAll(identifiers, true, dialect)
  }

  /**
   * Render multiple identifiers using the given dialect and quote flag.
   *
   * @param identifiers the identifiers to render
   * @param addQuotes true to quote identifiers, false to render them unquoted
   * @param dialect the SQL dialect; null falls back to standard dialect
   * @return a list of rendered SQL identifiers
   */
  static List<String> renderAll(Collection<String> identifiers, boolean addQuotes, SqlDialect dialect) {
    effectiveDialect(dialect).renderAll(identifiers, addQuotes)
  }

  /**
   * Create a constraint identifier from a prefix and table name using standard double quotes.
   *
   * @param prefix the constraint prefix
   * @param tableName the table name
   * @param addQuotes true to quote the generated constraint name (default true)
   * @return a rendered constraint identifier
   */
  static String constraintName(String prefix, String tableName, boolean addQuotes = true) {
    constraintName(prefix, tableName, addQuotes, SqlDialect.standard())
  }

  /**
   * Create a constraint identifier quoted with the given dialect (same as {@code constraintName(prefix, tableName, true, dialect)}).
   *
   * @param prefix the constraint prefix
   * @param tableName the table name
   * @param dialect the SQL dialect; null falls back to standard dialect
   * @return a rendered constraint identifier
   */
  static String constraintName(String prefix, String tableName, SqlDialect dialect) {
    constraintName(prefix, tableName, true, dialect)
  }

  /**
   * Create a constraint identifier from a prefix and table name rendered with the given dialect.
   *
   * @param prefix the constraint prefix
   * @param tableName the table name
   * @param addQuotes true to quote the generated constraint name, false to render it unquoted
   * @param dialect the SQL dialect supplying quote string and escaping; null falls back to standard
   * @return a rendered constraint identifier
   */
  static String constraintName(String prefix, String tableName, boolean addQuotes, SqlDialect dialect) {
    effectiveDialect(dialect).constraintName(prefix, tableName, addQuotes)
  }

  private static SqlDialect effectiveDialect(SqlDialect dialect) {
    dialect ?: SqlDialect.standard()
  }
}
