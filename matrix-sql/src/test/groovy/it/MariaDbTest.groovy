package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * H2 compatibility-mode test (`MODE=MariaDB` with `DATABASE_TO_LOWER=TRUE`), not a real MariaDB server.
 * H2 compatibility modes do not establish real vendor server or JDBC driver compatibility.
 * Run real MariaDB via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=mariadb`.
 */
class MariaDbTest extends AbstractDbTest {

  MariaDbTest() {
    super(DataBaseProvider.MARIADB, 'mariadbTest', 'MariaDB', 'DATABASE_TO_LOWER=TRUE')
  }

}
