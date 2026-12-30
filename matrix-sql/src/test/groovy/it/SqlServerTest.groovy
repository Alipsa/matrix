package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * H2 compatibility-mode test (`MODE=MSSQLServer` with `DATABASE_TO_UPPER=FALSE` and
 * `CASE_INSENSITIVE_IDENTIFIERS=TRUE`), not a real SQL Server instance.
 * H2 compatibility modes do not establish real vendor server or JDBC driver compatibility.
 * Run real SQL Server via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=sqlserver`.
 */
class SqlServerTest extends AbstractDbTest {

  SqlServerTest() {
    super(DataBaseProvider.MSSQL, 'mssqlTest', 'MSSQLServer', 'DATABASE_TO_UPPER=FALSE;CASE_INSENSITIVE_IDENTIFIERS=TRUE')
  }

}
