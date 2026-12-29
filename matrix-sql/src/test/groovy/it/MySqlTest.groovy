package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * H2 compatibility-mode test (`MODE=MySQL` with `DATABASE_TO_LOWER=TRUE`), not a real MySQL server.
 * H2 compatibility modes do not establish real vendor server or JDBC driver compatibility.
 * Run real MySQL via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=mysql`.
 */
class MySqlTest extends AbstractDbTest {

  MySqlTest() {
    super(DataBaseProvider.MYSQL, 'mysqlTest', 'MySQL', 'DATABASE_TO_LOWER=TRUE')
  }

}
