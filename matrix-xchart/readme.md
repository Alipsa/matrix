[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-xchart/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-xchart)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-xchart/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-xchart)
# Matrix-xchart

Matrix-xchart integrates the Matrix library with the [XChart library](https://knowm.org/open-source/xchart/)

The se.alipsa.matrix.xchart package contains factory classes for each chart type.

To use it add the following to your gradle build script (or equivalent for maven etc)
```groovy
implementation(platform('se.alipsa.matrix:matrix-bom:2.6.0'))
implementation 'org.apache.groovy:groovy:6.0.2'
implementation 'se.alipsa.matrix:matrix-core'
implementation 'se.alipsa.matrix:matrix-stats' // needed by CorrelationHeatmapChart
implementation 'se.alipsa.matrix:matrix-xchart:0.4.0'
```
`matrix-xchart` does not bring in `matrix-core` or `matrix-stats`, so declare them yourself.
Behaviour marked "since 0.5.0" below is not in 0.4.0, the version BOM 2.6.0 provides.
Here is an example usage for a Line Chart:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.xchart.LineChart

Matrix matrix = Matrix.builder()
  .data(
      X1: [0.0, 1.0, 2.0],
      Y1: [2.0, 1.0, 0.0],
      X2: [1.8, 1.5, 0.5],
      Y2: [0.0, 1.0, 1.5],
  ).types([Double] * 4)
  .matrixName("Lines")
  .build()

LineChart chart = LineChart.create(matrix, 600, 500)
    // add a series with a different series name
    .addSeries('First', 'X1', 'Y1')
    // add a series by specifying the column names
    .addSeries('X2', 'Y2')
// Write to a png file
chart.exportPng(new File("./build/testLineChart.png"))

// Write it to an output stream
try (FileOutputStream fos = new FileOutputStream("./build/testLineChart2.svg")) {
  // add an additional series to the chart with an optional series name
  // instead of specifying the column name, we provide the columns themselves
  chart.addSeries('Third', matrix.X1, matrix.Y2).exportSvg(fos)
}
```

## Convenience builders

Builders provide the Pict-like quick-start API while returning native XChart-backed
objects. Dimensions are fixed when `build()` is called and can be further customized
through `getXChart()` or `style`.

```groovy
// matrix is the one from the example above
import se.alipsa.matrix.xchart.Plot

def lines = LineChart.builder(matrix)
    .title('Lines')
    .size(800, 600)
    .x('X1')
    .y('Y1', 'Y2')
    .xAxisTitle('Time')
    .yAxisTitle('Value')
    .build()

Plot.png(lines, new File('lines.png'))
Plot.svg(lines, new File('lines.svg'))
```

Use the specialized mappings for non-XY data:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.xchart.*
import java.time.LocalDate

Matrix scores = Matrix.builder().data(player: ['Ann', 'Bo'], speed: [0.8, 0.6], power: [0.5, 0.9], agility: [0.7, 0.4])
    .types(String, Number, Number, Number).build()
Matrix data = Matrix.builder().data(jan: [1, 2], feb: [3, 4], mar: [5, 7], x: [1, 2], y: [2, 5])
    .types([Number] * 5).build()
Matrix prices = Matrix.builder().data(
    date: [LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2)],
    open: [10, 11], high: [12, 13], low: [9, 10], close: [11, 12]
).types(LocalDate, Number, Number, Number, Number).build()

RadarChart.builder(scores).label('player').values('speed', 'power').build()
HeatmapChart.builder(data).values(['jan', 'feb', 'mar']).build()
CorrelationHeatmapChart.builder(data).seriesName('Correlation').columns('x', 'y').build()
OhlcChart.builder(prices).date('date').open('open').high('high').low('low').close('close').build()
```

OHLC `date(...)` columns may contain numbers, `java.util.Date`, `Instant`, `ZonedDateTime`, `OffsetDateTime`, `LocalDateTime`, `LocalDate` or `LocalTime` (the types XChart can convert; `Year`/`YearMonth` are rejected).
Since 0.5.0:
- Histogram series in one chart share bins covering their combined range. An explicit bin count applies to all of them.
- Correlation heatmaps use a fixed -1 (blue) to 1 (red) color scale. Assigning `style.theme` resets it to the XChart defaults.
- Bar and stick charts accept `java.util.Date` and `java.time` x values. Unless you set `style.datePattern`, a suitable pattern is chosen. Labels do not show fractions of a second, a local time skipped by daylight saving is shown moved later, and assigning `style.theme` clears the pattern.
- Exporting to a `File` writes exactly that path; include the extension in the name.

The legacy `create(...).addSeries(...)` APIs remain available for incremental or advanced configuration.
See the [tests](https://github.com/Alipsa/matrix/tree/main/matrix-xchart/src/test/groovy/test/alipsa/matrix/xchart) for more examples.

You can easily export to png, svg, pdf or swing using one of the exportXXX methods (or the `Plot` facade) but if you need something else you can always get the underlying XChart and use one of the encoders. E.g:
```groovy
import org.knowm.xchart.ChartEncoder

// chart is the one from the Line Chart example
new File('lines.eps').withOutputStream { out ->
  ChartEncoder.saveChart(chart.getXChart(), out, 'eps')
}
```

The Chart types supported are:
- [AreaChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/AreaChart.groovy)
  -  An area chart or area graph displays graphically quantitative data. It is based on an XY chart. It is usually used to compare two or more quantities over time. 
- [BarChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/BarChart.groovy)
  - A bar chart or bar graph is a chart or graph that presents categorical data with rectangular bars with heights or lengths proportional to the values that they represent.
- [BoxChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/BoxChart.groovy)
  - A box chart or box plot is a standardized way of displaying the distribution of data based on a five-number summary ("minimum", first quartile (Q1), median, third quartile (Q3), and "maximum").
- [BubbleChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/BubbleChart.groovy)
  - A bubble chart is a scatter plot in which a third dimension of the data is shown through the size of markers.
- [CorrelationHeatmapChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/CorrelationHeatmapChart.groovy)
  - A correlation heatmap chart is a graphical representation of the correlation matrix, where the values are represented by colors. It is used to visualize the correlation between different variables in a dataset.
- [HeatmapChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/HeatmapChart.groovy)
  - A heatmap is a 2-dimensional data visualization technique that represents the magnitude of individual values within a dataset as a color.
- [HistogramChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/HistogramChart.groovy)
  - A visual representation of the distribution of quantitative data.
- [LineChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/LineChart.groovy)
  - a type of chart that displays information as a series of data points called 'markers' connected by straight line segments.
- [OhlcChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/OhlcChart.groovy)
  - An open-high-low-close chart (OHLC) is a type of chart typically used in technical analysis to illustrate movements in the price of a financial instrument over time. Each vertical line on the chart shows the price range (the highest and lowest prices) over one unit of time, e.g., one day or one hour. 
- [PieChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/PieChart.groovy)
  - A pie chart (or a circle chart) is a circular statistical graphic which is divided into slices to illustrate numerical proportion.
- [RadarChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/RadarChart.groovy)
  - A radar chart is a graphical method of displaying multivariate data in the form of a two-dimensional chart of three or more quantitative variables represented on axes starting from the same point.
- [ScatterChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/ScatterChart.groovy)
  - a type of plot or mathematical diagram using Cartesian coordinates to display values for typically two variables for a set of data. If the points are coded (color/shape/size), additional variables can be displayed.
- [StickChart](https://github.com/Alipsa/matrix/blob/main/matrix-xchart/src/main/groovy/se/alipsa/matrix/xchart/StickChart.groovy)
  - A stick chart displays data points as vertical lines (sticks) extending from a baseline. It is useful for visualizing the distribution of data points along a category axis, similar to a bar chart but using lines instead of bars.
