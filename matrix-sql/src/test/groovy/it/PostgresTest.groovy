package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * H2 compatibility-mode test (`MODE=PostgreSQL` with `DATABASE_TO_LOWER=TRUE` and `DEFAULT_NULL_ORDERING=HIGH`).
 * H2 compatibility modes do not establish real vendor server or JDBC driver compatibility.
 * Run real PostgreSQL via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql`.
 */
class PostgresTest extends AbstractDbTest {

  PostgresTest() {
    super(DataBaseProvider.POSTGRESQL, 'postgresTest', 'PostgreSQL', 'DATABASE_TO_LOWER=TRUE', 'DEFAULT_NULL_ORDERING=HIGH')
  }

}
