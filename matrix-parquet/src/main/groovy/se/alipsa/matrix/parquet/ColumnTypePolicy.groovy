package se.alipsa.matrix.parquet

import groovy.transform.PackageScope

import java.lang.reflect.Modifier
import java.sql.Time
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Validated encoding and metadata types shared by schema construction and metadata emission. */
@PackageScope
final class ColumnTypePolicy {

  static final List<Class> SUPPORTED = [String, Integer, Long, Float, Double, Boolean, Byte, Short,
      BigInteger, BigDecimal, Character, byte[], LocalDate, LocalDateTime, LocalTime, Instant,
      UUID, Date, java.sql.Date, Time, Timestamp, List, Map]
  static final Map<String, Class> METADATA_TYPES = SUPPORTED.collectEntries { Class type -> [(type.name): type] }

  final Class encoding
  final Class metadata

  private ColumnTypePolicy(Class encoding, Class metadata) {
    this.encoding = encoding
    this.metadata = metadata
  }

  /**
   * Validates and resolves the encoding of one column or nested leaf list.
   *
   * @param name the column name or nested logical path used in diagnostics
   * @param values the column values or the flattened nested sample being validated
   * @param declaration the declared Matrix type, or {@code Object} to infer
   * @param unit the timestamp unit checked for temporal overflow
   * @param position the label of the validated position in diagnostics: {@code row} for
   *        row-aligned lists (top-level columns, STRUCT fields of row-aligned maps),
   *        {@code element}, {@code key} or {@code value} for flattened nested samples whose
   *        indices are positions within the validated list, not Matrix rows
   * @return the resolved encoding and metadata policy
   * @throws IllegalArgumentException on the first invalid value, naming column, position and value
   */
  static ColumnTypePolicy resolve(String name, List<?> values, Class declaration, org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit unit = org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit.MICROS, String position = 'row') {
    Class declared = box(declaration ?: Object)
    boolean infer = declared == Object || declared.interface || Modifier.isAbstract(declared.modifiers)
    Class policy = null
    values.eachWithIndex { value, int row ->
      if (value == null) {
        return
      }
      if (!declared.isInstance(value) && !(declared == String && value instanceof CharSequence)) {
        throw new IllegalArgumentException("Column '$name', $position $row: declared ${declared.name}, got ${value.getClass().name}")
      }
      if (value instanceof Instant) {
        try { TemporalUnits.epochUnits(value, unit) }
        catch (ArithmeticException failure) { throw new IllegalArgumentException("Column '$name', $position $row: Instant overflows epoch $unit", failure) }
      } else if (value instanceof LocalDateTime && requiresEpochCheck((LocalDateTime) value, unit)) {
        try { TemporalUnits.epochUnits(((LocalDateTime) value).atZone(ParquetValueWriter.getZoneId()).toInstant(), unit) }
        catch (ArithmeticException failure) { throw new IllegalArgumentException("Column '$name', $position $row: LocalDateTime overflows epoch $unit", failure) }
      } else if (value instanceof Timestamp) {
        try { TemporalUnits.epochUnits(((Timestamp) value).toInstant(), unit) }
        catch (ArithmeticException failure) { throw new IllegalArgumentException("Column '$name', $position $row: Timestamp overflows epoch $unit", failure) }
      } else if (value instanceof LocalDate || value instanceof java.sql.Date) {
        try { value instanceof LocalDate ? TemporalUnits.epochDays((LocalDate) value) : TemporalUnits.epochDays((java.sql.Date) value) }
        catch (ArithmeticException failure) { throw TemporalUnits.dateOverflow(name, position, row, value, failure) }
      }
      Class current = policyType(value.getClass())
      if (current == null || (policy != null && policy != current)) {
        throw new IllegalArgumentException("Column '$name', $position $row: unsupported/mixed ${value.getClass().name}; expected ${policy?.name ?: 'supported encoding'}")
      }
      policy = current
    }
    if (policy == null) {
      if (infer && !(declared in [List, Map])) {
        if (!declared.isAssignableFrom(String)) {
          throw new IllegalArgumentException("All-null column '$name' declared ${declared.name} requires explicit retyping")
        }
        policy = String
      } else {
        policy = policyType(declared)
      }
    }
    if (policy == null) {
      throw new IllegalArgumentException("Unsupported type ${declared.name} for column '$name'; convert explicitly")
    }
    Class metadata = infer || policy in [String, List, Map] ? policy : declared
    if (!METADATA_TYPES.containsKey(metadata.name)) {
      throw new IllegalArgumentException("Unsupported declared type ${declared.name} for column '$name'")
    }
    new ColumnTypePolicy(policy, metadata)
  }

  static Class policyType(Class type) {
    if (type == Character || Enum.isAssignableFrom(type) || CharSequence.isAssignableFrom(type)) {
      return String
    }
    if (Collection.isAssignableFrom(type)) {
      return List
    }
    if (Map.isAssignableFrom(type)) {
      return Map
    }
    SUPPORTED.contains(type) ? type : null
  }

  /**
   * MICROS covers about ±292,000 years; well inside {@code ±290,000} the exact epoch conversion
   * cannot overflow, so the per-cell zone lookup is skipped.
   */
  private static boolean requiresEpochCheck(LocalDateTime value, org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit unit) {
    unit != org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit.MICROS || Math.abs(value.year) >= 290_000
  }

  static Class box(Class type) {
    if (!type.primitive) {
      return type
    }
    [ (int): Integer, (long): Long, (float): Float, (double): Double,
      (boolean): Boolean, (byte): Byte, (short): Short, (char): Character ][type]
  }

  static int[] decimal(List<?> values) {
    int scale = 0
    int left = 1
    values.each { value ->
      if (value instanceof BigDecimal) {
        scale = Math.max(scale, value.scale())
        left = Math.max(left, value.precision() - value.scale())
      }
    }
    [left + scale, scale] as int[]
  }

  /**
   * Infers the {@code [precision, 0]} metadata of BigInteger values: enough precision for the
   * absolute value of every non-null entry, and at least one digit.
   *
   * @param values the BigInteger values (nulls and other types are skipped)
   * @return inferred {@code [precision, 0]} metadata
   */
  static int[] inferBigIntegerPrecision(List<?> values) {
    [bigIntegerDigits(values), 0] as int[]
  }

  /**
   * Validates an explicit BigInteger {@code [precision, scale]} setting against the leaf values:
   * the scale must be zero and the precision must hold every non-null value.
   *
   * @param path the raw dotted logical path used in diagnostics
   * @param meta the explicit {@code [precision, scale]} setting
   * @param values the BigInteger values (nulls and other types are skipped)
   * @throws IllegalArgumentException if the scale is nonzero or the precision is too small
   */
  static void validateBigInteger(String path, int[] meta, List<?> values) {
    if (meta[1] != 0) {
      throw new IllegalArgumentException(
          "decimalMeta['$path'] scale must be 0 for BigInteger columns but was ${meta[1]}")
    }
    int requiredPrecision = bigIntegerDigits(values)
    if (meta[0] < requiredPrecision) {
      throw new IllegalArgumentException(
          "decimalMeta['$path'] precision (${meta[0]}) is too small to hold the data in this " +
          "column (requires at least $requiredPrecision digits)")
    }
  }

  private static int bigIntegerDigits(List<?> values) {
    int maxDigits = 1
    values.each { value ->
      if (value instanceof BigInteger) {
        maxDigits = Math.max(maxDigits, ((BigInteger) value).abs().toString().length())
      }
    }
    maxDigits
  }
}
