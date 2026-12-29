package se.alipsa.matrix.spreadsheet

import se.alipsa.matrix.core.Matrix

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime

/**
 * Shared helpers for spreadsheet writers/appenders.
 */
final class SpreadsheetWriteUtil {

  private SpreadsheetWriteUtil() {
    // utility class
  }

  /**
   * The concrete cell representation of a value, used when the declared column type
   * does not identify one (for example {@code Object} columns holding mixed values).
   */
  enum ValueClassification {
    NUMBER,
    BOOLEAN,
    DATE,
    DATETIME,
    STRING
  }

  /**
   * Build a map of safe sheet names to matrices, preserving order.
   * Handles collisions after sanitization by appending numeric suffixes.
   *
   * @param data list of matrices
   * @param sheetNames list of sheet names corresponding to the matrices
   * @return a linked map of safe sheet names to matrices
   */
  static Map<String, Matrix> buildRequestedMap(List<Matrix> data, List<String> sheetNames) {
    if (data.size() != sheetNames.size()) {
      throw new IllegalArgumentException('Data and sheetNames lists must have the same size')
    }
    List<String> uniqueNames = SpreadsheetUtil.createUniqueSheetNames(sheetNames)
    Map<String, Matrix> requested = [:]
    for (int i = 0; i < data.size(); i++) {
      requested.put(uniqueNames.get(i), data.get(i))
    }
    requested
  }

  /**
   * Whether the declared column type identifies a concrete supported cell representation.
   * {@code null} and {@code Object} declarations do not, and require per-value classification
   * via {@link #classifyValue}.
   *
   * @param type the declared column type, may be null
   * @return true when the type can be mapped directly to a cell representation
   */
  static boolean isConcreteCellType(Class type) {
    type != null && type != Object
  }

  /**
   * Classify an actual cell value for writing. Date subclasses (including SQL dates)
   * are classified as {@link ValueClassification#DATETIME} in the system default zone.
   *
   * @param value the cell value, may be null
   * @return the classification, never null
   */
  static ValueClassification classifyValue(Object value) {
    if (value == null) {
      return ValueClassification.STRING
    }
    if (value instanceof Boolean) {
      return ValueClassification.BOOLEAN
    }
    if (value instanceof Number) {
      return ValueClassification.NUMBER
    }
    if (value instanceof LocalDate) {
      return ValueClassification.DATE
    }
    if (value instanceof LocalDateTime || value instanceof ZonedDateTime || value instanceof OffsetDateTime) {
      return ValueClassification.DATETIME
    }
    if (value instanceof Date) {
      return ValueClassification.DATETIME
    }
    ValueClassification.STRING
  }

  /**
   * Convert a date-backed value (LocalDateTime, ZonedDateTime, OffsetDateTime or any
   * {@link Date} subclass) to a local date-time in the system default zone.
   *
   * @param value the value to convert
   * @return the local date-time
   */
  static LocalDateTime toLocalDateTime(Object value) {
    if (value instanceof LocalDateTime) {
      return (LocalDateTime) value
    }
    if (value instanceof ZonedDateTime) {
      return ((ZonedDateTime) value).toLocalDateTime()
    }
    if (value instanceof OffsetDateTime) {
      return ((OffsetDateTime) value).toLocalDateTime()
    }
    SpreadsheetUtil.toLocalDateTime((Date) value)
  }

  /**
   * The number-format pattern to apply to cells of the given classification, or null
   * when no special format is needed (numbers, booleans, strings).
   *
   * @param classification the cell classification
   * @param dateFormat the date pattern (e.g. {@code yyyy-MM-dd})
   * @param dateTimeFormat the date-time pattern (e.g. {@code yyyy-MM-dd HH:mm:ss.SSS})
   * @return the format pattern or null
   */
  static String formatFor(ValueClassification classification, String dateFormat, String dateTimeFormat) {
    switch (classification) {
      case ValueClassification.DATE -> dateFormat
      case ValueClassification.DATETIME -> dateTimeFormat
      default -> null
    }
  }

}
