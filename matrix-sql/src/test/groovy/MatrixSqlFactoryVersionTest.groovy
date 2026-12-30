import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNotNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

import org.junit.jupiter.api.Test
import support.TestDbVersions

import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory
import se.alipsa.mavenutils.ArtifactLookup

import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.jar.JarEntry
import java.util.jar.JarFile

class MatrixSqlFactoryVersionTest {

  private static final String RESOURCE_PATH = 'se/alipsa/matrix/sql/fallback-versions.properties'
  private static final String H2_VERSION_PROP = 'matrix.sql.test.h2.version'
  private static final String DERBY_VERSION_PROP = 'matrix.sql.test.derby.version'
  private static final String FACTORY_CLASS = 'se.alipsa.matrix.sql.MatrixSqlFactory'
  private static final List<String> CHILD_FIRST_CLASSES = [
      FACTORY_CLASS,
      'se.alipsa.matrix.sql.FallbackVersionsMap'
  ]

  @Test
  void testOldDerbyVersionsFailBeforeDependencyLoading() {
    ['10.14.2.0', '10.13.1.1', '10.14-SNAPSHOT', 'invalid', '10.bad', '999999999999999999999'].each { String version ->
      ['jdbc:derby:memory:old', 'jdbc:derby://localhost:1527/old'].each { String url ->
        IllegalArgumentException error = assertThrows(IllegalArgumentException) {
          MatrixSqlFactory.create(url, version)
        }
        assertTrue(error.message.contains('10.15 or later'))
      }
    }
  }

  @Test
  void testDerbyVersionQualifiersKeepExplicitCoordinates() {
    ['10.16-SNAPSHOT', '10.16.1.1-SNAPSHOT', '10.15-RC1'].each { String version ->
      try (MatrixSql ms = MatrixSqlFactory.create('jdbc:derby:memory:qualified', version)) {
        assertTrue(ms.connectionInfo.dependency.contains("org.apache.derby:derby:${version}"))
      }
    }
  }

  @Test
  void testPackagedResourceSystemPropertiesAndFallbackMapAreInParity() {
    InputStream stream = getClass().getResourceAsStream('/' + RESOURCE_PATH)
    assertNotNull(stream, 'Packaged fallback versions resource must be on classpath')
    Properties props = new Properties()
    try (InputStream inStream = stream) {
      props.load(inStream)
    }
    assertEquals(System.getProperty(H2_VERSION_PROP), props.getProperty('h2'))
    assertEquals(System.getProperty(DERBY_VERSION_PROP), props.getProperty('derby'))
    assertEquals(TestDbVersions.h2Version(), props.getProperty('h2'))
    assertEquals(TestDbVersions.derbyVersion(), props.getProperty('derby'))
    assertEquals(props.getProperty('h2'), MatrixSqlFactory.FALLBACK_VERSIONS[DataBaseProvider.H2])
    assertEquals(props.getProperty('derby'), MatrixSqlFactory.FALLBACK_VERSIONS[DataBaseProvider.DERBY])

    Field field = MatrixSqlFactory.getDeclaredField('FALLBACK_VERSIONS')
    int mod = field.modifiers
    assertTrue(Modifier.isPublic(mod), 'FALLBACK_VERSIONS field must be public')
    assertTrue(Modifier.isStatic(mod), 'FALLBACK_VERSIONS field must be static')
    assertTrue(Modifier.isFinal(mod), 'FALLBACK_VERSIONS field must be final')
  }

  @Test
  void testBuiltJarContainsResourceAndLoadsItInIsolatedClassLoader() {
    File jarFile = locateBuiltJar()
    assertTrue(jarFile.isFile(), 'Built jar must exist: ' + jarFile.absolutePath)
    assertTrue(jarFile.name.endsWith('.jar') && !jarFile.name.contains('sources') && !jarFile.name.contains('javadoc'))

    Properties jarProps = new Properties()
    JarFile jar = new JarFile(jarFile)
    try {
      List<JarEntry> matches = Collections.list(jar.entries()).findAll {
        (it as JarEntry).name == RESOURCE_PATH
      }.collect { it as JarEntry }
      assertEquals(1, matches.size(), 'Built JAR must contain exactly one fallback versions entry')
      InputStream entryStream = jar.getInputStream(matches[0])
      try (InputStream inStream = entryStream) {
        jarProps.load(inStream)
      }
    } finally {
      jar.close()
    }
    assertEquals(System.getProperty(H2_VERSION_PROP), jarProps.getProperty('h2'))
    assertEquals(System.getProperty(DERBY_VERSION_PROP), jarProps.getProperty('derby'))

    URL[] urls = [jarFile.toURI().toURL()] as URL[]
    URLClassLoader loader = new ResourceScopedClassLoader(urls, getClass().classLoader, true)
    try {
      Class<?> factoryClass = loader.loadClass(FACTORY_CLASS)
      assertEquals(jarFile.toURI().toURL(), factoryClass.protectionDomain.codeSource.location,
          'MatrixSqlFactory must be loaded from the built JAR')
      Map fallbacks = (Map) factoryClass.getField('FALLBACK_VERSIONS').get(null)
      assertEquals(jarProps.getProperty('h2'), fallbacks.get(DataBaseProvider.H2))
      assertEquals(jarProps.getProperty('derby'), fallbacks.get(DataBaseProvider.DERBY))
      assertEquals(2, fallbacks.size())
    } finally {
      loader.close()
    }
  }

  @Test
  void testMissingResourceFailsLazilyAndExplicitVersionsStillWork() {
    URL mainClassesUrl = new File(MatrixSqlFactory.protectionDomain.codeSource.location.toURI()).toURI().toURL()
    URLClassLoader loader = new ResourceScopedClassLoader(
        [mainClassesUrl] as URL[], getClass().classLoader, false)
    try {
      Class<?> factoryClass = loader.loadClass(FACTORY_CLASS)
      assertTrue(loader.is(factoryClass.classLoader), 'MatrixSqlFactory must be freshly loaded in isolated loader')

      String h2v = TestDbVersions.h2Version()
      MatrixSql h2ViaHelper = (MatrixSql) factoryClass
          .getMethod('createH2', String, String, String, String, String)
          .invoke(null, 'jdbc:h2:mem:lazy_explicit_h2_' + System.nanoTime(), 'sa', '123', null, h2v)
      try {
        assertEquals('com.h2database:h2:' + h2v, h2ViaHelper.connectionInfo.dependency)
      } finally {
        h2ViaHelper.close()
      }

      MatrixSql genericH2 = (MatrixSql) factoryClass
          .getMethod('create', String, String, String, String)
          .invoke(null, 'jdbc:h2:mem:lazy_explicit_generic_' + System.nanoTime(), 'sa', '123', h2v)
      try {
        assertEquals('com.h2database:h2:' + h2v, genericH2.connectionInfo.dependency)
      } finally {
        genericH2.close()
      }

      Map fallbacks = (Map) factoryClass.getField('FALLBACK_VERSIONS').get(null)
      IllegalStateException mapEx = assertThrows(IllegalStateException) {
        fallbacks.get(DataBaseProvider.H2)
      }
      assertEquals(IllegalStateException, mapEx.class, 'Must be a direct IllegalStateException')
      assertTrue(mapEx.message.contains('fallback-versions.properties'), mapEx.message)

      assertOfflineFallbackFailsWithResourceErrorThenFactoryRecovers(factoryClass)

      MatrixSql afterFailure = (MatrixSql) factoryClass
          .getMethod('create', String, String, String, String)
          .invoke(null, 'jdbc:h2:mem:lazy_after_failure_' + System.nanoTime(), 'sa', '123', h2v)
      try {
        assertEquals('com.h2database:h2:' + h2v, afterFailure.connectionInfo.dependency)
      } finally {
        afterFailure.close()
      }
    } finally {
      loader.close()
    }
  }

  private static void assertOfflineFallbackFailsWithResourceErrorThenFactoryRecovers(Class<?> factoryClass) throws Exception {
    Field lookupField = factoryClass.getDeclaredField('artifactLookup')
    lookupField.accessible = true
    ArtifactLookup original = (ArtifactLookup) lookupField.get(null)
    lookupField.set(null, new ArtifactLookup() {
      @Override
      String fetchLatestVersion(String g, String a) throws Exception {
        throw new IOException('Simulated offline failure without resource')
      }
    })
    try {
      MethodWrapper call = new MethodWrapper(factoryClass)
      IllegalStateException thrown = assertThrows(IllegalStateException) {
        call.invokeCreate()
      }
      assertEquals(IllegalStateException, thrown.class)
      assertTrue(thrown.message.contains('fallback-versions.properties'), thrown.message)
    } finally {
      lookupField.set(null, original)
    }
  }

  private static File locateBuiltJar() {
    String configured = System.getProperty('matrix.sql.built.jar.path')
    if (configured != null && !configured.isBlank()) {
      return new File(configured)
    }
    File libsDir = new File('build/libs')
    FilenameFilter filter = { File f ->
      f.name.startsWith('matrix-sql-') && f.name.endsWith('.jar') &&
          !f.name.contains('sources') && !f.name.contains('javadoc')
    } as FilenameFilter
    return libsDir.listFiles(filter)
        ?.max { it.lastModified() }
  }

  private static class MethodWrapper {
    private final Method createMethod

    MethodWrapper(Class<?> factoryClass) {
      this.createMethod = factoryClass.getMethod('create', String, String, String)
    }

    void invokeCreate() {
      try {
        createMethod.invoke(null, 'jdbc:h2:mem:missing_resource_offline_' + System.nanoTime(), 'sa', '123')
      } catch (InvocationTargetException e) {
        if (e.cause instanceof IllegalStateException) {
          throw (IllegalStateException) e.cause
        }
        throw new IllegalStateException('Unexpected fallback exception', e.cause)
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException('Reflection failure', e)
      }
    }
  }

  /**
   * URLClassLoader that loads factory/map classes from its own URLs while delegating other
   * classes (such as MatrixSql and DataBaseProvider) to the parent, and filters the fallback resource.
   */
  static class ResourceScopedClassLoader extends URLClassLoader {

    private final boolean childFirstResource

    ResourceScopedClassLoader(URL[] urls, ClassLoader parent, boolean childFirstResource) {
      super(urls, parent)
      this.childFirstResource = childFirstResource
    }

    @Override
    protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      if (CHILD_FIRST_CLASSES.contains(name)) {
        Class<?> loaded = findLoadedClass(name)
        if (loaded == null) {
          loaded = findClass(name)
        }
        if (resolve) {
          resolveClass(loaded)
        }
        return loaded
      }
      return super.loadClass(name, resolve)
    }

    @Override
    URL getResource(String name) {
      if (RESOURCE_PATH == name) {
        return childFirstResource ? findResource(name) : null
      }
      return super.getResource(name)
    }

    @Override
    public URL findResource(String name) {
      if (RESOURCE_PATH == name && !childFirstResource) {
        return null
      }
      return super.findResource(name)
    }

    @Override
    InputStream getResourceAsStream(String name) {
      if (RESOURCE_PATH == name) {
        URL url = getResource(name)
        return url == null ? null : url.openStream()
      }
      return super.getResourceAsStream(name)
    }

    @Override
    Enumeration<URL> getResources(String name) throws IOException {
      if (RESOURCE_PATH == name) {
        return childFirstResource ? super.getResources(name) : Collections.enumeration(Collections.emptyList())
      }
      return super.getResources(name)
    }
  }
}
