package se.alipsa.matrix.parquet

import groovy.transform.PackageScope

import org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit

import java.time.Instant
import java.time.LocalDate

/** Overflow-safe epoch conversion shared by writers and exact predicate conversion. */
@PackageScope
final class TemporalUnits {

  /** Inclusive bounds of the signed INT32 epoch-day range Parquet DATE stores. */
  private static final String DATE_EPOCH_DAY_RANGE =
      LocalDate.ofEpochDay(Integer.MIN_VALUE).toString() + '..' + LocalDate.ofEpochDay(Integer.MAX_VALUE).toString()

  private TemporalUnits() {}

  /**
   * Builds the DATE epoch-day overflow diagnostic shared by schema-time validation
   * ({@link ColumnTypePolicy}) and value writing ({@link ParquetValueWriter}), so every rejected
   * DATE reports the same column or nested path, position label, offending value and supported
   * range.
   *
   * @param name the column name or nested logical path
   * @param position the label of the validated position ('row', 'element', 'key' or 'value')
   * @param row the zero-based position of the offending entry in the validated list
   * @param date the offending {@link LocalDate} or {@link java.sql.Date} value; a
   *        {@link java.sql.Date} is displayed through its {@code toLocalDate()} value, the exact
   *        value {@link #epochDays(java.sql.Date)} validates, because {@code java.sql.Date}'s own
   *        {@code toString()} drops leading year digits beyond four
   * @param cause the {@link ArithmeticException} raised by the exact epoch-day conversion
   * @return the exception to throw
   */
  static IllegalArgumentException dateOverflow(String name, String position, int row, Object date,
      ArithmeticException cause) {
    Object display = date instanceof java.sql.Date ? ((java.sql.Date) date).toLocalDate() : date
    new IllegalArgumentException(
        "Column '$name', $position $row: DATE value '$display' overflows the supported " +
        "INT32 epoch-day range ($DATE_EPOCH_DAY_RANGE)", cause)
  }

  static long nanosPerUnit(TimeUnit unit) {
    unit == TimeUnit.MILLIS ? 1_000_000L : unit == TimeUnit.MICROS ? 1000L : 1L
  }

  /**
   * Exact epoch day of a {@link LocalDate} narrowed to the signed INT32 range Parquet DATE
   * stores.
   *
   * @param date the date to convert
   * @return the epoch day as an int
   * @throws ArithmeticException if the epoch day is outside the signed INT32 range
   */
  static int epochDays(LocalDate date) {
    Math.toIntExact(date.toEpochDay())
  }

  /**
   * Exact epoch day of a {@link java.sql.Date} narrowed to the signed INT32 range Parquet DATE
   * stores.
   *
   * @param date the date to convert
   * @return the epoch day as an int
   * @throws ArithmeticException if the epoch day is outside the signed INT32 range
   */
  static int epochDays(java.sql.Date date) {
    Math.toIntExact(date.toLocalDate().toEpochDay())
  }

  static long epochUnits(Instant instant, TimeUnit unit) {
    long divisor = nanosPerUnit(unit)
    long units = 1_000_000_000L.intdiv(divisor)
    // Sub-microsecond digits are intentionally truncated under MICROS; see req/v0.8.0-fixes.md decision D.
    long fraction = instant.nano.intdiv(divisor)
    instant.epochSecond < 0 ?
        Math.addExact(Math.multiplyExact(instant.epochSecond + 1L, units), fraction - units) :
        Math.addExact(Math.multiplyExact(instant.epochSecond, units), fraction)
  }
}
