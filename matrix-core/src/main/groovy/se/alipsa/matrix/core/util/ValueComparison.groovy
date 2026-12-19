package se.alipsa.matrix.core.util

import java.lang.reflect.Array

/**
 * Compares and hashes Matrix cell values using Groovy collection semantics and
 * mathematical numeric comparison.
 *
 * Numeric values compare by mathematical value. Numeric tolerance applies directly
 * to numeric values and recursively to elements of ordered sequences (Lists and
 * arrays). Sets and maps retain exact Groovy equality semantics. Numeric comparison
 * uses {@code toBigDecimal()} value, so it does not distinguish signed zero or
 * non-numeric state carried by custom {@link Number} implementations.
 */
final class ValueComparison {

  private ValueComparison() {
  }

  /**
   * Normalizes a value for use in equality-based lookup keys.
   *
   * <p>Finite numeric values are represented by a scale-independent BigDecimal so
   * mathematically equal values of different numeric runtime types share the same
   * hash and equality semantics. GStrings become Strings so interpolated and literal
   * text share keys. Other values, including non-finite floating-point
   * numbers, are returned unchanged.</p>
   *
   * @param value the key value to normalize
   * @return a String for GString input, a canonical finite numeric value, or the original value otherwise
   */
  static Object normalizeKey(Object value) {
    if (value instanceof GString) {
      return value.toString()
    }
    if (value instanceof Number && !isNonFiniteFloatingPoint(value)) {
      return value.toBigDecimal().stripTrailingZeros()
    }
    value
  }

  /**
   * Determines whether two values differ using the supplied numeric tolerance.
   *
   * @param left the first value
   * @param right the second value
   * @param allowedDiff maximum allowed numeric difference for direct values and
   *        ordered sequence elements; Sets and Maps compare exactly
   * @return true when the values differ
   */
  static boolean valuesAreDifferent(Object left, Object right, BigDecimal allowedDiff) {
    if (left instanceof Character && right instanceof Number) {
      return numericValuesAreDifferent(left.charValue() as int, right, allowedDiff)
    }
    if (left instanceof Number && right instanceof Character) {
      return numericValuesAreDifferent(left, right.charValue() as int, allowedDiff)
    }
    if (left instanceof Number && right instanceof Number) {
      return numericValuesAreDifferent(left, right, allowedDiff)
    }
    if (isSequence(left) && isSequence(right)) {
      return sequenceValuesAreDifferent(left, right, allowedDiff)
    }
    left != right
  }

  /**
   * Produces a hash consistent with {@link #valuesAreDifferent(Object, Object, BigDecimal)}
   * when the numeric tolerance is zero.
   *
   * @param value the value to hash
   * @return its normalized hash code
   */
  static int normalizedValueHash(Object value) {
    if (value == null) {
      return 0
    }
    if (value instanceof Number) {
      if (isNonFiniteFloatingPoint(value)) {
        return Double.hashCode(value.doubleValue())
      }
      BigDecimal normalized = normalizeKey(value) as BigDecimal
      // Groovy considers an integral numeric value equal to its matching Character
      // and one-character String. Character and String hash to the character code,
      // so use that hash for the Character range rather than BigDecimal.hashCode().
      if (normalized.scale() <= 0 && normalized >= Character.MIN_VALUE && normalized <= Character.MAX_VALUE) {
        return normalized.intValue()
      }
      return normalized.hashCode()
    }
    if (value instanceof CharSequence) {
      return value.toString().hashCode()
    }
    if (value.getClass().isArray()) {
      return sequenceValueHash(sequenceValues(value))
    }
    if (value instanceof Map) {
      return mapValueHash(value)
    }
    if (value instanceof Set) {
      return setValueHash(value)
    }
    if (value instanceof Collection) {
      return sequenceValueHash(value)
    }
    value.hashCode()
  }

  private static boolean numericValuesAreDifferent(Number left, Number right, BigDecimal allowedDiff) {
    boolean leftIsNonFinite = isNonFiniteFloatingPoint(left)
    boolean rightIsNonFinite = isNonFiniteFloatingPoint(right)
    if (leftIsNonFinite || rightIsNonFinite) {
      return !leftIsNonFinite || !rightIsNonFinite || Double.compare(left.doubleValue(), right.doubleValue()) != 0
    }
    (left.toBigDecimal() - right.toBigDecimal()).abs() > allowedDiff
  }

  /**
   * Tests whether a value is a floating NaN or infinity.
   * @param value cell value to inspect
   * @return true only for non-finite Double/Float values
   */
  static boolean isNonFiniteFloatingPoint(Object value) {
    value instanceof Number && isNonFiniteFloatingPoint(value as Number)
  }

  /**
   * Tests a numeric value for NaN or infinity.
   * @param value numeric value to inspect (null is finite for this predicate)
   * @return true only for non-finite Double/Float values
   */
  static boolean isNonFiniteFloatingPoint(Number value) {
    if (value instanceof Double || value instanceof Float) {
      double floatingPointValue = value.doubleValue()
      return Double.isNaN(floatingPointValue) || Double.isInfinite(floatingPointValue)
    }
    false
  }

  private static boolean isSequence(Object value) {
    value != null && (value.getClass().isArray() || value instanceof List)
  }

  private static boolean sequenceValuesAreDifferent(Object left, Object right, BigDecimal allowedDiff) {
    List<Object> leftValues = sequenceValues(left)
    List<Object> rightValues = sequenceValues(right)
    if (leftValues.size() != rightValues.size()) {
      return true
    }
    for (int i = 0; i < leftValues.size(); i++) {
      if (valuesAreDifferent(leftValues[i], rightValues[i], allowedDiff)) {
        return true
      }
    }
    false
  }

  private static List<Object> sequenceValues(Object value) {
    if (value.getClass().isArray()) {
      int length = Array.getLength(value)
      List<Object> result = new ArrayList<>(length)
      for (int i = 0; i < length; i++) {
        result.add(Array.get(value, i))
      }
      return result
    }
    new ArrayList<>(value as List<Object>)
  }

  private static int sequenceValueHash(Collection<Object> values) {
    int result = 1
    for (Object value : values) {
      result = 31 * result + normalizedValueHash(value)
    }
    result
  }

  private static int setValueHash(Set<Object> values) {
    int result = 0
    for (Object value : values) {
      result += normalizedValueHash(value)
    }
    result
  }

  private static int mapValueHash(Map<Object, Object> values) {
    int result = 0
    for (Map.Entry<Object, Object> entry : values.entrySet()) {
      result += normalizedValueHash(entry.key) ^ normalizedValueHash(entry.value)
    }
    result
  }
}
