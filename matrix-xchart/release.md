# Matrix XChart release history

## v0.5.0 (unreleased)
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- Upgrade org.knowm.xchart:xchart from 4.0.4 to 4.0.5. Visible changes: OHLC charts pad the x-axis so that edge candles are not clipped, logarithmic x-axis labels show data values, the x-axis line is no longer hidden by an `OutsideS` legend, the bar legend swatch is flipped when the axis max is zero, box plot quartiles change at whole-number ranks for the `NP` calculation method (not the default), and the xchart jar has its `Automatic-Module-Name` again.
- PDFBox now resolves to 3.0.8.
- Histogram series in one chart share bins covering their combined range. Previously they were drawn against the first series' x-axis. Adding a series with a different explicit bin count throws `IllegalArgumentException`.
- Correlation heatmaps use a fixed -1 to 1 color scale with diverging blue, white and red colors. Assigning `style.theme` afterwards resets it.
- breaking: file export writes exactly the given path. It no longer appends `.png`, `.svg` or `.pdf`, and no longer lowercases an existing extension.
- Bar and stick charts accept `java.time` x values, `java.util.Date` x values now render (a default date pattern is set), and null x values throw `IllegalArgumentException`.
- Histograms treat `NaN` as missing and reject infinite values.
- Heatmaps reject null and non-numeric values with an `IllegalArgumentException` naming the column and row, and a rejected series no longer changes `heatMapMatrix`.

## v0.4.0, 2026-09-22
- Add deferred Pict-like `builder(Matrix)` convenience APIs for Line, Area, Scatter, Bar, Stick, Box, Bubble, Histogram, Pie, Radar, Heatmap, CorrelationHeatmap, and OHLC charts.
  - Common chart builders support title, dimensions, mappings, and axis labels where XChart supports axes.
  - Specialized builders use explicit mappings for bubble sizes, histogram buckets, pie donuts, radar radii, heatmap values/labels, correlation columns, and OHLC fields.
- Add the `Plot` facade for PNG, SVG, PDF, Swing, and display operations.
- Preserve existing `create(...)`, `addSeries(...)`, per-chart export methods, and native XChart styling/customization through `getXChart()`.
- Add early validation for missing mappings, unknown/non-numeric columns, incompatible chart options, incomplete heatmap labels, and invalid OHLC date columns.
- Validate that heatmap and correlation-heatmap axis labels match the grid size; previously mismatched labels silently dropped cells or drew empty rows/columns. `CorrelationHeatmapChart.addSeries(String, List, List, List<List<Number>>)` now also rejects null or ragged data columns with a clear message instead of `NullPointerException`/`IndexOutOfBoundsException`.
- Accept numbers and the date/time types XChart can convert (`Date`, `Instant`, `ZonedDateTime`, `OffsetDateTime`, `LocalDateTime`, `LocalDate`, `LocalTime`) as OHLC x-values in `OhlcChart.addSeries` and the builder's `date(...)`; the manual `LocalDate` to `Date` conversion is no longer needed. Every x value is validated up front (no nulls, no unsupported types such as `Year`, no mixing of numeric and date/time values).
- `HeatmapChart.addAllToSeriesBy` throws `IllegalArgumentException` for an unknown column instead of `IndexOutOfBoundsException`.
- `ScatterChart.create(title, matrix, x, y, seriesCol)` now creates series in order of first appearance instead of hash order.
- `BoxChart.builder(...)` supports `xAxisTitle`/`yAxisTitle` (XChart box charts have axes).
- Line, Area and Scatter builders validate the x column consistently: numeric or the XChart-convertible date/time types listed above are accepted, anything else (including `Year`) fails at `build()` with a clear message.
- `CorrelationHeatmapChart` converts each column once and only computes the upper triangle; null values fail with a clear `IllegalArgumentException` instead of `NullPointerException`.
- Radar, Pie and Bubble charts report null/blank labels, null values and null columns with an `IllegalArgumentException` that names the column and row, instead of failing with `NullPointerException`, XChart's generic `Series name cannot be null or zero-length` message, or at render time.
- breaking: `HeatmapChart.heatMapMatrix` is now a documented read-only property; the generated `setHeatMapMatrix(Matrix)` is removed (it was overwritten by every `addSeries` call and never read), and the internal `numberArray` field is no longer exposed.
- Apply semi-transparent fills to builder-created area series so overlapping regions remain visible.
- Upgrade org.knowm.xchart:xchart from 4.0.2 to 4.0.4.

## v0.3.2, 2026-07-10
- Upgrade to xchart 4.0.2 (from 3.8.8)
  - `AbstractChart.getSeries(String)`/`getSeries()` now use xchart's new public `getSeries(String)`/`getSeriesCollection()` instead of the now package-private `getSeriesMap()`
  - `AbstractChart.setXLabel`/`setYLabel`/`getXLabel`/`getYLabel` now only apply to chart types that support axes (xchart moved `X/YAxisTitle` from `Chart` down to the new `AxesChart` subclass); calling them on `PieChart` or `RadarChart` is now a no-op (`getXLabel`/`getYLabel` return `null`) instead of silently storing an unused value
- Fix `HeatmapChart.addSeries(String, List<?> columnLabels, List<?> rowLabels, List<Column>)` passing the column/row labels to xchart in the wrong order, which dropped or mislabeled cells whenever the grid was not square

## v0.3.1, 2026-07-04
- Fix xchart correlation heatmap diagonal
- Handle undefined heatmap correlations
- Use BigDecimal.ONE and ZERO instead of 1G and 0G which must be coerced to BigDecimal.
- Fix CorrelationHeatmapChart auto-series so heatmap cells are labeled with the correct row/column pair for 3+ columns (previously off-diagonal cells showed the correlation of a different, mirrored column pair)

## v0.3.0, 2026-05-25
- fix histogram default bin calculation so Scott's rule is treated as a bin width and converted to a bucket count from the data range
- add clear validation for invalid histogram input and invalid heatmap shapes
- breaking: vector heatmap input whose value count is not evenly divisible by the requested column count now throws `IllegalArgumentException` instead of dropping trailing values
- heatmap auto-detection now requires the value count to have an integer square root; pass an explicit column count for rectangular heatmaps
- require a named matrix when using `HeatmapChart.addAllToSeriesBy`, avoiding null or fallback XChart series names
- align `OhlcChart.addSeries` with XChart's date-axis OHLC API and validate that x/open/high/low/close lists have equal lengths
- validate correlation heatmap column names and numeric column types before rendering, with clear `IllegalArgumentException` messages
- allow `LineChart.create(matrix)` and `AreaChart.create(matrix)` without explicit width and height, matching the other chart factories
- make chart `display()` safe to call from the Swing event dispatch thread
- enforce CodeNarc for the module after clearing existing main and test violations
- fix default series naming in XY charts to use the Y column name instead of the X column name, consistent with category charts
- fix ScatterChart GroovyDoc typo ("ChatterChart" → "ScatterChart")
- fix PieChart `getXchart()` method that shadowed the parent's `xchart` field access
- fix HeatmapChart local `numberArray` variable shadowing
- fix raw `List` types in CorrelationHeatmapChart and HeatmapChart method signatures
- make `numSeries` fields private in BubbleChart and RadarChart
- add missing `getTitle()` getter to AbstractChart
- add `exportPdf(File)` and `exportPdf(OutputStream)` to all chart types
- add `create(String title, Matrix, ...)` factory methods to all 12 chart types
- add `addAllSeries(String xCol, List<String> yCols)` bulk methods to XY and category charts
- add `addAllSeries()` to BoxChart for adding all numeric columns as series
- add closure-based `createDonut` to PieChart for custom donut styling
- extract `initChart()` helper in AbstractChart, removing ~12 lines of duplicated initialization from 10 chart classes
- HistogramChart now extends AbstractCategoryChart, eliminating duplicated constructor logic
- add GroovyDoc to all previously undocumented public methods

## v0.2.3, 2026-01-31
- add @CompileStatic to all 17 classes for performance and type safety (100% static compilation, no @CompileDynamic needed)
- complete empty test methods in HistogramChartTest (testDensityHistogram, testFrequencyHistogramCustom)
- add comprehensive GroovyDoc to all abstract classes (AbstractChart, AbstractXYChart, AbstractCategoryChart)
- add comprehensive edge case tests for improved test coverage
- replace Math calls with NumberExtension methods for idiomatic Groovy (Math.sqrt() → .sqrt())
- expand GroovyDoc on all public methods with detailed parameter descriptions and examples
- remove commented println debug statements
- fix IndexOutOfBoundsException in AbstractChart.makeFillTransparent() method
- fix multiple calculation issues in chart rendering
- update README version references and complete StickChart description

### Code Quality Achievements
- all chart classes now use @CompileStatic with full static type checking
- no @CompileDynamic fallbacks needed anywhere in codebase
- compile-time type safety across entire module
- maximum performance with no dynamic dispatch overhead

## v0.2.2, 2025-09-06
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-xchart/0.2.2/matrix-xchart-0.2.2.jar)
- upgrade to Groovy 5 for modern language features
- upgrade dependencies
- improve static compilation support

## v0.2.1, 2025-05-26
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-xchart/0.2.1/matrix-xchart-0.2.1.jar)
- add display method to MatrixXChart to display the chart in a Swing frame
- rename getXchart() to getXChart() and add it to MatrixXChart
- Add CorrelationHeatmapChart
- Allow stick chart weight and height to be omitted when creating a chart
- add javadocs to all charts and add chart descriptions to the readme

## v0.2.0, 2025-04-01
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-xchart/0.2.0/matrix-xchart-0.2.0.jar)
- add simple create method to ScatterChart to create a scatter chart with a single series.
- add MatrixXChart interface as the top level chart interface
- change setxLabel and setyLabel to setXLabel and setYLabel and return the chart instead of void

## v0.1, 2025-03-12
- Initial release
