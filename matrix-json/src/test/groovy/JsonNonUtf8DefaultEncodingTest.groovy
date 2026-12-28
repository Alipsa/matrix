import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonReader
import se.alipsa.matrix.json.JsonWriter

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class JsonNonUtf8DefaultEncodingTest {

  @TempDir
  Path directory

  @Test
  void usesExplicitUtf8RegardlessOfPlatformDefault() {
    assertEquals(StandardCharsets.ISO_8859_1, Charset.defaultCharset())
    Path file = directory.resolve('data.json')
    Matrix matrix = Matrix.builder().data(a: ['Grüße 東京']).build()
    JsonWriter.write(matrix).to(file)
    assertEquals('[{"a":"Grüße 東京"}]', Files.readString(file, StandardCharsets.UTF_8))
    assertEquals('Grüße 東京', JsonReader.read(file)[0, 'a'])
    assertEquals('Grüße 東京', JsonReader.read(new ByteArrayInputStream(Files.readAllBytes(file)))[0, 'a'])
    Files.write(file, '\uFEFF[{"a":"Grüße 東京"}]'.getBytes('UTF-8'))
    assertEquals('Grüße 東京', JsonReader.read(file)[0, 'a'])
    Files.write(file, '[{"a":"é"}]'.getBytes('ISO-8859-1'))
    assertEquals('é', JsonReader.read(file, StandardCharsets.ISO_8859_1)[0, 'a'])
  }
}
