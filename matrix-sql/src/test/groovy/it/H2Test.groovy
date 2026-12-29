package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * Native H2 test (`jdbc:h2:mem:...` with no `MODE=...` compatibility setting; real H2 engine).
 * It establishes H2 behavior only, not real vendor server or JDBC driver compatibility.
 * Real external server profiles run via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=...`.
 */
class H2Test extends AbstractDbTest {

  H2Test() {
    super(DataBaseProvider.H2, 'h2Test', 'H2')
  }

}
