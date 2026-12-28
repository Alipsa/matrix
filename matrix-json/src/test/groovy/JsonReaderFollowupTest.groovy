import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.core.exc.StreamReadException

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonFormatProvider
import se.alipsa.matrix.json.JsonReadOptions
import se.alipsa.matrix.json.JsonReader

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

class JsonReaderFollowupTest {

  @TempDir
  Path directory

  @Test
  void readsPackagedClasspathResourcesAndReportsOpaqueUrlDecodeFailures() {
    Path jar = directory.resolve('resources with % and spaces.jar')
    new JarOutputStream(Files.newOutputStream(jar)).withCloseable { output ->
      output.with {
        putNextEntry(new JarEntry('data.json'))
        write('[{"a":1}]'.getBytes('UTF-8'))
        closeEntry()
        putNextEntry(new JarEntry('nested/bad.json'))
        write([0xFF] as byte[])
        closeEntry()
      }
    }
    new URLClassLoader([jar.toUri().toURL()] as URL[], (ClassLoader) null).withCloseable { loader ->
      URL resource = loader.getResource('data.json')
      assertEquals('jar', resource.protocol)
      assertEquals(1, JsonReader.read(resource)[0, 'a'])
      assertEquals('data', JsonReader.read(resource).matrixName)
      IllegalArgumentException error = assertThrows(IllegalArgumentException) {
        JsonReader.read(loader.getResource('nested/bad.json'))
      }
      assertEquals('Cannot decode JSON from jar:nested/bad.json using charset UTF-8', error.message)
      assertNotNull(error.cause)
    }
  }

  @Test
  void preservesEncodedUrlPathsWithoutDoubleEncodingOrSourceDisclosure() {
    Path file = directory.resolve('a space and %20 and %.json')
    Files.write(file, [0xFF] as byte[])
    URL url = file.toUri().toURL()
    IllegalArgumentException error = assertThrows(IllegalArgumentException) { JsonReader.read(url) }
    assertEquals("Cannot decode JSON from ${url.toExternalForm()} using charset UTF-8", error.message)
    assertFalse(error.message.contains('%252520'))
    String rawPath = '/a%20space/%25.json'
    URL remote = badBytesUrl(new URL("https://user:secret@example.test${rawPath}?token=secret#hidden"))
    error = assertThrows(IllegalArgumentException) { JsonReader.read(remote) }
    assertEquals("Cannot decode JSON from https://example.test${rawPath} using charset UTF-8", error.message)
  }

  @Test
  void retainsUnencodedFileAndHttpPathsInDecodeErrors() {
    Path file = directory.resolve('my file.json')
    Files.write(file, [0xFF] as byte[])
    // Cover the legacy API explicitly: unlike toURI().toURL(), this leaves spaces unencoded.
    URL unencoded = file.toFile().toURL()
    assertThrows(URISyntaxException) { unencoded.toURI() }
    IllegalArgumentException error = assertThrows(IllegalArgumentException) { JsonReader.read(unencoded) }
    assertEquals("Cannot decode JSON from ${unencoded.toExternalForm()} using charset UTF-8", error.message)

    URL remote = badBytesUrl(new URL('https://user:secret@example.test/odd path%name.json?token=hidden#private'))
    error = assertThrows(IllegalArgumentException) { JsonReader.read(remote) }
    assertEquals('Cannot decode JSON from https://example.test/odd path%name.json using charset UTF-8', error.message)
  }

  @Test
  void jarLabelsContainOnlyTheEntryEvenWithCredentialsAndNestedQuery() {
    [
        'jar:https://user:secret@example.test/private/archive.jar?token=secret!/nested/bad file.json?entrySecret=hidden#private':
            'nested/bad file.json',
        'jar:file:/a.jar!/data.json?token=!/secret': 'data.json',
        'jar:file:/a.jar!/data.json?token=!/secret!/another#hidden': 'data.json',
        'jar:file:/app.jar!/BOOT-INF/lib/x.jar!/data.json': 'BOOT-INF/lib/x.jar!/data.json'
    ].each { String spec, String entry ->
      URL remote = badBytesUrl(new URL(spec))
      IllegalArgumentException error = assertThrows(IllegalArgumentException) { JsonReader.read(remote) }
      assertEquals("Cannot decode JSON from jar:${entry} using charset UTF-8", error.message)
      assertFalse(error.message.contains('secret'))
      assertFalse(error.message.contains('archive.jar'))
    }
  }

  @Test
  void rejectsNullCharsetBeforeOpeningAnySource() {
    assertThrows(NullPointerException) { JsonReader.read(directory.resolve('absent.json'), null) }
    assertThrows(NullPointerException) { JsonReader.read(directory.resolve('absent.json').toFile(), null) }
    boolean opened = false
    URL url = new URL(null, 'test:data', new URLStreamHandler() {
      @Override
      protected URLConnection openConnection(URL source) {
        opened = true
        throw new AssertionError('The source must not open')
      }
    })
    assertThrows(NullPointerException) { JsonReader.read(url, null) }
    assertFalse(opened)
    ByteArrayInputStream input = new ByteArrayInputStream('[]'.getBytes('UTF-8'))
    assertThrows(NullPointerException) { JsonReader.read(input, null) }
    assertEquals(2, input.available())
  }

  @Test
  void supportsExplicitDuplicateOptOutAcrossDirectAndSpiReaders() {
    String json = '[{"a":1,"a":2}]'
    byte[] bytes = json.getBytes('UTF-8')
    Path file = directory.resolve('duplicates.json')
    Files.write(file, bytes)
    [
        JsonReader.read(json, true), JsonReader.readString(json, true),
        JsonReader.read(new StringReader(json), true),
        JsonReader.read(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8, true),
        JsonReader.read(file, StandardCharsets.UTF_8, true),
        JsonReader.read(file.toFile(), StandardCharsets.UTF_8, true),
        JsonReader.readFile(file.toString(), StandardCharsets.UTF_8, true),
        JsonReader.read(file.toUri().toURL(), StandardCharsets.UTF_8, true),
        JsonReader.readUrl(file.toUri().toString(), StandardCharsets.UTF_8, true),
        new JsonFormatProvider().read(file.toFile(), [allowDuplicateProperties: true]),
        new JsonFormatProvider().read(file.toUri().toURL(), [allowDuplicateProperties: 'true']),
        new JsonFormatProvider().read(new ByteArrayInputStream(bytes), [allowDuplicateProperties: true]),
        Matrix.read([allowDuplicateProperties: true], file.toFile())
    ].each { Matrix matrix -> assertEquals(2, matrix[0, 'a']) }
    assertThrows(StreamReadException) { JsonReader.read(json) }
    assertThrows(StreamReadException) { Matrix.read([allowDuplicateProperties: false], file.toFile()) }
    assertThrows(IllegalArgumentException) { JsonReader.read('[{"a.b":1,"a":{"b":2}}]', true) }
    assertEquals('Unexpected content after JSON array: START_OBJECT', assertThrows(IllegalArgumentException) {
      JsonReader.read('[] {}', true)
    }.message)
    assertEquals(2, JsonReader.read('[{"a":{"b":1,"b":2}}]', true)[0, 'a.b'])
    assertEquals(2, JsonReader.read('[{"a":1,"\\u0061":2}]', true)[0, 'a'])
  }

  @Test
  void validatesAndDescribesDuplicateOptionWithoutChangingOtherReaders() {
    assertFalse(new JsonReadOptions().allowDuplicateProperties)
    assertEquals(false, JsonReadOptions.fromMap([allowDuplicateProperties: null]).toMap().allowDuplicateProperties)
    [true, 'true', ' TRUE '].each { value ->
      assertTrue(JsonReadOptions.fromMap([ALLOWDUPLICATEPROPERTIES: value]).allowDuplicateProperties)
    }
    [false, 'false', ' FALSE '].each { value ->
      assertFalse(JsonReadOptions.fromMap([allowDuplicateProperties: value]).allowDuplicateProperties)
    }
    ['yes', 1, [:]].each { value ->
      assertThrows(IllegalArgumentException) { JsonReadOptions.fromMap([allowDuplicateProperties: value]) }
    }
    assertEquals(true, new JsonReadOptions().allowDuplicateProperties(true).toMap().allowDuplicateProperties)
    assertTrue(JsonReadOptions.describe().contains('allowDuplicateProperties'))
    def executor = Executors.newFixedThreadPool(2)
    try {
      def results = (0..<20).collect { int index ->
        executor.submit({ ->
          String json = '[{"a":1,"a":2}]'
          if (index % 2 == 0) {
            assertEquals(2, JsonReader.read(json, true)[0, 'a'])
          } else {
            assertThrows(StreamReadException) { JsonReader.read(json) }
          }
          true
        } as java.util.concurrent.Callable<Boolean>)
      }
      results.each { assertTrue(it.get()) }
    } finally {
      executor.shutdownNow()
    }
  }

  private static URL badBytesUrl(URL template) {
    new URL(null, template.toExternalForm(), new URLStreamHandler() {
      @Override
      protected void parseURL(URL target, String spec, int start, int limit) {
        setURL(target, template.protocol, template.host, template.port, template.authority,
            template.userInfo, template.path, template.query, template.ref)
      }

      @Override
      protected URLConnection openConnection(URL source) {
        new URLConnection(source) {
          @Override
          void connect() { }
          @Override
          InputStream getInputStream() { new ByteArrayInputStream([0xFF] as byte[]) }
        }
      }
    })
  }

}
