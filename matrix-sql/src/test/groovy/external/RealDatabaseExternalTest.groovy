package external

import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.TestFactory

/**
 * Real server and JDBC driver round-trip tests. Tagged {@code external} so ordinary {@code test}
 * excludes them and {@code :matrix-sql:externalTest} includes them with
 * {@code sql.requireExternalTests=true}. Each selected profile is reported as its own
 * {@link DynamicTest}; unselected profiles produce no test result at all.
 */
@Tag('external')
class RealDatabaseExternalTest {

  /**
   * Creates one {@link DynamicTest} per profile selected via system property
   * {@code sql.test.databases} (set by Gradle from {@code -PsqlTestDatabases}).
   *
   * @return collection of dynamic tests for the selected profiles
   */
  @TestFactory
  Collection<DynamicTest> selectedRealDatabaseProfiles() {
    SqlExternalFixture fixture = new SqlExternalFixture()
    fixture.selectedProfiles().collect { String profileId ->
      DynamicTest.dynamicTest(profileId) {
        new SqlExternalFixture().runProfile(profileId)
      }
    }
  }
}
