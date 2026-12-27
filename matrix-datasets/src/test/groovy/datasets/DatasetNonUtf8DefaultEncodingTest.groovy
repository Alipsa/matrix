package datasets

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.datasets.Dataset

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class DatasetNonUtf8DefaultEncodingTest {

  @TempDir
  Path tempDir

  @Test
  void urlFileReadsUseUtf8AndRespectExplicitOverrides() {
    assertEquals(StandardCharsets.ISO_8859_1, Charset.defaultCharset())
    Path file = tempDir.resolve('names.csv')
    Files.writeString(file, 'name\nZürich\n', StandardCharsets.UTF_8)
    assertEquals('Zürich', Dataset.fromUrl(file.toUri().toString())[0, 'name'])
    Files.write(file, 'name\nZürich\n'.getBytes(StandardCharsets.ISO_8859_1))
    assertEquals('Zürich', Dataset.fromUrl(file.toUri().toString(), ',', '', StandardCharsets.ISO_8859_1)[0, 'name'])
  }
}
