package external

import static org.junit.jupiter.api.Assertions.assertArrayEquals
import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.sql.MatrixDbUtil
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.SqlDialect
import se.alipsa.matrix.sql.SqlIdentifier

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Statement
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Typed round-trip contract shared by every real-server external profile. Covers create/select,
 * row/Matrix/batch insert, primary-key-derived and explicit-match update, delete/drop, decimal
 * precision/scale, temporal and binary values, nulls, reserved and quoted identifiers, and
 * current-schema discovery where supported, plus section 1, 2, 4, and 7 regressions.
 *
 * <p>Every table name is unique per run except the intentional keyword table {@code with}, which is
 * pre-dropped best-effort and dropped in {@code finally}. Best-effort cleanup in {@code finally}
 * never masks an assertion failure from the contract body.</p>
 */
class SqlRoundTripContract {

  private static final String COL_ID = 'id'
  private static final String COL_NAME = 'name'
  private static final String COL_AMOUNT = 'amount'
  private static final String COL_LABEL = 'label'
  private static final String COL_CREATED_ON = 'createdOn'
  private static final String COL_UPDATED_AT = 'updatedAt'
  private static final String COL_PAYLOAD = 'payload'
  private static final String KEYWORD_TABLE = 'with'
  private static final String SCHEMA_A_B = 'A_B'
  private static final String SCHEMA_A_X_B = 'AXB'
  private static final String TABLE_ONLY_AB = 'ONLY_AB'
  private static final String TABLE_ONLY_AXB = 'ONLY_AXB'

  private static final int TWO = 2
  private static final int THREE = 3
  private static final int FOUR = 4
  private static final int FIVE = 5
  private static final int SIX = 6
  private static final int YEAR_2024 = 2024
  private static final int MONTH_MAY = FIVE
  private static final int DAY_17 = 17
  private static final int HOUR_13 = 13
  private static final int MINUTE_45 = 45
  private static final int SECOND_12 = 12

  private static final int DECIMAL_PRECISION = 18
  private static final int DECIMAL_SCALE = FOUR
  private static final int VARCHAR_SIZE = 80
  private static final BigDecimal DECIMAL_VALUE = 12345.6789
  private static final BigDecimal DECIMAL_7100 = 7.1000
  private static final String UPDATED_NAME = 'explicit_updated'
  private static final LocalDate DATE_VALUE = LocalDate.of(YEAR_2024, MONTH_MAY, DAY_17)
  private static final LocalDateTime DATETIME_VALUE =
      LocalDateTime.of(YEAR_2024, MONTH_MAY, DAY_17, HOUR_13, MINUTE_45, SECOND_12)
  private static final List SEED_ID_LIST = [1].asImmutable()
  private static final List<String> QUOTED_EXPECTED = ['w2', 'm2-updated', 's2', 'q2'].asImmutable()
  private static final Map<Integer, String> UNQUOTED_EXPECTED = [2: 'r2', 3: 'r3', 5: 'r5', 6: 'r6'].asImmutable()

  /**
   * Runs all round-trip checks for a connected-capable {@link MatrixSql} instance. Assertion errors
   * and SQL exceptions propagate to the caller (never converted into JUnit assumption skips).
   *
   * @param ms MatrixSql instance (opens its lazy connection on first operation)
   * @param profile external profile metadata supplying dialect, provider, and binary DDL type
   */
  void run(MatrixSql ms, SqlExternalProfile profile) {
    String suffix = Long.toHexString(System.nanoTime())
    verifyDialectDdl(ms, profile)
    verifyKeywordTable(ms)
    verifyCrudAndTypes(ms, 'rt_' + suffix)
    verifyBinaryValues(ms, profile, suffix)
    verifyQuotedIdentifiers(ms, suffix)
    verifyUnquotedInsert(ms, suffix)
    verifySchemaDiscovery(ms, profile, suffix)
  }

  private void verifyDialectDdl(MatrixSql ms, SqlExternalProfile profile) {
    String quote = quoteChar(profile.provider)
    Matrix keywordMatrix = Matrix.builder(KEYWORD_TABLE)
        .data([id: SEED_ID_LIST, 'Mixed Col': ['a']]).types(int, String).build()
    String keywordDdl = ms.createDdl(keywordMatrix, true)
    assertTrue(keywordDdl.contains("${quote}with${quote}"),
        "Keyword table 'with' must be quoted in createDdl(): $keywordDdl")
    assertTrue(keywordDdl.contains("${quote}Mixed Col${quote}"),
        "Quoted mixed-case column must use dialect quote ${quote}: $keywordDdl")

    String simpleName = 'rt_ddl_probe'
    Matrix simpleMatrix = singleIdMatrix(simpleName)
    String simpleDdl = ms.createDdl(simpleMatrix, true)
    assertTrue(simpleDdl.contains("create table $simpleName"), "Simple table name must stay unquoted: $simpleDdl")
    assertFalse(simpleDdl.contains("${quote}$simpleName${quote}"),
        "Simple table name must not be quoted in DDL: $simpleDdl")
  }

  private void verifyKeywordTable(MatrixSql ms) {
    String tbl = SqlIdentifier.renderTable(KEYWORD_TABLE, true, ms.sqlDialect)
    bestEffortDrop(ms, KEYWORD_TABLE)
    try {
      Matrix data = Matrix.builder(KEYWORD_TABLE)
          .data([id: SEED_ID_LIST, val: ['kw_seed']]).types(int, String).build()
      Map created = ms.create(KEYWORD_TABLE, data, data.rowCount(), true, COL_ID)
      assertEquals(1, created.inserted)
      assertEquals(1, ms.insert(KEYWORD_TABLE, rowOf([id: TWO, val: 'row2'], [int, String])))
      assertEquals(1, ms.update(KEYWORD_TABLE, rowOf([id: 1, val: 'kw_updated'], [int, String]), COL_ID))
      assertEquals(TWO, ms.select("select * from $tbl").rowCount())
      String idCol = SqlIdentifier.render(COL_ID, true, ms.sqlDialect)
      assertEquals(1, ms.delete("delete from $tbl where $idCol = ${TWO}"))
      ms.dropTable(KEYWORD_TABLE)
      assertFalse(ms.tableExists(KEYWORD_TABLE), 'Dropped keyword table must not exist')
    } finally {
      bestEffortDrop(ms, KEYWORD_TABLE)
    }
  }

  private void verifyCrudAndTypes(MatrixSql ms, String table) {
    String tbl = SqlIdentifier.renderTable(table, true, ms.sqlDialect)
    try {
      Matrix seed = crudMatrix([1, TWO], ['seed1', 'seed2'], [DECIMAL_VALUE, 0.2500])
      Map created = ms.matrixDbUtil.create(table, ms.connect(), seed, crudProps(), true, [COL_ID] as String[])
      assertEquals(TWO, created.inserted)

      Row row3 = rowOf([
          (COL_AMOUNT): DECIMAL_7100, (COL_ID): THREE, (COL_NAME): 'row3',
          (COL_CREATED_ON): null, (COL_UPDATED_AT): DATETIME_VALUE
      ], [BigDecimal, int, String, LocalDate, LocalDateTime])
      assertEquals(1, ms.insert(table, row3))

      assertEquals(TWO, ms.insert(table, crudMatrix([FOUR, FIVE], ['batch4', 'batch5'], [4.5, 8.5])))
      Matrix namedBatch = crudMatrix([SIX], ['named6'], [6.25])
      namedBatch.matrixName = table
      assertEquals(1, ms.insert(namedBatch))

      assertEquals(1, ms.update(table, rowOf([(COL_ID): THREE, (COL_NAME): 'pk_updated'], [int, String])))
      assertEquals(1, ms.update(table,
          rowOf([(COL_NAME): UPDATED_NAME, (COL_ID): THREE], [String, int]), COL_ID))

      verifyStoredValuesAndNulls(ms, tbl)
      String idCol = SqlIdentifier.render(COL_ID, true, ms.sqlDialect)
      assertEquals(1, ms.delete("delete from $tbl where $idCol = ${FIVE}"))
      assertEquals(FIVE, ms.select("select * from $tbl").rowCount())
      ms.dropTable(table)
      assertFalse(ms.tableExists(table))
    } finally {
      bestEffortDrop(ms, table)
    }
  }

  private void verifyStoredValuesAndNulls(MatrixSql ms, String tbl) {
    Connection con = ms.connect()
    String sql = "select ${q(COL_AMOUNT, ms)}, ${q(COL_CREATED_ON, ms)}, ${q(COL_UPDATED_AT, ms)}, " +
        "${q(COL_NAME, ms)} from $tbl where ${q(COL_ID, ms)} = ?"
    con.prepareStatement(sql).withCloseable { PreparedStatement ps ->
      ps.setInt(1, THREE)
      ps.executeQuery().withCloseable { ResultSet rs ->
        assertTrue(rs.next(), 'Updated row id=3 must exist')
        BigDecimal amount = rs.getBigDecimal(1)
        assertEquals(DECIMAL_SCALE, amount.scale())
        assert DECIMAL_7100 == amount
        assertNull(rs.getObject(TWO), 'Null LocalDate column must round-trip as null')
        assertEquals(DATETIME_VALUE, rs.getTimestamp(THREE).toLocalDateTime())
        assertEquals(UPDATED_NAME, rs.getString(FOUR))
      }
    }
    String seedSql = "select ${q(COL_AMOUNT, ms)}, ${q(COL_CREATED_ON, ms)} from $tbl where ${q(COL_ID, ms)} = 1"
    con.prepareStatement(seedSql).withCloseable { PreparedStatement ps ->
      ps.executeQuery().withCloseable { ResultSet rs ->
        assertTrue(rs.next())
        BigDecimal amount = rs.getBigDecimal(1)
        assertTrue(amount.precision() <= DECIMAL_PRECISION)
        assertEquals(DECIMAL_SCALE, amount.scale())
        assert DECIMAL_VALUE == amount
        assertEquals(DATE_VALUE, rs.getDate(TWO).toLocalDate())
      }
    }
  }

  private void verifyBinaryValues(MatrixSql ms, SqlExternalProfile profile, String suffix) {
    String table = "rtb_${suffix}"
    SqlDialect dialect = ms.sqlDialect
    String tbl = SqlIdentifier.renderTable(table, true, dialect)
    String payload = SqlIdentifier.render(COL_PAYLOAD, true, dialect)
    String idCol = SqlIdentifier.render(COL_ID, true, dialect)
    try {
      ms.create(table, singleIdMatrix(table), 1, true, COL_ID)
      ms.execute("alter table $tbl add $payload ${profile.binaryColumnType}")

      byte[] expected = [0, 1, TWO, -1, 127, -128] as byte[]
      assertEquals(1, ms.insert(table, rowOf([(COL_PAYLOAD): expected, (COL_ID): TWO], [byte[].class, int])))
      assertEquals(1, ms.insert(table,
          rowOf([(COL_ID): THREE, (COL_PAYLOAD): null], [int, byte[].class])))

      Connection con = ms.connect()
      con.prepareStatement("select $payload from $tbl where $idCol = ?").withCloseable { PreparedStatement ps ->
        ps.setInt(1, TWO)
        ps.executeQuery().withCloseable { ResultSet rs ->
          assertTrue(rs.next())
          assertArrayEquals(expected, rs.getBytes(1))
        }
      }
      con.prepareStatement("select $payload from $tbl where $idCol = ${THREE}")
          .withCloseable { PreparedStatement ps ->
        ps.executeQuery().withCloseable { ResultSet rs ->
          assertTrue(rs.next())
          assertNull(rs.getBytes(1))
        }
      }
      assertTrue(ms.tableExists(table))
    } finally {
      bestEffortDrop(ms, table)
    }
  }

  private void verifyQuotedIdentifiers(MatrixSql ms, String suffix) {
    String table = "rt q ${suffix}"
    SqlDialect dialect = ms.sqlDialect
    String tbl = SqlIdentifier.renderTable(table, true, dialect)
    String quotedWith = SqlIdentifier.quote(KEYWORD_TABLE, dialect)
    String mixed = SqlIdentifier.quote('MixedCase', dialect)
    String spaced = SqlIdentifier.quote('col space', dialect)
    String embedded = SqlIdentifier.quote('col"q', dialect)
    try {
      Matrix data = Matrix.builder(table).data([
          'id': SEED_ID_LIST, 'with': ['initial'], 'MixedCase': ['m1'], 'col space': ['s1'], 'col"q': ['q1']
      ]).types(int, String, String, String, String).build()
      ms.create(table, data, data.rowCount(), true, COL_ID)

      Row row = rowOf([
          'col"q': QUOTED_EXPECTED[THREE], 'col space': QUOTED_EXPECTED[TWO],
          'MixedCase': 'm2', 'with': QUOTED_EXPECTED[0], 'id': TWO
      ], [String, String, String, String, int])
      assertEquals(1, ms.insert(table, row))
      assertEquals(1, ms.update(table,
          rowOf(['id': TWO, 'MixedCase': QUOTED_EXPECTED[1]], [int, String]), COL_ID))

      String sql = "select $quotedWith, $mixed, $spaced, $embedded from $tbl " +
          "where ${SqlIdentifier.quote(COL_ID, dialect)} = ${TWO}"
      ms.connect().prepareStatement(sql).withCloseable { PreparedStatement ps ->
        ps.executeQuery().withCloseable { ResultSet rs ->
          assertTrue(rs.next())
          assertEquals(QUOTED_EXPECTED[0], rs.getString(1))
          assertEquals(QUOTED_EXPECTED[1], rs.getString(TWO))
          assertEquals(QUOTED_EXPECTED[TWO], rs.getString(THREE))
          assertEquals(QUOTED_EXPECTED[THREE], rs.getString(FOUR))
        }
      }
      assertTrue(ms.tableExists(table))
    } finally {
      bestEffortDrop(ms, table)
    }
  }

  private void verifyUnquotedInsert(MatrixSql ms, String suffix) {
    String table = "unq_${suffix}"
    Connection con = ms.connect()
    try {
      Matrix seed = Matrix.builder(table).data([id: SEED_ID_LIST, label: ['seed'], amount: [1.25]])
          .types(int, String, BigDecimal).build()
      ms.matrixDbUtil.create(table, con, seed, crudPropsForUnquoted(), false, [COL_ID] as String[])

      assertEquals(1, ms.insert(table, rowOf(
          [label: UNQUOTED_EXPECTED[TWO], amount: 2.5, id: TWO], [String, BigDecimal, int])))
      Matrix batch = Matrix.builder('unrelated').data([
          amount: [3.75, 9.75], label: [UNQUOTED_EXPECTED[THREE], 'r4'], id: [THREE, FOUR]
      ]).types(BigDecimal, String, int).build()
      assertEquals(TWO, ms.insert(table, batch))
      Matrix named = Matrix.builder(table).data([amount: [7.5], label: [UNQUOTED_EXPECTED[FIVE]], id: [FIVE]])
          .types(BigDecimal, String, int).build()
      assertEquals(1, ms.insert(named))
      assertEquals(1, ms.matrixDbUtil.insert(con, table,
          rowOf([amount: 6.75, label: UNQUOTED_EXPECTED[SIX], id: SIX], [BigDecimal, String, int]), false))

      String sql = "select ${SqlIdentifier.render(COL_LABEL, false)} from ${SqlIdentifier.renderTable(table, false)} " +
          "where ${SqlIdentifier.render(COL_ID, false)} = ?"
      con.prepareStatement(sql).withCloseable { PreparedStatement ps ->
        UNQUOTED_EXPECTED.each { Integer key, String expected ->
          ps.setInt(1, key)
          ps.executeQuery().withCloseable { ResultSet rs ->
            assertTrue(rs.next(), "Unquoted insert row id=$key must exist")
            assertEquals(expected, rs.getString(1), "Value for id=$key must bind to label column")
          }
        }
      }
    } finally {
      bestEffortDrop(ms, table)
    }
  }

  private void verifySchemaDiscovery(MatrixSql ms, SqlExternalProfile profile, String suffix) {
    String table = "sch_${suffix}"
    try {
      ms.create(table, singleIdMatrix(table), 1, true, COL_ID)
      assertTrue(ms.tableExists(table), 'tableExists must find created table in current schema/catalog')
      assertTrue(ms.getTableNames().any { String name -> name.equalsIgnoreCase(table) },
          'getTableNames must list created table in current schema/catalog')
      assertFalse(ms.tableExists("${table}_missing"), 'tableExists must not match nonexistent table')
    } finally {
      bestEffortDrop(ms, table)
    }
    if (profile.underscoreSchemaRegression) {
      verifyUnderscoreSchemaIsolation(ms)
    }
  }

  private void verifyUnderscoreSchemaIsolation(MatrixSql ms) {
    SqlDialect dialect = ms.sqlDialect
    String schemaAb = SqlIdentifier.quote(SCHEMA_A_B, dialect)
    String schemaAxb = SqlIdentifier.quote(SCHEMA_A_X_B, dialect)
    Connection con = ms.connect()
    String originalSchema = con.schema
    dropSchemaQuietly(con, SCHEMA_A_B)
    dropSchemaQuietly(con, SCHEMA_A_X_B)
    try {
      con.createStatement().withCloseable { Statement st ->
        st.execute("CREATE SCHEMA ${schemaAb}")
        st.execute("CREATE SCHEMA ${schemaAxb}")
        String pkCol = SqlIdentifier.quote(COL_ID, dialect)
        st.execute("CREATE TABLE ${schemaAb}.${SqlIdentifier.quote(TABLE_ONLY_AB, dialect)} (${pkCol} INTEGER PRIMARY KEY)")
        st.execute("CREATE TABLE ${schemaAxb}.${SqlIdentifier.quote(TABLE_ONLY_AXB, dialect)} (${pkCol} INTEGER PRIMARY KEY)")
      }
      MatrixDbUtil.clearTableMetadataCache(con)
      con.setSchema(SCHEMA_A_B)
      assertTrue(ms.tableExists(TABLE_ONLY_AB), 'Current schema A_B table must be visible')
      assertFalse(ms.tableExists(TABLE_ONLY_AXB), 'Schema AXB table must not be visible from schema A_B')
      Set<String> names = ms.getTableNames()
      assertTrue(names.any { String n -> n.equalsIgnoreCase(TABLE_ONLY_AB) })
      assertFalse(names.any { String n -> n.equalsIgnoreCase(TABLE_ONLY_AXB) })
      assertEquals([COL_ID], ms.matrixDbUtil.primaryKeyColumns(con, TABLE_ONLY_AB).toList())
    } finally {
      try {
        if (originalSchema != null) {
          con.setSchema(originalSchema)
        }
      } catch (Exception ignored) {
        // restoring current schema is best-effort and must not mask a contract assertion failure
      }
      dropSchemaQuietly(con, SCHEMA_A_B)
      dropSchemaQuietly(con, SCHEMA_A_X_B)
      MatrixDbUtil.clearTableMetadataCache(con)
    }
  }

  private static void dropSchemaQuietly(Connection con, String schemaName) {
    try {
      String quote = con.getMetaData().identifierQuoteString ?: ''
      String quoted = quote ? "${quote}${schemaName}${quote}" : schemaName
      con.createStatement().withCloseable { Statement st ->
        try {
          st.execute("DROP SCHEMA ${quoted} CASCADE")
        } catch (SQLException cascadeUnsupported) {
          List<String> tables = []
          con.getMetaData().getTables(null, schemaName, null, ['TABLE'] as String[]).withCloseable { ResultSet rs ->
            while (rs.next()) {
              tables << rs.getString('TABLE_NAME')
            }
          }
          tables.each { String t -> st.execute("DROP TABLE ${quoted}.${t}") }
          st.execute("DROP SCHEMA ${quoted} RESTRICT")
        }
      }
    } catch (Exception ignored) {
      // schema may not exist; best-effort cleanup never masks a contract assertion failure
    }
  }

  private static Map<String, Map<String, Integer>> crudProps() {
    [
        (COL_ID): [:],
        (COL_NAME): [(SqlTypeMapper.VARCHAR_SIZE): VARCHAR_SIZE],
        (COL_AMOUNT): [(SqlTypeMapper.DECIMAL_PRECISION): DECIMAL_PRECISION,
                       (SqlTypeMapper.DECIMAL_SCALE): DECIMAL_SCALE],
        (COL_CREATED_ON): [:],
        (COL_UPDATED_AT): [:]
    ]
  }

  private static Map<String, Map<String, Integer>> crudPropsForUnquoted() {
    [
        (COL_ID): [:],
        (COL_LABEL): [(SqlTypeMapper.VARCHAR_SIZE): VARCHAR_SIZE],
        (COL_AMOUNT): [(SqlTypeMapper.DECIMAL_PRECISION): DECIMAL_PRECISION,
                       (SqlTypeMapper.DECIMAL_SCALE): DECIMAL_SCALE]
    ]
  }

  private static Matrix singleIdMatrix(String table) {
    Matrix.builder(table).data([id: SEED_ID_LIST]).types(int).build()
  }

  private static Matrix crudMatrix(List ids, List names, List amounts) {
    List<LocalDate> dates = ids.collect { DATE_VALUE }
    List<LocalDateTime> times = ids.collect { DATETIME_VALUE }
    Matrix.builder('crud_seed').data([
        (COL_ID): ids, (COL_NAME): names, (COL_AMOUNT): amounts,
        (COL_CREATED_ON): dates, (COL_UPDATED_AT): times
    ]).types(int, String, BigDecimal, LocalDate, LocalDateTime).build()
  }

  private static Row rowOf(Map<String, Object> values, List<Class> types) {
    Map<String, List> data = [:]
    values.each { String key, Object value -> data.put(key, [value]) }
    Matrix.builder('contract_row').data(data).types(types as Class[]).build().row(0)
  }

  private static String q(String identifier, MatrixSql ms) {
    SqlIdentifier.quote(identifier, ms.sqlDialect)
  }

  private static void bestEffortDrop(MatrixSql ms, String tableName) {
    try {
      if (ms.tableExists(tableName)) {
        ms.dropTable(tableName)
      }
    } catch (Exception ignored) {
      // never let cleanup mask the original test result
    }
  }

  private static String quoteChar(DataBaseProvider provider) {
    boolean backtick = provider == DataBaseProvider.MYSQL || provider == DataBaseProvider.MARIADB
    backtick ? '`' : '"'
  }
}
