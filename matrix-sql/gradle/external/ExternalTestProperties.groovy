package external

/**
 * Computes test JVM system properties for the externalTest Gradle task. Enforces
 * sql.requireExternalTests=true last so user-supplied -D or -P sql.* properties can
 * never turn require mode off for an explicitly selected externalTest run.
 */
class ExternalTestProperties {

  static final String REQUIRE_EXTERNAL_TESTS = 'sql.requireExternalTests'
  static final String TEST_DATABASES = 'sql.test.databases'

  /**
   * Build the ordered system-property map to apply to the externalTest task.
   *
   * @param systemProperties JVM system properties of the Gradle process (may be null)
   * @param projectProperties Gradle project properties (may be null)
   * @param selection raw profile selection string (may be null; validated in task doFirst)
   * @return ordered property map with sql.requireExternalTests last and always 'true'
   */
  static Map<String, String> testJvmProperties(Map systemProperties, Map projectProperties, String selection) {
    Map<String, String> result = new LinkedHashMap<>()
    copySqlProperties(systemProperties, result)
    copySqlProperties(projectProperties, result)
    if (selection != null) {
      result.put(TEST_DATABASES, selection)
    }
    result.remove(REQUIRE_EXTERNAL_TESTS)
    result.put(REQUIRE_EXTERNAL_TESTS, 'true')
    return result
  }

  private static void copySqlProperties(Map source, Map<String, String> target) {
    if (source == null) {
      return
    }
    source.each { Object key, Object value ->
      String k = String.valueOf(key)
      if (k.startsWith('sql.') && k != REQUIRE_EXTERNAL_TESTS && value != null) {
        target.put(k, value.toString())
      }
    }
  }
}
