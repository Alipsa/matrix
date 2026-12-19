package se.alipsa.matrix.core

import static se.alipsa.matrix.core.util.ClassUtils.primitiveWrapper

import se.alipsa.matrix.core.util.ValueComparison

import java.sql.Date
import java.sql.Time
import java.sql.Timestamp
import java.text.DecimalFormat
import java.text.NumberFormat
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.Temporal
import java.time.temporal.TemporalAccessor
import java.util.Date as UtilDate
import java.util.concurrent.ConcurrentHashMap

/**
 * Converts matrix values between common Java, Groovy, numeric, date and time types.
 */
class ValueConverter {

  private static final char C_HYPHEN = '\u002D'
  private static final String S_HYPHEN = String.valueOf(C_HYPHEN)
  private static final char C_MINUS = '\u2212'
  private static final String S_MINUS = String.valueOf(C_MINUS)

  private static final char C_PLUS = '+'
  private static final char C_E = 'E'
  private static final char C_E_LOWER = 'e'

  private static final String NULL_TEXT = 'null'
  private static final String ONE_TEXT = '1'
  private static final String TRUE_TEXT = 'true'
  private static final String FALSE_TEXT = 'false'
  private static final String INTEGER_TARGET = 'Integer'
  private static final String COMPACT_DATE_PATTERN = 'yyyyMMdd'
  private static final int ISO_DATE_LENGTH = 10
  private static final int COMPACT_DATE_LENGTH = 8
  private static final int MONTH_DIVISOR = 100

  // Threshold below which a Number is treated as yyyyMMdd date integer rather than epoch millis
  private static final long MAX_COMPACT_DATE_INT = 22991231L

  // Keep the concrete public field type for source compatibility with existing consumers.
  @SuppressWarnings('ImplementationAsType')
  static ConcurrentHashMap<String, ThreadLocal<SimpleDateFormat>> simpleDateCache = new ConcurrentHashMap<>()

  @SuppressWarnings('ImplementationAsType')
  static ConcurrentHashMap<String, DateTimeFormatter> dateTimeFormatterCache = new ConcurrentHashMap<>()

  static <E> E convert(Object o, Class<E> type,
                       String dateTimePattern = null,
                       NumberFormat numberFormat = null,
                       E valueIfNull = null,
                       Locale locale = Locale.default) {
    if (o == null) {
      return valueIfNull
    }
    if (type == o.class) {
      return (E)o
    }
    return switch (type) {
      case String -> (E) asString(o, dateTimeFormatter(dateTimePattern, locale), numberFormat)
      case LocalDate -> (E) asLocalDate(o, dateTimePattern, null, locale)
      case LocalDateTime -> (E) asLocalDateTime(o, dateTimeFormatter(dateTimePattern, locale))
      case LocalTime -> (E) asLocalTime(o)
      case YearMonth -> (E) asYearMonth(o)
      case BigDecimal -> (E) asBigDecimal(o, numberFormat)
      case Boolean, boolean -> (E) asBoolean(o)
      case Double, double -> (E) asDouble(o, numberFormat)
      case Byte, byte -> (E) asByte(o)
      case Short, short -> (E) asShort(o)
      case Integer, int -> (E) asInteger(o)
      case Long, long -> (E) asLong(o)
      case BigInteger -> (E) asBigInteger(o)
      case Float, float -> (E) asFloat(o)
      case Character, char -> (E) asCharacter(o)
      case Date -> (E) asSqlDate(o)
      case Time -> (E) asSqlTime(o)
      case Timestamp -> (E) asTimestamp(o)
      case UtilDate -> (E) asDate(o, dateTimePattern, null, locale)
      case Number -> (E) asNumber(o)
      case ZonedDateTime -> (E) asZonedDateTime(o, dateTimeFormatter(dateTimePattern, locale))
      default -> {
        try {
          yield type.cast(o)
        } catch (ClassCastException ignored) {
          yield o.asType(type)
        }
      }
    }
  }

  /**
   * Converts a numeric value only when its mathematical value is preserved.
   * Already assignable values are unchanged. Failed, narrowing, overflow, and
   * nonfinite conversions retain the original value rather than lose information.
   * @param value numeric value, or null
   * @param type target Number declaration (primitive numeric declarations also supported); null preserves value
   * @return converted Number when lossless, otherwise the original Number
   */
  static Number convertNumberLosslessly(Number value, Class<? extends Number> type) {
    if (value == null || type == null) {
      return value
    }
    Class target = primitiveWrapper(type)
    if (target.isInstance(value)) {
      return value
    }
    BigDecimal original = asBigDecimal(value)
    if (original == null) {
      return value
    }
    Object converted
    try {
      converted = convert(value, target)
    } catch (IllegalArgumentException ignored) {
      return value
    }
    if (converted instanceof Number) {
      BigDecimal decimal = asBigDecimal(converted)
      if (decimal != null && original == decimal) {
        return converted
      }
    }
    value
  }

  static BigDecimal asBigDecimal(BigDecimal num) {
    return num
  }

  static BigDecimal asBigDecimal(BigInteger num) {
    return num.toBigDecimal()
  }

  static BigDecimal asBigDecimal(String num, NumberFormat format = null) {
    if (num == null || NULL_TEXT == num || num.isBlank()) {
      return null
    }
    if (format == null) {
      def n = asDecimalNumber(num)
      if (n.isBlank()) {
        return null
      }
      try {
        new BigDecimal(n)
      } catch (NumberFormatException ignored) {
        null
      }
    } else {
      format.parse(fixNegationFormat(format, num)) as BigDecimal
    }
  }

  static BigDecimal asBigDecimal(Number num) {
    if (num == null) {
      return null
    }
    if (ValueComparison.isNonFiniteFloatingPoint(num)) {
      return null
    }
    try {
      num as BigDecimal
    } catch (NumberFormatException ignored) {
      null
    }
  }

  static BigDecimal asBigDecimal(Object num, NumberFormat format = null) {
    if (isNullOrEmpty(num)) {
      return null
    }
    if (num instanceof BigDecimal) {
      return num
    }
    if (num instanceof BigInteger) {
      return asBigDecimal(num as BigInteger)
    }
    if (num instanceof Number) {
      return asBigDecimal(num as Number)
    }
    if (num instanceof String) {
      if (format == null) {
        return asBigDecimal(num as String)
      }
      return asBigDecimal(num as String, format)
    }
    if (num instanceof LocalDate) {
      (num as LocalDate).toEpochDay() as BigDecimal
    } else if (num instanceof LocalDateTime) {
      (num as LocalDateTime).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() as BigDecimal
    } else if (num instanceof ZonedDateTime) {
      (num as ZonedDateTime).toInstant().toEpochMilli() as BigDecimal
    } else if (num instanceof OffsetDateTime) {
      (num as OffsetDateTime).toInstant().toEpochMilli() as BigDecimal
    } else if (num instanceof Instant) {
      (num as Instant).toEpochMilli() as BigDecimal
    } else if (num instanceof LocalTime) {
      (num as LocalTime).toSecondOfDay() as BigDecimal
    } else if (num instanceof UtilDate) {
      (num as UtilDate).getTime() as BigDecimal
    } else {
      try {
        asBigDecimal(String.valueOf(num), format)
      } catch (Exception ignored) {
        null
      }
    }
  }

  /**
   * Convert an object to a Boolean using strict numeric flag semantics.
   *
   * Boolean values are returned unchanged. Numeric values return {@code true} only when the value
   * is numerically equal to {@code 1}; all other numeric values return {@code false}. Strings are
   * delegated to {@link #asBoolean(String)}.
   *
   * @param obj the value to convert
   * @return {@code null} for {@code null} or empty input, otherwise the converted Boolean value
   */
  @SuppressWarnings('BooleanMethodReturnsNull')
  static Boolean asBoolean(Object obj) {
    if (isNullOrEmpty(obj)) {
      return null
    }
    if (obj instanceof Boolean) {
      return obj as Boolean
    }
    if (obj instanceof Number) {
      return 1 == (obj as Number)
    }
    return asBoolean(String.valueOf(obj))
  }

  @SuppressWarnings('BooleanMethodReturnsNull')
  static Boolean asBoolean(String val) {
    if (val == null) {
      return null
    }
    return val.toLowerCase(Locale.ROOT) in [ONE_TEXT, TRUE_TEXT, 'on', 'yes']
  }

  static Double asDouble(Double num) {
    return num
  }


  static Double asDouble(String num, NumberFormat format = null, Double valueIfNull = null) {
    // Maybe Double.NaN instead of null?
    if (num == null || NULL_TEXT == num || num.isBlank()) {
      return valueIfNull
    }

    if (format == null) {
      return Double.valueOf(num)
    }

    return format.parse(fixNegationFormat(format, num)) as Double
  }

  static Double asDouble(Number num, Double valueIfNull = null) {
    return num == null ? valueIfNull : num as Double
  }

  static Double asDouble(Object obj, NumberFormat format = null, Double valueIfNull = null) {
    if (isNullOrEmpty(obj)) {
      return valueIfNull
    }
    if (obj instanceof Number) {
      return asDouble(obj as Number)
    }
    if (obj instanceof String) {
      return asDouble(obj as String, format)
    }
    return asDouble(String.valueOf(obj), format)
  }

  static LocalDate asLocalDate(String date, LocalDate valueIfNull = null) {
    if (date == null || date.isBlank()) {
      return valueIfNull
    }
    if (date.length() > ISO_DATE_LENGTH) {
      return LocalDateTime.parse(date).toLocalDate()
    }
    return LocalDate.parse(date)
  }

  static LocalDate asLocalDate(String date, String pattern, LocalDate valueIfNull = null, Locale locale = Locale.default) {
    if (date == null || date == NULL_TEXT || '' == date) {
      return valueIfNull
    }
    try {
      if (pattern == null) {
        return asLocalDate(date, valueIfNull)
      }
      if (locale == null) {
        return LocalDate.parse(date, dateTimeFormatter(pattern))
      }
      return LocalDate.parse(date, dateTimeFormatter(pattern, locale))
    } catch (DateTimeParseException e) {
      throw new IllegalArgumentException("Failed to convert '$date' to LocalDate with pattern '$pattern' and locale '$locale'", e)
    }
  }

  static LocalDate asLocalDate(String date, DateTimeFormatter formatter) {
    if (formatter == null) {
      return asLocalDate(date)
    }
    return date == null ? null : LocalDate.parse(date, formatter)
  }

  static LocalDate asLocalDate(LocalDateTime dateTime) {
    return dateTime == null ? null : dateTime.toLocalDate()
  }

  static LocalDate asLocalDate(Object date, String pattern, LocalDate valueIfNull = null, Locale locale = Locale.default) {
    asLocalDate(date, dateTimeFormatter(pattern, locale), valueIfNull)
  }

  static LocalDate asLocalDate(Object date, DateTimeFormatter formatter = null, LocalDate valueIfNull = null) {
    if (isNullOrEmpty(date)) {
      return valueIfNull
    }
    if (date instanceof LocalDate) {
      return date
    }
    if (date instanceof Temporal) {
      return LocalDate.from(date as Temporal)
    }
    if (date instanceof UtilDate) {
      return new Date(date.getTime()).toLocalDate()
    }
    if (date instanceof Number) {
      // Number of days since 1970-01-01
      return LocalDate.ofEpochDay(date.longValue())
    }
    if ("$date".isBlank()) {
      return valueIfNull
    }
    if (formatter == null) {
      return LocalDate.parse(String.valueOf(date))
    }
    return LocalDate.parse(String.valueOf(date), formatter)
  }

  static LocalDateTime asLocalDateTime(Object o, DateTimeFormatter dateTimeFormatter = null, LocalDateTime valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof LocalDate) {
      return o.atStartOfDay()
    }
    if (o instanceof LocalDateTime) {
      return o
    }
    if (o instanceof Date) {
      return new Timestamp(o.getTime()).toLocalDateTime()
    }
    if (o instanceof Timestamp) {
      return o.toLocalDateTime()
    }
    if (o instanceof UtilDate) {
      return LocalDateTime.ofInstant(Instant.ofEpochMilli(o.getTime()), ZoneId.systemDefault())
    }
    if (o instanceof Number) {
      return Instant.ofEpochSecond(o.toLong()).atZone(ZoneId.systemDefault()).toLocalDateTime()
    }
    if ("$o".isBlank()) {
      return valueIfNull
    }
    if (dateTimeFormatter == null) {
      return LocalDateTime.parse(String.valueOf(o))
    }
    return LocalDateTime.parse(String.valueOf(o), dateTimeFormatter)
  }

  static LocalDateTime asLocalDateTime(Object o, String pattern, LocalDateTime valueIfNull = null, Locale locale = Locale.default) {
    asLocalDateTime(o, DateTimeFormatter.ofPattern(pattern).withLocale(locale), valueIfNull)
  }

  /**
   * Narrows a number to an integral value in {@code [min, max]} by truncating any fraction toward
   * zero (the same result {@code intValue()} gives for in-range input) and then checking the range.
   *
   * @param value the value to narrow
   * @param min the smallest representable value of the target type
   * @param max the largest representable value of the target type
   * @param targetName the target type name used in the error message
   * @param reported the value named in the error message; defaults to {@code value}
   * @return the integral part, or {@code null} when the value is NaN or infinite
   * @throws IllegalArgumentException if the integral part lies outside {@code [min, max]}
   */
  private static BigInteger integralInRange(Number value, long min, long max, String targetName, Object reported = null) {
    BigDecimal decimal = asBigDecimal(value)
    if (decimal == null) {
      return null
    }
    BigInteger integral = decimal.toBigInteger()
    if (integral < BigInteger.valueOf(min) || integral > BigInteger.valueOf(max)) {
      Object display = reported == null ? decimal.stripTrailingZeros().toPlainString() : reported
      throw new IllegalArgumentException("Value $display is out of range for $targetName ($min..$max)")
    }
    integral
  }

  /**
   * Coerces a value to a {@link Number} for integral narrowing: numbers pass through,
   * {@code true}/{@code false} (and the strings {@code 'true'}/{@code 'false'}) become
   * {@code 1}/{@code 0}, and everything else is parsed leniently through
   * {@link #asBigDecimal(String)} ({@code null} for unparseable text).
   *
   * @param o the value to coerce
   * @return the coerced number, or {@code null} when there is nothing to narrow
   */
  private static Number integralNumber(Object o) {
    if (o instanceof Number) {
      return o as Number
    }
    if (o instanceof Boolean) {
      return o ? 1 : 0
    }
    String strVal = String.valueOf(o).toLowerCase(Locale.ROOT)
    if (strVal == TRUE_TEXT) {
      return 1
    }
    if (strVal == FALSE_TEXT) {
      return 0
    }
    asBigDecimal(strVal)
  }

  /**
   * True when the value is null or an empty character sequence. An {@code instanceof} check is
   * used instead of {@code '' == o} because the latter costs microseconds per call against a
   * non-string value under static compilation.
   */
  private static boolean isNullOrEmpty(Object o) {
    o == null || (o instanceof CharSequence && o.length() == 0)
  }

  /**
   * Converts a value to {@link Byte}. Numbers and numeric strings are truncated toward zero;
   * {@code true}/{@code false} become {@code 1}/{@code 0}; {@code null}, an empty string, an
   * unparseable string, {@code NaN} and infinities return {@code valueIfNull}.
   *
   * @param o the value to convert
   * @param valueIfNull the value returned when there is nothing to convert
   * @return the converted byte, or {@code valueIfNull}
   * @throws IllegalArgumentException if the value lies outside the {@code Byte} range
   */
  static Byte asByte(Object o, Byte valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    Number number = integralNumber(o)
    BigInteger integral = number == null ? null : integralInRange(number, Byte.MIN_VALUE, Byte.MAX_VALUE, 'Byte')
    integral == null ? valueIfNull : integral.byteValue()
  }

  /**
   * Converts a value to {@link Short}. Numbers and numeric strings are truncated toward zero;
   * {@code true}/{@code false} become {@code 1}/{@code 0}; {@code null}, an empty string, an
   * unparseable string, {@code NaN} and infinities return {@code valueIfNull}.
   *
   * @param o the value to convert
   * @param valueIfNull the value returned when there is nothing to convert
   * @return the converted short, or {@code valueIfNull}
   * @throws IllegalArgumentException if the value lies outside the {@code Short} range
   */
  static Short asShort(Object o, Short valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    Number number = integralNumber(o)
    BigInteger integral = number == null ? null : integralInRange(number, Short.MIN_VALUE, Short.MAX_VALUE, 'Short')
    integral == null ? valueIfNull : integral.shortValue()
  }

  /**
   * Converts a single-character value to {@link Character}.
   *
   * @param o the value to convert
   * @param valueIfNull the value returned for null, blank, or non-single-character input
   * @return the converted character, or {@code valueIfNull} when conversion is not possible
   */
  static Character asCharacter(Object o, Character valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof Character) {
      return o
    }
    if (o instanceof Number) {
      BigDecimal decimal = asBigDecimal(o)
      if (decimal == null || decimal.stripTrailingZeros().scale() > 0 ||
          decimal < Character.MIN_VALUE || decimal > Character.MAX_VALUE) {
        return valueIfNull
      }
      return (Character) (char) decimal.intValue()
    }
    String value = String.valueOf(o)
    value.size() == 1 ? value.charAt(0) : valueIfNull
  }

  /**
   * Converts a value to {@link Integer}. Numbers are truncated toward zero; {@code true}/{@code false}
   * (and the strings {@code 'true'}/{@code 'false'}) become {@code 1}/{@code 0}; numeric strings are
   * parsed leniently through {@link #asBigDecimal(String, NumberFormat)}; {@code null}, an empty string,
   * an unparseable string, {@code NaN} and infinities return {@code valueIfNull}.
   *
   * @param o the value to convert
   * @param valueIfNull the value returned when there is nothing to convert
   * @return the converted integer, or {@code valueIfNull}
   * @throws IllegalArgumentException if the value lies outside the {@code Integer} range
   */
  static Integer asInteger(Object o, Integer valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    Number number = integralNumber(o)
    BigInteger integral = number == null ? null : integralInRange(number, Integer.MIN_VALUE, Integer.MAX_VALUE, INTEGER_TARGET)
    integral == null ? valueIfNull : integral.intValue()
  }

  /**
   * Converts a value to {@link Integer} by rounding half-up to the nearest integer. {@code null},
   * an empty string, {@code NaN}, infinities and unparseable text return {@code valueIfNull}.
   *
   * @param o the value to convert
   * @param valueIfNull the value returned when there is nothing to convert
   * @return the rounded integer, or {@code valueIfNull}
   * @throws IllegalArgumentException if the rounded value lies outside the {@code Integer} range
   */
  static Integer asIntegerRound(Object o, Integer valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    BigDecimal decimal
    if (o instanceof Number) {
      decimal = asBigDecimal(o as Number)
      if (decimal == null) {
        return valueIfNull
      }
    } else {
      String val = asDecimalNumber(String.valueOf(o))
      if (val.isBlank()) {
        return valueIfNull
      }
      try {
        decimal = new BigDecimal(val)
      } catch (NumberFormatException ignored) {
        return valueIfNull
      }
    }
    BigInteger integral = integralInRange(decimal.setScale(0, java.math.RoundingMode.HALF_UP),
        Integer.MIN_VALUE, Integer.MAX_VALUE, INTEGER_TARGET, o)
    integral.intValue()
  }

  static BigInteger asBigInteger(Object o, BigInteger valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof Number) {
      return o.toBigInteger()
    }
    String val = String.valueOf(o)
    if (val.isBlank()) {
      return null
    }
    return new BigInteger(val)
  }

  /**
   * Checks whether object is a Number or a CharSequence containing numbers.
   *
   * <p>Since 3.9.0, CharSequence values are parsed with {@link Locale#ROOT} (no
   * locale-specific grouping): {@code '1,234.5'} is numeric and {@code '1 234'}
   * (with a non-breaking space group separator) is not. Pass an explicit
   * NumberFormat to parse with other locale conventions. This differs from the
   * rest of this class, which defaults to {@link Locale#default}.</p>
   *
   * @param o the Object to test
   * @param numberFormatOpt an optional NumberFormat to use
   * @return true if it is numeric otherwise false
   */
  static boolean isNumeric(Object o, NumberFormat... numberFormatOpt) {
    if (o == null) {
      return false
    }
    if (o instanceof Number) {
      return true
    }
    if (o instanceof CharSequence) {
      ParsePosition pos = new ParsePosition(0)
      String str = String.valueOf(o)
      NumberFormat format = numberFormatOpt.length == 0 ? NumberFormat.getInstance(Locale.ROOT) : numberFormatOpt[0]
      format.parse(str, pos)
      //  if, after parsing the string, the parser position is at the end of the string,
      //  we can safely assume that the entire string is numeric
      return str.length() == pos.getIndex()
    }
    return false
  }

  /** strips off any non numeric char from the string. */
  static String asDecimalNumber(String txt, char decimalSeparator = '.', String valueIfNull = null) {
    if (txt == null) {
      return valueIfNull
    }
    StringBuilder result = new StringBuilder()
    for (int i = 0; i < txt.length(); i++) {
      char c = txt.charAt(i)
      if (Character.isDigit(c) || c == decimalSeparator || c == C_MINUS || c == C_HYPHEN
          || c == C_PLUS || c == C_E_LOWER || c == C_E) {
        result.append(c)
      }
    }
    result.toString()
  }

  static YearMonth asYearMonth(Object o, YearMonth valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof TemporalAccessor) {
      return YearMonth.from(o as TemporalAccessor)
    }
    if (o instanceof CharSequence) {
      return YearMonth.parse(o as CharSequence)
    }
    if (o instanceof UtilDate) {
      UtilDate date = o as UtilDate
      Calendar calendar = Calendar.getInstance()
      calendar.setTime(date)
      return YearMonth.of(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1)
    }
    if (o instanceof Calendar) {
      Calendar calendar = o as Calendar
      return YearMonth.of(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1)
    }
    if (o instanceof Number) {
      int yearMonth = ((Number)o).intValue()
      return YearMonth.of(yearMonth.intdiv(MONTH_DIVISOR), yearMonth % MONTH_DIVISOR)
    }
    throw new IllegalArgumentException("Failed to convert ${o.class}, $o to a YearMonth")
  }

  static YearMonth asYearMonth(Object o, DateTimeFormatter formatter, YearMonth valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof CharSequence) {
      return YearMonth.from(formatter.parse(o as String))
    }
    return asYearMonth(o, valueIfNull)
  }

  static String asString(Object o, DateTimeFormatter formatter = null, NumberFormat numberFormat = null, String valueIfNull = null) {
    if (o == null) {
      return valueIfNull
    }
    if (o instanceof TemporalAccessor && formatter != null) {
      return formatter.format(o)
    } else if (o instanceof Number && numberFormat != null) {
      return numberFormat.format(o)
    }
    return String.valueOf(o)
  }

  static Float asFloat(Object o, Float valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof Number) {
      return o.toFloat()
    }
    return Float.valueOf(String.valueOf(o))
  }

  /**
   * Converts a value to {@link Long}. Numbers are truncated toward zero; strings are parsed with
   * {@code new BigDecimal(text)} (a {@code NumberFormatException} for non-numeric text, as before);
   * {@code null}, an empty string, {@code NaN} and infinities return {@code valueIfNull}.
   *
   * @param o the value to convert
   * @param valueIfNull the value returned when there is nothing to convert
   * @return the converted long, or {@code valueIfNull}
   * @throws IllegalArgumentException if the value lies outside the {@code Long} range
   */
  static Long asLong(Object o, Long valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    Number number = o instanceof Number ? o : new BigDecimal(String.valueOf(o))
    BigInteger integral = integralInRange(number, Long.MIN_VALUE, Long.MAX_VALUE, 'Long')
    integral == null ? valueIfNull : integral.longValue()
  }

  static UtilDate asDate(UtilDate o, UtilDate valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    return o as UtilDate
  }

  static UtilDate asDate(Number o, UtilDate valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o < MAX_COMPACT_DATE_INT) {
      return new Date(simpleDateFormatCache(COMPACT_DATE_PATTERN).parse(String.valueOf(o.longValue())).getTime())
    }
    // assume millis since 1970-01-01
    return new Date(o.longValue())
  }

  static UtilDate asDate(LocalDate o, UtilDate valueIfNull = null) {
    if (o == null) {
      return valueIfNull
    }
    return Date.from(o.atStartOfDay(ZoneId.systemDefault()).toInstant())
  }

  static UtilDate asDate(LocalDateTime o, UtilDate valueIfNull = null) {
    if (o == null) {
      return valueIfNull
    }
    return Date.from(o.atZone(ZoneId.systemDefault()).toInstant())
  }


  static UtilDate asDate(Object o, UtilDate valueIfNull = null, Locale locale = Locale.default) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof TemporalAccessor) {
      if (o instanceof LocalDate) {
        return asDate(o as LocalDate)
      } else if (o instanceof LocalDateTime) {
        return asDate(o as LocalDateTime)
      } else if (o instanceof ZonedDateTime) {
        return Date.from(((ZonedDateTime)o).toInstant())
      } else if (o instanceof YearMonth) {
        return Date.from(((YearMonth)o).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant())
      } else if (o instanceof OffsetDateTime) {
        return Date.from(((OffsetDateTime)o).toInstant())
      } else if (o instanceof Instant) {
        return Date.from((Instant)o)
      } else if (o instanceof Year) {
        return Date.from(((Year)o).atMonth(1).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant())
      }
    }
    String s = String.valueOf(o)
    if (s.size() == ISO_DATE_LENGTH) {
      return simpleDateFormatCache('yyyy-MM-dd', locale).parse(s)
    }
    if (s.size() == COMPACT_DATE_LENGTH && isNumeric(s)) {
      return simpleDateFormatCache(COMPACT_DATE_PATTERN, locale).parse(s)
    }
    throw new IllegalArgumentException("Failed to convert $o of type ${o.class} to java.util.Date")
  }

  static UtilDate asDate(String val, String pattern, UtilDate valueIfNull = null, Locale locale = Locale.default) {
    if (val == null) {
      return valueIfNull
    }
    return simpleDateFormatCache(pattern, locale).parse(val)
  }

  static UtilDate asDate(Object val, String pattern, UtilDate valueIfNull = null, Locale locale = Locale.default) {
    if (val instanceof String && pattern != null) {
      return asDate(val as String, pattern, valueIfNull, locale)
    }
    asDate(val, valueIfNull)
  }

  static Timestamp asTimestamp(Object o, Timestamp valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof Timestamp) {
      return o
    }
    if (o instanceof Date) {
      return new Timestamp(o.getTime())
    }
    if (o instanceof UtilDate) {
      return new Timestamp(o.getTime())
    }
    if (o instanceof LocalDateTime) {
      return Timestamp.valueOf(o)
    }
    if (o instanceof ZonedDateTime) {
      return Timestamp.valueOf(o.toLocalDateTime())
    }
    if (o instanceof LocalDate) {
      return Timestamp.valueOf(o.atStartOfDay())
    }
    if (o instanceof String) {
      return Timestamp.valueOf(o)
    }
    throw new IllegalArgumentException("Failed to convert $o of type ${o.class} to java.sql.Timestamp")
  }

  static Date asSqlDate(Object o, Date valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof Date) {
      return o
    }
    if (o instanceof UtilDate) {
      return new Date(o.getTime())
    }
    if (o instanceof LocalDate) {
      return Date.valueOf(o)
    }
    if (o instanceof LocalDateTime) {
      return Date.valueOf(o.toLocalDate())
    }
    if (o instanceof String) {
      return Date.valueOf(o)
    }
    if (o instanceof Number) {
      if (o < MAX_COMPACT_DATE_INT) {
        return new Date(simpleDateFormatCache(COMPACT_DATE_PATTERN).parse(String.valueOf(o.longValue())).getTime())
      }
      // assume millis since 1970-01-01
      return new Date(o.longValue())
    }
    throw new IllegalArgumentException("Failed to convert $o of type ${o.class} to java.sql.Date")
  }

  private static SimpleDateFormat simpleDateFormatCache(String pattern, Locale locale = Locale.default) {
    if (pattern == null) {
      return null
    }
    String key = pattern + locale.toString()
    ThreadLocal<SimpleDateFormat> threadLocal = simpleDateCache.get(key)
    if (threadLocal == null) {
      ThreadLocal<SimpleDateFormat> newThreadLocal = ThreadLocal.withInitial({
        new SimpleDateFormat(pattern, locale)
      } as java.util.function.Supplier<SimpleDateFormat>)
      ThreadLocal<SimpleDateFormat> existing = simpleDateCache.putIfAbsent(key, newThreadLocal)
      threadLocal = existing == null ? newThreadLocal : existing
    }
    return threadLocal.get()
  }

  static DateTimeFormatter dateTimeFormatter(String pattern, Locale locale = Locale.default) {
    if (pattern == null) {
      return null
    }
    String key = pattern + locale.toString()
    DateTimeFormatter formatter = dateTimeFormatterCache.get(key)
    if (formatter == null) {
      DateTimeFormatter newFormatter = DateTimeFormatter.ofPattern(pattern).withLocale(locale)
      DateTimeFormatter existing = dateTimeFormatterCache.putIfAbsent(key, newFormatter)
      formatter = existing == null ? newFormatter : existing
    }
    return formatter
  }

  static Time asSqlTime(Object o, Time valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof Time) {
      return o
    }
    if (o instanceof LocalTime) {
      return Time.valueOf(o)
    }
    return Time.valueOf(String.valueOf(o))
  }

  static LocalTime asLocalTime(Object o, LocalTime valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof LocalTime) {
      return o
    }
    if (o instanceof Time) {
      return o.toLocalTime()
    }
    return LocalTime.parse(String.valueOf(o))
  }

  static Number asNumber(Object o, Number valueIfNull = null) {
    if (isNullOrEmpty(o)) {
      return valueIfNull
    }
    if (o instanceof Number) {
      return o as Number
    }
    asBigDecimal(o)
  }

  static String fixNegationFormat(NumberFormat format, String val) {
    // Some formats e.g. Sweden requires minus and throws an error on hyphen
    // Other formats e.g. US does the opposite
    // here we make sure hyphen and minus both mean the negative prefix
    if (!(format instanceof DecimalFormat)) {
      return val
    }
    String neg = format.negativePrefix
    val.replace(S_HYPHEN, neg).replace(S_MINUS, neg)
  }

  static ZonedDateTime asZonedDateTime(Object o, DateTimeFormatter dateTimeFormatter, ZoneId zoneId = ZoneId.systemDefault()) {
    if (isNullOrEmpty(o)) {
      return null
    }
    if (o instanceof ZonedDateTime) {
      return o
    }
    if (o instanceof Instant) {
      return ZonedDateTime.ofInstant(o as Instant, zoneId)
    }
    if (o instanceof LocalDateTime) {
      return (o as LocalDateTime).atZone(zoneId)
    }
    if (o instanceof String) {
      if (dateTimeFormatter != null) {
        return ZonedDateTime.parse(o as String, dateTimeFormatter)
      }
      return ZonedDateTime.parse(o as String)
    }
    throw new IllegalArgumentException("Failed to convert $o of type ${o.class} to java.time.ZonedDateTime")
  }

  static ZonedDateTime asZonedDateTime(Object o, ZoneId zoneId) {
    asZonedDateTime(o, null, zoneId)
  }
}
