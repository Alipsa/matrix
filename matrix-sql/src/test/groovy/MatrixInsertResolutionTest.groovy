import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import support.TestDbVersions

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
import java.sql.Statement
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

class MatrixInsertResolutionTest {

  @Test
  void testH2UnquotedCreateAllInsertPathsWithReorderedColumns() {
    try (MatrixSql ms = openH2('ins_h2')) {
      Matrix seed = Matrix.builder('unq_h2').data([id: [1], name: ['seed'], amount: [1.5]]).types(int, String, BigDecimal).build()
      ms.create('unq_h2', seed, seed.rowCount(), false, 'id')

      assertEquals(1, ms.insert('unq_h2', rowOf([name: ['r1'], amount: [2.5], id: [2]])))
      assertEquals(1, ms.insert(seedRef('unq_h2'), rowOf([amount: [3.5], id: [3], name: ['r2']])))

      Matrix batch1 = Matrix.builder('other_name').data([name: ['r3', 'r4'], id: [4, 5], amount: [4.5, 5.5]])
          .types(String, int, BigDecimal).build()
      assertEquals(2, ms.insert('unq_h2', batch1))

      Matrix batch2 = Matrix.builder('unq_h2').data([amount: [6.5], name: ['r5'], id: [6]])
          .types(BigDecimal, String, int).build()
      assertEquals(1, ms.insert(batch2))

      verifySixRowsInColumnPositions(ms, 'select * from unq_h2 order by ID')
    }
  }

  @Test
  void testDerbyUnquotedCreateAllInsertPathsWithReorderedColumns() {
    String dbName = "memory:ins_derby_${System.nanoTime()}"
    try (MatrixSql ms = MatrixSqlFactory.createDerby(dbName, TestDbVersions.derbyVersion())) {
      Matrix seed = Matrix.builder('unq_derby').data([id: [1], name: ['seed'], amount: [1.5]]).types(int, String, BigDecimal).build()
      ms.create('unq_derby', seed, seed.rowCount(), false, 'id')

      assertEquals(1, ms.insert('unq_derby', rowOf([name: ['r1'], amount: [2.5], id: [2]])))
      assertEquals(1, ms.insert(seedRef('unq_derby'), rowOf([amount: [3.5], id: [3], name: ['r2']])))

      Matrix batch1 = Matrix.builder('other_name').data([name: ['r3', 'r4'], id: [4, 5], amount: [4.5, 5.5]])
          .types(String, int, BigDecimal).build()
      assertEquals(2, ms.insert('unq_derby', batch1))

      Matrix batch2 = Matrix.builder('unq_derby').data([amount: [6.5], name: ['r5'], id: [6]])
          .types(BigDecimal, String, int).build()
      assertEquals(1, ms.insert(batch2))

      verifySixRowsInColumnPositions(ms, 'select * from unq_derby order by ID')
    }
  }

  @Test
  void testMatrixDbUtilInsertOverloadsAndExplicitAddQuotesFalse() {
    try (MatrixSql ms = openH2('ins_util')) {
      Connection con = ms.connect()
      MatrixDbUtil util = ms.matrixDbUtil
      Matrix seed = Matrix.builder('u_tbl').data([id: [1], name: ['a']]).types(int, String).build()
      util.create('u_tbl', con, seed, util.createMappings(seed, 1), false, ['id'] as String[])

      assertEquals(1, util.insert(con, 'u_tbl', Matrix.builder('x').data([name: ['b'], id: [2]]).types(String, int).build()))
      assertEquals(1, util.insert(con, 'u_tbl', rowOf([name: ['c'], id: [3]])))
      assertEquals(1, util.insert(con, 'u_tbl', rowOf([id: [4], name: ['d']]), true))
      assertEquals(1, util.insert(con, 'u_tbl', Matrix.builder('x').data([id: [5], name: ['e']]).types(int, String).build(), true))
      assertEquals(1, util.insert(con, 'u_tbl', Matrix.builder('x').data([name: ['f'], id: [6]]).types(String, int).build(), false))

      List<String> capturedSql = Collections.synchronizedList([])
      Connection captureCon = capturingPrepareConnection(con, capturedSql)
      assertEquals(1, util.insert(captureCon, 'u_tbl', Matrix.builder('x').data([id: [7], name: ['g']]).types(int, String).build(), false))
      assertEquals(1, capturedSql.size())
      assertFalse(capturedSql[0].contains('"'), "addQuotes=false insert must render unquoted SQL: ${capturedSql[0]}")

      assertEquals(7, ms.select('select * from u_tbl').rowCount())
    }
  }

  @Test
  void testQuotedMixedCaseUnusualAndKeywordIdentifiersRoundTrip() {
    try (MatrixSql ms = openH2('ins_quoted')) {
      Matrix data = Matrix.builder('q_table').data([
          'id': [1], 'First Name': ['Alice'], 'select': ['init'], 'col"q': ['dq']
      ]).types(int, String, String, String).build()
      ms.create('q_table', data, data.rowCount(), true, 'id')

      Row row = rowOf(['col"q': ['x1'], 'select': ['s1'], 'First Name': ['Bob'], 'id': [2]])
      assertEquals(1, ms.insert('q_table', row))

      Matrix batch = Matrix.builder('q_table').data([
          'select': ['s2'], 'id': [3], 'col"q': ['x2'], 'First Name': ['Cid']
      ]).types(String, int, String, String).build()
      assertEquals(1, ms.insert('q_table', batch))

      Matrix stored = ms.select('select * from q_table order by "id"')
      assertEquals(3, stored.rowCount())
      assertEquals('Bob', stored[1, 'First Name'])
      assertEquals('s2', stored[2, 'select'])
      assertEquals('x2', stored[2, 'col"q'])
    }
  }

  @Test
  void testMissingColumnsRejectedBeforePrepareStatementWithNoDataInserted() {
    try (MatrixSql ms = openH2('ins_missing')) {
      createSimpleH2Table(ms, 'miss_t')
      AtomicInteger prepareCalls = new AtomicInteger()
      Connection countingCon = countingPrepareConnection(ms.connect(), prepareCalls)
      MatrixDbUtil util = ms.matrixDbUtil

      Row badRow = rowOf(['id': [10], 'not_a_column': ['x'], 'name': ['bad']])
      IllegalArgumentException ex = assertThrows(IllegalArgumentException) {
        util.insert(countingCon, 'miss_t', badRow, true)
      }
      assertTrue(ex.message.startsWith('Cannot insert miss_t'), ex.message)

      Matrix badMatrix = Matrix.builder('x').data([id: [11], 'not_a_column': ['y']]).types(int, String).build()
      assertThrows(IllegalArgumentException) { util.insert(countingCon, 'miss_t', badMatrix, true) }
      assertEquals(0, prepareCalls.get(), 'Invalid insert columns must fail before prepareStatement')

      assertThrows(IllegalArgumentException) { ms.insert('miss_t', badRow) }
      assertEquals(1, ms.select('select * from miss_t').rowCount(), 'Rejected inserts must insert no data')
    }
  }

  @Test
  void testAmbiguousAndDuplicateColumnMappingsRejectedWithNoDataInserted() {
    try (MatrixSql ms = openH2('ins_ambig')) {
      ms.execute('CREATE TABLE "case_amb" ("Name" VARCHAR(20), "NAME" VARCHAR(20))')
      assertEquals(0, ms.select('select * from "case_amb"').rowCount())

      Row ambiguousRow = rowOf(['name': ['lower']])
      IllegalArgumentException ambEx = assertThrows(IllegalArgumentException) {
        ms.insert('case_amb', ambiguousRow)
      }
      assertTrue(ambEx.message.contains('ambiguous'), ambEx.message)
      assertEquals(0, ms.select('select * from "case_amb"').rowCount())

      createSimpleH2Table(ms, 'dup_t')
      Matrix dupMatrix = Matrix.builder('dup_t').data(['id': [2], 'ID': [3], 'name': ['x']])
          .types(int, int, String).build()
      IllegalArgumentException dupEx = assertThrows(IllegalArgumentException) {
        ms.insert('dup_t', dupMatrix)
      }
      assertTrue(dupEx.message.contains('same table column'), dupEx.message)
      assertEquals(1, ms.select('select * from dup_t').rowCount(), 'Duplicate target mapping must insert nothing')
    }
  }

  @Test
  void testFallbackWhenTableMetadataUnavailableUsesDialectOriginalNames() {
    try (MatrixSql ms = openH2('ins_fallback')) {
      ms.execute('CREATE TABLE fb_tab ("id" INT, "name" VARCHAR(20))')
      Connection realCon = ms.connect()
      MatrixDbUtil util = ms.matrixDbUtil
      Matrix table = Matrix.builder('fb_tab').data([id: [5], name: ['fallbackVal']]).types(int, String).build()

      Connection hideCon = hideTablesConnection(realCon)
      assertEquals(1, util.insert(hideCon, 'fb_tab', table, true))
      assertEquals(1, ms.select('select * from fb_tab').rowCount())

      DatabaseMetaData brokenMeta = Proxy.newProxyInstance(
          DatabaseMetaData.classLoader,
          [DatabaseMetaData] as Class[]
      ) { Object proxy, Method method, Object[] args ->
        if (method.name == 'getTables') {
          throw new SQLException('metadata read failure')
        }
        invokeDelegate(realCon.getMetaData(), method, args)
      } as DatabaseMetaData
      Connection brokenCon = proxyConnection(realCon, brokenMeta)
      assertThrows(SQLException) {
        util.insert(brokenCon, 'fb_tab', table, true)
      }
      assertEquals(1, ms.select('select * from fb_tab').rowCount())
    }
  }

  private static Connection hideTablesConnection(Connection realCon) {
    DatabaseMetaData meta = Proxy.newProxyInstance(
        DatabaseMetaData.classLoader,
        [DatabaseMetaData] as Class[]
    ) { Object proxy, Method method, Object[] args ->
      if (method.name == 'getTables') {
        Object realRs = invokeDelegate(realCon.getMetaData(), method, args)
        return Proxy.newProxyInstance(
            ResultSet.classLoader,
            [ResultSet] as Class[]
        ) { Object rsProxy, Method rsMethod, Object[] rsArgs ->
          rsMethod.name == 'next' ? false : invokeDelegate(realRs, rsMethod, rsArgs)
        } as ResultSet
      }
      invokeDelegate(realCon.getMetaData(), method, args)
    } as DatabaseMetaData
    proxyConnection(realCon, meta)
  }

  private static Connection proxyConnection(Connection delegate, DatabaseMetaData meta) {
    Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) { Object proxy, Method method, Object[] args ->
      method.name == 'getMetaData' ? meta : invokeDelegate(delegate, method, args)
    } as Connection
  }

  private static void createSimpleH2Table(MatrixSql ms, String tableName) {
    Matrix seed = Matrix.builder(tableName).data([id: [1], name: ['seed']]).types(int, String).build()
    ms.create(tableName, seed, seed.rowCount(), true, 'id')
  }

  private static void verifySixRowsInColumnPositions(MatrixSql ms, String query) {
    Matrix rows = ms.select(query)
    assertEquals(6, rows.rowCount())
    for (int r = 0; r < 6; r++) {
      int id = rows[r, 'ID'] as int
      assertEquals("r${id - 1}".replace('r0', 'seed'), rows[r, 'NAME'])
      assertEquals(BigDecimal.valueOf(id) + 0.5, (rows[r, 'AMOUNT'] as BigDecimal))
    }
    assertEquals('seed', rows[0, 'NAME'])
  }


  @Test
  void testDoubleInIntegerDeclaredColumnInsertsUnchangedThroughAllPaths() {
    try (MatrixSql ms = openH2('raw_double')) {
      ms.update('create table raw_double_t (d double)')
      Matrix m = Matrix.builder('raw_double_t').data([d: [1.5d]]).types(Integer).build()
      assertEquals(1.5d, m.row(0).get(0) as Double)

      assertEquals(1, ms.insert('raw_double_t', m))
      assertEquals(1, ms.insert('raw_double_t', m.row(0)))
      assertEquals(1, ms.matrixDbUtil.insert(ms.connect(), 'raw_double_t', m))
      assertEquals(1, ms.matrixDbUtil.insert(ms.connect(), 'raw_double_t', m.row(0)))

      assertEquals([1.5d, 1.5d, 1.5d, 1.5d], readDoubles(ms, 'select d from raw_double_t'))
    }
  }

  @Test
  void testStringInLocalDateDeclaredColumnInsertsUnchangedThroughAllPaths() {
    try (MatrixSql ms = openH2('raw_date')) {
      ms.update('create table raw_date_t (d varchar(32))')
      Matrix m = Matrix.builder('raw_date_t').data([d: ['2024-01-02']]).types(LocalDate).build()
      assertEquals('2024-01-02', m.row(0).get(0))

      assertEquals(1, ms.insert('raw_date_t', m))
      assertEquals(1, ms.insert('raw_date_t', m.row(0)))
      assertEquals(1, ms.matrixDbUtil.insert(ms.connect(), 'raw_date_t', m))
      assertEquals(1, ms.matrixDbUtil.insert(ms.connect(), 'raw_date_t', m.row(0)))

      assertEquals(['2024-01-02', '2024-01-02', '2024-01-02', '2024-01-02'],
          readStrings(ms, 'select d from raw_date_t'))
    }
  }

  private static List<Double> readDoubles(MatrixSql ms, String sql) {
    ms.connect().createStatement().withCloseable { Statement st ->
      st.executeQuery(sql).withCloseable { ResultSet rs ->
        List<Double> values = []
        while (rs.next()) {
          values << rs.getDouble(1)
        }
        values
      }
    }
  }

  private static List<String> readStrings(MatrixSql ms, String sql) {
    ms.connect().createStatement().withCloseable { Statement st ->
      st.executeQuery(sql).withCloseable { ResultSet rs ->
        List<String> values = []
        while (rs.next()) {
          values << rs.getString(1)
        }
        values
      }
    }
  }

  private static Matrix seedRef(String name) {
    Matrix.builder(name).data([id: [0], name: ['ref'], amount: [0]]).types(int, String, BigDecimal).build()
  }

  private static Row rowOf(Map<String, List> data) {
    List<Class> types = data.values().collect { list ->
      list.first() instanceof BigDecimal ? BigDecimal : list.first() instanceof Integer ? int : String
    }
    Matrix.builder('row').data(data).types(types as Class[]).build().row(0)
  }

  private static MatrixSql openH2(String name) {
    MatrixSqlFactory.createH2("jdbc:h2:mem:${name}_${System.nanoTime()};DB_CLOSE_DELAY=-1", 'sa', '123', null, TestDbVersions.h2Version())
  }

  private static Connection capturingPrepareConnection(Connection delegate, List<String> capturedSql) {
    Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
        Object proxy, Method method, Object[] args ->
      if (method.name == 'prepareStatement') {
        capturedSql << (args[0] as String)
      }
      invokeDelegate(delegate, method, args)
    } as Connection
  }

  private static Connection countingPrepareConnection(Connection delegate, AtomicInteger counter) {
    Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
        Object proxy, Method method, Object[] args ->
      if (method.name == 'prepareStatement') {
        counter.incrementAndGet()
      }
      invokeDelegate(delegate, method, args)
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
