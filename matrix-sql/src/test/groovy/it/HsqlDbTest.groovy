package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * H2 compatibility-mode test (`MODE=HSQLDB` with `DEFAULT_NULL_ORDERING=FIRST`), not real HSQLDB.
 * H2 compatibility modes do not establish real vendor server or JDBC driver compatibility.
 * Real external server profiles run via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=...`.
 */
class HsqlDbTest extends AbstractDbTest {

  HsqlDbTest() {
    super(DataBaseProvider.HSQLDB, 'hsqlTest', 'HSQLDB', 'DEFAULT_NULL_ORDERING=FIRST')
  }

}
