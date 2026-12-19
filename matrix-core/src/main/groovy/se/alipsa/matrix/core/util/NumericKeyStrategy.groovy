package se.alipsa.matrix.core.util

/** Shares numeric key normalization across grouping, indexes and distinct counts. */
final class NumericKeyStrategy {

  private final Class homogeneousType

  /**
   * Selects a fast path only for verified homogeneous boxed primitive numeric values.
   * @param column actual key values; nulls are ignored when detecting the runtime type
   */
  NumericKeyStrategy(List<?> column) {
    homogeneousType = detectType(column)
  }

  private static Class detectType(List<?> column) {
    Class detected = null
    for (int row = 0; row < column.size(); row++) {
      Object value = column.get(row)
      if (value == null) {
        continue
      }
      Class type = value.getClass()
      if (detected == null) {
        if (!(type in [Byte, Short, Integer, Long, Float, Double])) {
          return null
        }
        detected = type
      } else if (type != detected) {
        return null
      }
    }
    detected
  }

  /**
   * Creates a stored key, retaining homogeneous values without decimal conversion.
   * @param value value from the column supplied to the constructor
   * @return canonical numeric key, with signed zero merged
   */
  Object key(Object value) {
    homogeneousType == null ? ValueComparison.normalizeKey(value) : mergeZero(value)
  }

  /**
   * Creates a lookup key compatible with this column's stored keys.
   * GStrings use their String text for indexed matching.
   * Cross-type conversions must preserve mathematical value exactly. A fractional,
   * overflowing or rounded conversion cannot match a stored key.
   * @param value lookup argument, including null
   * @return compatible key, or an internal nonmatching sentinel
   */
  Object probeKey(Object value) {
    if (value instanceof GString) {
      value = value.toString()
    }
    if (homogeneousType == null || value == null || value.getClass() == homogeneousType) {
      return key(value)
    }
    if (!(value instanceof Number) || ValueComparison.isNonFiniteFloatingPoint(value)) {
      return value
    }
    Object normalized = ValueComparison.normalizeKey(value)
    Number candidate = value.asType(homogeneousType) as Number
    if (!ValueComparison.isNonFiniteFloatingPoint(candidate) &&
        normalized == ValueComparison.normalizeKey(candidate)) {
      return mergeZero(candidate)
    }
    MissingKey.INSTANCE
  }

  @SuppressWarnings('DuplicateNumberLiteral') // Float and Double need distinct signed-zero constants.
  private static Object mergeZero(Object value) {
    if (value instanceof Double && Double.compare(value.doubleValue(), -0.0d) == 0) {
      return 0.0d
    }
    if (value instanceof Float && Float.compare(value.floatValue(), -0.0f) == 0) {
      return 0.0f
    }
    value
  }

  private enum MissingKey {
    INSTANCE
  }
}
