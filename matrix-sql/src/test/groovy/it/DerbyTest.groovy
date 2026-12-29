package it

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * Real embedded Apache Derby test (`jdbc:derby:memory:...;create=true` in AbstractDbTest), not H2 mode.
 * Embedded Derby coverage stays in ordinary `test` and does not validate a network DB server.
 * Real external server profiles run via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=...`.
 */
class DerbyTest extends AbstractDbTest {

  DerbyTest() {
    super(DataBaseProvider.DERBY, 'derbyTest', 'Derby', 'DEFAULT_NULL_ORDERING=HIGH')
  }

}
