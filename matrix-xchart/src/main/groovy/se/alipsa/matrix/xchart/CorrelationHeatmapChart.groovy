package se.alipsa.matrix.xchart

import org.knowm.xchart.HeatMapChart
import org.knowm.xchart.HeatMapChartBuilder
import org.knowm.xchart.HeatMapSeries
import org.knowm.xchart.style.HeatMapStyler

import se.alipsa.matrix.core.ListConverter
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.Correlation
import se.alipsa.matrix.xchart.abstractions.AbstractChart
import se.alipsa.matrix.xchart.abstractions.ChartBuilder
import se.alipsa.matrix.xchart.abstractions.HeatmapSupport

import java.awt.Color

/**
 * A correlation heatmap chart is a graphical representation of the correlation matrix, where the values are
 * represented by colors. It is used to visualize the correlation between different variables in a dataset.
 * <p>
 * Since 0.5.0 the colors use a fixed scale from -1 (blue) over 0 (white) to 1 (red). Change it with
 * {@code style.min}, {@code style.max} and {@code style.rangeColors}. Assigning {@code style.theme}
 * resets all three to the XChart defaults.
 * </p>
 * Sample usage:
 * <pre><code>
 * Matrix whisky = Matrix.builder().data(this.class.getResource('/ScotchWhisky01.csv')).build()
 * def chart = CorrelationHeatmapChart.create(whisky, 800, 600)
 *   .setTitle('Correlation Heatmap of Scotch Whisky Data')
 *   .addSeries('Correlation', whisky.columnNames() - 'Distillery' as List<String>) // only numeric columns allowed
 * chart.exportSvg(new File('build/correlationHeatmap.svg')
 * </code></pre>
 */
class CorrelationHeatmapChart extends AbstractChart<CorrelationHeatmapChart, HeatMapChart, HeatMapStyler, HeatMapSeries> {

  private static final int CORRELATION_SCALE = 2
  private static final Color NEGATIVE_COLOR = new Color(70, 130, 180)
  private static final Color POSITIVE_COLOR = new Color(185, 45, 55)

  private CorrelationHeatmapChart(Matrix matrix, Integer width = null, Integer height = null) {
    def builder = new HeatMapChartBuilder()
    if (width != null) {
      builder.width(width)
    }
    if (height != null) {
      builder.height(height)
    }
    initChart(builder.build(), matrix)
    style.setPlotContentSize(1)
    style.setShowValue(true)
    style.setMin(-1)
    style.setMax(1)
    style.setRangeColors([NEGATIVE_COLOR, Color.WHITE, POSITIVE_COLOR] as Color[])
  }

  /**
   * Create a new correlation heatmap chart with optional dimensions.
   *
   * @param matrix the source Matrix data
   * @param width optional chart width in pixels
   * @param height optional chart height in pixels
   * @return a new CorrelationHeatmapChart instance
   */
  static CorrelationHeatmapChart create(Matrix matrix, Integer width = null, Integer height = null) {
    new CorrelationHeatmapChart(matrix, width, height)
  }

  /**
   * Create a new correlation heatmap chart with a title and optional dimensions.
   *
   * @param title the chart title
   * @param matrix the source Matrix data
   * @param width optional chart width in pixels
   * @param height optional chart height in pixels
   * @return a new CorrelationHeatmapChart instance
   */
  static CorrelationHeatmapChart create(String title, Matrix matrix, Integer width = null, Integer height = null) {
    def chart = new CorrelationHeatmapChart(matrix, width, height)
    chart.title = title
    chart
  }

  /**
   * Add a correlation heatmap series computed from the specified numeric columns.
   * The correlation matrix is calculated using Pearson correlation coefficients. Self-correlations are
   * rendered as 1, and undefined non-diagonal correlations from zero-variance columns are rendered as 0.
   *
   * @param title the name for this series (displayed in legend)
   * @param columnNames the names of the numeric columns to compute correlations for
   * @return this chart for method chaining
   * @throws IllegalArgumentException if columnNames is empty, or any column is missing or non-numeric
   */
  CorrelationHeatmapChart addSeries(String title, List<String> columnNames) {
    if (columnNames.isEmpty()) {
      throw new IllegalArgumentException('At least one column name must be provided for the correlation heatmap series.')
    }
    validateColumns(columnNames)
    Matrix data = matrix.select(columnNames)
    int size = columnNames.size()
    List<List<BigDecimal>> values = (0..<size).collect { int i -> ListConverter.toBigDecimals(data[i]) }
    values.eachWithIndex { List<BigDecimal> column, int i ->
      if (column.any { it == null }) {
        throw new IllegalArgumentException("Correlation heatmap column '${columnNames[i]}' contains null values")
      }
    }
    List<List<Number>> corr = (0..<size).collect { int c ->
      new ArrayList<Number>(Collections.nCopies(size, (Number) null)) as List<Number>
    } as List<List<Number>>
    (0..<size).each { int c ->
      corr[c][c] = BigDecimal.ONE
      ((c + 1)..<size).each { int r ->
        BigDecimal value = roundCorrelation(Correlation.cor(values[c], values[r]))
        corr[c][r] = value
        corr[r][c] = value
      }
    }
    addSeries(title, columnNames, columnNames, corr)
  }

  /**
   * Add a correlation heatmap series with pre-computed data and custom labels.
   *
   * @param seriesName the name for this series
   * @param columnLabels labels for the X-axis
   * @param rowLabels labels for the Y-axis
   * @param columns the correlation data organized as a list of column lists
   * @return this chart for method chaining
   * @throws IllegalArgumentException if columns is empty, any column is null or has a different length than column 0,
   *         or the label counts do not match the grid
   */
  CorrelationHeatmapChart addSeries(String seriesName, List<String> columnLabels, List<String> rowLabels, List<List<Number>> columns) {
    validateData(columns)
    int nCols = columns.size()
    int nRows = columns[0].size()
    HeatmapSupport.validateLabels(columnLabels, rowLabels, nCols, nRows)
    List<Number[]> heatData = []

    (0..<nRows).each { int r ->
      (0..<nCols).each { int c ->
        heatData << [c, r, columns[c][r]].toArray(HeatmapSupport.HEAT_ARRAY_TYPE)
      }
    }
    xchart.addSeries(seriesName, columnLabels, rowLabels, heatData)
    this
  }

  private static BigDecimal roundCorrelation(BigDecimal correlation) {
    correlation == null ? BigDecimal.ZERO : correlation.round(CORRELATION_SCALE)
  }

  private static void validateData(List<List<Number>> columns) {
    if (columns == null || columns.isEmpty()) {
      throw new IllegalArgumentException('Correlation heatmap data must contain at least one column')
    }
    List<Number> first = columns[0]
    if (first == null || first.isEmpty()) {
      throw new IllegalArgumentException('Correlation heatmap data column 0 must contain at least one value')
    }
    int nRows = first.size()
    columns.eachWithIndex { List<Number> column, int c ->
      if (column == null) {
        throw new IllegalArgumentException("Correlation heatmap data column $c is null")
      }
      if (column.size() != nRows) {
        throw new IllegalArgumentException("Correlation heatmap data columns must have equal lengths; expected $nRows values but column $c has ${column.size()} values")
      }
    }
  }

  private void validateColumns(List<String> columnNames) {
    columnNames.each { String columnName ->
      if (matrix.columnIndex(columnName) < 0) {
        throw new IllegalArgumentException("Correlation heatmap column '$columnName' does not exist")
      }
      Class columnType = matrix.type(columnName)
      if (columnType == null || !Number.isAssignableFrom(columnType)) {
        throw new IllegalArgumentException("Correlation heatmap column '$columnName' must be numeric, got ${columnType?.simpleName ?: 'null'}")
      }
    }
  }

  /** Creates a deferred convenience builder. */
  static Builder builder(Matrix data) { new Builder(data) }

  static class Builder extends ChartBuilder<Builder> {
    private String seriesName
    private List<String> selectedColumns
    Builder(Matrix data) { super(data) }
    Builder seriesName(String name) {
      if (name == null || name.isBlank()) {
        throw new IllegalArgumentException('seriesName cannot be blank')
      }
      seriesName = name
      this
    }
    Builder columns(String... names) {
      if (names == null || names.length == 0) {
        throw new IllegalArgumentException('columns requires at least one column')
      }
      selectedColumns = names.toList()
      this
    }
    @Override Builder x(String columnName) { throw new IllegalArgumentException('CorrelationHeatmapChart does not support x(...)') }
    @Override Builder y(String... columnNames) { throw new IllegalArgumentException('CorrelationHeatmapChart does not support y(...)') }
    @Override Builder xAxisTitle(String title) { throw new IllegalArgumentException('CorrelationHeatmapChart does not support xAxisTitle(...)') }
    @Override Builder yAxisTitle(String title) { throw new IllegalArgumentException('CorrelationHeatmapChart does not support yAxisTitle(...)') }
    CorrelationHeatmapChart build() {
      if (seriesName == null || seriesName.isBlank()) {
        throw new IllegalStateException('seriesName(...) must be called before build()')
      }
      if (selectedColumns == null) {
        throw new IllegalStateException('columns(...) must be called before build()')
      }
      selectedColumns.each { String column -> requireNumeric(column) }
      CorrelationHeatmapChart chart = CorrelationHeatmapChart.create(data, chartWidth, chartHeight)
      applyTo(chart)
      chart.addSeries(seriesName, selectedColumns)
      chart
    }
  }

}
