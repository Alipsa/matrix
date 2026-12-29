package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * H2 compatibility-mode test (`MODE=DB2` with `DEFAULT_NULL_ORDERING=HIGH`), not real IBM Db2.
 * H2 compatibility modes do not establish real vendor server or JDBC driver compatibility.
 * Run real-server profiles with `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=...`.
 */
class Db2Test extends AbstractDbTest {

  Db2Test() {
    super(DataBaseProvider.DB2, 'db2Test', 'DB2', 'DEFAULT_NULL_ORDERING=HIGH')
  }

}
