import static org.junit.jupiter.api.Assertions.*
import static se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper.getDECIMAL_PRECISION
import static se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper.getDECIMAL_SCALE
import static se.alipsa.groovy.datautil.sqltypes.SqlTypeMapper.getVARCHAR_SIZE

import it.AbstractDbTest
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
import se.alipsa.matrix.sql.SqlIdentifier

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.Statement
import java.util.concurrent.atomic.AtomicInteger

class MatrixDbUtilTest {

  @Test
  void testNullDialectAndProviderUseContextWithoutOverloadAmbiguity() {
    Matrix data = Matrix.builder('with').data([id: [1]]).types(int).build()
    MatrixDbUtil util = new MatrixDbUtil(DataBaseProvider.MYSQL)
    Map props = util.createMappings(data, 1)
    String expected = util.createTableDdl('with', data, props, true)
    assertEquals(expected, util.createTableDdl('with', data, props, true, null))
    assertEquals(expected, util.createTableDdl('with', data, props, true, (SqlDialect) null))
    assertEquals(expected, util.createTableDdl('with', data, props, true, (DataBaseProvider) null))
    assertEquals(expected, util.createTableDdl('with', data, props, true, null, []))
    assertEquals(expected, util.createTableDdl('with', data, props, true, (DataBaseProvider) null, []))
    assertTrue(util.createTableDdl('with', data, props, true, 'id').contains('PRIMARY KEY (`id`)'))
    assertTrue(util.createTableDdl('with', data, props, true, ['id'] as String[]).contains('PRIMARY KEY (`id`)'))
  }

  @Test
  void testBatchResultCountHandlesJdbcSentinels() {
    assertEquals(5, MatrixDbUtil.batchResultCount([2, Statement.SUCCESS_NO_INFO, 0, 2] as int[]))
    assertEquals(1, MatrixDbUtil.batchResultCount([Statement.EXECUTE_FAILED, Statement.SUCCESS_NO_INFO] as int[]))
  }

  @Test
  void testDdl() {
    ConnectionInfo ci = new ConnectionInfo()
    ci.setDependency(TestDbVersions.h2Dependency())
    String dbName = "ddltestdb_${System.nanoTime()}"
    ci.setUrl("jdbc:h2:mem:${dbName};DB_CLOSE_DELAY=-1;MODE=MSSQLServer;DATABASE_TO_UPPER=FALSE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
    ci.setUser('sa')
    ci.setPassword('123')
    ci.setDriver('org.h2.Driver')
    Matrix m = AbstractDbTest.getComplexData()
    def mapper = SqlTypeMapper.create(ci)
    def util = new MatrixDbUtil(mapper)
    Map mappings = util.createMappings(m, m.rowCount())
    String ddl = util.createTableDdl(MatrixDbUtil.tableName(m), m, mappings, true)
    // check that LocalDateTime becomes a datetime2 and not a TIMESTAMP
    assertTrue(ddl.contains('"local date time" datetime2'))
  }

  @Test
  void testDdlQuotesUnusualIdentifiers() {
    Matrix m = Matrix.builder('odd table-name*').data([
        'id': [1],
        'first name': ['Alice'],
        'select': ['reserved'],
        'quote " col': ['quoted']
    ])
    .types(int, String, String, String)
    .build()

    def util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map mappings = util.createMappings(m, m.rowCount())
    String tableName = MatrixDbUtil.tableName(m)
    String ddl = util.createTableDdl(tableName, m, mappings, true, 'id')

    assertTrue(ddl.startsWith("create table ${SqlIdentifier.quote(tableName)}"))
    assertTrue(ddl.contains('"first name"'))
    assertTrue(ddl.contains('"select"'))
    assertTrue(ddl.contains('"quote "" col"'))
    assertTrue(ddl.contains("CONSTRAINT ${SqlIdentifier.quote('pk_odd_table_name')} PRIMARY KEY (\"id\")"))
  }

  @Test
  void testDdlCanRenderUnquotedIdentifiers() {
    Matrix m = Matrix.builder('plain_table').data([
        id: [1],
        name: ['Alice']
    ])
    .types(int, String)
    .build()

    def util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map mappings = util.createMappings(m, m.rowCount())
    String ddl = util.createTableDdl(MatrixDbUtil.tableName(m), m, mappings, false, 'id')

    assertTrue(ddl.startsWith('create table plain_table'))
    assertTrue(ddl.contains('id '))
    assertTrue(ddl.contains('name '))
    assertTrue(ddl.contains('CONSTRAINT pk_plain_table PRIMARY KEY (id)'))
    assertFalse(ddl.contains('"id"'))
  }

  @Test
  void testTableNameSanitizesUnsafeCharacters() {
    Matrix m = Matrix.builder('fun(data) with \'quotes\' and *stuff*').data([
        id: [1]
    ])
    .types(int)
    .build()

    assertEquals('fun_data_ with _quotes_ and _stuff', MatrixDbUtil.tableName(m))
  }

  @Test
  void testCreateMappingsClampsScanRows() {
    Matrix m = Matrix.builder('small').data([
        name: ['abc'],
        amount: [12.34]
    ])
    .types(String, BigDecimal)
    .build()

    def util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map mappings = util.createMappings(m, 10)
    assertEquals(2, mappings.size())
    assertEquals(1, mappings['name'].size())
    assertEquals(2, mappings['amount'].size())
  }

  @Test
  void testCreateMappingsUsesSharedDecimalProfile() {
    Matrix m = Matrix.builder('decimals').data([
        small: [0.001g, 0.002g],
        mixed: [123.4g, 0.001g]
    ])
    .types(BigDecimal, BigDecimal)
    .build()

    def util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map mappings = util.createMappings(m, m.rowCount())

    assertEquals(4, mappings['small'][DECIMAL_PRECISION])
    assertEquals(3, mappings['small'][DECIMAL_SCALE])
    assertEquals(6, mappings['mixed'][DECIMAL_PRECISION])
    assertEquals(3, mappings['mixed'][DECIMAL_SCALE])
  }

  @Test
  void testCreateMappingsUsesDefaultsForNullOnlyColumns() {
    Matrix m = Matrix.builder('nulls').data([
        name: [null, null],
        amount: [null, null]
    ])
    .types(String, BigDecimal)
    .build()

    def util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map mappings = util.createMappings(m, 2)

    assertEquals(MatrixDbUtil.DEFAULT_VARCHAR_SIZE, mappings['name'][VARCHAR_SIZE])
    assertEquals(MatrixDbUtil.DEFAULT_DECIMAL_PRECISION, mappings['amount'][DECIMAL_PRECISION])
    assertEquals(MatrixDbUtil.DEFAULT_DECIMAL_SCALE, mappings['amount'][DECIMAL_SCALE])
  }

  @Test
  void testCreateMappingsUsesDefaultsForZeroScanRows() {
    Matrix m = Matrix.builder('zeroScan').data([
        name: ['abc'],
        amount: [12.34]
    ])
    .types(String, BigDecimal)
    .build()

    def util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map mappings = util.createMappings(m, 0)

    assertEquals(MatrixDbUtil.DEFAULT_VARCHAR_SIZE, mappings['name'][VARCHAR_SIZE])
    assertEquals(MatrixDbUtil.DEFAULT_DECIMAL_PRECISION, mappings['amount'][DECIMAL_PRECISION])
    assertEquals(MatrixDbUtil.DEFAULT_DECIMAL_SCALE, mappings['amount'][DECIMAL_SCALE])
  }

  @Test
  void testCreateMappingsUsesDefaultsForEmptyMatrices() {
    Matrix m = Matrix.builder('empty').data([
        name: [],
        amount: []
    ])
    .types(String, BigDecimal)
    .build()

    def util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map mappings = util.createMappings(m, 10)

    assertEquals(MatrixDbUtil.DEFAULT_VARCHAR_SIZE, mappings['name'][VARCHAR_SIZE])
    assertEquals(MatrixDbUtil.DEFAULT_DECIMAL_PRECISION, mappings['amount'][DECIMAL_PRECISION])
    assertEquals(MatrixDbUtil.DEFAULT_DECIMAL_SCALE, mappings['amount'][DECIMAL_SCALE])
  }

  @Test
  void testPerConnectionDialectsCachedSeparatelyOnSharedMatrixDbUtil() {
    String url = "jdbc:h2:mem:percon_${System.nanoTime()};DB_CLOSE_DELAY=-1"
    MatrixSql ownerA = MatrixSqlFactory.createH2(url, 'sa', '123', null, TestDbVersions.h2Version())
    try {
      ownerA.execute('CREATE TABLE `t_back` (`with` VARCHAR(20))')
      ownerA.execute('CREATE TABLE "t_dq" ("with" VARCHAR(20))')
      Connection realB = openSecondH2Connection(ownerA.connect(), url)

      AtomicInteger quoteCallsA = new AtomicInteger()
      AtomicInteger kwCallsA = new AtomicInteger()
      AtomicInteger quoteCallsB = new AtomicInteger()
      AtomicInteger kwCallsB = new AtomicInteger()
      Connection conA = metadataQuoteConnection(ownerA.connect(), '`', quoteCallsA, kwCallsA)
      Connection conB = metadataQuoteConnection(realB, '"', quoteCallsB, kwCallsB)

      MatrixDbUtil util = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
      assertNull(util.dialectContext)

      assertEquals(1, util.insert(conA, 't_back', Matrix.builder('r').data(['with': ['a1']]).types(String).build(), true))
      assertEquals(1, util.insert(conB, 't_dq', Matrix.builder('r').data(['with': ['b1']]).types(String).build(), true))
      assertEquals(1, util.insert(conA, 't_back', rowOfOnlyWith('a2'), true))
      assertEquals(1, util.insert(conA, 't_back', rowOfOnlyWith('a3'), true))

      MatrixDbUtil.clearTableMetadataCache(conA)
      assertEquals(1, util.insert(conA, 't_back', rowOfOnlyWith('a4'), true))

      assertEquals(4, util.select(conA, 'select * from `t_back`').rowCount())
      assertEquals(1, util.select(conB, 'select * from "t_dq"').rowCount())
      assertEquals(1, quoteCallsA.get(), 'Connection A dialect metadata must be cached per connection')
      assertEquals(1, kwCallsA.get())
      assertEquals(1, quoteCallsB.get(), 'Connection B dialect metadata must be cached separately from A')
      assertEquals(1, kwCallsB.get())
    } finally {
      ownerA.close()
    }
  }

  @Test
  void testConnectionFreeDdlDialectContextAndTypedOverloads() {
    Matrix m = Matrix.builder('with').data([name: ['x']]).types(String).build()
    MatrixDbUtil plainUtil = new MatrixDbUtil(SqlTypeMapper.create(DataBaseProvider.UNKNOWN))
    Map props = plainUtil.createMappings(m, 1)

    String standardDdl = plainUtil.createTableDdl('with', m, props, true)
    assertTrue(standardDdl.startsWith('create table "with"'), standardDdl)
    assertFalse(standardDdl.contains('`'))

    SqlDialect mysqlDialect = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    String dialectDdl = plainUtil.createTableDdl('with', m, props, true, mysqlDialect)
    assertTrue(dialectDdl.startsWith('create table `with`'), dialectDdl)
    assertTrue(dialectDdl.contains('`name`'))

    String dialectPkDdl = plainUtil.createTableDdl('with', m, props, true, mysqlDialect, ['name'])
    assertTrue(dialectPkDdl.contains('CONSTRAINT `pk_with` PRIMARY KEY (`name`)'), dialectPkDdl)

    String providerDdl = plainUtil.createTableDdl('with', m, props, true, DataBaseProvider.MYSQL)
    assertTrue(providerDdl.startsWith('create table `with`'), providerDdl)
    String providerPkDdl = plainUtil.createTableDdl('with', m, props, true, DataBaseProvider.MYSQL, ['name'])
    assertTrue(providerPkDdl.contains('CONSTRAINT `pk_with` PRIMARY KEY (`name`)'), providerPkDdl)

    String unquotedMysql = plainUtil.createTableDdl('with', m, props, false, mysqlDialect)
    assertTrue(unquotedMysql.startsWith('create table with'), unquotedMysql)
    assertFalse(unquotedMysql.contains('`'))

    MatrixDbUtil explicitUtil = new MatrixDbUtil(DataBaseProvider.MYSQL)
    assertNotNull(explicitUtil.dialectContext)
    assertEquals(mysqlDialect.quote, explicitUtil.dialectContext.quote)
    assertTrue(explicitUtil.createTableDdl('with', m, props, true).startsWith('create table `with`'))
  }

  private static Connection openSecondH2Connection(Connection first, String url) {
    Class<?> driverClass = first.getClass().classLoader.loadClass('org.h2.Driver')
    java.sql.Driver drv = driverClass.getDeclaredConstructor().newInstance() as java.sql.Driver
    Properties props = new Properties()
    props.put('user', 'sa')
    props.put('password', '123')
    drv.connect(url, props)
  }

  private static Row rowOfOnlyWith(String value) {
    Matrix.builder('row').data(['with': [value]]).types(String).build().row(0)
  }

  private static Connection metadataQuoteConnection(
      Connection delegate,
      String quote,
      AtomicInteger quoteCalls,
      AtomicInteger kwCalls
  ) {
    DatabaseMetaData realMeta = delegate.getMetaData()
    DatabaseMetaData meta = Proxy.newProxyInstance(DatabaseMetaData.classLoader, [DatabaseMetaData] as Class[]) {
        Object proxy, Method method, Object[] args ->
      if (method.name == 'getIdentifierQuoteString') {
        quoteCalls.incrementAndGet()
        return quote
      }
      if (method.name == 'getSQLKeywords') {
        kwCalls.incrementAndGet()
        return 'VENDOR_KW'
      }
      invokeDelegateOn(realMeta, method, args)
    } as DatabaseMetaData
    Proxy.newProxyInstance(Connection.classLoader, [Connection] as Class[]) {
        Object proxy, Method method, Object[] args ->
      method.name == 'getMetaData' ? meta : invokeDelegateOn(delegate, method, args)
    } as Connection
  }

  private static Object invokeDelegateOn(Object delegate, Method method, Object[] args) {
    try {
      method.invoke(delegate, args)
    } catch (InvocationTargetException e) {
      throw e.targetException
    }
  }
}
