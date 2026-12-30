import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import support.TestDbVersions

import se.alipsa.groovy.datautil.ConnectionInfo
import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.sql.MatrixDbUtil
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory
import se.alipsa.matrix.sql.SqlDialect

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.SQLException
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MatrixDialectIntegrationTest {

  @Test
  void testCommonH2NamesRemainAccessibleToRawSqlAndDropUsesStoredCase() {
    try (MatrixSql owner = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:common_names_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version())) {
      [DataBaseProvider.H2, DataBaseProvider.UNKNOWN].each { DataBaseProvider provider ->
        try (MatrixSql ms = new MatrixSql(owner.connect(), provider)) {
          ['Temp', 'Catalog', 'Memory', 'Local', 'Commit', 'Current', 'Escape', 'Every',
           'Filter', 'Groups', 'Lateral', 'Merge', 'Nulls', 'Only', 'Over', 'Range', 'Recursive',
           'Rollback', 'Rows', 'Similar'].each { String name ->
            Matrix table = Matrix.builder(name).data([id: [1]]).types(int).build()
            assertTrue(ms.createDdl(table).startsWith("create table ${name} ("))
            ms.create(table)
            assertEquals(1, ms.select("select * from ${name}").rowCount())
            ms.dropTable(name.toLowerCase(Locale.ROOT))
            assertFalse(ms.tableExists(name))
          }
        }
      }
      owner.execute('create table temp (id int)')
      assertTrue(owner.tableExists('temp'))
      owner.dropTable('temp')
      assertFalse(owner.tableExists('temp'))
      owner.execute('create table "MiXeD" (id int)')
      owner.dropTable('mixed')
      assertFalse(owner.tableExists('MiXeD'))
    }
  }

  @Test
  void testDropCaseClashesPreserveExactMatchesAndUnquotedFallback() {
    try (MatrixSql ms = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:drop_clash_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version())) {
      ms.execute('create table TEMP (id int)')
      ms.execute('create table "Temp" (id int)')
      ms.execute('create table "temp" (id int)')
      ms.dropTable('temp')
      assertTrue(ms.tableNames.containsAll(['TEMP', 'Temp']))
      assertFalse(ms.tableNames.contains('temp'))
      ms.dropTable('temp')
      assertFalse(ms.tableNames.contains('TEMP'))
      assertTrue(ms.tableNames.contains('Temp'))
      ms.dropTable('temp')
      assertFalse(ms.tableExists('Temp'))
    }
  }

  @Test
  void testAllTableOperationsFollowSchemaChangesThroughRawSql() {
    try (MatrixSql ms = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:live_schema_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version())) {
      ms.execute('create schema FIRST_SCHEMA')
      ms.execute('create schema SECOND_SCHEMA')
      ms.execute('create table FIRST_SCHEMA."people" ("id" int primary key, "oldValue" varchar(20))')
      ms.execute('create table SECOND_SCHEMA."people" ("ID" int primary key, "newValue" varchar(20))')
      ms.execute('create table FIRST_SCHEMA.ONLY_FIRST (id int)')
      ms.execute('create table SECOND_SCHEMA.ONLY_SECOND (id int)')
      Connection con = ms.connect()
      ms.update('SET SCHEMA FIRST_SCHEMA')
      assertArrayEquals(['id'] as String[], ms.matrixDbUtil.primaryKeyColumns(con, 'people'))
      assertEquals(1, ms.insert('people', rowOf([id: [1], oldValue: ['first']])))
      ms.executeQuery('SET SCHEMA SECOND_SCHEMA')
      assertTrue(ms.tableExists('ONLY_SECOND'))
      assertFalse(ms.tableExists('ONLY_FIRST'))
      assertTrue(ms.tableNames.contains('ONLY_SECOND'))
      assertFalse(ms.tableNames.contains('ONLY_FIRST'))
      assertArrayEquals(['ID'] as String[], ms.matrixDbUtil.primaryKeyColumns(con, 'people'))
      assertEquals(1, ms.insert('people', rowOf([id: [2], newValue: ['second']])))
      assertEquals(1, ms.update('people', rowOf([id: [2], newValue: ['updated']])))
      assertEquals('updated', ms.select('select "newValue" from "people"')[0, 0])
      ms.dropTable('people')
      assertFalse(ms.tableExists('people'))
      ms.execute('SET SCHEMA FIRST_SCHEMA')
      assertTrue(ms.tableExists('people'))
      assertEquals('first', ms.select('select "oldValue" from "people"')[0, 0])
      assertEquals(1, ms.update('people', rowOf([id: [1], oldValue: ['changed']])))
    }
  }

  @Test
  void testBlockedLocationReadDoesNotBlockAnotherConnectionMetadata() {
    try (MatrixSql first = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:slow_location_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version());
         MatrixSql second = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:fast_location_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version())) {
      first.execute('create table people (id int primary key)')
      second.execute('create table people (id int primary key)')
      Connection delegate = first.connect()
      Connection fast = second.connect()
      [false, true].each { boolean cached ->
        CountDownLatch readingSchema = new CountDownLatch(1)
        CountDownLatch releaseSchema = new CountDownLatch(1)
        Connection slow = Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
            Object instance, Method method, Object[] args ->
          if (method.name == 'getSchema') {
            readingSchema.countDown()
            assertTrue(releaseSchema.await(20, TimeUnit.SECONDS))
          }
          invokeDelegate(delegate, method, args)
        } as Connection
        MatrixDbUtil util = new MatrixDbUtil(DataBaseProvider.H2)
        MatrixDbUtil slowUtil = cached ? new MatrixSql(slow, DataBaseProvider.H2).matrixDbUtil : util
        MatrixDbUtil fastUtil = cached ? new MatrixSql(fast, DataBaseProvider.H2).matrixDbUtil : util
        ExecutorService executor = Executors.newFixedThreadPool(2)
        try {
          Future slowLookup = executor.submit({ -> slowUtil.primaryKeyColumns(slow, 'people') } as Callable)
          assertTrue(readingSchema.await(10, TimeUnit.SECONDS))
          Future fastLookup = executor.submit({ -> fastUtil.primaryKeyColumns(fast, 'people') } as Callable)
          assertArrayEquals(['ID'] as String[], fastLookup.get(10, TimeUnit.SECONDS) as String[])
          releaseSchema.countDown()
          assertArrayEquals(['ID'] as String[], slowLookup.get(10, TimeUnit.SECONDS) as String[])
        } finally {
          releaseSchema.countDown()
          executor.shutdownNow()
          assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
        }
      }
    }
  }

  @Test
  void testConnectionConstructorsDeferFailingMetadataCalls() {
    AtomicInteger calls = new AtomicInteger()
    Connection broken = Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
        Object proxy, Method method, Object[] args ->
      if (method.name == 'getMetaData') {
        calls.incrementAndGet()
        throw new java.sql.SQLException('closed connection')
      }
      throw new UnsupportedOperationException(method.name)
    } as Connection
    [new MatrixSql(broken, DataBaseProvider.UNKNOWN),
     new MatrixSql(broken, (DataBaseProvider) null),
     new MatrixSql(broken, SqlTypeMapper.create(DataBaseProvider.UNKNOWN))].each { MatrixSql ms ->
      assertEquals(0, calls.get())
    }
    MatrixSql ms = new MatrixSql(broken, DataBaseProvider.UNKNOWN)
    assertThrows(java.sql.SQLException) { ms.sqlDialect }
    assertEquals(1, calls.get())
    assertEquals('`', new MatrixSql(broken, DataBaseProvider.MYSQL).sqlDialect.quote)
    assertEquals(1, calls.get())
  }

  @Test
  void testNullDropDialectUsesConnectionQuoting() {
    try (MatrixSql owner = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:null_drop_' + System.nanoTime() + ';MODE=MySQL',
        'sa', '123', null, TestDbVersions.h2Version())) {
      Connection con = owner.connect()
      DatabaseMetaData meta = customDialectMetaData(con.metaData, '`', '', new AtomicInteger(), new AtomicInteger())
      Connection proxy = proxyConnection(con, meta)
      MatrixDbUtil util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
      [null, (SqlDialect) null, (DataBaseProvider) null].each {
        owner.execute('create table `odd"name` (id int)')
        util.dropTable(proxy, 'odd"name', it)
        assertFalse(owner.tableExists('odd"name'))
      }
    }
  }

  @Test
  void testCatalogCaseFoldingDoesNotHideStoredTables() {
    try (MatrixSql owner = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:catalog_case_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version())) {
      owner.execute('create table people (id int)')
      Connection con = owner.connect()
      DatabaseMetaData delegateMetadata = con.metaData
      String storedCatalog = con.catalog
      DatabaseMetaData metadata = Proxy.newProxyInstance(DatabaseMetaData.classLoader, [DatabaseMetaData] as Class[]) {
          Object instance, Method method, Object[] args ->
        if (method.name == 'getTables') {
          assertEquals(storedCatalog.toLowerCase(Locale.ROOT), args[0])
          args[0] = storedCatalog
        }
        invokeDelegate(delegateMetadata, method, args)
      } as DatabaseMetaData
      Connection proxy = Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
          Object instance, Method method, Object[] args ->
        if (method.name == 'getCatalog') return storedCatalog.toLowerCase(Locale.ROOT)
        if (method.name == 'getMetaData') return metadata
        invokeDelegate(con, method, args)
      } as Connection
      try (MatrixSql ms = new MatrixSql(proxy, DataBaseProvider.H2)) {
        assertTrue(ms.tableExists('people'))
        assertEquals(1, ms.insert('people', rowOf([id: [1]])))
        assertEquals(1, owner.select('select * from people').rowCount())
      }
    }
  }

  @Test
  void testRepeatedRowInsertsAndUpdatesCacheLocationUntilInvalidation() {
    try (MatrixSql owner = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:insert_locations_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version())) {
      owner.execute('create table people (id int primary key, name varchar(30))')
      Connection delegate = owner.connect()
      AtomicInteger catalogCalls = new AtomicInteger()
      AtomicInteger schemaCalls = new AtomicInteger()
      AtomicInteger tableCalls = new AtomicInteger()
      DatabaseMetaData delegateMetadata = delegate.metaData
      DatabaseMetaData metadata = Proxy.newProxyInstance(DatabaseMetaData.classLoader, [DatabaseMetaData] as Class[]) {
          Object instance, Method method, Object[] args ->
        if (method.name == 'getTables') tableCalls.incrementAndGet()
        invokeDelegate(delegateMetadata, method, args)
      } as DatabaseMetaData
      Connection proxy = Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
          Object instance, Method method, Object[] args ->
        if (method.name == 'getCatalog') catalogCalls.incrementAndGet()
        if (method.name == 'getSchema') schemaCalls.incrementAndGet()
        if (method.name == 'getMetaData') return metadata
        invokeDelegate(delegate, method, args)
      } as Connection
      try (MatrixSql ms = new MatrixSql(proxy, DataBaseProvider.H2)) {
        3.times { int i ->
          assertEquals(1, ms.insert('people', rowOf([id: [i], name: ['initial']])))
          assertEquals(1, ms.update('people', rowOf([id: [i], name: ['derived']])))
          assertEquals(1, ms.update('people', rowOf([id: [i], name: ['explicit']]), 'id'))
        }
        assertEquals(1, tableCalls.get(), 'Row operations must reuse stored table metadata')
        assertTrue(ms.tableExists('people'))
        assertTrue(ms.tableNames.contains('PEOPLE'))
        assertArrayEquals(['ID'] as String[], ms.matrixDbUtil.primaryKeyColumns(proxy, 'people'))
        assertEquals(1, catalogCalls.get())
        assertEquals(1, schemaCalls.get())
        assertEquals(3, tableCalls.get())
        MatrixDbUtil.clearTableMetadataCache(proxy)
        assertEquals(1, ms.insert('people', rowOf([id: [4], name: ['after clear']])))
        assertEquals(2, catalogCalls.get())
        assertEquals(2, schemaCalls.get())
        assertEquals(4, tableCalls.get())
        MatrixDbUtil direct = new MatrixDbUtil(DataBaseProvider.H2)
        2.times { int i ->
          assertEquals(1, direct.insert(proxy, 'people', rowOf([id: [10 + i], name: ['direct']])))
        }
        assertEquals(4, catalogCalls.get(), 'Standalone utilities must read the live catalog')
        assertEquals(4, schemaCalls.get(), 'Standalone utilities must read the live schema')
      }
    }
  }

  @Test
  void testRawSqlOverloadsInvalidateCachedLocation() {
    List<Closure> operations = [
        { MatrixSql ms, String sql -> ms.update(sql) },
        { MatrixSql ms, String sql -> ms.update(sql, []) },
        { MatrixSql ms, String sql -> ms.execute(sql) },
        { MatrixSql ms, String sql -> ms.execute(sql, []) },
        { MatrixSql ms, String sql -> ms.executeQuery(sql) },
        { MatrixSql ms, String sql -> ms.delete(sql) },
        { MatrixSql ms, String sql -> ms.delete(sql, []) }
    ]
    operations.eachWithIndex { Closure changeSchema, int index ->
      try (MatrixSql ms = MatrixSqlFactory.createH2(
          'jdbc:h2:mem:raw_location_' + index + '_' + System.nanoTime(),
          'sa', '123', null, TestDbVersions.h2Version())) {
        ms.execute('create schema FIRST_SCHEMA')
        ms.execute('create schema SECOND_SCHEMA')
        ms.execute('create table FIRST_SCHEMA."people" ("id" int primary key, "value" varchar(20))')
        ms.execute('create table SECOND_SCHEMA."people" ("ID" int primary key, "VALUE" varchar(20))')
        ms.update('SET SCHEMA FIRST_SCHEMA')
        assertEquals(1, ms.insert('people', rowOf([id: [1], value: ['first']])))
        changeSchema.call(ms, 'SET SCHEMA SECOND_SCHEMA')
        assertEquals(1, ms.insert('people', rowOf([id: [2], value: ['second']])))
        assertEquals(1, ms.update('people', rowOf([id: [2], value: ['updated']])))
        assertEquals('updated', ms.select('select "VALUE" from "people"')[0, 0])
        assertEquals('first', ms.select('select "value" from FIRST_SCHEMA."people"')[0, 0])
        ms.connect().setSchema('FIRST_SCHEMA')
        assertThrows(SQLException) { changeSchema.call(ms, 'INVALID SQL') }
        assertEquals(1, ms.insert('people', rowOf([id: [3], value: ['after failure']])))
      }
    }
  }

  @Test
  void testLocationInvalidationIsSharedAndDirectJdbcChangesCanBeRefreshed() {
    try (MatrixSql owner = MatrixSqlFactory.createH2(
        'jdbc:h2:mem:shared_location_' + System.nanoTime(), 'sa', '123', null, TestDbVersions.h2Version())) {
      owner.execute('create schema FIRST_SCHEMA')
      owner.execute('create schema SECOND_SCHEMA')
      owner.execute('create table FIRST_SCHEMA.ONLY_FIRST (id int)')
      owner.execute('create table SECOND_SCHEMA.ONLY_SECOND (id int)')
      Connection con = owner.connect()
      try (MatrixSql other = new MatrixSql(con, DataBaseProvider.H2)) {
        owner.update('SET SCHEMA FIRST_SCHEMA')
        assertTrue(owner.tableExists('ONLY_FIRST'))
        assertTrue(other.tableExists('ONLY_FIRST'))
        other.executeQuery('SET SCHEMA SECOND_SCHEMA')
        assertFalse(owner.tableExists('ONLY_FIRST'))
        assertTrue(owner.tableExists('ONLY_SECOND'))
        assertTrue(other.tableNames.contains('ONLY_SECOND'))
        con.setSchema('FIRST_SCHEMA')
        MatrixDbUtil.clearTableMetadataCache(con)
        assertTrue(owner.tableExists('ONLY_FIRST'))
        assertTrue(other.tableExists('ONLY_FIRST'))
        assertFalse(owner.tableNames.contains('ONLY_SECOND'))
        assertFalse(other.tableNames.contains('ONLY_SECOND'))
      }
    }
  }

  @Test
  void testWithKeywordEndToEndOnDefaultH2() {
    String url = "jdbc:h2:mem:with_std_${System.nanoTime()};DB_CLOSE_DELAY=-1"
    try (MatrixSql ms = MatrixSqlFactory.createH2(url, 'sa', '123', null, TestDbVersions.h2Version())) {
      Matrix table = withKeywordMatrix('with')
      String ddl = ms.createDdl(table)
      assertTrue(ddl.startsWith('create table "with"'), ddl)
      assertTrue(ddl.contains('"window"'), ddl)

      Map result = ms.create('with', table, table.rowCount())
      assertEquals(ddl, result.sql, 'createDdl() and connected create() must emit identical DDL')
      assertEquals(2, result.inserted)

      assertEquals(1, ms.insert('with', rowOf(['id': [10], 'with': ['extra'], 'window': ['win']])))
      Row changed = rowOf(['id': [10], 'with': ['changed'], 'window': ['win2']])
      assertEquals(1, ms.update('with', changed, 'id'))

      Matrix stored = ms.select('select * from "with" order by "id"')
      assertEquals(3, stored.rowCount())
      assertEquals('changed', stored[2, 1])

      ms.dropTable('with')
      assertFalse(ms.tableExists('with'))
    }
  }

  @Test
  void testWithKeywordEndToEndWithDeclaredH2Provider() {
    String url = "jdbc:h2:mem:with_h2prov_${System.nanoTime()};DB_CLOSE_DELAY=-1"
    ConnectionInfo ci = h2Ci(url)
    try (MatrixSql ms = new MatrixSql(ci, DataBaseProvider.H2)) {
      assertEquals('"', ms.sqlDialect.quote)
      Matrix table = withKeywordMatrix('with')
      Map result = ms.create(table)
      assertEquals(ms.createDdl(table), result.sql)
      assertEquals(1, ms.insert('with', rowOf(['id': [5], 'with': ['x'], 'window': ['y']])))
      assertEquals(1, ms.update('with', rowOf(['id': [5], 'with': ['z'], 'window': ['y']]), 'id'))
      assertEquals('z', ms.select('select "with" from "with" where "id" = 5')[0, 0])
      ms.dropTable('with')
      assertFalse(ms.tableExists('with'))
    }
  }

  @Test
  void testDeclaredMysqlOnH2MysqlModeUsesBackticksForBothPaths() {
    String url = "jdbc:h2:mem:mysql_r1_${System.nanoTime()};MODE=MySQL;DB_CLOSE_DELAY=-1"
    ConnectionInfo ci = h2Ci(url)
    try (MatrixSql ms = new MatrixSql(ci, DataBaseProvider.MYSQL)) {
      assertEquals('`', ms.sqlDialect.quote, 'Rule 1 must not use JDBC metadata double quote')
      Matrix table = Matrix.builder('with').data([
          'id': [1, 2],
          'with': ['a', 'b'],
          'select': ['c', 'd'],
          'tick`col': ['e', 'f'],
          'MiXeD': ['g', 'h']
      ]).types(int, String, String, String, String).build()

      String ddl = ms.createDdl(table, true, table.rowCount())
      assertTrue(ddl.startsWith('create table `with`'), ddl)
      assertTrue(ddl.contains('`tick``col`'), ddl)
      Map created = ms.create('with', table, table.rowCount())
      assertEquals(ddl, created.sql)
      assertEquals(2, created.inserted)

      Row extra = rowOf([
          'id': [3], 'with': ['w'], 'select': ['s'], 'tick`col': ['t'], 'MiXeD': ['m']
      ])
      assertEquals(1, ms.insert('with', extra))
      assertEquals(1, ms.update('with', rowOf([
          'id': [3], 'with': ['w2'], 'select': ['s2'], 'tick`col': ['t2'], 'MiXeD': ['m2']
      ]), 'id'))

      Matrix back = ms.select('select * from `with` order by `id`')
      assertEquals(3, back.rowCount())
      assertEquals('m2', back[2, 4])
      ms.dropTable('with')
      assertFalse(ms.tableExists('with'))
    }
  }

  @Test
  void testUrlMysqlModeRule2SelectsBacktickDialect() {
    String url = "jdbc:h2:mem:mysql_r2_${System.nanoTime()};MODE=MySQL;DB_CLOSE_DELAY=-1"
    try (MatrixSql ms = new MatrixSql(h2Ci(url))) {
      assertEquals('`', ms.sqlDialect.quote, 'Rule 2 fromUrl MODE=MySQL must select backtick dialect')
      Matrix table = Matrix.builder('with').data(['id': [1], 'with': ['hello']]).types(int, String).build()
      String ddl = ms.createDdl(table)
      assertTrue(ddl.startsWith('create table `with`'), ddl)
      Map created = ms.create('with', table)
      assertEquals(ddl, created.sql)
      assertEquals(1, ms.insert('with', rowOf(['id': [2], 'with': ['row2']])))
      assertEquals(1, ms.update('with', rowOf(['id': [2], 'with': ['upd']]), 'id'))
      assertEquals('upd', ms.select('select `with` from `with` where `id` = 2')[0, 0])
      ms.dropTable('with')
      assertFalse(ms.tableExists('with'))
    }
  }

  @Test
  void testUrlModeMappingsForDialectSelectionOnly() {
    String mariaUrl = "jdbc:h2:mem:maria_r2_${System.nanoTime()};MODE=MariaDB"
    try (MatrixSql ms = new MatrixSql(h2Ci(mariaUrl))) {
      assertEquals('`', ms.sqlDialect.quote)
    }
    String mssqlUrl = "jdbc:h2:mem:mssql_r2_${System.nanoTime()};MODE=MSSQLServer"
    try (MatrixSql ms = new MatrixSql(h2Ci(mssqlUrl))) {
      assertEquals('"', ms.sqlDialect.quote)
      Matrix t = Matrix.builder('with').data([id: [1]]).types(int).build()
      assertTrue(ms.createDdl(t).startsWith('create table "with"'))
    }
  }

  @Test
  void testLiveConnectionExplicitMysqlRule1UsesBackticks() {
    String url = "jdbc:h2:mem:mysql_r1c_${System.nanoTime()};MODE=MySQL;DB_CLOSE_DELAY=-1"
    MatrixSql owner = MatrixSqlFactory.createH2(url, 'sa', '123', null, TestDbVersions.h2Version())
    try {
      Connection con = owner.connect()
      try (MatrixSql ms = new MatrixSql(con, DataBaseProvider.MYSQL)) {
        assertEquals('`', ms.sqlDialect.quote)
        Matrix table = Matrix.builder('with').data(['id': [1], 'with': ['v']]).types(int, String).build()
        String ddl = ms.createDdl(table)
        assertTrue(ddl.startsWith('create table `with`'), ddl)
        Map created = ms.create('with', table)
        assertEquals(ddl, created.sql)
        assertEquals(1, ms.insert('with', rowOf(['id': [2], 'with': ['v2']])))
        assertEquals(1, ms.update('with', rowOf(['id': [2], 'with': ['v3']]), 'id'))
        assertEquals('v3', ms.select('select `with` from `with` where `id` = 2')[0, 0])
        ms.dropTable('with')
      }
      assertFalse(con.isClosed(), 'Externally supplied connection must not be closed')
    } finally {
      owner.close()
    }
  }

  @Test
  void testRule3MetadataDialectSharedBetweenCreateDdlAndCreateOnH2() {
    String url = "jdbc:h2:mem:rule3_real_${System.nanoTime()};DB_CLOSE_DELAY=-1"
    MatrixSql owner = MatrixSqlFactory.createH2(url, 'sa', '123', null, TestDbVersions.h2Version())
    try {
      Connection con = owner.connect()
      try (MatrixSql ms = new MatrixSql(con, SqlTypeMapper.create(DataBaseProvider.UNKNOWN))) {
        assertEquals('"', ms.sqlDialect.quote)
        Matrix table = withKeywordMatrix('with')
        String ddl = ms.createDdl(table)
        Map created = ms.create('with', table, table.rowCount())
        assertEquals(ddl, created.sql)
        assertEquals(1, ms.insert('with', rowOf(['id': [9], 'with': ['r'], 'window': ['w']])))
        assertEquals(1, ms.update('with', rowOf(['id': [9], 'with': ['r2'], 'window': ['w']]), 'id'))
        assertEquals('r2', ms.select('select "with" from "with" where "id" = 9')[0, 0])
        ms.dropTable('with')
        assertFalse(ms.tableExists('with'))
      }
    } finally {
      owner.close()
    }
  }

  @Test
  void testRule3MetadataQuoteAndKeywordsCachedOncePerInstance() {
    String url = "jdbc:h2:mem:rule3_proxy_${System.nanoTime()};DB_CLOSE_DELAY=-1"
    MatrixSql owner = MatrixSqlFactory.createH2(url, 'sa', '123', null, TestDbVersions.h2Version())
    AtomicInteger quoteCalls = new AtomicInteger()
    AtomicInteger sqlKeywordsCalls = new AtomicInteger()
    try {
      Connection delegate = owner.connect()
      DatabaseMetaData meta = customDialectMetaData(delegate.getMetaData(), '`', 'VENDOR_ONLY_KW', quoteCalls, sqlKeywordsCalls)
      Connection proxyCon = proxyConnection(delegate, meta)
      try (MatrixSql ms = new MatrixSql(proxyCon, SqlTypeMapper.create(DataBaseProvider.UNKNOWN))) {
        Matrix table = Matrix.builder('vendor_only_kw').data(['id': [1], 'with': ['abc']]).types(int, String).build()
        String ddl = ms.createDdl(table)
        assertTrue(ddl.startsWith('create table vendor_only_kw ('), ddl)
        assertTrue(ddl.contains('`with`'), ddl)
        assertFalse(ddl.contains('"id"'), ddl)

        Map created = ms.create('vendor_only_kw', table)
        assertEquals(ddl, created.sql, 'Metadata dialect must be cached and shared between createDdl and create')
        assertEquals(1, ms.insert('vendor_only_kw', rowOf(['id': [2], 'with': ['next']])))
        assertEquals('next', ms.select('select `with` from `vendor_only_kw` where `id` = 2')[0, 0])
        assertEquals(1, quoteCalls.get(), 'getIdentifierQuoteString must be read only once per MatrixSql')
        assertEquals(1, sqlKeywordsCalls.get(), 'getSQLKeywords must be read only once per MatrixSql')
        ms.dropTable('vendor_only_kw')
      }
    } finally {
      owner.close()
    }
  }

  @Test
  void testRule3Rule4NullOrEmptyMetadataQuoteFallsBackToDoubleQuote() {
    [null, '', '  '].eachWithIndex { String metaQuote, int index ->
      SqlDialect dialect = SqlDialect.fromMetaData(customDialectMetaData(null, metaQuote, 'EXTRA', new AtomicInteger(), new AtomicInteger()))
      assertEquals('"', dialect.quote)
      assertEquals('"with"', dialect.render('with', true))
      assertEquals('with', dialect.render('with', false))
      assertEquals('ordinaryTbl', dialect.renderTable('ordinaryTbl', true))
    }
  }

  @Test
  void testLazyUnrecognizedUrlUsesStandardFallbackWithoutConnecting() {
    ConnectionInfo ci = h2Ci('jdbc:customdb:mem:unrecognized_' + System.nanoTime())
    MatrixSql ms = new MatrixSql(ci)
    assertEquals('"', ms.sqlDialect.quote)
    Matrix table = Matrix.builder('with').data([id: [1], val: ['a']]).types(int, String).build()
    String ddl = ms.createDdl(table)
    assertTrue(ddl.startsWith('create table "with"'), ddl)
    assertNull(ms.connection, 'createDdl() on lazy unknown URL must never open a connection')
  }

  private static Matrix withKeywordMatrix(String name) {
    Matrix.builder(name).data(['id': [1, 2], 'with': ['a', 'b'], 'window': ['c', 'd']])
        .types(int, String, String).build()
  }

  private static Row rowOf(Map<String, List> data) {
    List<Class> types = data.values().collect { list -> list.first() instanceof Integer ? int : String }
    Matrix.builder('row').data(data).types(types as Class[]).build().row(0)
  }

  private static ConnectionInfo h2Ci(String url) {
    ConnectionInfo ci = new ConnectionInfo()
    ci.setDependency(TestDbVersions.h2Dependency())
    ci.setDriver('org.h2.Driver')
    ci.setUrl(url)
    ci.setUser('sa')
    ci.setPassword('123')
    ci
  }

  private static DatabaseMetaData customDialectMetaData(
      DatabaseMetaData delegate,
      String quote,
      String sqlKeywords,
      AtomicInteger quoteCalls,
      AtomicInteger sqlKeywordsCalls
  ) {
    Proxy.newProxyInstance(DatabaseMetaData.classLoader, [DatabaseMetaData] as Class[]) {
        Object proxy, Method method, Object[] args ->
      if (method.name == 'getIdentifierQuoteString') {
        quoteCalls.incrementAndGet()
        return quote
      }
      if (method.name == 'getSQLKeywords') {
        sqlKeywordsCalls.incrementAndGet()
        return sqlKeywords
      }
      if (method.name == 'getDatabaseProductName') {
        return 'H2'
      }
      if (delegate == null) {
        throw new UnsupportedOperationException(method.name)
      }
      invokeDelegate(delegate, method, args)
    } as DatabaseMetaData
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
