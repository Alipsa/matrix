package se.alipsa.matrix.xchart.abstractions

import se.alipsa.matrix.core.Column

import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * Converts the x values of a category chart series to types XChart accepts on a category axis
 * ({@code Number}, {@code Date} and {@code String}) and determines the date pattern they need.
 */
final class CategoryAxisValues {

  /** The precision needed to label a temporal value. */
  static enum Precision { DATE, TIME, DATE_TIME }

  /** The converted values and the precision needs of the temporal ones (empty if there are none). */
  static final class Converted {
    final List<Object> values = []
    final Set<Precision> precisions = [] as Set<Precision>
  }

  private CategoryAxisValues() { }

  /**
   * Convert the x values of one series. {@code java.time} dates and times become {@link Date};
   * zoned and offset values keep their own clock time. Other non-numeric, non-date values become strings.
   *
   * @param column the x value column
   * @param timeZone the time zone used to format the axis labels
   * @return the converted values
   * @throws IllegalArgumentException if a value is null
   */
  static Converted convert(Column column, TimeZone timeZone) {
    Converted result = new Converted()
    column.eachWithIndex { Object value, int row ->
      if (value == null) {
        throw new IllegalArgumentException("Category x value in column '${column.name}' is null at row $row")
      }
      Object converted = toAxisValue(value, timeZone)
      result.values << converted
      if (converted instanceof Date) {
        result.precisions << precisionOf(value, converted as Date, timeZone)
      }
    }
    result
  }

  /**
   * The date pattern able to label all the given precision needs.
   *
   * @param precisions the precision needs of all series in the chart, not empty
   * @return a {@link SimpleDateFormat} pattern
   */
  static String datePattern(Set<Precision> precisions) {
    if (precisions.every { Precision p -> p == Precision.DATE }) {
      return 'yyyy-MM-dd'
    }
    if (precisions.every { Precision p -> p == Precision.TIME }) {
      return 'HH:mm:ss'
    }
    'yyyy-MM-dd HH:mm:ss'
  }

  private static Object toAxisValue(Object value, TimeZone timeZone) {
    if (value instanceof Number || value instanceof Date) {
      return value
    }
    if (value instanceof Instant) {
      return Date.from(value)
    }
    LocalDateTime local = toLocalDateTime(value)
    local == null ? value.toString() : Date.from(local.atZone(timeZone.toZoneId()).toInstant())
  }

  private static LocalDateTime toLocalDateTime(Object value) {
    switch (value) {
      case LocalDate -> (value as LocalDate).atStartOfDay()
      case LocalDateTime -> value as LocalDateTime
      case LocalTime -> (value as LocalTime).atDate(LocalDate.EPOCH)
      case ZonedDateTime -> (value as ZonedDateTime).toLocalDateTime()
      case OffsetDateTime -> (value as OffsetDateTime).toLocalDateTime()
      default -> null
    }
  }

  private static Precision precisionOf(Object original, Date converted, TimeZone timeZone) {
    if (original instanceof LocalDate || original instanceof java.sql.Date) {
      return Precision.DATE
    }
    if (original instanceof LocalTime || original instanceof java.sql.Time) {
      return Precision.TIME
    }
    if (original.getClass() == Date && isMidnight(converted, timeZone)) {
      return Precision.DATE
    }
    Precision.DATE_TIME
  }

  private static boolean isMidnight(Date date, TimeZone timeZone) {
    ZonedDateTime time = date.toInstant().atZone(timeZone.toZoneId())
    time.truncatedTo(ChronoUnit.DAYS) == time
  }
}
