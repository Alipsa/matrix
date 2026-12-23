package se.alipsa.matrix.avro

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.avro.exceptions.AvroSchemaException
import se.alipsa.matrix.core.Matrix

import java.util.function.Function

class AvroStreamCleanupTest {

  @TempDir
  File directory

  @Test
  void publicStreamOverloadsForwardBulkWritesAndKeepStreamsOpen() {
    Matrix matrix = Matrix.builder('Strings').columns(value: ['x' * 100000]).types(String).build()
    [null, AvroWriteOptions.defaults(), new AvroWriteOptions().compression(AvroWriteOptions.Compression.DEFLATE)].each { options ->
      def output = new TrackingStream()
      if (options == null) {
        MatrixAvroWriter.write(matrix, output)
      } else {
        MatrixAvroWriter.write(matrix, output, options)
      }
      assertTrue(output.bulk > 0)
      assertEquals(0, output.single)
      assertTrue(output.flushes > 0)
      assertFalse(output.closed)
      assertEquals(matrix[0, 'value'], MatrixAvroReader.read(output.bytes.toByteArray())[0, 'value'])
      output.write(1)
      assertEquals(1, output.single)
    }
  }

  @Test
  void callerStreamFailuresPreservePrimaryErrorAndOwnership() {
    [false, true].each { boolean configured ->
      def output = new TrackingStream(failWrite: true, failFlush: true, failFlushAfter: 0)
      def failure = assertThrows(IOException) { writeCaller(matrix(), output, configured) }
      assertSame(output.writeError, failure)
      assertTrue(failure.suppressed.contains(output.flushError))
      assertFalse(output.closed)
      def flushOnly = new TrackingStream(failFlush: true)
      assertSame(flushOnly.flushError, assertThrows(IOException) { writeCaller(matrix(), flushOnly, configured) })
      assertFalse(flushOnly.closed)
      def writeOnly = new TrackingStream(failWrite: true)
      assertSame(writeOnly.writeError, assertThrows(IOException) { writeCaller(matrix(), writeOnly, configured) })
      assertFalse(writeOnly.closed)
    }
  }

  @Test
  void contextualRowFailureSurvivesCleanupFailure() {
    Matrix input = Matrix.builder('Ids').columns(value: ['invalid']).types(String).build()
    def output = new TrackingStream(failFlush: true)
    def failure = assertThrows(AvroSchemaException) {
      MatrixAvroWriter.write(input, output, new AvroWriteOptions().columnSchema('value', AvroSchemaDecl.type(UUID)))
    }
    assertEquals(0, failure.rowNumber)
    assertEquals('value', failure.columnName)
    assertTrue(failure.suppressed.contains(output.flushError))
    assertFalse(output.closed)
  }

  @Test
  void ownedStreamsCloseAfterFlushCreationAndCloseFailures() {
    [false, true].each { boolean path ->
      [AvroWriteOptions.defaults(), new AvroWriteOptions().compression(AvroWriteOptions.Compression.DEFLATE)].each { options ->
        [[failFlush: true], [failWrite: true], [failFlush: true, failClose: true], [failClose: true]].each { Map flags ->
          File file = new File(directory, 'owned.avro')
          def output = new TrackingStream(flags)
          Function<File, OutputStream> opener = { File temporary ->
            output.owned = new FileOutputStream(temporary)
            output
          }
          def failure = assertThrows(IOException) {
            if (path) {
              MatrixAvroWriter.write(matrix(), file.toPath(), options, opener)
            } else {
              MatrixAvroWriter.write(matrix(), file, options, opener)
            }
          }
          assertTrue(output.closed)
          if (output.failFlush) {
            assertSame(output.flushError, failure)
            if (output.failClose) {
              assertTrue(failure.suppressed.contains(output.closeError))
            }
          } else {
            assertSame(output.failWrite ? output.writeError : output.closeError, failure)
          }
          assertFalse(file.exists())
          assertEquals(0, directory.list().length)
        }
      }
    }
  }

  @Test
  void failedWritesPreserveDestinationAndRemoveTemporaryFiles() {
    [false, true].each { boolean path ->
      File file = new File(directory, 'saved.avro')
      MatrixAvroWriter.write(matrix(), file)
      byte[] original = file.bytes
      Matrix invalid = Matrix.builder('Ids').columns(value: [UUID.randomUUID().toString(), 'invalid']).types(String).build()
      def options = new AvroWriteOptions().columnSchema('value', AvroSchemaDecl.type(UUID))
      [true, false].each { boolean existing ->
        if (!existing) assertTrue(file.delete())
        assertThrows(AvroSchemaException) {
          if (path) MatrixAvroWriter.write(invalid, file.toPath(), options)
          else MatrixAvroWriter.write(invalid, file, options)
        }
        if (existing) {
          assertArrayEquals(original, file.bytes)
          assertEquals('payload', MatrixAvroReader.read(file)[0, 'value'])
        } else {
          assertFalse(file.exists())
        }
        assertEquals(existing ? ['saved.avro'] : [], directory.list().toList())
      }
      MatrixAvroWriter.write(matrix(), file.toPath())
      assertEquals('payload', MatrixAvroReader.read(file)[0, 'value'])
      assertTrue(file.delete())
    }
  }

  private static Matrix matrix() {
    Matrix.builder('Strings').columns(value: ['payload']).types(String).build()
  }

  private static void writeCaller(Matrix input, OutputStream output, boolean configured) {
    if (configured) {
      MatrixAvroWriter.write(input, output, AvroWriteOptions.defaults())
    } else {
      MatrixAvroWriter.write(input, output)
    }
  }

  private static class TrackingStream extends OutputStream {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream()
    final IOException writeError = new IOException('write failure')
    final IOException flushError = new IOException('flush failure')
    final IOException closeError = new IOException('close failure')
    OutputStream owned
    boolean failWrite
    boolean failFlush
    int failFlushAfter = 1
    boolean failClose
    boolean closed
    int single
    int bulk
    int flushes

    @Override
    void write(int value) {
      single++
      if (failWrite) {
        throw writeError
      }
      bytes.write(value)
      owned?.write(value)
    }

    @Override
    void write(byte[] value, int offset, int length) {
      bulk++
      if (failWrite) {
        throw writeError
      }
      bytes.write(value, offset, length)
      owned?.write(value, offset, length)
    }

    @Override
    void flush() {
      flushes++
      if (failFlush && flushes > failFlushAfter) {
        throw flushError
      }
      owned?.flush()
    }

    @Override
    void close() {
      closed = true
      owned?.close()
      if (failClose) {
        throw closeError
      }
    }
  }
}
