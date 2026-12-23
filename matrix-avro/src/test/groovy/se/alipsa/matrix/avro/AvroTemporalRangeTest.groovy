package se.alipsa.matrix.avro

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.avro.exceptions.AvroSchemaException
import se.alipsa.matrix.core.Matrix

import java.time.*

class AvroTemporalRangeTest {

  @Test
  void datesRoundTripAtBothStorageLimits() {
    [Integer.MIN_VALUE, -1, 0, Integer.MAX_VALUE].each { int days ->
      LocalDate date = LocalDate.ofEpochDay(days)
      assertEquals(date, roundTrip(date, LocalDate))
    }
  }

  @Test
  void datesOutsideStorageLimitsFailWithContext() {
    [LocalDate.MIN, LocalDate.MAX, LocalDate.ofEpochDay(Integer.MIN_VALUE - 1L),
     LocalDate.ofEpochDay(Integer.MAX_VALUE + 1L)].each { LocalDate date ->
      assertOverflow(date, LocalDate)
      Matrix nested = Matrix.builder('Dates').columns(value: [[date]]).types(List).build()
      assertContext(assertThrows(AvroSchemaException) { MatrixAvroWriter.writeBytes(nested) })
    }
    // java.sql.Date can represent dates beyond Avro's day range using epoch millis.
    assertOverflow(new java.sql.Date((Integer.MAX_VALUE + 1L) * 86400000L), java.sql.Date)
  }

  @Test
  void microsRoundTripAtBothStorageLimitsAndBeforeEpoch() {
    [Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE].each { long units ->
      LocalDateTime value = fromUnits(units, 1000000L)
      assertEquals(units, MatrixAvroWriter.checkedLocalTimestamp(value, 1000000L, 'value'))
      assertEquals(value, roundTrip(value, LocalDateTime))
    }
    LocalDateTime submicro = LocalDateTime.ofEpochSecond(-1, 999999999, ZoneOffset.UTC)
    assertEquals(fromUnits(-1L, 1000000L), roundTrip(submicro, LocalDateTime))
  }

  @Test
  void millisHelperHandlesBothLimitsWithoutAddingAPublicDeclaration() {
    [Long.MIN_VALUE, -1L, 0L, Long.MAX_VALUE].each { long units ->
      assertEquals(units, MatrixAvroWriter.checkedLocalTimestamp(fromUnits(units, 1000L), 1000L, 'value'))
    }
    LocalDateTime future = LocalDateTime.of(300000, 1, 1, 0, 0)
    assertEquals(future.toInstant(ZoneOffset.UTC).toEpochMilli(),
        MatrixAvroWriter.checkedLocalTimestamp(future, 1000L, 'value'))
    assertOverflow(future, LocalDateTime)
    assertEquals(Instant.parse('2024-01-02T03:04:05Z'), roundTrip(
        LocalDateTime.of(2024, 1, 2, 3, 4, 5), LocalDateTime,
        new AvroWriteOptions().columnSchema('value', AvroSchemaDecl.scalar(AvroScalarTypeDecl.TIMESTAMP_MILLIS))))
  }

  @Test
  void timestampsImmediatelyOutsideBothLimitsFail() {
    [1000L, 1000000L].each { long units ->
      long nanos = 1000000000L.intdiv(units)
      [fromUnits(Long.MIN_VALUE, units).minusNanos(nanos),
       fromUnits(Long.MAX_VALUE, units).plusNanos(nanos)].each { LocalDateTime value ->
        def failure = assertThrows(AvroSchemaException) { MatrixAvroWriter.checkedLocalTimestamp(value, units, 'value') }
        assertInstanceOf(ArithmeticException, failure.cause)
        if (units == 1000000L) {
          assertOverflow(value, LocalDateTime)
          Matrix nested = Matrix.builder('Dates').columns(value: [[value]]).types(List).build()
          assertContext(assertThrows(AvroSchemaException) { MatrixAvroWriter.writeBytes(nested) })
        }
      }
    }
  }

  @Test
  void timestampMillisOverflowRetainsContext() {
    [Instant.MIN, Instant.MAX, LocalDateTime.MIN, LocalDateTime.MAX].each { value ->
      Matrix matrix = Matrix.builder('Dates').columns(value: [null, value]).types(value.class).build()
      def options = new AvroWriteOptions().columnSchema('value', AvroSchemaDecl.scalar(AvroScalarTypeDecl.TIMESTAMP_MILLIS))
      def failure = assertThrows(AvroSchemaException) { MatrixAvroWriter.writeBytes(matrix, options) }
      assertEquals(1, failure.rowNumber)
      assertEquals('value', failure.columnName)
      assertTrue(failure.message.contains('outside the Avro storage range'))
      assertInstanceOf(ArithmeticException, failure.cause)
    }
  }

  private static LocalDateTime fromUnits(long value, long units) {
    LocalDateTime.ofEpochSecond(Math.floorDiv(value, units),
        (int) (Math.floorMod(value, units) * 1000000000L.intdiv(units)), ZoneOffset.UTC)
  }

  private static Object roundTrip(Object value, Class type, AvroWriteOptions options = AvroWriteOptions.defaults()) {
    Matrix matrix = Matrix.builder('Dates').columns(value: [value]).types(type).build()
    MatrixAvroReader.read(MatrixAvroWriter.writeBytes(matrix, options))[0, 'value']
  }

  private static void assertOverflow(Object value, Class type) {
    Matrix matrix = Matrix.builder('Dates').columns(value: [null, value]).types(type).build()
    def failure = assertThrows(AvroSchemaException) { MatrixAvroWriter.writeBytes(matrix) }
    assertEquals(1, failure.rowNumber)
    assertEquals('value', failure.columnName)
    assertInstanceOf(ArithmeticException, failure.cause)
  }

  private static void assertContext(AvroSchemaException failure) {
    assertEquals('value', failure.columnName)
    assertEquals(0, failure.rowNumber)
    assertInstanceOf(ArithmeticException, failure.cause)
  }
}
