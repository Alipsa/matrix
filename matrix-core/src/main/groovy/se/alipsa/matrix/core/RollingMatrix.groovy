package se.alipsa.matrix.core

import se.alipsa.matrix.core.util.RollingNumericAccumulator
import se.alipsa.matrix.core.util.RollingWindowHelper
import se.alipsa.matrix.core.util.RollingWindowOptions
import se.alipsa.matrix.core.util.ValueComparison

/**
 * Rolling window operations for a {@link Matrix}.
 * Built-in numeric operations skip null and non-finite values and count only finite numbers
 * toward minPeriods. Custom apply counts raw rows, unlike RollingColumn.apply's non-null values.
 */
class RollingMatrix {

  private final Matrix source
  private final RollingWindowOptions options
  private final List<Integer> orderedRowIndices
  private final Map<Integer, Integer> orderedPositionsByRowIndex
  private final List<IntRange> windowRangesByRowIndex

  /**
   * Create a rolling view over a matrix.
   *
   * Built-in numeric operations are applied to numeric columns only. Non-numeric
   * columns, and the {@code by} column when supplied, are preserved unchanged in
   * the result.
   *
   * @param source the source matrix
   * @param options the rolling options
   */
  RollingMatrix(Matrix source, RollingWindowOptions options) {
    if (source == null) {
      throw new IllegalArgumentException('source matrix cannot be null')
    }
    if (options == null) {
      throw new IllegalArgumentException('rolling options cannot be null')
    }
    this.source = source
    this.options = options
    this.orderedRowIndices = RollingWindowHelper.orderedRowIndices(source, options.by)
    Map<Integer, Integer> positions = [:]
    orderedRowIndices.eachWithIndex { Integer rowIndex, int orderedPosition ->
      positions[rowIndex] = orderedPosition
    }
    this.orderedPositionsByRowIndex = positions
    List<IntRange> ranges = new ArrayList<>(source.rowCount())
    for (int rowIndex = 0; rowIndex < source.rowCount(); rowIndex++) {
      ranges.add(computeWindowRange(rowIndex))
    }
    this.windowRangesByRowIndex = ranges
  }

  /**
   * Compute the rolling mean for each numeric column.
   *
   * @return a new matrix containing rolling means for numeric columns
   */
  Matrix mean() {
    aggregateNumericColumnsWithSlidingWindow(true)
  }

  /**
   * Compute the rolling sum for each numeric column.
   *
   * @return a new matrix containing rolling sums for numeric columns
   */
  Matrix sum() {
    aggregateNumericColumnsWithSlidingWindow(false)
  }

  /**
   * Compute the rolling minimum for each numeric column.
   *
   * @return a new matrix containing rolling minima for numeric columns
   */
  Matrix min() {
    aggregateNumericColumns(false) { List<Number> values ->
      values.min()
    }
  }

  /**
   * Compute the rolling maximum for each numeric column.
   *
   * @return a new matrix containing rolling maxima for numeric columns
   */
  Matrix max() {
    aggregateNumericColumns(false) { List<Number> values ->
      values.max()
    }
  }

  /**
   * Compute the rolling sample standard deviation for each numeric column.
   *
   * @return a new matrix containing rolling standard deviations for numeric columns
   */
  Matrix sd() {
    aggregateNumericColumns { List<Number> values ->
      Stat.sd(values)
    }
  }

  /**
   * Apply a custom rolling function to each matrix window.
   *
   * The closure receives a new matrix containing the raw window rows in rolling
   * order. The closure is only invoked when the window contains at least
   * {@code minPeriods} rows.
   *
   * @param function the custom function to apply to each window
   * @return a new column containing the rolling results
   */
  Column apply(Closure<?> function) {
    if (function == null) {
      throw new IllegalArgumentException('rolling function cannot be null')
    }
    Column result = new Column('rolling', Object)
    for (int rowIndex = 0; rowIndex < source.rowCount(); rowIndex++) {
      IntRange windowRange = windowRangesByRowIndex[rowIndex]
      int availableRows = windowRange.to - windowRange.from + 1
      if (availableRows < options.minPeriods) {
        result.add(null)
        continue
      }
      List<Integer> windowIndices = orderedRowIndices.subList(windowRange.from, windowRange.to + 1)
      Matrix window = source.subset(windowIndices)
      result.add(function.call(window))
    }
    result
  }

  private Matrix aggregateNumericColumns(boolean decimalResult = true, Closure<?> function) {
    Matrix result = source.clone()
    source.columnNames().eachWithIndex { String columnName, int index ->
      Column sourceColumn = source.column(index)
      if (!shouldAggregateColumn(sourceColumn)) {
        return
      }
      Class resultType = decimalResult ? BigDecimal : source.type(index)
      Column rolledColumn = new Column(columnName, resultType)
      List<Number> values = []
      for (int rowIndex = 0; rowIndex < source.rowCount(); rowIndex++) {
        values.clear()
        IntRange windowRange = windowRangesByRowIndex[rowIndex]
        for (int orderedIndex = windowRange.from; orderedIndex <= windowRange.to; orderedIndex++) {
          Object value = sourceColumn[orderedRowIndices[orderedIndex]]
          if (value instanceof Number && !ValueComparison.isNonFiniteFloatingPoint(value)) {
            values.add(value as Number)
          }
        }
        rolledColumn.add(values.size() < options.minPeriods ? null : function.call(values))
      }
      result.replace(columnName, resultType, rolledColumn)
    }
    result
  }

  private Matrix aggregateNumericColumnsWithSlidingWindow(boolean mean) {
    Matrix result = source.clone()
    source.columnNames().eachWithIndex { String columnName, int index ->
      Column sourceColumn = source.column(index)
      if (!shouldAggregateColumn(sourceColumn)) {
        return
      }
      List<Object> orderedValues = new ArrayList<>(orderedRowIndices.size())
      orderedRowIndices.each { Integer rowIndex ->
        orderedValues.add(sourceColumn[rowIndex])
      }
      RollingNumericAccumulator accumulator = new RollingNumericAccumulator(orderedValues)
      List<BigDecimal> rolledValues = new ArrayList<>(Collections.nCopies(source.rowCount(), null))
      for (int orderedPosition = 0; orderedPosition < orderedRowIndices.size(); orderedPosition++) {
        IntRange windowRange = RollingWindowHelper.windowRange(orderedRowIndices.size(), orderedPosition, options)
        accumulator.moveTo(windowRange)
        int rowIndex = orderedRowIndices[orderedPosition]
        rolledValues[rowIndex] = mean
            ? accumulator.meanOrNull(options.minPeriods)
            : accumulator.sumOrNull(options.minPeriods)
      }
      result.replace(columnName, BigDecimal, rolledValues)
    }
    result
  }

  private boolean shouldAggregateColumn(Column column) {
    if (column == null) {
      return false
    }
    if (options.by != null && column.name == options.by) {
      return false
    }
    RollingWindowHelper.isNumericColumn(column)
  }

  private IntRange computeWindowRange(int rowIndex) {
    if (orderedRowIndices.isEmpty()) {
      return 0..-1
    }
    int orderedPosition = orderedPositionsByRowIndex[rowIndex]
    RollingWindowHelper.windowRange(orderedRowIndices.size(), orderedPosition, options)
  }

}
