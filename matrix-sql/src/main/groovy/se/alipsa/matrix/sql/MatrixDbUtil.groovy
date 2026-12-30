package se.alipsa.matrix.sql

import static se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper.getDECIMAL_PRECISION
import static se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper.getDECIMAL_SCALE
import static se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper.getVARCHAR_SIZE

import groovy.transform.CompileDynamic
import groovy.transform.PackageScope

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.core.util.DecimalColumnProfile
import se.alipsa.matrix.core.util.Logger

import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Statement

/**
 * Utility class for creating tables and inserting data from Matrix objects into a database.
 */
class MatrixDbUtil {

  static final int DEFAULT_VARCHAR_SIZE = 255
  static final int DEFAULT_DECIMAL_PRECISION = 38
  static final int DEFAULT_DECIMAL_SCALE = 10
  /**
   * Default number of rows to scan when sizing columns for DDL generation without executing/inserting
   * anything (e.g. {@link MatrixSql#createDdl(Matrix, boolean, int...)}). Do not use this to cap a
   * scan that is immediately followed by an insert of the full table - a column sized from fewer
   * rows than are actually inserted can be too narrow for a later row.
   */
  static final int DEFAULT_SCAN_ROWS = 100

  private static final String COL_TABLE_NAME = 'TABLE_NAME'
  private static final String COL_TABLE_SCHEMA = 'TABLE_SCHEM'
  private static final String COL_TABLE_CATALOG = 'TABLE_CAT'
  private static final String COL_COLUMN_NAME = 'COLUMN_NAME'
  private static final String COMMA_SEPARATOR = ', '
  private static final String UNDERSCORE = '_'
  private static final String PERCENT = '%'
  private static final String[] TABLE_TYPES = ['TABLE', 'BASE TABLE'] as String[]

  private static final Logger log = Logger.getLogger(MatrixDbUtil)

  private static final Map<Connection, ConnectionMetadataCache> TABLE_METADATA_CACHE = new WeakHashMap<>()

  private static final String OP_INSERT = 'insert'
  private static final String PK_PREFIX = 'pk'

  SqlTypeMapper mapper
  private final SqlDialect dialectContext
  private final boolean cacheConnectionLocation
  private Connection locationConnection
  private ConnectionLocation cachedLocation
  private long locationGeneration

  /**
   * Create a MatrixDbUtil using a type mapper without a declared dialect. Methods receiving a
   * {@link Connection} resolve their dialect from that connection's JDBC metadata (rule 3/4) and
   * cache it per connection; connection-free methods use {@link SqlDialect#standard()} unless
   * an explicit dialect/provider overload is used.
   *
   * @param mapper the SQL type mapper to use
   */
  MatrixDbUtil(SqlTypeMapper mapper) {
    this(mapper, null)
  }

  /**
   * Create a MatrixDbUtil with an explicit dialect context (for example resolved by
   * {@link MatrixSql} via the dialect precedence rules). A non-null {@code dialectContext} is used
   * for all calls on this instance; when null, calls receiving a {@link Connection} use per-connection
   * metadata dialect and connection-free calls use the standard fallback dialect.
   *
   * @param mapper the SQL type mapper to use
   * @param dialectContext resolved dialect context, or null to resolve per connection
   */
  MatrixDbUtil(SqlTypeMapper mapper, SqlDialect dialectContext) {
    this(mapper, dialectContext, false)
  }

  private MatrixDbUtil(SqlTypeMapper mapper, SqlDialect dialectContext, boolean cacheConnectionLocation) {
    this.mapper = mapper
    this.dialectContext = dialectContext
    this.cacheConnectionLocation = cacheConnectionLocation
  }

  /**
   * Create MatrixSql's internal utility with lazy, per-instance location caching.
   *
   * @param mapper SQL type mapper
   * @param dialectContext resolved dialect, or null to resolve from the connection
   * @return the utility whose location cache follows shared metadata invalidation
   */
  @PackageScope
  static MatrixDbUtil forMatrixSql(SqlTypeMapper mapper, SqlDialect dialectContext) {
    new MatrixDbUtil(mapper, dialectContext, true)
  }

  /**
   * Create a MatrixDbUtil for an explicit database provider (rule 1). All generated SQL uses that
   * provider's dialect ({@link SqlDialect#forProvider(DataBaseProvider)}) regardless of JDBC metadata
   * quote string. A null or {@code UNKNOWN} provider behaves like {@link #MatrixDbUtil(SqlTypeMapper)}.
   *
   * @param db the database provider
   */
  MatrixDbUtil(DataBaseProvider db) {
    this(SqlTypeMapper.create(db), db == null || db == DataBaseProvider.UNKNOWN ? null : SqlDialect.forProvider(db))
  }

  /**
   * Return the explicit dialect context for this instance, or null when constructed from a
   * {@link SqlTypeMapper} without a dialect context.
   *
   * @return the dialect context or null
   */
  SqlDialect getDialectContext() {
    dialectContext
  }

  /**
   * create table and insert the table data.
   *
   * @param table the table to copy to the db
   * @param props a map containing the column name and a map containing sizing information using the SqlTypeMapper
   * constants as key and the size as value
   * @param addQuotes whether to add quotes around column names
   * @param primaryKey name(s) of the primary key columns
   */
  Map create(Connection con, Matrix table, Map<String, Map<String, Integer>> props, boolean addQuotes = true, String... primaryKey) throws SQLException {
    SqlDialect dialect = resolveDialect(con)
    doCreate(tableName(table), con, table, props, addQuotes, primaryKey.toList(), dialect)
  }

  /**
   * create table and insert the table data.
   *
   * @param table the table to copy to the db
   * @param props a map containing the column name and a map containing sizing information using the SqlTypeMapper
   * constants as key and the size as value
   * @param addQuotes whether to add quotes around column names
   * @param primaryKey name(s) of the primary key columns
   */
  Map create(String tableName, Connection con, Matrix table, Map<String, Map<String, Integer>> props, boolean addQuotes = true, String... primaryKey) throws SQLException {
    SqlDialect dialect = resolveDialect(con)
    doCreate(tableName, con, table, props, addQuotes, primaryKey.toList(), dialect)
  }

  private Map doCreate(
      String tableName,
      Connection con,
      Matrix table,
      Map<String, Map<String, Integer>> props,
      boolean addQuotes,
      List<String> primaryKey,
      SqlDialect dialect
  ) throws SQLException {
    Map result = [:]
    String sql = buildCreateTableDdl(tableName, table, props, addQuotes, dialect, primaryKey)
    result.sql = sql
    if (tableExists(con, tableName)) {
      throw new SQLException("Table $tableName already exists")
    }
    try (Statement stm = con.createStatement()) {
      result.ddlResult = stm.execute(sql)
    } catch (SQLException e) {
      log.error("Failed to create table $tableName using ddl: $sql", e)
      throw e
    } finally {
      clearTableMetadataCache(con)
    }
    try {
      result.inserted = insert(con, tableName, table, addQuotes, dialect)
    } catch (SQLException e) {
      log.error("Failed to insert data to table $tableName: ${e.message}", e)
      throw e
    }
    result
  }

  /**
   * Generate CREATE TABLE DDL using the instance context without a primary key.
   *
   * @param tableName table name
   * @param table Matrix defining columns and types
   * @param props sizing properties keyed by column name
   * @param addQuotes whether to quote identifiers
   * @return the CREATE TABLE statement
   */
  String createTableDdl(String tableName, Matrix table, Map<String, Map<String, Integer>> props, boolean addQuotes) {
    createTableDdl(tableName, table, props, addQuotes, (SqlDialect) null)
  }

  /**
   * Generate CREATE TABLE DDL without opening a connection.
   *
   * @param tableName table name
   * @param table Matrix defining columns and types
   * @param props sizing properties keyed by column name
   * @param addQuotes whether to quote identifiers
   * @param dialectOrPrimaryKey dialect, provider, first primary key, or primary key array;
   *        null uses this instance's context or the standard dialect
   * @param primaryKey remaining primary key names (default empty)
   * @return the CREATE TABLE statement
   */
  String createTableDdl(String tableName, Matrix table, Map<String, Map<String, Integer>> props,
                        boolean addQuotes, Object dialectOrPrimaryKey, String... primaryKey) {
    if (dialectOrPrimaryKey instanceof String) {
      return buildCreateTableDdl(tableName, table, props, addQuotes, contextOrStandardDialect(),
          [dialectOrPrimaryKey] + primaryKey.toList())
    }
    if (dialectOrPrimaryKey instanceof String[]) {
      return buildCreateTableDdl(tableName, table, props, addQuotes, contextOrStandardDialect(),
          (dialectOrPrimaryKey as String[]).toList() + primaryKey.toList())
    }
    createTableDdl(tableName, table, props, addQuotes, dialectOrPrimaryKey, primaryKey.toList())
  }

  /**
   * Generate CREATE TABLE DDL with an explicit dialect or provider and primary keys.
   *
   * @param tableName table name
   * @param table Matrix defining columns and types
   * @param props sizing properties keyed by column name
   * @param addQuotes whether to quote identifiers
   * @param dialectOrProvider SqlDialect or DataBaseProvider; null uses the instance context or standard dialect
   * @param primaryKey primary key column names; null or empty means no primary key
   * @return the CREATE TABLE statement
   */
  String createTableDdl(String tableName, Matrix table, Map<String, Map<String, Integer>> props,
                        boolean addQuotes, Object dialectOrProvider, List<String> primaryKey) {
    createTableDdl(tableName, table, props, addQuotes, explicitDialect(dialectOrProvider), primaryKey)
  }

  /**
   * Generate DDL with a typed dialect, falling back to the instance context when null.
   *
   * @param tableName table name
   * @param table Matrix defining columns and types
   * @param props sizing properties keyed by column name
   * @param addQuotes whether to quote identifiers
   * @param dialect explicit dialect, or null for the instance context
   * @return the CREATE TABLE statement without a primary key
   */
  String createTableDdl(String tableName, Matrix table, Map<String, Map<String, Integer>> props,
                        boolean addQuotes, SqlDialect dialect) {
    createTableDdl(tableName, table, props, addQuotes, dialect, [])
  }

  /**
   * Generate DDL with a typed dialect and primary keys.
   *
   * @param tableName table name
   * @param table Matrix defining columns and types
   * @param props sizing properties keyed by column name
   * @param addQuotes whether to quote identifiers
   * @param dialect explicit dialect, or null for the instance context
   * @param primaryKey primary key column names; null or empty means no primary key
   * @return the CREATE TABLE statement
   */
  String createTableDdl(String tableName, Matrix table, Map<String, Map<String, Integer>> props,
                        boolean addQuotes, SqlDialect dialect, List<String> primaryKey) {
    buildCreateTableDdl(tableName, table, props, addQuotes, dialect ?: contextOrStandardDialect(), primaryKey ?: [])
  }

  private static SqlDialect explicitDialect(Object dialectOrProvider) {
    if (dialectOrProvider == null) {
      return null
    }
    if (dialectOrProvider instanceof SqlDialect) {
      return dialectOrProvider
    }
    if (dialectOrProvider instanceof DataBaseProvider) {
      return dialectOrProvider == DataBaseProvider.UNKNOWN ? null : SqlDialect.forProvider(dialectOrProvider)
    }
    throw new IllegalArgumentException('Expected a SqlDialect or DataBaseProvider')
  }

  @CompileDynamic
  private String buildCreateTableDdl(
      String tableName,
      Matrix table,
      Map<String, Map<String, Integer>> props,
      boolean addQuotes,
      SqlDialect dialect,
      List<String> primaryKey
  ) {
    SqlDialect effectiveDialect = dialect ?: contextOrStandardDialect()
    String sql = "create table ${SqlIdentifier.renderTable(tableName, addQuotes, effectiveDialect)} (\n"

    List<String> columns = []
    int i = 0
    List<Class> types = table.types()
    for (String name : table.columnNames()) {
      Class type = types.get(i++)
      columns.add("${SqlIdentifier.render(name, addQuotes, effectiveDialect)} ${mapper.sqlType(type, props[name])}")
    }
    sql += String.join(',\n', columns)
    if (primaryKey != null && !primaryKey.isEmpty()) {
      sql += "\n , CONSTRAINT ${SqlIdentifier.constraintName(PK_PREFIX, tableName, addQuotes, effectiveDialect)} PRIMARY KEY ("
      sql += SqlIdentifier.renderAll(primaryKey, addQuotes, effectiveDialect).join(COMMA_SEPARATOR)
      sql += ')'
    }
    sql += '\n)'
    sql
  }

  /**
   * create table and insert the table data.
   *
   * @param con the db connection
   * @param table the table to copy to the db
   * @param scanNumRows number of rows to scan for sizing information
   * @param addQuotes whether to add quotes around column names
   * @param primaryKey name(s) of the primary key columns
   * @return a map with information about the created table and inserted data
   * @throws SQLException if any sql error occurs
   */
  Map create(Connection con, Matrix table, int scanNumRows, boolean addQuotes = true, String... primaryKey) throws SQLException {
    Map<String,Map<String, Integer>> mappings = createMappings(table, scanNumRows)
    return create(con, table, mappings, addQuotes, primaryKey)
  }

  /**
   * create table and insert the table data.
   *
   * @param tableName The name of the table to create
   * @param con the db connection
   * @param table the table to copy to the db
   * @param scanNumRows number of rows to scan for sizing information
   * @param addQuotes whether to add quotes around column names
   * @param primaryKey name(s) of the primary key columns
   * @return a map with information about the created table and inserted data
   * @throws SQLException if any sql error occurs
   */
  Map create(String tableName, Connection con, Matrix table, int scanNumRows, boolean addQuotes = true, String... primaryKey) throws SQLException {
    Map<String,Map<String, Integer>> mappings = createMappings(table, scanNumRows)
    return create(tableName, con, table, mappings, addQuotes, primaryKey)
  }

  /**
   * Create sizing mappings for the given table by scanning the given number of rows.
   *
   * @param table the table to create mappings for
   * @param scanNumRows number of rows to scan for sizing information
   * @return a map containing the column name and a map containing sizing information using the SqlTypeMapper
   * constants as key and the size as value
   */
  @CompileDynamic
  Map<String,Map<String, Integer>> createMappings(Matrix table, int scanNumRows) {
    List<Class<?>> types = table.types()
    Map<String, Map<String, Integer>> mappings = [:]
    int rowCount = table.rowCount()
    int rowsToScan = Math.min(Math.max(scanNumRows, 0), rowCount)
    int i = 0
    for (String name : table.columnNames()) {
      Map<String, Integer> props = [:]
      Class type = types.get(i++)
      if (BigDecimal == type) {
        List<BigDecimal> values = (0..<rowsToScan).collect { int r -> table[r, name] as BigDecimal }
        DecimalColumnProfile profile = DecimalColumnProfile.profile(values)
        props.put(DECIMAL_PRECISION, profile.hasValues ? profile.precision : DEFAULT_DECIMAL_PRECISION)
        props.put(DECIMAL_SCALE, profile.hasValues ? profile.scale : DEFAULT_DECIMAL_SCALE)
      } else if (type == String) {
        Integer maxLength = 0
        (0..<rowsToScan).each { int r ->
          String val = table[r, name]
          if (val != null) {
            maxLength = Math.max(maxLength, val.length())
          }
        }
        props.put(VARCHAR_SIZE, DEFAULT_VARCHAR_SIZE.max(maxLength))
      }
      mappings.put(name, props)
    }
    mappings
  }

  /**
   * create table and insert the table data.
   *
   * @param connectionInfo the connection info defined in the Connections tab
   * @param table the table to copy to the db
   * @param addQuotes whether to add quotes around column names
   * @param primaryKey name(s) of the primary key columns
   */
  Map create(Connection con, Matrix table, boolean addQuotes = true, String... primaryKey) throws SQLException {
    // Always scan the full table: every row is inserted immediately after, so sizing from
    // anything less than the full row count risks under-sizing a column for a later row.
    return create(con, table, table.rowCount(), addQuotes, primaryKey)
  }

  /**
   * Drop the given table from the database.
   *
   * @param con the db connection
   * @param tableName the name of the table to drop
   * @return the result of the drop operation
   */
  Object dropTable(Connection con, String tableName) {
    dropTable(con, tableName, resolveDialect(con))
  }

  /**
   * Drop a table using its stored name and an optional dialect or provider.
   *
   * @param con database connection
   * @param tableName name to resolve case-insensitively, preferring an exact match
   * @param dialectOrProvider SqlDialect or DataBaseProvider; null uses the instance or connection dialect
   * @return the result of the drop operation
   */
  Object dropTable(Connection con, String tableName, Object dialectOrProvider) {
    dropTable(con, tableName, explicitDialect(dialectOrProvider))
  }

  /**
   * Drop a table using its stored name.
   *
   * @param con database connection
   * @param tableName table name, resolved against stored metadata
   * @param dialect explicit dialect; null uses the instance or connection dialect
   * @return the result of the drop operation
   */
  Object dropTable(Connection con, String tableName, SqlDialect dialect) {
    SqlDialect effectiveDialect = dialect ?: resolveDialect(con)
    ConnectionLocation location = connectionLocation(con)
    TableReference stored = findTable(con.metaData, location.catalog, location.schema, tableName, false)
    String rendered = stored == null ? effectiveDialect.renderTable(tableName, true) : effectiveDialect.quote(stored.name)
    dbExecuteSql(con, "drop table ${rendered}")
  }

  /**
   * Drop the given table from the database.
   *
   * @param con the db connection
   * @param table the table to drop
   * @return the result of the drop operation
   */
  Object dropTable(Connection con, Matrix table) {
    dropTable(con,  tableName(table))
  }

  /**
   * Execute the given select query and return the result as a Matrix.
   *
   * @param con the db connection
   * @param sqlQuery the sql select query to execute
   * @return the result as a Matrix
   * @throws SQLException if any sql error occurs
   */
  Matrix select(Connection con, String sqlQuery) throws SQLException {
    try(Statement stm = con.createStatement(); ResultSet rs = stm.executeQuery(sqlQuery)) {
      return Matrix.builder().data(rs).build()
    }
  }

  /**
   * Check if the given table exists in the database.
   *
   * @param con the db connection
   * @param table the table to check for
   * @return true if the table exists, false otherwise
   * @throws SQLException if any sql error occurs
   */
  boolean tableExists(Connection con, Matrix table) throws SQLException {
    tableExists(con, tableName(table))
  }

  /**
   * Check if the given table exists in the database.
   *
   * @param con the db connection
   * @param tableName the name of the table to check for
   * @return true if the table exists, false otherwise
   * @throws SQLException if any sql error occurs
   */
  boolean tableExists(Connection con, String tableName) throws SQLException {
    ConnectionLocation location = connectionLocation(con)
    !findTables(con.getMetaData(), location.catalog, location.schema, tableName).isEmpty()
  }

  /**
   * Get the names of all tables in the connection's current catalog and schema.
   *
   * @param con the db connection
   * @return a set of table names
   * @throws SQLException if any sql error occurs
   */
  Set<String> getTableNames(Connection con) throws SQLException {
    ConnectionLocation location = connectionLocation(con)
    findTables(con.getMetaData(), location.catalog, location.schema, null)*.name as Set<String>
  }

  /**
   * Get the primary key column names of the given table, ordered by key sequence.
   *
   * @param con the db connection
   * @param tableName the name of the table to look up
   * @return the primary key column names in key order, or an empty array if the table has no primary key
   * @throws SQLException if any sql error occurs
   */
  String[] primaryKeyColumns(Connection con, String tableName) throws SQLException {
    TableMetadata table = tableMetadata(con, tableName)
    if (table == null) {
      return new String[0]
    }
    table.primaryKeyColumns as String[]
  }

  /**
   * Create an update statement whose match columns come from the current-schema table's primary key.
   * Row column names are resolved case-insensitively to their stored database spellings.
   *
   * @param con the database connection
   * @param tableName the table to update in the connection's current catalog and schema
   * @param row the row containing update and primary-key values
   * @return the prepared SQL and ordered values
   * @throws SQLException if metadata cannot be read
   * @throws IllegalArgumentException if no primary key exists or required columns cannot be resolved
   */
  SqlGenerator.PreparedUpdate createPreparedUpdate(Connection con, String tableName, Row row) throws SQLException {
    TableMetadata table = tableMetadata(con, tableName)
    if (table == null || table.primaryKeyColumns.isEmpty()) {
      throw new IllegalArgumentException(
          "Cannot derive match columns for $tableName: no primary key. " +
          'Use update(tableName, row, matchColumnName...) instead')
    }

    Map<String, String> storedColumnNames = resolveStoredColumnNames(tableName, row.columnNames(), table.columnNames)
    List<String> matchColumns = []
    List<String> missingPrimaryKeyColumns = []
    table.primaryKeyColumns.each { String primaryKeyColumn ->
      String matchColumn = storedColumnNames.find { String rowColumn, String storedColumn ->
        storedColumn == primaryKeyColumn
      }?.key
      if (matchColumn == null) {
        missingPrimaryKeyColumns << primaryKeyColumn
      } else {
        matchColumns << matchColumn
      }
    }
    if (!missingPrimaryKeyColumns.isEmpty()) {
      throw new IllegalArgumentException(
          "Cannot update $tableName: row is missing primary key column(s): ${missingPrimaryKeyColumns.join(COMMA_SEPARATOR)}")
    }
    SqlGenerator.createPreparedUpdate(table.name, row, matchColumns as String[], storedColumnNames, resolveDialect(con))
  }

  /**
   * Create an update statement with explicit match columns, resolving the stored table spelling when
   * the table is visible in the connection's current catalog and schema. Match columns accept either
   * the row spelling or stored database spelling and are resolved case-insensitively.
   *
   * @param con the database connection
   * @param tableName the table to update
   * @param row the row containing update and match values
   * @param matchColumnNames the row or stored column names to use in the WHERE clause
   * @return the prepared SQL and ordered values
   * @throws SQLException if metadata cannot be read
   * @throws IllegalArgumentException if match columns or stored column mappings are invalid
   */
  SqlGenerator.PreparedUpdate createPreparedUpdate(
      Connection con,
      String tableName,
      Row row,
      String[] matchColumnNames
  ) throws SQLException {
    TableMetadata table = tableMetadata(con, tableName)
    if (table == null) {
      return SqlGenerator.createPreparedUpdate(tableName, row, matchColumnNames, resolveDialect(con))
    }
    Map<String, String> storedColumnNames = resolveStoredColumnNames(tableName, row.columnNames(), table.columnNames)
    SqlGenerator.createPreparedUpdate(table.name, row, matchColumnNames, storedColumnNames, resolveDialect(con))
  }

  /**
   * Clear resolved table metadata and invalidate MatrixSql's cached connection location after
   * DDL or catalog/schema changes performed directly through JDBC. Standalone MatrixDbUtil
   * instances read the location live. The cached per-connection
   * SQL dialect (quote character and vendor keywords) is retained because DDL does not change the
   * connection's SQL dialect.
   *
   * @param con the connection whose cached metadata should be discarded
   */
  static void clearTableMetadataCache(Connection con) {
    synchronized (TABLE_METADATA_CACHE) {
      ConnectionMetadataCache cache = TABLE_METADATA_CACHE[con]
      if (cache != null) {
        cache.tableMetadata.clear()
        cache.generation++
      }
    }
  }

  private ConnectionLocation connectionLocation(Connection con) {
    if (!cacheConnectionLocation) {
      return new ConnectionLocation(con.catalog, con.schema)
    }
    cachedConnectionLocation(con)
  }

  private synchronized ConnectionLocation cachedConnectionLocation(Connection con) {
    while (true) {
      long generation = metadataGeneration(con)
      if (cachedLocation != null && locationConnection.is(con) && locationGeneration == generation) {
        return cachedLocation
      }
      // Only this instance's lock is held during JDBC I/O, never the shared connection-cache lock.
      ConnectionLocation location = new ConnectionLocation(con.catalog, con.schema)
      if (metadataGeneration(con) != generation) {
        continue
      }
      locationConnection = con
      locationGeneration = generation
      cachedLocation = location
      return location
    }
  }

  private static long metadataGeneration(Connection con) {
    synchronized (TABLE_METADATA_CACHE) {
      connectionCache(con).generation
    }
  }

  // Call only while holding TABLE_METADATA_CACHE's monitor.
  private static ConnectionMetadataCache connectionCache(Connection con) {
    ConnectionMetadataCache cache = TABLE_METADATA_CACHE[con]
    if (cache == null) {
      cache = new ConnectionMetadataCache()
      TABLE_METADATA_CACHE[con] = cache
    }
    cache
  }

  private TableMetadata tableMetadata(Connection con, String tableName) throws SQLException {
    while (true) {
      ConnectionLocation location = connectionLocation(con)
      List<String> cacheKey = [location.catalog, location.schema, tableName]
      long generation
      synchronized (TABLE_METADATA_CACHE) {
        ConnectionMetadataCache cache = connectionCache(con)
        TableMetadata cached = cache.tableMetadata[cacheKey]
        if (cached != null) {
          return cached
        }
        generation = cache.generation
      }

      TableMetadata resolved = loadTableMetadata(con.getMetaData(), location.catalog, location.schema, tableName)

      synchronized (TABLE_METADATA_CACHE) {
        ConnectionMetadataCache cache = TABLE_METADATA_CACHE[con]
        if (cache == null || cache.generation != generation) {
          continue
        }
        if (resolved != null) {
          cache.tableMetadata[cacheKey] = resolved
        }
        return resolved
      }
    }
  }

  private static TableMetadata loadTableMetadata(
      DatabaseMetaData metadata,
      String catalog,
      String schema,
      String tableName
  ) throws SQLException {
    TableReference table = findTable(metadata, catalog, schema, tableName)
    if (table == null) {
      return null
    }
    String escape = searchStringEscape(metadata)
    String schemaPattern = table.schema == null ? null : escapeSearchPattern(table.schema, escape)
    String tablePattern = escapeSearchPattern(table.name, escape)
    List<String> columnNames = []
    try (ResultSet rs = metadata.getColumns(table.catalog, schemaPattern, tablePattern, null)) {
      while (rs.next()) {
        if (sameMetadataTable(rs, table)) {
          columnNames << rs.getString(COL_COLUMN_NAME)
        }
      }
    }
    SortedMap<Short, String> columnsBySeq = new TreeMap<>()
    try (ResultSet rs = metadata.getPrimaryKeys(table.catalog, table.schema, table.name)) {
      while (rs.next()) {
        if (sameMetadataTable(rs, table)) {
          columnsBySeq[rs.getShort('KEY_SEQ')] = rs.getString(COL_COLUMN_NAME)
        }
      }
    }
    new TableMetadata(table, columnNames, columnsBySeq.values() as List<String>)
  }

  private static boolean sameMetadataTable(ResultSet rs, TableReference table) throws SQLException {
    rs.getString(COL_TABLE_NAME) == table.name
        && metadataLocationMatches(rs.getString(COL_TABLE_SCHEMA), table.schema)
        && metadataLocationMatches(rs.getString(COL_TABLE_CATALOG), table.catalog)
  }

  private static boolean metadataLocationMatches(String metadataValue, String tableValue) {
    metadataValue == null || metadataValue.isBlank() || tableValue == null || tableValue.isBlank() || metadataValue == tableValue
  }

  private static Map<String, String> resolveStoredColumnNames(
      String tableName,
      List<String> rowColumnNames,
      List<String> storedColumnNames,
      String operation = 'update'
  ) {
    Map<String, String> resolved = [:]
    List<String> missing = []
    rowColumnNames.each { String rowColumn ->
      String storedColumn = storedColumnNames.find { it == rowColumn }
      if (storedColumn == null) {
        List<String> caseInsensitiveMatches = storedColumnNames.findAll { it.equalsIgnoreCase(rowColumn) }
        if (caseInsensitiveMatches.size() > 1) {
          throw new IllegalArgumentException(
              "Cannot ${operation} $tableName: row column $rowColumn is ambiguous; matches: ${caseInsensitiveMatches.join(COMMA_SEPARATOR)}")
        }
        storedColumn = caseInsensitiveMatches.find()
      }
      if (storedColumn == null) {
        missing << rowColumn
      } else {
        resolved[rowColumn] = storedColumn
      }
    }
    if (!missing.isEmpty()) {
      throw new IllegalArgumentException(
          "Cannot ${operation} $tableName: row column(s) not found in table: ${missing.join(COMMA_SEPARATOR)}")
    }
    Map<String, List<String>> rowColumnsByStoredColumn = resolved.keySet().groupBy { String rowColumn ->
      resolved[rowColumn]
    }
    Map.Entry<String, List<String>> duplicate = rowColumnsByStoredColumn.find { String storedColumn, List<String> rowColumns ->
      rowColumns.size() > 1
    }
    if (duplicate != null) {
      throw new IllegalArgumentException(
          "Cannot ${operation} $tableName: row columns ${duplicate.value.join(COMMA_SEPARATOR)} " +
          "resolve to the same table column ${duplicate.key}")
    }
    resolved
  }

  private static TableReference findTable(
      DatabaseMetaData metadata,
      String catalog,
      String schema,
      String tableName,
      boolean failOnAmbiguous = true
  ) throws SQLException {
    List<TableReference> matches = findTables(metadata, catalog, schema, tableName)
    if (matches.isEmpty()) {
      return null
    }
    List<TableReference> exactMatches = matches.findAll { it.name == tableName }
    if (exactMatches.size() == 1) {
      return exactMatches.first()
    }
    if (matches.size() == 1) {
      return matches.first()
    }
    if (!failOnAmbiguous) {
      return null
    }
    String locations = matches*.qualifiedName().join(COMMA_SEPARATOR)
    throw new SQLException("Ambiguous table name $tableName; matches: $locations")
  }

  private static List<TableReference> findTables(
      DatabaseMetaData metadata,
      String catalog,
      String schema,
      String tableName
  ) throws SQLException {
    List<TableReference> matches = []
    String schemaPattern = escapeSearchPattern(schema, searchStringEscape(metadata))
    try (ResultSet rs = metadata.getTables(catalog, schemaPattern, null, TABLE_TYPES)) {
      while (rs.next()) {
        String name = rs.getString(COL_TABLE_NAME)
        String rowCatalog = rs.getString(COL_TABLE_CATALOG)
        String rowSchema = rs.getString(COL_TABLE_SCHEMA)
        if ((tableName == null || name.equalsIgnoreCase(tableName))
            && locationMatchesPart(rowCatalog, catalog)
            && locationMatchesPart(rowSchema, schema)) {
          matches << new TableReference(rowCatalog, rowSchema, name)
        }
      }
    }
    matches
  }

  private static boolean locationMatchesPart(String returnedLocation, String intendedLocation) {
    intendedLocation == null || intendedLocation.isEmpty()
        || returnedLocation == null || returnedLocation.isBlank()
        || returnedLocation.equalsIgnoreCase(intendedLocation)
  }

  /**
   * Escape a literal schema or table name for use as a JDBC search pattern using the driver's
   * search string escape character. Null stays null, empty string stays empty string, and a
   * null/empty escape character leaves the value unchanged (callers also apply exact result filtering).
   *
   * @param value literal name to escape; may be null or empty
   * @param escape JDBC search escape character (typically backslash); may be null or empty
   * @return the escaped pattern, or the original value when escaping is not applicable
   */
  static String escapeSearchPattern(String value, String escape) {
    if (value == null || escape == null || escape.isEmpty()) {
      return value
    }
    value.replace(escape, escape + escape)
        .replace(PERCENT, escape + PERCENT)
        .replace(UNDERSCORE, escape + UNDERSCORE)
  }

  private static String searchStringEscape(DatabaseMetaData metadata) {
    try {
      return metadata.getSearchStringEscape()
    } catch (SQLException e) {
      log.warn("JDBC driver failed to provide getSearchStringEscape(); relying on exact metadata row filtering: ${e.message}")
    }
    return null
  }

  private SqlDialect contextOrStandardDialect() {
    dialectContext ?: SqlDialect.standard()
  }

  private SqlDialect resolveDialect(Connection con) {
    dialectContext ?: connectionDialect(con)
  }

  private static SqlDialect connectionDialect(Connection con) {
    if (con == null) {
      return SqlDialect.standard()
    }
    synchronized (TABLE_METADATA_CACHE) {
      ConnectionMetadataCache cache = TABLE_METADATA_CACHE[con]
      if (cache?.dialect != null) {
        return cache.dialect
      }
    }
    SqlDialect resolved = SqlDialect.fromConnection(con)
    synchronized (TABLE_METADATA_CACHE) {
      ConnectionMetadataCache cache = connectionCache(con)
      if (cache.dialect == null) {
        cache.dialect = resolved
      }
      return cache.dialect
    }
  }

  private static class ConnectionLocation {

    final String catalog
    final String schema

    ConnectionLocation(String catalog, String schema) {
      this.catalog = catalog
      this.schema = schema
    }
  }

  private static class TableReference {

    final String catalog
    final String schema
    final String name

    TableReference(String catalog, String schema, String name) {
      this.catalog = catalog
      this.schema = schema
      this.name = name
    }

    String qualifiedName() {
      [catalog, schema, name].findAll { it != null }.join('.')
    }
  }

  private static class TableMetadata {

    final String name
    final List<String> columnNames
    final List<String> primaryKeyColumns

    TableMetadata(TableReference table, List<String> columnNames, List<String> primaryKeyColumns) {
      this.name = table.name
      this.columnNames = columnNames.asImmutable()
      this.primaryKeyColumns = primaryKeyColumns.asImmutable()
    }
  }

  private static class ConnectionMetadataCache {

    final Map<List<String>, TableMetadata> tableMetadata = [:]
    volatile SqlDialect dialect
    long generation
  }

  /**
   * Insert the data from the given table into the given table in the database.
   *
   * @param con the db connection
   * @param table the table containing the data to insert
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   */
  int insert(Connection con, Matrix table) throws SQLException {
    insert(con, tableName(table), table, true)
  }

  /**
   * Insert the data from the given table into the given table in the database.
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param table the table containing the data to insert
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   */
  int insert(Connection con, String tableName, Matrix table) throws SQLException {
    insert(con, tableName, table, true)
  }

  /**
   * Insert the data from the given table into the given table in the database using a dialect.
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param table the table containing the data to insert
   * @param dialect the SQL dialect to use; null resolves per connection or dialect context
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   */
  int insert(Connection con, String tableName, Matrix table, SqlDialect dialect) throws SQLException {
    insert(con, tableName, table, true, dialect ?: resolveDialect(con))
  }

  /**
   * Insert the data from the given table into the given table in the database.
   * <p>
   * When {@code addQuotes} is true (default), stored table and column spellings are resolved from
   * JDBC metadata once per insert: stored names are quoted with the resolved dialect's quote
   * character, while values are bound in the original Matrix column order. Row/Matrix columns that
   * are missing, ambiguous, or map to the same stored column cause an {@link IllegalArgumentException}
   * before any statement is prepared or row inserted. If the table is not visible in metadata
   * (metadata returns null), original names are rendered with the dialect as fallback. Metadata read
   * {@link SQLException}s propagate without fallback. With {@code addQuotes=false}, identifiers are
   * rendered unquoted exactly as given so unquoted DDL and unquoted insert fold identically.
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param table the table containing the data to insert
   * @param addQuotes whether to quote identifiers using stored metadata spellings
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   * @throws IllegalArgumentException if a column cannot be mapped unambiguously to a stored column
   */
  int insert(Connection con, String tableName, Matrix table, boolean addQuotes) throws SQLException {
    insert(con, tableName, table, addQuotes, resolveDialect(con))
  }

  /**
   * Insert Matrix rows using an explicit SQL dialect and quote flag. Raw cell values are bound
   * by position in the caller's column order without Matrix declared-type coercion.
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param table the Matrix containing the data to insert
   * @param addQuotes true to resolve and quote stored names from metadata, false to render names unquoted
   * @param dialect the SQL dialect to use; null falls back to resolved context/connection dialect
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   * @throws IllegalArgumentException if a column cannot be mapped unambiguously to a stored column
   */
  int insert(Connection con, String tableName, Matrix table, boolean addQuotes, SqlDialect dialect) throws SQLException {
    SqlDialect effectiveDialect = dialect ?: resolveDialect(con)
    InsertPlan plan = buildInsertPlan(con, tableName, table.columnNames(), addQuotes, effectiveDialect)
    try (PreparedStatement stm = con.prepareStatement(plan.sql)) {
      int columnCount = plan.rowColumns.size()
      for (Row row : table) {
        int i = 1
        for (int j = 0; j < columnCount; j++) {
          stm.setObject(i++, mapper.convertToDbValue(row.get(j)))
        }
        stm.addBatch()
      }
      int[] results = stm.executeBatch()
      return batchResultCount(results)
    }
  }

  /**
   * Insert a single Row into the named table using stored column spellings and the resolved dialect.
   * Column mappings are validated before preparing the statement, and values are bound in the Row's
   * original column order.
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param row the Row containing the data to insert
   * @return the number of inserted rows (normally 1)
   * @throws SQLException if any sql error occurs
   * @throws IllegalArgumentException if a row column cannot be mapped unambiguously to a stored column
   */
  int insert(Connection con, String tableName, Row row) throws SQLException {
    insert(con, tableName, row, true)
  }

  /**
   * Insert a single Row into the named table, optionally resolving stored spellings from metadata.
   * With {@code addQuotes=false}, identifiers are rendered unquoted as given (no metadata quoting).
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param row the Row containing the data to insert
   * @param addQuotes true to resolve and quote stored names from metadata, false to render names unquoted
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   * @throws IllegalArgumentException if a row column cannot be mapped unambiguously to a stored column
   */
  int insert(Connection con, String tableName, Row row, boolean addQuotes) throws SQLException {
    insert(con, tableName, row, addQuotes, resolveDialect(con))
  }

  /**
   * Insert a single Row into the named table using an explicit SQL dialect.
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param row the Row containing the data to insert
   * @param dialect the SQL dialect to use; null resolves per connection or dialect context
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   * @throws IllegalArgumentException if a row column cannot be mapped unambiguously to a stored column
   */
  int insert(Connection con, String tableName, Row row, SqlDialect dialect) throws SQLException {
    insert(con, tableName, row, true, dialect ?: resolveDialect(con))
  }

  /**
   * Insert a single Row into the named table with explicit quote flag and SQL dialect. Raw cell
   * values are bound by position in the Row's column order without Matrix declared-type coercion.
   *
   * @param con the db connection
   * @param tableName the name of the table to insert into
   * @param row the Row containing the data to insert
   * @param addQuotes true to resolve and quote stored names from metadata, false to render names unquoted
   * @param dialect the SQL dialect to use; null falls back to resolved context/connection dialect
   * @return the number of inserted rows
   * @throws SQLException if any sql error occurs
   * @throws IllegalArgumentException if a row column cannot be mapped unambiguously to a stored column
   */
  int insert(Connection con, String tableName, Row row, boolean addQuotes, SqlDialect dialect) throws SQLException {
    SqlDialect effectiveDialect = dialect ?: resolveDialect(con)
    InsertPlan plan = buildInsertPlan(con, tableName, row.columnNames(), addQuotes, effectiveDialect)
    try (PreparedStatement stm = con.prepareStatement(plan.sql)) {
      int i = 1
      int columnCount = plan.rowColumns.size()
      for (int j = 0; j < columnCount; j++) {
        stm.setObject(i++, mapper.convertToDbValue(row.get(j)))
      }
      return stm.executeUpdate()
    }
  }

  private InsertPlan buildInsertPlan(
      Connection con,
      String tableName,
      List<String> columnNames,
      boolean addQuotes,
      SqlDialect dialect
  ) throws SQLException {
    if (!addQuotes) {
      return new InsertPlan(SqlGenerator.createPreparedInsertSql(tableName, columnNames, false, dialect), columnNames)
    }
    TableMetadata table = tableMetadata(con, tableName)
    if (table == null) {
      return new InsertPlan(SqlGenerator.createPreparedInsertSql(tableName, columnNames, true, dialect), columnNames)
    }
    Map<String, String> mapping = resolveStoredColumnNames(tableName, columnNames, table.columnNames, OP_INSERT)
    List<String> storedColumnsInRowOrder = columnNames.collect { String column -> mapping[column] }
    String sql = SqlGenerator.createPreparedStoredInsertSql(table.name, storedColumnsInRowOrder, dialect)
    new InsertPlan(sql, columnNames)
  }

  /** Insert statement plus the caller's column names in positional placeholder order. */
  private static class InsertPlan {

    final String sql
    final List<String> rowColumns

    InsertPlan(String sql, List<String> rowColumns) {
      this.sql = sql
      this.rowColumns = rowColumns.asImmutable()
    }
  }

  /**
   * Convert JDBC batch update counts into a non-negative affected-row count.
   * Drivers reporting {@link Statement#SUCCESS_NO_INFO} are counted as one successful row.
   * {@link Statement#EXECUTE_FAILED} entries are excluded from the count and logged as warnings.
   *
   * @param results the update counts returned by {@link Statement#executeBatch()}
   * @return the non-negative affected-row count
   */
  static int batchResultCount(int[] results) {
    results.inject(0) { int total, int result ->
      if (result == Statement.EXECUTE_FAILED) {
        log.warn('JDBC batch result contains EXECUTE_FAILED; the affected-row count excludes that statement')
        return total
      }
      total + (result == Statement.SUCCESS_NO_INFO ? 1 : result > 0 ? result : 0)
    }
  }

  /**
   * Get a valid table name from the matrix name by replacing invalid characters.
   *
   * @param table the matrix to get the table name for
   * @return a valid table name
   */
  static String tableName(Matrix table) {
    def name = table.getMatrixName()
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("Matrix name is required but was '$name'")
    }
    name.replaceAll(/[^A-Za-z0-9_ ]/, UNDERSCORE)
        .replaceAll(/_+/, UNDERSCORE)
        .replaceAll(/^_+|_+$/, '')
  }

  /**
   * Execute the given sql statement.
   *
   * @param con the db connection
   * @param sql the sql statement to execute
   * @return either a Matrix (for select statements) or an Integer (for update counts)
   * @throws SQLException if any sql error occurs
   */
  Object dbExecuteSql(Connection con, String sql) throws SQLException {
    try (Statement stm = con.createStatement()) {
      boolean hasResultSet = stm.execute(sql)
      if (hasResultSet) {
        return Matrix.builder().data(stm.getResultSet()).build()
      }
      stm.getUpdateCount()
    } finally {
      clearTableMetadataCache(con)
    }
  }

  /**
   * Convert the given matrix to a ResultSet.
   *
   * @param matrix the matrix to convert
   * @return a ResultSet representing the matrix data
   */
  static ResultSet asResultSet(Matrix matrix) {
    new MatrixResultSet(matrix)
  }

}
