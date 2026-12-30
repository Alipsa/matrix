package se.alipsa.matrix.sql

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.core.util.Logger

import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.SQLException

/**
 * Immutable SQL dialect context holding the identifier quote string and keyword set
 * used by generated SQL in {@link MatrixSql}, {@link MatrixDbUtil}, {@link SqlGenerator}, and
 * {@link SqlIdentifier}.
 * <p>
 * Quote strings escape embedded occurrences by doubling them (for example {@code "a""b"} or
 * {@code `a``b`}). Keyword matching is locale-independent ({@link Locale#ROOT}). Keyword sets
 * always include the SQL-standard baseline ({@link #STANDARD_KEYWORDS}) unioned with any
 * provider-specific keywords or, for rule-3 metadata fallback, JDBC vendor keywords. These broader
 * lists include non-reserved words; automatic table quoting uses only the standard baseline.
 * <p>
 * Dialect precedence when resolving through {@link MatrixSql} is:
 * <ol>
 * <li>Explicit non-{@code UNKNOWN} {@link DataBaseProvider} (rule 1): provider quote style and
 * provider keywords, never JDBC {@code getIdentifierQuoteString()}.</li>
 * <li>{@link DataBaseProvider#fromUrl(String)} of the {@code ConnectionInfo} URL when not
 * {@code UNKNOWN} (rule 2): URL-derived provider dialect, also used for H2 {@code ;MODE=} URLs.</li>
 * <li>When a live {@link Connection} was supplied without a provider or URL provider, JDBC
 * metadata ({@code getIdentifierQuoteString()}, product-name vendor keywords, and
 * {@code getSQLKeywords()} unioned with the SQL-standard baseline), cached per instance
 * (rule 3). When only a lazy {@code ConnectionInfo} with an unrecognized URL exists, the
 * standard SQL fallback dialect is used for both {@code createDdl()} and connected SQL so
 * {@code createDdl()} never opens a connection.</li>
 * <li>If rule-3 metadata reports a null or blank {@code getIdentifierQuoteString()}, {@code "}
 * is used for explicit {@code quote} calls while {@code addQuotes=false} and simple-name
 * {@code renderTable} stay unquoted. A driver truly lacking identifier-quoting support may
 * still reject quoted identifiers at execution time (rule 4).</li>
 * </ol>
 */
final class SqlDialect {

  private static final Logger log = Logger.getLogger(SqlDialect)

  public static final String DOUBLE_QUOTE = '"'
  public static final String BACKTICK = '`'
  private static final String SIMPLE_IDENTIFIER_PATTERN = /[A-Za-z_][A-Za-z0-9_]*/
  private static final String UNDERSCORE = '_'
  private static final Set<String> BACKTICK_PROVIDERS = [DataBaseProvider.MYSQL, DataBaseProvider.MARIADB] as Set

  private static final List<String> STANDARD_KEYWORD_LIST = [
      'ADD', 'ALL', 'ALTER', 'AND', 'ANY', 'AS', 'ASC', 'BETWEEN', 'BY', 'CASCADE',
      'CASE', 'CHECK', 'COLUMN', 'COMMIT', 'CONSTRAINT', 'CREATE', 'CROSS', 'CURRENT',
      'CURRENT_DATE', 'CURRENT_ROLE', 'CURRENT_TIME', 'CURRENT_TIMESTAMP', 'CURRENT_USER',
      'DATABASE', 'DATE', 'DEFAULT', 'DELETE', 'DESC', 'DISTINCT', 'DROP', 'ELSE', 'END',
      'ESCAPE', 'EVERY', 'EXCEPT', 'EXISTS', 'FALSE', 'FETCH', 'FILTER', 'FOREIGN', 'FOR',
      'FROM', 'FULL', 'GROUP', 'GROUPS', 'HAVING', 'IN', 'INDEX', 'INNER', 'INSERT',
      'INTERSECT', 'INTO', 'IS', 'JOIN', 'KEY', 'LATERAL', 'LEFT', 'LIKE', 'LIMIT', 'MERGE',
      'NATURAL', 'NOT', 'NULL', 'NULLS', 'OFFSET', 'ON', 'ONLY', 'OR', 'ORDER', 'OUTER',
      'OVER', 'PRIMARY', 'RANGE', 'RECURSIVE', 'REFERENCES', 'RIGHT', 'ROLLBACK', 'ROWS',
      'SCHEMA', 'SELECT', 'SESSION_USER', 'SET', 'SIMILAR', 'SOME', 'SYSTEM_USER', 'TABLE',
      'THEN', 'TIME', 'TIMESTAMP', 'TRUE', 'TYPE', 'UNION', 'UPDATE', 'USER', 'USING',
      'VALUE', 'VALUES', 'VIEW', 'WHEN', 'WHERE', 'WINDOW', 'WITH', 'LOCALTIME',
      'LOCALTIMESTAMP'
  ]
  private static final List<String> SEQUENCE_WORDS = ['SEQUENCE', 'NEXTVAL', 'CURRVAL']
  private static final List<String> TRUNCATE_RENAME_WORDS = ['TRUNCATE', 'RENAME', 'COMMENT']
  private static final List<String> ROUTINE_WORDS = ['TRIGGER', 'PROCEDURE', 'FUNCTION']
  private static final List<String> IDENTITY_WORDS = ['GENERATED', 'ALWAYS', 'IDENTITY']
  private static final List<String> START_MINMAX_WORDS = ['START', 'INCREMENT', 'MINVALUE', 'MAXVALUE']
  private static final List<String> TOP_WORDS = ['TOP']

  public static final Set<String> STANDARD_KEYWORDS =
      Collections.unmodifiableSet(new LinkedHashSet<>(STANDARD_KEYWORD_LIST))

  public static final Map<DataBaseProvider, Set<String>> PROVIDER_KEYWORDS = buildProviderKeywords()

  private static final SqlDialect STANDARD = new SqlDialect(DOUBLE_QUOTE, null)

  private final String quoteString
  private final Set<String> keywordSet

  /**
   * Create a dialect with the given identifier quote string and keyword set. The SQL-standard
   * keyword baseline is always included. Keywords are normalized with {@link Locale#ROOT}.
   *
   * @param quote the identifier quote string (double quote or backtick); null or blank
   *               falls back to double quote {@code "}
   * @param keywords additional dialect keywords to union with the SQL-standard baseline; may be null
   */
  SqlDialect(String quote, Collection<String> keywords) {
    this.quoteString = quote == null || quote.isBlank() ? DOUBLE_QUOTE : quote
    Set<String> combined = new LinkedHashSet<>(STANDARD_KEYWORDS)
    if (keywords != null) {
      keywords.findAll { String kw -> kw != null && !kw.isBlank() }
          .each { String kw -> combined.add(kw.toUpperCase(Locale.ROOT)) }
    }
    this.keywordSet = Collections.unmodifiableSet(combined)
  }

  /**
   * Standard SQL fallback dialect: double-quote identifier quoting and the SQL-standard keyword baseline.
   *
   * @return the standard SQL dialect
   */
  static SqlDialect standard() {
    STANDARD
  }

  /**
   * Dialect for an explicit database provider (rule 1): backticks for MySQL and MariaDB, double quotes
   * otherwise, plus the provider's vendor keyword set unioned with the SQL-standard baseline.
   * {@code null} or {@code UNKNOWN} returns {@link #standard()}.
   *
   * @param provider the database provider; may be null or {@code UNKNOWN}
   * @return the immutable dialect for that provider
   */
  static SqlDialect forProvider(DataBaseProvider provider) {
    if (provider == null || provider == DataBaseProvider.UNKNOWN) {
      return standard()
    }
    String quote = BACKTICK_PROVIDERS.contains(provider) ? BACKTICK : DOUBLE_QUOTE
    new SqlDialect(quote, PROVIDER_KEYWORDS.get(provider))
  }

  /**
   * Resolve a rule-3 metadata dialect from a live connection's JDBC metadata. Reads
   * {@code getIdentifierQuoteString()}, maps {@code getDatabaseProductName()} to vendor keywords
   * when recognizable, and unions {@code getSQLKeywords()} with the SQL-standard baseline.
   * Null or blank metadata quote strings fall back to double quote (rule 4). Never opens a new
   * connection; a null connection returns {@link #standard()}.
   *
   * @param connection an already-open database connection, or null
   * @return the resolved metadata dialect
   * @throws SQLException if reading identifier quote or product metadata fails
   */
  static SqlDialect fromConnection(Connection connection) throws SQLException {
    if (connection == null) {
      return standard()
    }
    return fromMetaData(connection.getMetaData())
  }

  /**
   * Resolve a rule-3 metadata dialect from JDBC {@link DatabaseMetaData} using rule-4 quote fallback.
   *
   * @param metadata the JDBC metadata, or null for the standard dialect
   * @return the resolved metadata dialect
   * @throws SQLException if reading identifier quote or product metadata fails
   */
  static SqlDialect fromMetaData(DatabaseMetaData metadata) throws SQLException {
    if (metadata == null) {
      return standard()
    }
    String quote = metadata.getIdentifierQuoteString()
    Set<String> vendorKeywords = new LinkedHashSet<>()
    DataBaseProvider productProvider = providerForProductName(metadata.getDatabaseProductName())
    Set<String> providerKeywords = PROVIDER_KEYWORDS.get(productProvider)
    if (providerKeywords != null) {
      vendorKeywords.addAll(providerKeywords)
    }
    try {
      String sqlKeywords = metadata.getSQLKeywords()
      if (sqlKeywords != null) {
        (sqlKeywords.split(',')*.trim())
            .findAll { String kw -> !kw.isEmpty() }
            .each { String kw -> vendorKeywords.add(kw) }
      }
    } catch (SQLException e) {
      log.debug("getSQLKeywords() unavailable; using standard baseline with known vendor keywords: ${e.message}")
    }
    new SqlDialect(quote, vendorKeywords)
  }

  /**
   * Map a JDBC {@code getDatabaseProductName()} value to a known {@link DataBaseProvider}.
   *
   * @param productName the product name reported by JDBC metadata; may be null
   * @return the matching provider, or {@link DataBaseProvider#UNKNOWN} if unrecognized
   */
  static DataBaseProvider providerForProductName(String productName) {
    if (productName == null || productName.isBlank()) {
      return DataBaseProvider.UNKNOWN
    }
    String lc = productName.toLowerCase(Locale.ROOT)
    if (lc.contains('mariadb')) {
      return DataBaseProvider.MARIADB
    }
    if (lc.contains('mysql')) {
      return DataBaseProvider.MYSQL
    }
    if (lc.contains('hsql')) {
      return DataBaseProvider.HSQLDB
    }
    if (lc.contains('h2')) {
      return DataBaseProvider.H2
    }
    if (lc.contains('postgres')) {
      return DataBaseProvider.POSTGRESQL
    }
    if (lc.contains('derby')) {
      return DataBaseProvider.DERBY
    }
    if (lc.contains('oracle')) {
      return DataBaseProvider.ORACLE
    }
    if (lc.contains('sql server') || lc.contains('mssql')) {
      return DataBaseProvider.MSSQL
    }
    if (lc.contains('db2')) {
      return DataBaseProvider.DB2
    }
    if (lc.contains('sqlite')) {
      return DataBaseProvider.SQLLITE
    }
    if (lc.contains('informix')) {
      return DataBaseProvider.INFORMIX
    }
    if (lc.contains('snowflake')) {
      return DataBaseProvider.SNOWFLAKE
    }
    if (lc.contains('hive')) {
      return DataBaseProvider.HIVE
    }
    if (lc.contains('teradata')) {
      return DataBaseProvider.TERADATA
    }
    if (lc.contains('sybase')) {
      return DataBaseProvider.SYBASE
    }
    if (lc.contains('hana')) {
      return DataBaseProvider.SAP_HANA
    }
    return DataBaseProvider.UNKNOWN
  }

  /**
   * @return the identifier quote string (never null or blank)
   */
  String getQuote() {
    quoteString
  }

  /**
   * @return the immutable, uppercase keyword set (always includes the SQL-standard baseline)
   */
  Set<String> getKeywords() {
    keywordSet
  }

  /**
   * Quote an identifier with this dialect's quote string, doubling embedded quote strings.
   *
   * @param identifier the identifier to quote (non-blank)
   * @return the quoted identifier
   */
  String quote(String identifier) {
    String value = requireIdentifier(identifier)
    "${quoteString}${value.replace(quoteString, quoteString + quoteString)}${quoteString}"
  }

  /**
   * Render an identifier, quoting it with this dialect when {@code addQuotes} is true and rendering
   * it verbatim (never quoting, even for keywords) when false.
   *
   * @param identifier the identifier to render (non-blank)
   * @param addQuotes true to quote with this dialect's quote string, false to render unquoted
   * @return the rendered identifier
   */
  String render(String identifier, boolean addQuotes) {
    String value = requireIdentifier(identifier)
    addQuotes ? quote(value) : value
  }

  /**
   * Render a table identifier. Simple non-keyword table names are left unquoted so raw SQL queries
   * such as {@code select * from myTable} keep working; names with spaces, punctuation, embedded
   * quotes, or names in the SQL-standard baseline are quoted. Vendor keyword lists
   * are descriptive and do not determine table quoting because they include non-reserved words. With {@code addQuotes=false} always
   * renders unquoted.
   *
   * @param tableName the table name to render (non-blank)
   * @param addQuotes true to quote when needed, false to always render unquoted
   * @return the rendered table identifier
   */
  String renderTable(String tableName, boolean addQuotes) {
    String value = requireIdentifier(tableName)
    addQuotes && requiresQuoting(value) ? quote(value) : value
  }

  /**
   * Render a collection of identifiers using this dialect.
   *
   * @param identifiers the identifiers to render
   * @param addQuotes true to quote all identifiers, false to render them unquoted
   * @return the list of rendered identifiers
   */
  List<String> renderAll(Collection<String> identifiers, boolean addQuotes) {
    identifiers.collect { String identifier -> render(identifier, addQuotes) }
  }

  /**
   * Build a constraint name from a prefix and table name, normalizing punctuation to underscores,
   * rendered with this dialect.
   *
   * @param prefix the constraint prefix
   * @param tableName the table name
   * @param addQuotes true to quote the constraint identifier, false to leave it unquoted
   * @return the rendered constraint name
   */
  String constraintName(String prefix, String tableName, boolean addQuotes) {
    String normalized = "${requireIdentifier(prefix)}${UNDERSCORE}${requireIdentifier(tableName)}"
        .replaceAll(/[^A-Za-z0-9_]/, UNDERSCORE)
        .replaceAll(/_+/, UNDERSCORE)
        .replaceAll(/^_+|_+$/, '')
    render(normalized, addQuotes)
  }

  /**
   * Check whether a word belongs to this dialect's keyword set (case-insensitive, locale-independent).
   *
   * @param word the word to test; may be null
   * @return true if the word is a keyword in this dialect
   */
  boolean isKeyword(String word) {
    word != null && keywordSet.contains(word.toUpperCase(Locale.ROOT))
  }

  /**
   * Check whether a table identifier needs quoting in this dialect (non-simple identifier or standard-baseline keyword).
   *
   * @param identifier the identifier to check (non-blank)
   * @return true if {@link #renderTable(String, boolean)} would quote it when {@code addQuotes=true}
   */
  boolean requiresQuoting(String identifier) {
    String value = requireIdentifier(identifier)
    !(value ==~ SIMPLE_IDENTIFIER_PATTERN) || STANDARD_KEYWORDS.contains(value.toUpperCase(Locale.ROOT))
  }

  @Override
  String toString() {
    "SqlDialect(quote='${quoteString}', keywords=${keywordSet.size()})"
  }

  private static String requireIdentifier(String identifier) {
    if (identifier == null || identifier.isBlank()) {
      throw new IllegalArgumentException("SQL identifier is required but was '$identifier'")
    }
    identifier
  }

  private static Map<DataBaseProvider, Set<String>> buildProviderKeywords() {
    Map<DataBaseProvider, Set<String>> map = [:]
    map[DataBaseProvider.MYSQL] = words([
        'AUTO_INCREMENT', 'UNSIGNED', 'ZEROFILL', 'ENUM', 'ENGINE', 'CHARSET', 'COLLATE',
        'CHANGE', 'MODIFY', 'LOCK', 'UNLOCK', 'SHOW', 'DESCRIBE', 'EXPLAIN', 'USE', 'REPLACE',
        'BLOB', 'TINYINT', 'MEDIUMINT', 'INT', 'DATETIME', 'YEAR', 'DOUBLE', 'FLOAT', 'BINARY',
        'VARBINARY', 'MEDIUMTEXT', 'LONGTEXT', 'COLLATION', 'FORMAT', 'DELIMITER'
    ], SEQUENCE_WORDS, TRUNCATE_RENAME_WORDS)
    map[DataBaseProvider.MARIADB] = words([
        'VIRTUAL', 'PERSISTENT', 'INVISIBLE'
    ], map[DataBaseProvider.MYSQL].toList(), SEQUENCE_WORDS, TRUNCATE_RENAME_WORDS)
    map[DataBaseProvider.POSTGRESQL] = words([
        'RETURNING', 'ILIKE', 'SERIAL', 'BIGSERIAL', 'JSONB', 'BYTEA', 'VACUUM', 'ANALYZE',
        'CONCURRENTLY', 'MATERIALIZED', 'ARRAY', 'FREEZE', 'VERBOSE', 'REPLICA', 'LISTEN',
        'NOTIFY', 'UNLISTEN', 'RESET', 'CHARACTER'
    ], SEQUENCE_WORDS, TRUNCATE_RENAME_WORDS, ROUTINE_WORDS)
    map[DataBaseProvider.H2] = words([
        'QUALIFY', 'IFNULL', 'DECODE', 'DUAL', 'CATALOG', 'SCHEMAS', 'INDEXES',
        'MEMORY', 'CACHED', 'GLOBAL', 'LOCAL', 'TEMPORARY', 'TEMP', 'SELECTIVITY', 'CASEWHEN'
    ], SEQUENCE_WORDS, TRUNCATE_RENAME_WORDS, TOP_WORDS)
    map[DataBaseProvider.DERBY] = words([
        'OPTIMIZE', 'UR', 'CS', 'RS', 'RR', 'LOCKSIZE', 'ROWLOCK', 'TABLELOCK', 'CYCLE', 'CACHE'
    ], SEQUENCE_WORDS, IDENTITY_WORDS, START_MINMAX_WORDS, ROUTINE_WORDS, TRUNCATE_RENAME_WORDS)
    map[DataBaseProvider.ORACLE] = words([
        'ROWNUM', 'ROWID', 'SYSDATE', 'MINUS', 'NVL', 'TO_CHAR', 'TO_DATE', 'TO_NUMBER',
        'VARCHAR2', 'NUMBER', 'CLOB', 'TABLESPACE', 'PCTFREE', 'PCTUSED', 'STORAGE',
        'EXTENTS', 'SEGMENT', 'MAXEXTENTS', 'INITIAL', 'PCTINCREASE', 'PUBLIC', 'PRIVILEGES',
        'ROLES', 'ROLE', 'IDENTIFIED', 'PASSWORD', 'ACCOUNT', 'PROFILE', 'NOLOGGING',
        'LOGGING', 'PARALLEL', 'NOPARALLEL', 'NOCACHE', 'PACKAGE', 'BODY'
    ], SEQUENCE_WORDS, TRUNCATE_RENAME_WORDS)
    map[DataBaseProvider.MSSQL] = words([
        'NVARCHAR', 'NTEXT', 'DATETIME2', 'DATETIMEOFFSET', 'SMALLDATETIME', 'MONEY',
        'SMALLMONEY', 'UNIQUEIDENTIFIER', 'GETDATE', 'SYSDATETIME', 'ISNULL', 'GO', 'EXEC',
        'EXECUTE', 'DECLARE', 'PRINT', 'RAISERROR', 'THROW', 'TRY', 'CATCH', 'TRANSACTION',
        'TRAN', 'CLUSTERED', 'NONCLUSTERED', 'NOLOCK', 'UPDLOCK', 'TABLOCK', 'PIVOT', 'UNPIVOT',
        'APPLY', 'OUTPUT', 'INSERTED', 'DELETED', 'INCLUDE', 'MAXDOP', 'REBUILD', 'ONLINE'
    ], TRUNCATE_RENAME_WORDS, TOP_WORDS)
    map[DataBaseProvider.DB2] = words([
        'CURRENT_SERVER', 'CURRENT_PATH', 'CURRENT_TIMEZONE', 'CURRENT_SCHEMA',
        'DAYS', 'MONTHS', 'YEARS', 'MICROSECONDS', 'MILLISECONDS', 'SECONDS', 'MINUTES', 'HOURS',
        'INLINE', 'MODE', 'FENCED', 'UNFENCED', 'DETERMINISTIC', 'CALLED', 'CALL', 'SIGNAL',
        'SQLSTATE', 'SQLCODE', 'MESSAGE_TEXT', 'CCSID'
    ], IDENTITY_WORDS, START_MINMAX_WORDS)
    map[DataBaseProvider.HSQLDB] = words([
        'TEXT', 'BLOCKSIZE', 'SCALE', 'RESTART'
    ], SEQUENCE_WORDS, IDENTITY_WORDS, TRUNCATE_RENAME_WORDS, TOP_WORDS)
    map[DataBaseProvider.SQLLITE] = words([
        'AUTOINCREMENT', 'GLOB', 'REGEXP', 'MATCH', 'ABORT', 'FAIL', 'IGNORE', 'RAISE',
        'ATTACH', 'DETACH', 'PRAGMA', 'REINDEX'
    ])
    return Collections.unmodifiableMap(map)
  }

  private static Set<String> words(List<String> base, List<String>... extras) {
    Set<String> result = new LinkedHashSet<>(base)
    extras.each { List<String> extra -> result.addAll(extra) }
    Collections.unmodifiableSet(result)
  }
}
