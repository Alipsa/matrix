package se.alipsa.matrix.stats.formula

import se.alipsa.matrix.core.Matrix

/**
 * Encodes categorical columns using configurable contrasts.
 */
final class CategoricalEncoder {

  private static final BigDecimal NEGATIVE_WEIGHT = -1.0

  private final Matrix data
  private final Map<String, List<String>> fittedLevels

  CategoricalEncoder(Matrix data, Map<String, List<String>> fittedLevels = [:]) {
    this.data = data
    this.fittedLevels = fittedLevels
  }

  /**
   * Encodes a categorical column using the specified contrast type.
   *
   * @param columnName the column to encode
   * @param contrastType the contrast type to apply
   * @return a map from generated column names to their value lists
   */
  Map<String, List<BigDecimal>> encode(String columnName, ContrastType contrastType) {
    List<Object> values = (0..<data.rowCount()).collect { int i -> data[i, columnName] }
    List<String> uniqueValues = levels(columnName)

    if (uniqueValues.size() <= 1) {
      return [:]
    }

    Map<String, List<BigDecimal>> result = [:]

    switch (contrastType) {
      case ContrastType.TREATMENT -> {
        // First level is reference, omitted
        for (int k = 1; k < uniqueValues.size(); k++) {
          String level = uniqueValues[k]
          String indicatorName = "${columnName}_${level}"
          List<BigDecimal> indicator = values.collect { Object val ->
            String.valueOf(val) == level ? 1.0 : 0.0
          }
          result[indicatorName] = indicator
        }
      }
      case ContrastType.SUM -> {
        // Last level is omitted
        String omittedLevel = uniqueValues.last()
        for (int k = 0; k < uniqueValues.size() - 1; k++) {
          String level = uniqueValues[k]
          String indicatorName = "${columnName}_${level}"
          List<BigDecimal> indicator = values.collect { Object val ->
            contrastValue(String.valueOf(val), level, omittedLevel, NEGATIVE_WEIGHT)
          }
          result[indicatorName] = indicator
        }
      }
      case ContrastType.DEVIATION -> {
        // Last level is omitted, with fractional negative weight
        String omittedLevel = uniqueValues.last()
        int levelCount = uniqueValues.size()
        BigDecimal omittedValue = NEGATIVE_WEIGHT / (levelCount - 1)
        for (int k = 0; k < levelCount - 1; k++) {
          String level = uniqueValues[k]
          String indicatorName = "${columnName}_${level}"
          List<BigDecimal> indicator = values.collect { Object val ->
            contrastValue(String.valueOf(val), level, omittedLevel, omittedValue)
          }
          result[indicatorName] = indicator
        }
      }
    }

    result
  }

  /**
   * Encodes every level of a categorical column as an indicator.
   * @param columnName the categorical column
   * @return one indicator column per sorted level
   */
  Map<String, List<BigDecimal>> encodeIndicators(String columnName) {
    Map<String, List<BigDecimal>> result = [:]
    levels(columnName).each { String level ->
      result["${columnName}_${level}".toString()] = (0..<data.rowCount()).collect { int row ->
        String.valueOf(data[row, columnName]) == level ? 1.0 : 0.0
      }
    }
    result
  }

  /**
   * Returns the sorted unique levels of a categorical column.
   *
   * @param columnName the column name
   * @return sorted unique values, or empty list if the column is not found
   */
  List<String> levels(String columnName) {
    int colIdx = data.columnIndex(columnName)
    if (colIdx < 0) {
      return []
    }
    List<Object> values = (0..<data.rowCount()).collect { int i -> data[i, columnName] }
    if (fittedLevels.containsKey(columnName)) {
      List<String> levels = fittedLevels[columnName]
      values.each { Object value ->
        if (!levels.contains(String.valueOf(value))) {
          throw new IllegalArgumentException("Unknown factor level '${value}' for '${columnName}'")
        }
      }
      return levels
    }
    orderedLevels(values)
  }

  private static List<String> orderedLevels(List<Object> values) {
    Set<String> seen = new LinkedHashSet<>()
    for (Object value : values) {
      seen << String.valueOf(value)
    }
    List<String> result = seen.toList()
    result.sort()
    result
  }

  private static BigDecimal contrastValue(
    String value,
    String level,
    String omittedLevel,
    BigDecimal omittedValue
  ) {
    if (value == level) {
      return 1.0
    }
    if (value == omittedLevel) {
      return omittedValue
    }
    0.0
  }

  /**
   * Determines whether a column should be treated as categorical.
   *
   * <p>Non-{@link Number} columns are treated as categorical by default.
   * String, Boolean, and enum columns are always categorical.
   *
   * @param columnName the column name
   * @return true if the column should be treated as categorical
   */
  boolean isCategorical(String columnName) {
    int colIdx = data.columnIndex(columnName)
    if (colIdx < 0) {
      return false
    }
    if (fittedLevels.containsKey(columnName)) {
      return true
    }
    Class colType = data.type(columnName)
    !Number.isAssignableFrom(colType)
  }
}
