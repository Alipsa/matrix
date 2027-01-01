package se.alipsa.matrix.xchart

import org.knowm.xchart.CategorySeries
import org.knowm.xchart.Histogram

import se.alipsa.matrix.core.Column
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Stat
import se.alipsa.matrix.xchart.abstractions.AbstractCategoryChart
import se.alipsa.matrix.xchart.abstractions.ChartBuilder

/**
 * A HistogramChart is a visual representation of the distribution of quantitative data.
 * It is a type of bar chart that groups data into bins or intervals.
 * <p>
 * Since 0.5.0 all histogram series in a chart share one set of bins covering their combined range.
 * An explicit bin count applies to every series; without one, Scott's rule is applied to the combined values.
 * </p>
 * Sample usage:
 * <pre><code>
 * def hc = HistogramChart.create(Dataset.airquality())
 *   hc.addSeries('Temp', 9) // 9 is the number of bins
 * File file = new File('exampleHistogram.png')
 * hc.exportPng(file)
 * </code></pre>
 */
class HistogramChart extends AbstractCategoryChart<HistogramChart> {

  private static final BigDecimal SCOTT_FACTOR = 3.49
  private static final int CUBE_ROOT_DENOMINATOR = 3
  private static final int FREEDMAN_DIACONIS_FACTOR = 2

  private final Map<String, List<Number>> seriesValues = [:]
  private Integer explicitBuckets

  private HistogramChart(Matrix matrix, Integer width = null, Integer height = null) {
    super(matrix, width, height, CategorySeries.CategorySeriesRenderStyle.Bar)
  }

  /**
   * Create a new histogram chart with optional dimensions.
   *
   * @param matrix the source Matrix data
   * @param width optional chart width in pixels
   * @param height optional chart height in pixels
   * @return a new HistogramChart instance
   */
  static HistogramChart create(Matrix matrix, Integer width = null, Integer height = null) {
    new HistogramChart(matrix, width, height)
  }

  /**
   * Create a new histogram chart with a title and optional dimensions.
   *
   * @param title the chart title
   * @param matrix the source Matrix data
   * @param width optional chart width in pixels
   * @param height optional chart height in pixels
   * @return a new HistogramChart instance
   */
  static HistogramChart create(String title, Matrix matrix, Integer width = null, Integer height = null) {
    def chart = new HistogramChart(matrix, width, height)
    chart.title = title
    chart
  }

  /**
   * Add a histogram series using automatic bin count determined by Scott's rule.
   *
   * @param columnName the name of the numeric column to create the histogram from
   * @return this chart for method chaining
   */
  HistogramChart addSeries(String columnName) {
    Column c = matrix.column(columnName)
    addHistogramSeries(c.name, validatedValues(c), null)
  }

  /**
   * Add a histogram series with a specified number of bins.
   *
   * @param columnName the name of the numeric column to create the histogram from
   * @param numBuckets the number of bins to group the data into
   * @return this chart for method chaining
   */
  HistogramChart addSeries(String columnName, int numBuckets) {
    addSeries(matrix.column(columnName), numBuckets)
  }

  /**
   * Add a histogram series from a Column with a specified number of bins.
   *
   * @param column the Column containing numeric values
   * @param numBuckets the number of bins to group the data into
   * @return this chart for method chaining
   */
  HistogramChart addSeries(Column column, int numBuckets) {
    addHistogramSeries(column.name, validatedValues(column), numBuckets)
  }

  /**
   * Add a series and rebin the existing ones so that all share the same bins. Everything is validated
   * and computed before the chart is changed, so a rejected series leaves the chart as it was.
   */
  private HistogramChart addHistogramSeries(String seriesName, List<Number> values, Integer numBuckets) {
    if (numBuckets != null && numBuckets <= 0) {
      throw new IllegalArgumentException("Histogram bucket count must be positive, got $numBuckets")
    }
    if (numBuckets != null && explicitBuckets != null && numBuckets != explicitBuckets) {
      throw new IllegalArgumentException("All histogram series share the same bins; the bucket count is $explicitBuckets, got $numBuckets")
    }
    Map<String, List<Number>> existing = seriesValues.findAll { String name, List<Number> v -> xchart.getSeries(name) != null }
    List<Number> pooled = []
    existing.values().each { List<Number> v -> pooled.addAll(v) }
    pooled.addAll(values)
    BigDecimal range = validateRange(pooled)
    Integer requested = explicitBuckets ?: numBuckets
    int buckets = requested ?: bucketCount(range, scottsRule(pooled))
    List<Double> doubles = pooled*.doubleValue()
    double min = doubles.min()
    double max = doubles.max()

    Histogram added = new Histogram(values, buckets, min, max)
    Map<String, Histogram> rebinned = existing.collectEntries { String name, List<Number> v ->
      [(name): new Histogram(v, buckets, min, max)]
    } as Map<String, Histogram>
    xchart.addSeries(seriesName, added.xAxisData, added.yAxisData)
    rebinned.each { String name, Histogram h ->
      xchart.updateCategorySeries(name, h.xAxisData, h.yAxisData, null)
    }
    seriesValues[seriesName] = values
    explicitBuckets = requested
    this
  }

  /**
   * Calculate the bin width using Scott's rule.
   * The formula is:
   * <code>3.49 * s / n^(1/3)</code>
   * where s is the standard deviation and n the number of data points.
   *
   * @param data the data values to inspect
   * @return the suggested bin width as per Scott's rule
   */
  static BigDecimal scottsRule(List data) {
    def s = Stat.sd(data)
    def n = data.size()
    SCOTT_FACTOR * s / n ** (1 / CUBE_ROOT_DENOMINATOR)
  }

  private static int bucketCount(BigDecimal range, BigDecimal binWidth) {
    if (binWidth == null || binWidth <= 0) {
      throw new IllegalArgumentException("Histogram bin width must be positive, got $binWidth")
    }
    (range / binWidth).ceil() as int
  }

  private static List<Number> validatedValues(Column column) {
    if (column == null || column.isEmpty()) {
      throw new IllegalArgumentException('Histogram column must contain at least one value')
    }
    List<Number> values = []
    column.each { Object value ->
      if (value instanceof Number) {
        double d = (value as Number).doubleValue()
        if (Double.isInfinite(d)) {
          throw new IllegalArgumentException("Histogram column '$column.name' contains an infinite value")
        }
        if (!Double.isNaN(d)) {
          values << (value as Number)
        }
      }
    }
    if (values.isEmpty()) {
      throw new IllegalArgumentException("Histogram column '$column.name' must contain at least one non-null numeric value")
    }
    values
  }

  private static BigDecimal validateRange(List<Number> values) {
    BigDecimal min = values[0] as BigDecimal
    BigDecimal max = values[0] as BigDecimal
    values.each { Number value ->
      BigDecimal number = value as BigDecimal
      if (number < min) {
        min = number
      }
      if (number > max) {
        max = number
      }
    }
    BigDecimal range = max - min
    if (range <= 0) {
      throw new IllegalArgumentException('Histogram data must span more than one distinct value')
    }
    range
  }

  /**
   * Calculate the bin width using Freedman-Diaconis rule.
   * The formula is:
   * <code>2 * IQR / n^(1/3)</code>
   * where IQR is a measure of the spread of the data (1st quartile - 3rd quartile)
   * and n is the number of data points.
   *
   * @param data the data values to inspect
   * @return the suggested bin width as per the Freedman-Diaconis rule
   */
  static BigDecimal freedmanDiaconisRule(List data) {
    def iqr = Stat.iqr(data)
    BigDecimal r = (FREEDMAN_DIACONIS_FACTOR * iqr / data.size() ** (1 / CUBE_ROOT_DENOMINATOR))
    r.abs()
  }

  /** Creates a deferred convenience builder. */
  static Builder builder(Matrix data) { new Builder(data) }

  static class Builder extends ChartBuilder<Builder> {
    private Integer bucketCount
    Builder(Matrix data) { super(data) }
    @Override Builder y(String... columnNames) { throw new IllegalArgumentException('HistogramChart does not support y(...)') }
    Builder buckets(int count) {
      if (count <= 0) {
        throw new IllegalArgumentException('bucket count must be positive')
      }
      bucketCount = count
      this
    }
    HistogramChart build() {
      if (xColumn == null) {
        throw new IllegalStateException('x(...) must be called before build()')
      }
      requireNumeric(xColumn)
      HistogramChart chart = HistogramChart.create(data, chartWidth, chartHeight)
      applyTo(chart)
      bucketCount == null ? chart.addSeries(xColumn) : chart.addSeries(xColumn, bucketCount)
      chart
    }
  }

}
