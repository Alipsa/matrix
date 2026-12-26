package se.alipsa.matrix.csv

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

@CompileStatic
class CsvOutputInternalTest {

  @TempDir
  Path tempDir

  @Test
  void ownedWritersPropagateFlushAndCloseFailures() {
    IOException failure = new IOException('flush failure')
    CsvFailureWriter writer = new CsvFailureWriter(flushFailure: failure)
    IOException observed = assertThrows(IOException) {
      CsvWriter.writeOwned(writer) { Writer output -> output.write('data') }
    }
    assertSame(failure, observed)
    assertTrue(writer.closed)

    IOException closeFailure = new IOException('close failure')
    writer = new CsvFailureWriter(closeFailure: closeFailure)
    CsvFailureWriter closeWriter = writer
    assertSame(closeFailure, assertThrows(IOException) {
      CsvWriter.writeOwned(closeWriter) { Writer output -> output.write('data') }
    })
    assertTrue(writer.closed)
  }

  @Test
  void ownedWritersSuppressCloseFailuresAfterWriteOrFlushFailures() {
    [true, false].each { boolean failWrite ->
      IOException primary = new IOException('primary')
      IOException secondary = new IOException('close')
      CsvFailureWriter writer = new CsvFailureWriter(closeFailure: secondary)
      if (failWrite) {
        writer.writeFailure = primary
      } else {
        writer.flushFailure = primary
      }
      IOException observed = assertThrows(IOException) {
        CsvWriter.writeOwned(writer) { Writer output -> output.write('data') }
      }
      assertSame(primary, observed)
      assertEquals(1, observed.suppressed.length)
      assertSame(secondary, observed.suppressed[0])
      assertTrue(writer.closed)
    }
  }

  @Test
  void encoderReplacesUnmatchedSurrogateWhenOwnedWriterCloses() {
    File file = tempDir.resolve('trailing-surrogate.csv').toFile()
    String surrogate = new String([0xD800 as char] as char[])
    CsvWriter.writeOwned(CsvWriter.openFileWriter(file, StandardCharsets.UTF_8)) { Writer output ->
      output.write(surrogate)
      output.flush()
      assertEquals(0L, file.length(), 'Encoder must retain the unmatched surrogate until close')
    }
    assertArrayEquals(surrogate.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()))
  }
}
