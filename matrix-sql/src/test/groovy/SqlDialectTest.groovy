import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.sql.SqlDialect

import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.sql.DatabaseMetaData
import java.sql.SQLException

class SqlDialectTest {

  @Test
  void testNonReservedBaselineNamesStayUnquotedForAllProviders() {
    List<String> names = ['Commit', 'Current', 'Escape', 'Every', 'Filter', 'Groups', 'Lateral',
                          'Merge', 'Nulls', 'Only', 'Over', 'Range', 'Recursive', 'Rollback', 'Rows', 'Similar']
    DataBaseProvider.values().each { DataBaseProvider provider ->
      SqlDialect dialect = SqlDialect.forProvider(provider)
      names.each { String name -> assertEquals(name, dialect.renderTable(name, true)) }
      ['WITH', 'EXCEPT', 'INTERSECT', 'FETCH', 'FOR', 'USING'].each { String name ->
        assertEquals(dialect.quote(name), dialect.renderTable(name, true))
      }
    }
  }

  @Test
  void testStandardDialectIsSharedAndVendorWordsDoNotTriggerTableQuoting() {
    assertSame(SqlDialect.standard(), SqlDialect.standard())
    Map<DataBaseProvider, List<String>> ordinaryNames = [
        (DataBaseProvider.H2): ['Temp', 'Catalog', 'Memory', 'Local'],
        (DataBaseProvider.ORACLE): ['Account', 'Profile', 'Role', 'Number', 'Package'],
        (DataBaseProvider.POSTGRESQL): ['Reset', 'Notify', 'Character'],
        (DataBaseProvider.DB2): ['Mode', 'Days'],
        (DataBaseProvider.DERBY): ['Cache', 'Cycle']
    ]
    ordinaryNames.each { DataBaseProvider provider, List<String> names ->
      names.each { String name ->
        assertEquals(name, SqlDialect.forProvider(provider).renderTable(name, true))
      }
    }
    SqlDialect metadataDialect = SqlDialect.fromMetaData(proxyMetaData([
        getIdentifierQuoteString: { -> '"' },
        getDatabaseProductName: { -> 'CustomDb' },
        getSQLKeywords: { -> 'TEMP,CATALOG' }
    ]))
    assertEquals('Temp', metadataDialect.renderTable('Temp', true))
    assertEquals('"select"', metadataDialect.renderTable('select', true))
  }

  @Test
  void testStandardDialectQuotesAndKeywords() {
    SqlDialect dialect = SqlDialect.standard()
    assertEquals('"', dialect.quote)
    assertEquals('"a""b"', dialect.quote('a"b'))
    assertEquals('"with"', dialect.render('with', true))
    assertEquals('with', dialect.render('with', false))
    assertEquals('myTable', dialect.renderTable('myTable', true))
    assertEquals('duration', dialect.renderTable('duration', true))
    assertEquals('"WITH"', dialect.renderTable('WITH', true))
    assertEquals('"my table"', dialect.renderTable('my table', true))
    assertEquals('select', dialect.renderTable('select', false))
    assertTrue(dialect.keywords.contains('WITH'))
  }

  @Test
  void testProviderDialectQuoteStylesAndVendorKeywords() {
    SqlDialect mysql = SqlDialect.forProvider(DataBaseProvider.MYSQL)
    assertEquals('`', mysql.quote)
    assertEquals('`a``b"c`', mysql.quote('a`b"c'))
    assertEquals('`with`', mysql.renderTable('with', true))
    assertEquals('auto_increment', mysql.renderTable('auto_increment', true))
    assertEquals('myTable', mysql.renderTable('myTable', true))
    assertEquals('plain', mysql.render('plain', false))

    SqlDialect maria = SqlDialect.forProvider(DataBaseProvider.MARIADB)
    assertEquals('`', maria.quote)
    assertTrue(maria.isKeyword('AUTO_INCREMENT'))

    [
        DataBaseProvider.POSTGRESQL, DataBaseProvider.H2, DataBaseProvider.DERBY,
        DataBaseProvider.ORACLE, DataBaseProvider.MSSQL, DataBaseProvider.DB2
    ].each { DataBaseProvider provider ->
      SqlDialect dialect = SqlDialect.forProvider(provider)
      assertEquals('"', dialect.quote, "Expected double quote for $provider")
      assertTrue(dialect.isKeyword('WITH'), "Expected WITH baseline keyword for $provider")
      assertEquals('"SELECT"', dialect.render('SELECT', true))
    }
    assertTrue(SqlDialect.forProvider(DataBaseProvider.POSTGRESQL).isKeyword('returning'))
    assertTrue(SqlDialect.forProvider(DataBaseProvider.ORACLE).isKeyword('rownum'))
    assertTrue(SqlDialect.forProvider(DataBaseProvider.MSSQL).isKeyword('top'))
    assertTrue(SqlDialect.forProvider(DataBaseProvider.DB2).isKeyword('sqlstate'))
    assertTrue(SqlDialect.forProvider(DataBaseProvider.DERBY).isKeyword('locksize'))

    assertEquals('"', SqlDialect.forProvider(DataBaseProvider.UNKNOWN).quote)
    assertEquals('"', SqlDialect.forProvider(null).quote)
  }

  @Test
  void testProviderKeywordsMapIsImmutable() {
    assertThrows(UnsupportedOperationException) {
      SqlDialect.PROVIDER_KEYWORDS.put(DataBaseProvider.H2, ['X'] as Set)
    }
    assertThrows(UnsupportedOperationException) {
      SqlDialect.PROVIDER_KEYWORDS.get(DataBaseProvider.MYSQL).add('NOT_A_REAL_KEYWORD')
    }
    assertThrows(UnsupportedOperationException) {
      SqlDialect.STANDARD_KEYWORDS.remove('WITH')
    }
  }

  @Test
  void testKeywordNormalizationIsCaseInsensitive() {
    SqlDialect dialect = SqlDialect.standard()
    assertTrue(dialect.isKeyword('with'))
    assertTrue(dialect.isKeyword('WITH'))
    assertTrue(dialect.isKeyword('wItH'))
    assertEquals('"WITH"', dialect.render('WITH', true))
    SqlDialect fromMeta = SqlDialect.fromMetaData(proxyMetaData([
        getIdentifierQuoteString: { -> '`' },
        getDatabaseProductName: { -> 'CustomDb' },
        getSQLKeywords: { -> 'qstring,otherkw' }
    ]))
    assertTrue(fromMeta.isKeyword('qstring'))
    assertTrue(fromMeta.isKeyword('QSTRING'))
  }

  @Test
  void testMetadataDialectUnionsJdbcKeywordsWithStandardBaseline() {
    DatabaseMetaData md = proxyMetaData([
        getIdentifierQuoteString: { -> '`' },
        getDatabaseProductName: { -> 'MySQL' },
        getSQLKeywords: { -> 'EXTRA_KW' }
    ])
    SqlDialect dialect = SqlDialect.fromMetaData(md)
    assertEquals('`', dialect.quote)
    assertTrue(dialect.isKeyword('EXTRA_KW'))
    assertTrue(dialect.isKeyword('AUTO_INCREMENT'), 'Expected vendor keywords from product name')
    assertTrue(dialect.isKeyword('SELECT'), 'Standard baseline must never be replaced by getSQLKeywords')
    assertTrue(dialect.isKeyword('WITH'))
    assertEquals('`"weird`', dialect.quote('"weird'))
  }

  @Test
  void testMetadataDialectSqlKeywordsFailureStillUsesBaseline() {
    DatabaseMetaData md = proxyMetaData([
        getIdentifierQuoteString: { -> '"' },
        getDatabaseProductName: { -> 'H2' },
        getSQLKeywords: { -> throw new SQLException('unsupported') }
    ])
    SqlDialect dialect = SqlDialect.fromMetaData(md)
    assertEquals('"', dialect.quote)
    assertTrue(dialect.isKeyword('WITH'))
    assertTrue(dialect.isKeyword('QUALIFY'), 'Expected H2 vendor keyword from product name')
  }

  @Test
  void testRule4NullBlankAndSpaceQuoteStringsFallBackToDoubleQuote() {
    [null, '', '   '].each { String badQuote ->
      SqlDialect dialect = SqlDialect.fromMetaData(proxyMetaData([
          getIdentifierQuoteString: { -> badQuote },
          getDatabaseProductName: { -> 'NoQuoteDb' },
          getSQLKeywords: { -> '' }
      ]))
      assertEquals('"', dialect.quote)
      assertEquals('"with"', dialect.render('with', true))
      assertEquals('with', dialect.render('with', false))
      assertEquals('simpleTbl', dialect.renderTable('simpleTbl', true))
      assertEquals('with', dialect.renderTable('with', false))
    }
    assertEquals(SqlDialect.standard().quote, SqlDialect.fromConnection(null).quote)
  }

  @Test
  void testProviderForProductNameMapping() {
    assertEquals(DataBaseProvider.H2, SqlDialect.providerForProductName('H2'))
    assertEquals(DataBaseProvider.MYSQL, SqlDialect.providerForProductName('MySQL'))
    assertEquals(DataBaseProvider.MARIADB, SqlDialect.providerForProductName('MariaDB'))
    assertEquals(DataBaseProvider.POSTGRESQL, SqlDialect.providerForProductName('PostgreSQL'))
    assertEquals(DataBaseProvider.DERBY, SqlDialect.providerForProductName('Apache Derby'))
    assertEquals(DataBaseProvider.MSSQL, SqlDialect.providerForProductName('Microsoft SQL Server'))
    assertEquals(DataBaseProvider.ORACLE, SqlDialect.providerForProductName('Oracle'))
    assertEquals(DataBaseProvider.DB2, SqlDialect.providerForProductName('DB2/NT64'))
    assertEquals(DataBaseProvider.UNKNOWN, SqlDialect.providerForProductName('ExoticDb'))
    assertEquals(DataBaseProvider.UNKNOWN, SqlDialect.providerForProductName(null))
  }

  private static DatabaseMetaData proxyMetaData(Map overrides) {
    Proxy.newProxyInstance(
        DatabaseMetaData.classLoader,
        [DatabaseMetaData] as Class[]
    ) { Object proxy, Method method, Object[] args ->
      if (overrides.containsKey(method.name)) {
        Closure handler = (Closure) overrides[method.name]
        return handler.call()
      }
      throw new UnsupportedOperationException("Unexpected metadata call: ${method.name}")
    } as DatabaseMetaData
  }
}
