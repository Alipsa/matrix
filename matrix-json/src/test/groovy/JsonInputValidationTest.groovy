import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.core.exc.StreamReadException

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonFormatProvider
import se.alipsa.matrix.json.JsonReader
import se.alipsa.matrix.json.JsonWriter

import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class JsonInputValidationTest {

  @TempDir
  Path directory

  @Test
  void rejectsDuplicatePropertiesBeforeMapConstruction() {
    ['[{"a":1,"a":2}]', '[{"a":null,"a":2}]', '[{"a":{"b":1,"b":2}}]',
        '[{"a":[{"b":1,"b":2}]}]', '[{"a":1,"\\u0061":2}]'].each { String json ->
      assertThrows(StreamReadException) { JsonReader.read(json) }
    }
    assertEquals(2, JsonReader.read('[{"a":1},{"a":2}]').rowCount())
    assertThrows(IllegalArgumentException) { JsonReader.read('[{"a.b":1,"a":{"b":2}}]') }
  }

  @Test
  void preservesEmptyPathSegmentsAndRootEmptyNames() {
    ['[{"":{"a":1}}]': ['.a'], '[{"a":{"":1}}]': ['a.'],
        '[{"":{"":{"a":1}}}]': ['..a'], '[{"":{"a":1},"a":2}]': ['.a', 'a'],
        '[{"":[1,2]}]': ['[0]', '[1]'], '[{"a":[{"":{"b":1}}]}]': ['a[0]..b']].each { json, names ->
      assertEquals(names, JsonReader.read(json).columnNames())
    }
    ['[{"":1}]', '[{"":null}]', '[{"":1,"b":2}]'].each { String json ->
      Matrix matrix = JsonReader.read(json)
      assertEquals('', matrix.columnNames()[0])
      assertEquals(json, JsonWriter.write(matrix).asString())
      assertEquals(matrix, JsonReader.read(JsonWriter.write(matrix).asString()))
    }
    Matrix emptyName = Matrix.builder().data(['': [1]]).build()
    assertEquals([''], JsonReader.read(JsonWriter.write(emptyName).asString()).columnNames())
    assertThrows(IllegalArgumentException) { JsonReader.read('[{".a":1,"":{"a":2}}]') }
  }

  @Test
  void acceptsOneDecodedBomAcrossEntryPointsAndCharsets() {
    ['UTF-8', 'UTF-16', 'UTF-16LE', 'UTF-16BE', 'UTF-32', 'UTF-32LE', 'UTF-32BE'].each { String name ->
      Charset charset = Charset.forName(name)
      byte[] bytes = '\uFEFF[{"a":"Grüße"}]'.getBytes(charset)
      Path file = directory.resolve("${name}.json")
      Files.write(file, bytes)
      [JsonReader.read(file, charset), JsonReader.read(file.toFile(), charset),
          JsonReader.read(file.toUri().toURL(), charset),
          JsonReader.read(new ByteArrayInputStream(bytes), charset),
          new JsonFormatProvider().read(file.toFile(), [charset: charset])].each { Matrix matrix ->
        assertEquals('Grüße', matrix[0, 'a'])
      }
    }
    assertEquals(1, JsonReader.read('\uFEFF[{"a":1}]')[0, 'a'])
    assertEquals(1, JsonReader.read(new StringReader('\uFEFF[{"a":1}]'))[0, 'a'])
    assertEquals('\uFEFF', JsonReader.read('[{"a":"\uFEFF"}]')[0, 'a'])
    assertEquals(1, JsonReader.read(new ByteArrayInputStream('\uFEFF[{"a":1}]'.getBytes('UTF-16')),
        StandardCharsets.UTF_16)[0, 'a'])
  }

  @Test
  void rejectsExtraOrMismatchedBomsAndBomOnlyInput() {
    ['\uFEFF\uFEFF[]', ' \uFEFF[]'].each { String json ->
      assertThrows(StreamReadException) { JsonReader.read(json) }
      assertThrows(StreamReadException) { JsonReader.read(new StringReader(json)) }
    }
    ['UTF-8', 'UTF-16LE', 'UTF-16BE'].each { String name ->
      assertThrows(StreamReadException) {
        JsonReader.read(new ByteArrayInputStream('\uFEFF\uFEFF[]'.getBytes(name)), Charset.forName(name))
      }
    }
    assertEquals('Expected JSON array, got null', assertThrows(IllegalArgumentException) {
      JsonReader.read('\uFEFF')
    }.message)
    assertThrows(StreamReadException) {
      JsonReader.read(new ByteArrayInputStream('\uFEFF[]'.getBytes('UTF-8')), StandardCharsets.ISO_8859_1)
    }
  }

  @Test
  void reportsStrictDecodingErrorsWithOriginalSourceAndCharset() {
    List<byte[]> invalidInputs = [
        concat('[{"a":"'.getBytes('UTF-8'), [0xFF] as byte[], '"}]'.getBytes('UTF-8')),
        concat('[{"a":1}]'.getBytes('UTF-8'), [0xFF] as byte[]),
        concat(('[{"a":1}]' + (' ' * 20000)).getBytes('UTF-8'), [0xFF] as byte[]),
        concat('[{"a":"'.getBytes('UTF-8'), [0xC3] as byte[])
    ]
    invalidInputs.each { byte[] bytes ->
      Path file = directory.resolve('invalid.json')
      Files.write(file, bytes)
      [
          [file.toString(), { JsonReader.read(file) }],
          [file.toString(), { JsonReader.read(file.toFile()) }],
          [file.toUri().toURL().toExternalForm(), { JsonReader.read(file.toUri().toURL()) }],
          ['InputStream', { JsonReader.read(new ByteArrayInputStream(bytes)) }],
          [file.toString(), { new JsonFormatProvider().read(file.toFile(), [:]) }]
      ].each { List testCase ->
        IllegalArgumentException error = assertThrows(IllegalArgumentException) { testCase[1].call() }
        assertTrue(error.message.startsWith('Cannot decode JSON from '))
        assertTrue(error.message.contains(testCase[0]))
        assertTrue(error.message.contains('UTF-8'))
        assertTrue(hasCodingCause(error))
      }
    }
    ['windows-1252': [0x81], 'UTF-16LE': [0x5B, 0x00, 0x01]].each { name, bytes ->
      assertThrows(IllegalArgumentException) {
        JsonReader.read(new ByteArrayInputStream(bytes as byte[]), Charset.forName(name))
      }
    }
    assertEquals('é', JsonReader.read(new ByteArrayInputStream('[{"a":"é"}]'.getBytes('windows-1252')),
        Charset.forName('windows-1252'))[0, 'a'])
    assertEquals('\uFFFD', JsonReader.read(new ByteArrayInputStream('[{"a":"\uFFFD"}]'.getBytes('UTF-8')))[0, 'a'])
  }

  @Test
  void sanitizesUrlSourceAndClosesFailingReaders() {
    byte[] bytes = concat('[{"a":"'.getBytes('UTF-8'), [0xFF] as byte[])
    URL url = new URL(null, 'https://user:secret@example.test/data.json?token=secret#hidden', new URLStreamHandler() {
      @Override
      protected URLConnection openConnection(URL source) {
        new URLConnection(source) {
          @Override
          void connect() { }
          InputStream getInputStream() { new ByteArrayInputStream(bytes) }
        }
      }
    })
    IllegalArgumentException failure = assertThrows(IllegalArgumentException) { JsonReader.read(url) }
    assertEquals('Cannot decode JSON from https://example.test/data.json using charset UTF-8', failure.message)
    ['[{"a":"', '[{"a":1}]' + (' ' * 20000)].each { String prefix ->
      boolean closed = false
      InputStream input = new ByteArrayInputStream(concat(prefix.getBytes('UTF-8'), [0xFF] as byte[])) {
        void close() { closed = true; super.close() }
      }
      Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT))
      IllegalArgumentException error = assertThrows(IllegalArgumentException) { JsonReader.read(reader) }
      assertEquals('Cannot decode JSON from Reader using charset unknown (caller-supplied Reader)', error.message)
      assertTrue(hasCodingCause(error))
      assertTrue(closed)
    }
  }

  private static byte[] concat(byte[]... parts) {
    ByteArrayOutputStream output = new ByteArrayOutputStream()
    parts.each { output.write(it) }
    output.toByteArray()
  }

  private static boolean hasCodingCause(Throwable failure) {
    Throwable current = failure
    while (current != null) {
      if (current instanceof CharacterCodingException) {
        return true
      }
      current = current.cause
    }
    false
  }
}
