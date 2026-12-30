import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import support.TestDbVersions

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.sql.MatrixDbUtil
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet
import java.sql.SQLException

class MatrixDbSchemaDiscoveryTest {

  @Test
  void testUnderscoreSchemaDoesNotDiscoverAxbTables() {
    try (MatrixSql ms = openH2('schema_under')) {
      setupSchemas(ms)
      Connection con = ms.connect()
      MatrixDbUtil util = new MatrixDbUtil(DataBaseProvider.H2)
      con.setSchema('A_B')
      assertEquals('A_B', con.schema)

      assertTrue(util.tableExists(con, 'ONLY_AB'))
      assertFalse(util.tableExists(con, 'ONLY_AXB'))
      assertTrue(util.getTableNames(con).contains('ONLY_AB'))
      assertFalse(util.getTableNames(con).contains('ONLY_AXB'))

      assertArrayEquals(['a'] as String[], util.primaryKeyColumns(con, 'SHARED'))
      assertArrayEquals(['k1'] as String[], util.primaryKeyColumns(con, 'T_1'))

      con.setSchema('AXB')
      MatrixDbUtil.clearTableMetadataCache(con)
      assertFalse(util.tableExists(con, 'ONLY_AB'))
      assertTrue(util.tableExists(con, 'ONLY_AXB'))
      assertFalse(util.getTableNames(con).contains('ONLY_AB'))
      assertArrayEquals(['x', 'y'] as String[], util.primaryKeyColumns(con, 'SHARED'))
    }
  }

  @Test
  void testSchemaIsolationForUpdateResolutionAndCreateCheck() {
    try (MatrixSql ms = openH2('schema_update_create')) {
      setupSchemas(ms)
      Connection con = ms.connect()
      con.setSchema('A_B')
      ms.update('SET SCHEMA \'A_B\'')

      Row abRow = rowOf(['a': [10], 'only_ab': ['fromAB']])
      assertEquals(1, ms.update('SHARED', abRow))
      Matrix axbShared = ms.select('SELECT * FROM "AXB"."SHARED"')
      assertEquals(1, axbShared.rowCount(), 'Updating SHARED in A_B must not touch AXB.SHARED row count')
      assertEquals(99, axbShared[0, 1], 'Updating SHARED in A_B must not touch AXB.SHARED values')

      def prepared = util(ms).createPreparedUpdate(con, 'SHARED', abRow)
      assertEquals(['only_ab'], prepared.updateColumns)
      assertEquals(['a'], prepared.matchColumns)
      assertTrue(prepared.sql.contains('"SHARED"'))
      assertTrue(prepared.sql.contains('where "a" = ?'))

      Matrix newTable = Matrix.builder('ONLY_AXB').data([id: [7]]).types(int).build()
      Map createdAb = ms.create('ONLY_AXB', newTable)
      assertTrue(createdAb.inserted >= 0)
      assertTrue(util(ms).tableExists(con, 'ONLY_AXB'))

      con.setSchema('AXB')
      MatrixDbUtil.clearTableMetadataCache(con)
      assertEquals(0, ms.select('SELECT * FROM "AXB"."ONLY_AXB" WHERE "id" = 7').rowCount(),
          'CREATE in A_B must not write into AXB.ONLY_AXB')
      assertTrue(ms.tableExists('SHARED'))
    }
  }

  @Test
  void testPercentAndEscapeCharacterSchemas() {
    try (MatrixSql ms = openH2('schema_pct_esc')) {
      setupSchemas(ms)
      Connection con = ms.connect()
      MatrixDbUtil util = new MatrixDbUtil(DataBaseProvider.H2)

      con.setSchema('P%Q')
      assertEquals('P%Q', con.schema)
      assertTrue(util.tableExists(con, 'PCT_TBL'))
      assertFalse(util.tableExists(con, 'PZQ_TBL'))
      assertTrue(util.getTableNames(con).contains('PCT_TBL'))
      assertFalse(util.getTableNames(con).contains('PZQ_TBL'))
      assertArrayEquals(['p'] as String[], util.primaryKeyColumns(con, 'PCT_TBL'))

      con.setSchema('PZQ')
      assertTrue(util.tableExists(con, 'PZQ_TBL'))
      assertFalse(util.tableExists(con, 'PCT_TBL'))

      con.setSchema('S\\T')
      assertEquals('S\\T', con.schema)
      assertTrue(util.tableExists(con, 'ESC_TBL'))
      assertFalse(util.tableExists(con, 'ST_TBL'))
      assertTrue(util.getTableNames(con).contains('ESC_TBL'))
      assertFalse(util.getTableNames(con).contains('ST_TBL'))

      con.setSchema('ST')
      assertTrue(util.tableExists(con, 'ST_TBL'))
      assertFalse(util.tableExists(con, 'ESC_TBL'))
    }
  }

  @Test
  void testDriverIgnoringSchemaPatternStillFilteredByExactResultFilter() {
    try (MatrixSql ms = openH2('schema_proxy_ignore')) {
      setupSchemas(ms)
      Connection delegate = ms.connect()
      delegate.setSchema('A_B')

      for (Object escapeMode : ['', 'THROW']) {
        DatabaseMetaData proxyMeta = ignorePatternMetadata(delegate.getMetaData(), escapeMode)
        Connection proxyCon = proxyConnection(delegate, proxyMeta)
        MatrixDbUtil util = new MatrixDbUtil(DataBaseProvider.H2)

        assertTrue(util.tableExists(proxyCon, 'ONLY_AB'), "escapeMode=$escapeMode")
        assertFalse(util.tableExists(proxyCon, 'ONLY_AXB'), "escapeMode=$escapeMode")
        assertFalse(util.getTableNames(proxyCon).contains('ONLY_AXB'))
        assertArrayEquals(['a'] as String[], util.primaryKeyColumns(proxyCon, 'SHARED'))
      }
    }
  }

  @Test
  void testMissingLocationValuesOnGetTablesRemainCompatible() {
    try (MatrixSql ms = openH2('schema_missing_loc')) {
      setupSchemas(ms)
      Connection delegate = ms.connect()
      delegate.setSchema('A_B')
      [null, ''].each { String missingLoc ->
        DatabaseMetaData proxyMeta = blankLocationMetadata(delegate.getMetaData(), missingLoc)
        MatrixDbUtil util = new MatrixDbUtil(DataBaseProvider.H2)
        Connection proxyCon = proxyConnection(delegate, proxyMeta)
        assertTrue(util.tableExists(proxyCon, 'ONLY_AB'))
        assertTrue(util.getTableNames(proxyCon).contains('ONLY_AB'))
      }
    }
  }

  @Test
  void testEscapeSearchPatternNullEmptyAndEscapes() {
    assertNull(MatrixDbUtil.escapeSearchPattern(null, '\\'))
    assertEquals('', MatrixDbUtil.escapeSearchPattern('', '\\'))
    assertEquals('A_B', MatrixDbUtil.escapeSearchPattern('A_B', ''))
    assertEquals('A_B', MatrixDbUtil.escapeSearchPattern('A_B', null))
    assertEquals('A\\_B', MatrixDbUtil.escapeSearchPattern('A_B', '\\'))
    assertEquals('P\\%Q', MatrixDbUtil.escapeSearchPattern('P%Q', '\\'))
    assertEquals('S\\\\T', MatrixDbUtil.escapeSearchPattern('S\\T', '\\'))
    assertEquals('A///_B//P/%Q', MatrixDbUtil.escapeSearchPattern('A/_B/P%Q', '/'))
  }

  private static MatrixDbUtil util(MatrixSql ms) {
    ms.matrixDbUtil
  }

  private static MatrixSql openH2(String name) {
    MatrixSqlFactory.createH2("jdbc:h2:mem:${name}_${System.nanoTime()};DB_CLOSE_DELAY=-1", 'sa', '123', null, TestDbVersions.h2Version())
  }

  private static void setupSchemas(MatrixSql ms) {
    List<String> ddl = [
        'CREATE SCHEMA "A_B"', 'CREATE SCHEMA "AXB"', 'CREATE SCHEMA "P%Q"',
        'CREATE SCHEMA "PZQ"', 'CREATE SCHEMA "S\\T"', 'CREATE SCHEMA "ST"',
        'CREATE TABLE "A_B"."SHARED" ("a" INT PRIMARY KEY, "only_ab" VARCHAR(20))',
        'CREATE TABLE "AXB"."SHARED" ("x" INT, "y" INT, PRIMARY KEY ("x", "y"))',
        "INSERT INTO \"A_B\".\"SHARED\" VALUES (10, 'orig')",
        'INSERT INTO "AXB"."SHARED" VALUES (10, 99)',
        'CREATE TABLE "A_B"."ONLY_AB" ("id" INT PRIMARY KEY)',
        'CREATE TABLE "AXB"."ONLY_AXB" ("id" INT PRIMARY KEY)',
        'CREATE TABLE "A_B"."T_1" ("k1" INT PRIMARY KEY)',
        'CREATE TABLE "A_B"."TX1" ("k2" INT PRIMARY KEY)',
        'CREATE TABLE "P%Q"."PCT_TBL" ("p" INT PRIMARY KEY)',
        'CREATE TABLE "PZQ"."PZQ_TBL" ("q" INT PRIMARY KEY)',
        'CREATE TABLE "S\\T"."ESC_TBL" ("e" INT PRIMARY KEY)',
        'CREATE TABLE "ST"."ST_TBL" ("s" INT PRIMARY KEY)'
    ]
    ddl.each { String sql -> ms.execute(sql) }
  }

  private static Row rowOf(Map<String, List> data) {
    Matrix m = Matrix.builder('r').data(data).types(data.values().collect { list ->
      list.first() instanceof Integer ? int : String
    } as Class[]).build()
    m.row(0)
  }

  private static DatabaseMetaData ignorePatternMetadata(DatabaseMetaData delegate, Object escapeMode) {
    Proxy.newProxyInstance(DatabaseMetaData.classLoader, [DatabaseMetaData] as Class[]) {
        Object proxy, Method method, Object[] args ->
      if (method.name == 'getTables') {
        return delegate.getTables(args[0] as String, null, args[2] as String, args[3] as String[])
      }
      if (method.name == 'getSearchStringEscape') {
        if (escapeMode == 'THROW') {
          throw new SQLException('simulated missing search escape')
        }
        return escapeMode
      }
      invokeDelegate(delegate, method, args)
    } as DatabaseMetaData
  }

  private static DatabaseMetaData blankLocationMetadata(DatabaseMetaData delegate, String blankValue) {
    Proxy.newProxyInstance(DatabaseMetaData.classLoader, [DatabaseMetaData] as Class[]) {
        Object proxy, Method method, Object[] args ->
      Object result = invokeDelegate(delegate, method, args)
      method.name == 'getTables' ? resultSetWithBlankSchema(result as ResultSet, blankValue) : result
    } as DatabaseMetaData
  }

  private static ResultSet resultSetWithBlankSchema(ResultSet delegate, String blankValue) {
    Proxy.newProxyInstance(ResultSet.classLoader, [ResultSet] as Class[]) {
        Object proxy, Method method, Object[] args ->
      if (method.name == 'getString' && args?.length == 1 && args[0] == 'TABLE_SCHEM') {
        return blankValue
      }
      invokeDelegate(delegate, method, args)
    } as ResultSet
  }

  private static Connection proxyConnection(Connection delegate, DatabaseMetaData metadata) {
    Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
        Object proxy, Method method, Object[] args ->
      method.name == 'getMetaData' ? metadata : invokeDelegate(delegate, method, args)
    } as Connection
  }

  private static Object invokeDelegate(Object delegate, Method method, Object[] args) {
    try {
      return method.invoke(delegate, args)
    } catch (InvocationTargetException e) {
      throw e.targetException
    }
  }
}
