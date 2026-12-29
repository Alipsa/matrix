package support

/**
 * Test helper supplying single-sourced H2 and Derby versions. Gradle passes the catalog
 * versions via system properties; the fallback properties resource is used when tests
 * are run without the Gradle system properties. Never hardcode a version literal here.
 */
class TestDbVersions {

  private static final String H2_PROP = 'matrix.sql.test.h2.version'
  private static final String DERBY_PROP = 'matrix.sql.test.derby.version'
  private static final String RESOURCE = '/se/alipsa/matrix/sql/fallback-versions.properties'

  static String h2Version() {
    version(H2_PROP, 'h2')
  }

  static String derbyVersion() {
    version(DERBY_PROP, 'derby')
  }

  static String h2Dependency() {
    "com.h2database:h2:${h2Version()}"
  }

  static String derbyEmbeddedDependency() {
    String v = derbyVersion()
    "org.apache.derby:derby:${v};org.apache.derby:derbytools:${v};org.apache.derby:derbyshared:${v}"
  }

  private static String version(String propertyName, String resourceKey) {
    String fromProperty = System.getProperty(propertyName)
    if (fromProperty != null && !fromProperty.isBlank()) {
      return fromProperty.trim()
    }
    Properties props = new Properties()
    InputStream stream = TestDbVersions.getResourceAsStream(RESOURCE)
    if (stream == null) {
      throw new IllegalStateException("No $propertyName system property and resource $RESOURCE not found on classpath")
    }
    try {
      props.load(stream)
    } finally {
      stream.close()
    }
    String value = props.getProperty(resourceKey)
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("Property $resourceKey missing from $RESOURCE")
    }
    value.trim()
  }
}
