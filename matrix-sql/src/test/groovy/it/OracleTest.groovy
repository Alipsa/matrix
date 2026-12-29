package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * H2 compatibility-mode test (`MODE=Oracle` with `DEFAULT_NULL_ORDERING=HIGH`), not a real Oracle server.
 * H2 compatibility modes do not establish real vendor server or JDBC driver compatibility.
 * Run real Oracle via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=oracle`.
 */
class OracleTest extends AbstractDbTest {

  OracleTest() {
    super(DataBaseProvider.ORACLE, 'oracleTest', 'Oracle', 'DEFAULT_NULL_ORDERING=HIGH')
  }

}
