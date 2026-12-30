package se.alipsa.matrix.parquet

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix

import java.time.LocalDate

/** Parquet DATE stores a signed INT32 epoch day; out-of-range dates are rejected, never wrapped. */
class ParquetDateOverflowTest {
  @TempDir File directory

  @Test
  void exactEpochDayBoundariesRoundTripAndOneDayOutsideIsRejected() {
    def inRange = Matrix.builder().types([LocalDate]).columns(d: [LocalDate.ofEpochDay(Integer.MIN_VALUE),
        LocalDate.ofEpochDay(Integer.MAX_VALUE), LocalDate.ofEpochDay(0), LocalDate.ofEpochDay(-1),
        LocalDate.ofEpochDay(Integer.MIN_VALUE + 1L), LocalDate.ofEpochDay(Integer.MAX_VALUE - 1L)]).build()
    byte[] bytes = MatrixParquetWriter.writeBytes(inRange)
    def read = MatrixParquetReader.read(bytes)
    assertEquals(inRange.column('d'), read.column('d'))
    assertEquals('-5877641-06-23', String.valueOf(read.d[0]))
    assertEquals('+5881580-07-11', String.valueOf(read.d[1]))
    assertEquals(LocalDate.of(5881580, 7, 11), read.d[1])

    [LocalDate.ofEpochDay(Integer.MIN_VALUE - 1L), LocalDate.ofEpochDay(Integer.MAX_VALUE + 1L)].each { value ->
      def failure = assertThrows(IllegalArgumentException) {
        MatrixParquetWriter.writeBytes(Matrix.builder().types([LocalDate]).columns(d: [value]).build())
      }
      assertTrue(failure.message.contains('DATE'), failure.message)
      assertTrue(failure.message.contains('d') && failure.message.contains('row 0'), failure.message)
    }
  }

  @Test
  void javaSqlDateValuesFollowTheSameEpochDayRange() {
    def inRange = Matrix.builder().types([java.sql.Date]).columns(
        d: [java.sql.Date.valueOf('2024-01-01'), null, java.sql.Date.valueOf('1969-12-31')]).build()
    def read = MatrixParquetReader.read(MatrixParquetWriter.writeBytes(inRange))
    assertEquals(LocalDate.of(2024, 1, 1), read.d[0].toLocalDate())
    assertNull(read.d[1])
    assertEquals(LocalDate.of(1969, 12, 31), read.d[2].toLocalDate())

    def overflow = new java.sql.Date(2147483648L * 86_400_000L * 2)
    def failure = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(Matrix.builder().types([java.sql.Date]).columns(d: [overflow]).build())
    }
    assertTrue(failure.message.contains('DATE'), failure.message)
    assertTrue(failure.message.contains('row 0'), failure.message)
  }

  @Test
  void nestedDateLeavesAreValidatedWithTheirLogicalPaths() {
    LocalDate tooLarge = LocalDate.ofEpochDay(Integer.MAX_VALUE + 1L)
    LocalDate tooSmall = LocalDate.ofEpochDay(Integer.MIN_VALUE - 1L)
    [[Matrix.builder().types(List).columns(l: [[[tooLarge]]]).build(), 'l.element.element'],
     [Matrix.builder().types(Map).columns(m: [[k: tooSmall]]).build(), 'm.value'],
     [Matrix.builder().types(List).columns(s: [[[d: tooLarge]]]).build(), 's.element.d'],
     [Matrix.builder().types(Map).columns(m: [[k: [tooSmall]]]).build(), 'm.value.element']].each { matrix, path ->
      def failure = assertThrows(IllegalArgumentException) { MatrixParquetWriter.writeBytes(matrix) }
      assertTrue(failure.message.contains('DATE'), failure.message)
      assertTrue(failure.message.contains(path), failure.message)
    }
    // In-range nested dates round-trip through LIST, MAP and STRUCT leaves.
    def ok = Matrix.builder().columns(l: [[[LocalDate.ofEpochDay(Integer.MIN_VALUE)]]],
        m: [[k: LocalDate.ofEpochDay(Integer.MAX_VALUE)]],
        s: [[[d: LocalDate.ofEpochDay(0)]]]).types(List, Map, List).build()
    def read = MatrixParquetReader.read(MatrixParquetWriter.writeBytes(ok))
    assertEquals([[[LocalDate.ofEpochDay(Integer.MIN_VALUE)]]], read.column('l'))
    assertEquals([[k: LocalDate.ofEpochDay(Integer.MAX_VALUE)]], read.column('m'))
    assertEquals([[[d: LocalDate.ofEpochDay(0)]]], read.column('s'))
  }

  @Test
  void fileWritesFailBeforeCreatingOrReplacingOutput() {
    File file = new File(directory, 'dates.parquet')
    MatrixParquetWriter.write(Matrix.builder().types([LocalDate]).columns(d: [LocalDate.of(2024, 1, 1)]).build(), file)
    byte[] original = file.bytes
    def failure = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.write(Matrix.builder().types([LocalDate]).columns(d: [LocalDate.ofEpochDay(Integer.MAX_VALUE + 1L)]).build(), file)
    }
    assertTrue(failure.message.contains('DATE'), failure.message)
    assertArrayEquals(original, file.bytes)
    assertEquals(['dates.parquet'], directory.list().toList())

    // Validation precedes output creation: a missing parent directory surfaces the validation
    // IllegalArgumentException, not the NoSuchFileException an output-first failure would throw.
    File missing = new File(new File(directory, 'no-such-dir'), 'dates.parquet')
    def ordering = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.write(Matrix.builder().types([LocalDate]).columns(d: [LocalDate.ofEpochDay(Integer.MAX_VALUE + 1L)]).build(), missing)
    }
    assertTrue(ordering.message.contains('DATE'), ordering.message)
    assertFalse(missing.parentFile.exists())
  }
}
