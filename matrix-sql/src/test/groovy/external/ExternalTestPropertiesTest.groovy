package external

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue

import org.junit.jupiter.api.Test

/**
 * Verifies that the shared property builder used by the externalTest Gradle task never lets a
 * user-supplied -D or -P sql.requireExternalTests=false override turn require mode off.
 */
class ExternalTestPropertiesTest {

  private final Class propsClass = loadPropertiesClass()

  private static Class loadPropertiesClass() {
    File file = new File(System.getProperty('user.dir'), 'gradle/external/ExternalTestProperties.groovy')
    assertTrue(file.isFile(), "Expected ExternalTestProperties source at ${file.absolutePath}")
    new GroovyClassLoader(ExternalTestPropertiesTest.classLoader).parseClass(file)
  }

  private Map<String, String> compute(Map sysProps, Map projProps, String selection = 'postgresql') {
    (Map<String, String>) propsClass.testJvmProperties(sysProps, projProps, selection)
  }

  @Test
  void testFalseSystemPropertyOverrideCannotDisableRequireMode() {
    Map<String, String> props = compute(['sql.requireExternalTests': 'false'], [:])
    assertEquals('true', props['sql.requireExternalTests'])
    assertEquals('sql.requireExternalTests', props.keySet().last())
  }

  @Test
  void testFalseProjectPropertyOverrideCannotDisableRequireMode() {
    Map<String, String> props = compute([:], ['sql.requireExternalTests': 'false'])
    assertEquals('true', props['sql.requireExternalTests'])
    assertEquals('sql.requireExternalTests', props.keySet().last())
  }

  @Test
  void testNonStringFalseOverridesAndBooleanFalseAreAlsoIgnored() {
    Map<String, String> props = compute(
        ['sql.requireExternalTests': Boolean.FALSE], ['sql.requireExternalTests': Boolean.FALSE])
    assertEquals('true', props['sql.requireExternalTests'])
    assertEquals('true', props.get('sql.requireExternalTests', 'false'))
  }

  @Test
  void testOtherSqlPropertiesStillForwardAndSelectionIsApplied() {
    Map<String, String> props = compute(
        ['sql.requireExternalTests': 'false', 'sql.postgresql.jdbcUrl': 'jdbc:postgresql://localhost:5432/a', 'other': 'ignored'],
        ['sql.postgresql.user': 'u1', 'sql.postgresql.jdbcUrl': 'jdbc:postgresql://localhost:5432/b'],
        'postgresql,mysql')
    assertEquals('jdbc:postgresql://localhost:5432/b', props['sql.postgresql.jdbcUrl'])
    assertEquals('u1', props['sql.postgresql.user'])
    assertFalse(props.containsKey('other'))
    assertEquals('postgresql,mysql', props['sql.test.databases'])
  }

  @Test
  void testNullInputsStillForceRequireTrue() {
    Map<String, String> props = compute(null, null, null)
    assertEquals(1, props.size())
    assertEquals('true', props['sql.requireExternalTests'])
    assertNull(props['sql.test.databases'])
  }

  @Test
  void testComputedRequirePropertyDrivesFixtureRequireModeTrue() {
    String original = System.getProperty('sql.requireExternalTests')
    try {
      Map<String, String> props = compute(['sql.requireExternalTests': 'false'], ['sql.requireExternalTests': 'false'])
      props.each { String k, String v -> System.setProperty(k, v) }
      assertTrue(SqlExternalFixture.isRequireMode())
    } finally {
      if (original == null) {
        System.clearProperty('sql.requireExternalTests')
      } else {
        System.setProperty('sql.requireExternalTests', original)
      }
    }
  }
}
