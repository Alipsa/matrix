package se.alipsa.matrix.sql

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * Lazily loaded, unmodifiable map of fallback dependency versions keyed by URL-prefix
 * {@link DataBaseProvider}. Constructing this map never reads the classpath resource;
 * the packaged {@code fallback-versions.properties} resource is read and memoized only on
 * the first map access. A missing resource or missing key fails that access with a direct
 * {@link IllegalStateException} naming the resource or key, without failing class initialization.
 */
public class FallbackVersionsMap extends AbstractMap<DataBaseProvider, String> {

  private static final String RESOURCE_PATH = '/se/alipsa/matrix/sql/fallback-versions.properties'
  private static final String RESOURCE_KEY_H2 = 'h2'
  private static final String RESOURCE_KEY_DERBY = 'derby'

  private volatile Map<DataBaseProvider, String> delegate

  @Override
  public String get(Object key) {
    return delegateMap().get(key)
  }

  @Override
  public boolean containsKey(Object key) {
    return delegateMap().containsKey(key)
  }

  @Override
  public boolean containsValue(Object value) {
    return delegateMap().containsValue(value)
  }

  @Override
  public Set<Map.Entry<DataBaseProvider, String>> entrySet() {
    return delegateMap().entrySet()
  }

  @Override
  public int size() {
    return delegateMap().size()
  }

  @Override
  public boolean isEmpty() {
    return delegateMap().isEmpty()
  }

  private Map<DataBaseProvider, String> delegateMap() {
    Map<DataBaseProvider, String> map = delegate
    if (map == null) {
      synchronized (this) {
        map = delegate
        if (map == null) {
          map = loadVersions()
          delegate = map
        }
      }
    }
    return map
  }

  private static Map<DataBaseProvider, String> loadVersions() {
    Properties props = new Properties()
    Class<MatrixSqlFactory> factoryClass = MatrixSqlFactory
    InputStream stream = factoryClass.getResourceAsStream(RESOURCE_PATH)
    if (stream == null) {
      throw new IllegalStateException("Fallback versions resource not found on classpath: $RESOURCE_PATH")
    }
    try (InputStream input = stream) {
      props.load(input)
    }
    String h2 = requiredVersion(props, RESOURCE_KEY_H2)
    String derby = requiredVersion(props, RESOURCE_KEY_DERBY)
    Map<DataBaseProvider, String> loaded = [:]
    loaded.put(DataBaseProvider.H2, h2)
    loaded.put(DataBaseProvider.DERBY, derby)
    return Collections.unmodifiableMap(loaded)
  }

  private static String requiredVersion(Properties props, String key) {
    String value = props.getProperty(key)
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("Property '$key' is missing or blank in $RESOURCE_PATH")
    }
    return value.trim()
  }
}
