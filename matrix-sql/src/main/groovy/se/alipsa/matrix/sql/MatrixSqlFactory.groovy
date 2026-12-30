package se.alipsa.matrix.sql

import se.alipsa.groovy.datautil.ConnectionInfo
import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.groovy.datautil.SqlUtil
import se.alipsa.matrix.core.util.Logger
import se.alipsa.mavenutils.ArtifactLookup

/**
 * Factory for creating {@link MatrixSql} instances from JDBC URLs or connection information,
 * automatically resolving driver dependencies from Maven Central.
 *
 * <p>Fallback versions are exposed via {@link #FALLBACK_VERSIONS}, which reads the packaged
 * {@code se/alipsa/matrix/sql/fallback-versions.properties} resource lazily on first map access
 * (never during {@code MatrixSqlFactory} class initialization). If that resource is missing,
 * explicit-version factory calls still work and only fallback map reads or offline fallback
 * resolution throw an {@link IllegalStateException}.</p>
 *
 * <p>Derby versions before 10.15 are rejected before loading dependencies.
 * Derby dependencies are multi-artifact because driver resolution does not pull transitive POMs:
 * embedded {@code jdbc:derby:} URLs use {@code derby}, {@code derbytools} and {@code derbyshared}
 * with {@code org.apache.derby.jdbc.EmbeddedDriver}, while network client {@code jdbc:derby://}
 * URLs use {@code derbyclient} and {@code derbyshared} with
 * {@code org.apache.derby.client.ClientAutoloadedDriver}. Artifact coordinates and fallback
 * versions always follow the URL-prefix provider ({@code findEnumMatch}), so H2 compatibility
 * modes such as {@code ;MODE=Derby} or {@code ;MODE=MySQL} still resolve the H2 artifact.</p>
 */
class MatrixSqlFactory {

  private static final Logger log = Logger.getLogger(MatrixSqlFactory)
  private static final String H2_GROUP = 'com.h2database'
  private static final String H2_ARTIFACT = 'h2'
  private static final String H2_DRIVER = 'org.h2.Driver'
  private static final String H2_MODULE = H2_GROUP + ':' + H2_ARTIFACT
  private static final int DERBY_MIN_MAJOR = 10
  private static final int DERBY_MIN_MINOR = 15
  private static final String DERBY_GROUP = 'org.apache.derby'
  private static final String DERBY_ARTIFACT = 'derby'
  private static final String DERBY_TOOLS_ARTIFACT = 'derbytools'
  private static final String DERBY_SHARED_ARTIFACT = 'derbyshared'
  private static final String DERBY_CLIENT_ARTIFACT = 'derbyclient'
  private static final String DERBY_EMBEDDED_DRIVER = 'org.apache.derby.jdbc.EmbeddedDriver'
  private static final String DERBY_CLIENT_DRIVER = 'org.apache.derby.client.ClientAutoloadedDriver'
  private static final String DERBY_URL_PREFIX = 'jdbc:derby:'
  private static final String DERBY_CLIENT_URL_PREFIX = DERBY_URL_PREFIX + '//'
  private static final String MODULE_SEPARATOR = ':'
  private static final String DEPENDENCY_SEPARATOR = ';'

  static final String REPO_URL = 'https://repo1.maven.org/maven2/'
  static ArtifactLookup artifactLookup = new ArtifactLookup(REPO_URL) // visible for testing

  /**
   * Fallback versions for H2 and Derby, loaded lazily from the packaged
   * {@code fallback-versions.properties} resource on first map read.
   */
  public static final Map<DataBaseProvider, String> FALLBACK_VERSIONS = new FallbackVersionsMap()

  /**
   * Create a {@link MatrixSql} for H2, using the given version or the latest available version
   * (falling back lazily to {@link #FALLBACK_VERSIONS} if the latest-version lookup fails).
   */
  static MatrixSql createH2(String url, String user, String password, String additionalUrlProperties = null, String version = null) {
    ConnectionInfo ci = new ConnectionInfo()
    ci.setDriver(H2_DRIVER)
    if (additionalUrlProperties == null) {
      ci.setUrl(url)
    } else {
      ci.setUrl("$url;$additionalUrlProperties")
    }
    ci.setUser(user)
    ci.setPassword(password)
    applyDriverAndDependency(ci, [H2_MODULE], DataBaseProvider.H2, version)
    return new MatrixSql(ci)
  }

  /**
   * Create a {@link MatrixSql} for an H2 file database.
   */
  static MatrixSql createH2(File dbFile, String user, String password, String additionalUrlProperties = null, String version = null) {
    createH2("jdbc:h2:file:$dbFile.absolutePath", user, password, additionalUrlProperties, version)
  }

  /**
   * Create a {@link MatrixSql} for an embedded Derby database using the multi-artifact
   * embedded Derby dependency list and {@code EmbeddedDriver}.
   */
  static MatrixSql createDerby(File dbFile, String version = null) {
    createDerby(dbFile.absolutePath, version)
  }

  /**
   * Create a {@link MatrixSql} for an embedded Derby database (or named Derby URL body such as
   * {@code memory:dbName}) with URL {@code jdbc:derby:<dbName>;create=true}.
   */
  static MatrixSql createDerby(String dbName, String version = null) {
    ConnectionInfo ci = new ConnectionInfo()
    ci.setUrl(DERBY_URL_PREFIX + "$dbName;create=true")
    ci.setDriver(DERBY_EMBEDDED_DRIVER)
    return create(ci, version)
  }

  /**
   * Guess the dependency based on the url.
   *
   * @param url the jdbc url to connect to
   * @param user the username
   * @param password the password
   * @param version the version of the dependency to use, if null, the latest version will be used
   * @return a MatrixSql instance
   */
  static MatrixSql create(String url, String user, String password, String version = null) {
    ConnectionInfo ci = new ConnectionInfo()
    ci.setUrl(url)
    ci.setDriver(null)
    ci.setUser(user)
    ci.setPassword(password)
    return create(ci, version)
  }

  /**
   * Guess the dependency based on the url.
   *
   * @param url the jdbc url to connect to
   * @param version the version of the dependency to use, if null, the latest version will be used
   * @return a MatrixSql instance
   */
  static MatrixSql create(String url, String version = null) {
    ConnectionInfo ci = new ConnectionInfo()
    ci.setUrl(url)
    ci.setDriver(null)
    return create(ci, version)
  }

  /**
   * Guess the dependency and default driver based on the URL prefix. Explicit non-blank
   * {@code ci.driver} and explicit {@code version} overrides are preserved. When {@code version}
   * is null and latest-version lookup fails, the URL-prefix provider's entry in
   * {@link #FALLBACK_VERSIONS} is used (read only inside the failure handler).
   *
   * @param ci connection information to populate
   * @param version explicit dependency version, or null to resolve the latest version
   * @return a MatrixSql instance (connections are opened lazily on first use)
   */
  static MatrixSql create(ConnectionInfo ci, String version = null) {
    List<String> modules = resolveModuleCoordinates(ci.url)
    if (modules.isEmpty()) {
      throw new IllegalStateException("Failed to find a suitable dependency for $ci.url")
    }
    applyDriverAndDependency(ci, modules, DataBaseProvider.findEnumMatch(ci.url), version)
    return new MatrixSql(ci)
  }

  /**
   * Resolve the ordered {@code groupId:artifactId} module coordinates needed for a JDBC URL,
   * based on the URL-prefix provider and Derby URL kind (embedded vs network client).
   *
   * @param url JDBC URL
   * @return ordered module coordinates, or an empty list when the URL has no known artifact
   */
  static List<String> resolveModuleCoordinates(String url) {
    if (url == null || url.isBlank()) {
      return []
    }
    if (isDerbyClientUrl(url)) {
      return [
          DERBY_GROUP + MODULE_SEPARATOR + DERBY_CLIENT_ARTIFACT,
          DERBY_GROUP + MODULE_SEPARATOR + DERBY_SHARED_ARTIFACT
      ]
    }
    DataBaseProvider prefixProvider = DataBaseProvider.findEnumMatch(url)
    if (prefixProvider == DataBaseProvider.DERBY) {
      return [
          DERBY_GROUP + MODULE_SEPARATOR + DERBY_ARTIFACT,
          DERBY_GROUP + MODULE_SEPARATOR + DERBY_TOOLS_ARTIFACT,
          DERBY_GROUP + MODULE_SEPARATOR + DERBY_SHARED_ARTIFACT
      ]
    }
    if (hasArtifactCoordinates(prefixProvider)) {
      return [prefixProvider.dependencyGroupId + MODULE_SEPARATOR + prefixProvider.dependencyArtifactId]
    }
    return []
  }

  /**
   * Resolve the primary Maven groupId and artifactId for a JDBC URL using URL-prefix matching.
   */
  static Map<String, String> getDependencyName(String url) {
    if (url == null) {
      return [:]
    }
    DataBaseProvider matchingProvider = DataBaseProvider.findEnumMatch(url)
    return hasArtifactCoordinates(matchingProvider) ? mapDependency(matchingProvider) : [:]
  }

  /**
   * Map a database provider to its primary Maven groupId and artifactId.
   */
  static Map<String, String> mapDependency(DataBaseProvider provider) {
    [groupId: provider.dependencyGroupId, artifactId: provider.dependencyArtifactId]
  }

  private static boolean isDerbyClientUrl(String url) {
    return url != null && url.toLowerCase(Locale.ROOT).startsWith(DERBY_CLIENT_URL_PREFIX)
  }

  private static boolean isDerbyEmbeddedUrl(String url) {
    return url != null && url.toLowerCase(Locale.ROOT).startsWith(DERBY_URL_PREFIX) && !isDerbyClientUrl(url)
  }

  private static boolean hasArtifactCoordinates(DataBaseProvider provider) {
    return provider != null && provider != DataBaseProvider.UNKNOWN &&
        provider.dependencyGroupId != null && !provider.dependencyGroupId.isBlank() &&
        provider.dependencyArtifactId != null && !provider.dependencyArtifactId.isBlank()
  }

  private static String defaultDriverClassName(String url) {
    if (isDerbyClientUrl(url)) {
      return DERBY_CLIENT_DRIVER
    }
    if (isDerbyEmbeddedUrl(url)) {
      return DERBY_EMBEDDED_DRIVER
    }
    return SqlUtil.getDriverClassName(url)
  }

  private static void applyDriverAndDependency(ConnectionInfo ci, List<String> modules,
                                               DataBaseProvider prefixProvider, String version) {
    if (isDerbyClientUrl(ci.url) && (ci.driver == null || ci.driver.isBlank() || ci.driver == DERBY_EMBEDDED_DRIVER)) {
      ci.setDriver(DERBY_CLIENT_DRIVER)
    } else if (ci.driver == null || ci.driver.isBlank()) {
      String driverClassName = defaultDriverClassName(ci.url)
      if (driverClassName != null && !driverClassName.isBlank()) {
        ci.setDriver(driverClassName)
      }
    }
    String primaryModule = modules.get(0)
    int separatorIndex = primaryModule.indexOf(MODULE_SEPARATOR)
    String groupId = primaryModule.substring(0, separatorIndex)
    String artifactId = primaryModule.substring(separatorIndex + 1)
    String dependencyVersion = resolveDependencyVersion(groupId, artifactId, prefixProvider, version)
    if (prefixProvider == DataBaseProvider.DERBY) {
      def versionMatch = dependencyVersion =~ /^(\d+)\.(\d+)(?:[.\-+].*)?$/
      if (!versionMatch.matches() || versionMatch.group(1).toBigInteger() < DERBY_MIN_MAJOR ||
          (versionMatch.group(1).toBigInteger() == DERBY_MIN_MAJOR &&
              versionMatch.group(2).toBigInteger() < DERBY_MIN_MINOR)) {
        throw new IllegalArgumentException("Derby version ${dependencyVersion} is unsupported; use Derby 10.15 or later")
      }
    }
    ci.setDependency(modules.collect { String module -> module + MODULE_SEPARATOR + dependencyVersion }
        .join(DEPENDENCY_SEPARATOR))
  }

  private static String resolveDependencyVersion(String groupId, String artifactId,
                                                 DataBaseProvider prefixProvider, String version) {
    if (version != null) {
      return version
    }
    try {
      return artifactLookup.fetchLatestVersion(groupId, artifactId)
    } catch (Exception e) {
      String fallback = prefixProvider != null ? FALLBACK_VERSIONS.get(prefixProvider) : null
      if (fallback != null) {
        log.warn("Failed to fetch latest artifact for $groupId:$artifactId, falling back to version $fallback: ${e.message}")
        return fallback
      }
      throw new IllegalStateException(
          "Failed to fetch latest artifact for $groupId:$artifactId" +
          ' and no fallback version is configured for this provider', e)
    }
  }
}
