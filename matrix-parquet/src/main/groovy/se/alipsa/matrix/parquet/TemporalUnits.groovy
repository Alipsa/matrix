package se.alipsa.matrix.parquet

import groovy.transform.PackageScope

import org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit

import java.time.Instant
import java.time.LocalDate

/** Overflow-safe epoch conversion shared by writers and exact predicate conversion. */
@PackageScope
final class TemporalUnits {
  private TemporalUnits() {}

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
