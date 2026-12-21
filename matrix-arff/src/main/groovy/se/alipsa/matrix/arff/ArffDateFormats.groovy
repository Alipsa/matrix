package se.alipsa.matrix.arff

import groovy.transform.PackageScope

import java.text.ParseException
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Creates DATE formatters for ARFF parsing and writing.
 */
class ArffDateFormats {

  /** The ARFF default DATE pattern, used when an attribute declares no format. */
  static final String DEFAULT_PATTERN = "yyyy-MM-dd'T'HH:mm:ss"

  static final TimeZone ARFF_TIME_ZONE = TimeZone.getTimeZone('UTC')

  /** Create a non-lenient ARFF date formatter in the default mode ({@link ArffDateMode#UTC}). */
  static SimpleDateFormat create(String pattern) {
    create(pattern, ArffDateMode.UTC)
  }

  /**
   * Create a non-lenient ARFF date formatter.
   *
   * @param pattern a {@link SimpleDateFormat} pattern
   * @param mode {@link ArffDateMode#UTC} for a proleptic Gregorian calendar, {@code Locale.ROOT}, and UTC, {@link ArffDateMode#WEKA} for the JVM's
   *        default locale and time zone (what {@code weka.core.DateAttributeInfo} does)
   */
  static SimpleDateFormat create(String pattern, ArffDateMode mode) {
    // Weka calls new SimpleDateFormat(pattern), i.e. the JVM's FORMAT-category default locale
    SimpleDateFormat dateFormat = mode == ArffDateMode.WEKA
        ? new SimpleDateFormat(pattern, Locale.getDefault(Locale.Category.FORMAT))
        : new SimpleDateFormat(pattern, Locale.ROOT)
    if (mode != ArffDateMode.WEKA) {
      Calendar calendar = new GregorianCalendar(ARFF_TIME_ZONE, Locale.ROOT)
      calendar.gregorianChange = new Date(Long.MIN_VALUE)
      dateFormat.calendar = calendar
    }
    dateFormat.lenient = false
    dateFormat
  }

  /**
   * Parse a DATE value. In {@link ArffDateMode#UTC} the whole value must be consumed; in {@link ArffDateMode#WEKA}
   * text after the date is ignored, as {@code SimpleDateFormat.parse(String)} (and therefore Weka) does.
   *
   * @throws ParseException when the value does not match the formatter's pattern
   */
  static Date parse(SimpleDateFormat format, String value, ArffDateMode mode) throws ParseException {
    ParsePosition position = new ParsePosition(0)
    Date parsed = format.parse(value, position)
    if (parsed == null || (mode != ArffDateMode.WEKA && position.index != value.length())) {
      int errorIndex = position.errorIndex >= 0 ? position.errorIndex : position.index
      throw new ParseException("Unparseable date: \"$value\"", errorIndex)
    }
    parsed
  }

  /** Whether the entire string matches this column's date formatter, in every date mode. */
  @PackageScope
  static boolean parsesCompletely(SimpleDateFormat format, String value) {
    ParsePosition position = new ParsePosition(0)
    format.parse(value, position) != null && position.index == value.length()
  }

  /** Whether a SimpleDateFormat pattern contains a non-literal era field. */
  @PackageScope
  static boolean hasEraField(String pattern) {
    boolean quoted = false
    for (int i = 0; i < pattern.length(); i++) {
      char character = pattern.charAt(i)
      if (character == ('\'' as char)) {
        if (i + 1 < pattern.length() && pattern.charAt(i + 1) == ('\'' as char)) {
          i++
        } else {
          quoted = !quoted
        }
      } else if (!quoted && character == ('G' as char)) {
        return true
      }
    }
    false
  }

  /** Converts supported temporal values using the same zone and range checks for validation and printing. */
  @PackageScope
  static Date toDate(Object value, ArffDateMode mode) {
    if (value instanceof Date) {
      return toDate(value)
    }
    if (value instanceof LocalDate) {
      return toDate(value, mode)
    }
    if (value instanceof LocalDateTime) {
      return toDate(value, mode)
    }
    if (value instanceof Instant) {
      return toDate(value)
    }
    throw new IllegalArgumentException("Unsupported DATE value type: ${value?.class?.name}")
  }

  @PackageScope
  static Date toDate(Date value) {
    value
  }

  @PackageScope
  static Date toDate(LocalDate value, ArffDateMode mode) {
    Date.from(value.atStartOfDay(zone(mode)).toInstant())
  }

  @PackageScope
  static Date toDate(LocalDateTime value, ArffDateMode mode) {
    Date.from(value.atZone(zone(mode)).toInstant())
  }

  @PackageScope
  static Date toDate(Instant value) {
    Date.from(value)
  }

  /** The zone in which a {@code LocalDate}/{@code LocalDateTime} is placed on the time line before formatting. */
  static ZoneId zone(ArffDateMode mode) {
    mode == ArffDateMode.WEKA ? ZoneId.systemDefault() : ZoneOffset.UTC
  }

  private ArffDateFormats() {
    // Utility class
  }

}
