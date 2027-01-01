# Matrix-charts Release History

## v0.7.0 (unreleased)
- Disambiguate GeomSpec Map constructor dispatch under Groovy 6.0.1.

- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- Upgrade dependencies:
  - com.github.weisj:jsvg 2.1.0 -> 2.2.1 (API dependency; exposed transitively to ggplot, pict, jupyter, and external applications). Includes thread-safe font caching and fixes for zero-width strokes and masked gradients.
- Ellipse statistics use the shared ggplot2-compatible robust/classical covariance, finite-sample radius, and corrected orientation. Groups with fewer than four observations are skipped.
- Polynomial smooth confidence bands use the fitted centered/scaled basis.
- KDE curves use unit-variance kernels and the corrected Scott bandwidth.

**Chart output and validation changes**

- Counted bars and histograms retain explicit groups or composite discrete color/fill series instead of pooling into the first series. A color/fill mapping forms series only if its scale is discrete or it has non-numeric values; as in ggplot2, numeric codes mapped to color/fill need `group` or a discrete scale to be split. Nulls, `NaN` and infinities are ignored when deciding. Strings are always discrete, even when they look numeric (so gg `factor()` mappings split), and now also get a discrete color scale by default.
- Tooltips on stacked layers report each segment's own `y` value rather than the segment midpoint.
- `geomBar()` and `geomHistogram()` (and gg `geom_histogram()`) stack multiple series by default. Use `position(CharmPositionType.IDENTITY)` to overlap them or `DODGE` to place them side by side; histograms now honour dodging.
- Areas draw a band between `ymin` and `ymax` only with stack or fill positions. Stacks use global first-appearance series order; explicit groups in SVG attributes/tooltips remain unchanged. COUNT/BIN composite inference does not change ALIGN or other stats' grouping rules.
- COUNT drops null x rows rather than merging them with empty-string categories; `0`, `false`, and `''` remain valid. Textual category identity is retained (`1` and `'1'` merge; decimal `1.0` remains distinct). Counts/percentages use valid unit observations; mapped weights remain unsupported.
- Counted bars use the first color/fill pair per category/series. Histograms and frequency polygons use the first valid pair per series across all bins, including empty bins, when explicit groups span multiple colors/fills.
- Histograms and frequency polygons accept numbers, decimal strings, and date/time x values. Text that is not a plain decimal (`'$5'`, `'1,000'`) is now ignored instead of being parsed leniently.
- Histogram grids cover all observations for explicit widths and aligned boundaries. Right/left closure now assigns edge values correctly, including the default right-closed behavior. Exact rational indices avoid spurious bins for recurring widths, and all series reuse identical stored edges/centers.
- Histogram `bins` defaults to 30 and must be an integer in `1..10_000`; binwidth must be positive and finite, boundary finite, and closed left/right (null uses defaults). Invalid parameters now throw `CharmValidationException`. Boundary alignment can expand a requested bin count; constant input uses one bin of supplied width or width 1. Bin metadata/tooltips retain decimal128 precision.
- Requests exceeding 10,000 bins or 100,000 bin-by-series output rows fail before grid/counter/output allocation. Output-budget errors from an early-stopped series scan report lower bounds.
- Stacked and normalized areas/histograms use their full lower/upper bounds instead of drawing overlapping shapes to stack midpoints. Areas use their existing ALIGN stat (or require already aligned IDENTITY input). Ribbon/area bounded polygon construction is shared.
- Histogram metadata-only zero bin edges are retained, explicit zero fallback barWidth produces no rectangle, and enabled histogram tooltips are emitted.
- Boxplot statistics and rendering retain zero-valued quartiles/whiskers and numeric centers; `coef: 0` is honored instead of being replaced with 1.5. Zero-valued summaries no longer suppress the whole boxplot.
- Shared JavaFX classifier selection now distinguishes macOS/Linux ARM64 and x64 JVMs using public OS properties. Windows x64 JVMs, including x64 emulation on Windows ARM64, use `win`. Unsupported JVMs (including native Windows ARM64 and 32-bit Windows) fail chart compile/test/doc/archive tasks at execution, including headless paths; configuration and unrelated modules remain usable. See [platform requirements](../docs/javafx-platforms.md).

## v0.6.0, 2026-09-22

This release corrects several rendering defects that change default output: bar/col charts now
always include zero on the y axis, stacked and interval geoms train the axis on their full extent,
`position: DODGE` works on discrete axes, and category labels that contain digits (`Q1`, `g1`)
stay discrete. Charts that previously relied on the old output may look different; see the
individual entries below.

**Behaviour changes**

- `PolygonBuilder.alpha(...)` / `geom polygon` `alpha` is now the **fill** opacity, rendered as
  `fill-opacity` instead of `opacity`, so a translucent polygon keeps an opaque outline, consistent
  with area, histogram, hex and density geoms and with ggplot2's `geom_polygon`. Polygons rendered
  with `alpha < 1` change appearance: their strokes are no longer faded. Set `color` to the fill
  colour (or `'none'`) to reproduce the previous fully faded look.
- Binned colour scales use equal-width bins sampled at gradient centres; steps2 honours
  midpoints, stepsN honours stops/bin counts, and fermenter preserves supplied palette entries.
- Discrete size and alpha scales interpolate their full endpoints, and size/alpha honour
  configured transforms and limits.
- `CharmRenderer.computeLayerData(chart)` exposes post-stat/position data per layer and facet
  panel without rendering.

- Scale-type inference uses strict numeric parsing, so category labels containing digits remain discrete.
- Positional scales include full geom/stat extents and a zero baseline for bar, col and histogram layers.
- Discrete-axis dodge separates bars; reverse and sqrt transforms produce correctly positioned data-space ticks.
- Negative stacks accumulate below zero, and fixed coordinates preserve their ratio in either direction.
- Continuous labels use tick-aware decimal precision and log labels use `Locale.ROOT`.
- Smooth, quantile, QQ, ECDF and summary-bin stats retain their series aesthetics and compute per series.
- JPEG quality is validated; transparent colour keywords respect the actual background; exporters safely release resources.
- `ColorScaleUtil.DEFAULT_COLORS` and `ColorScaleUtil.defaultPalette(n)` expose Charm's
  default discrete palette for integrations that partially override series colours.
- Continuous colour and fill scales honour `Scale.params['limits']`, including partial
  and reversed limits (including temporal limits), consistently with positional scales.
- A missing value on a layer that maps `fill` now uses that fill scale's `naValue`; layers
  without a fill mapping retain their normal fill fallback when another layer uses a fill scale.
- `TextBuilder.autoContrastFill()` selects black or white text from each datum's resolved
  fill colour, so text layers share the renderer's trained fill scale.
- `AnimationSpec.toCss()` now scopes animation selectors to the rendered SVG's `#charm-root`; Charm adds that root ID whenever animations or stylesheets are present. Consumers embedding the CSS in another SVG must provide the same root ID or remove the scope.
- Dependency upgrades
  - org.apache.pdfbox:pdfbox 3.0.7 -> 3.0.8
- Preserved Java source compatibility for `Charts.plot` and `Charts.chart` callers using `Map<String, List>`, while continuing to accept typed list maps.

## v0.5.0

This release unifies all charting APIs under the Charm rendering engine and removes legacy backends.
See [charm.md](docs/charm.md) for the Charm user guide and [ggPlot.md](ggPlot.md) for the gg API guide.

**Architecture**
  - Introduced `se.alipsa.matrix.charm` as the single rendering engine for all three charting APIs (Charm, gg, charts).
  - All chart rendering now produces SVG via gsvg. Export to PNG/JPEG/PDF/JavaFX/Swing goes through `se.alipsa.matrix.chartexport`.
  - The gg API (`se.alipsa.matrix.gg`) is preserved as a thin compatibility wrapper delegating to Charm.
  - The pictura API (`se.alipsa.matrix.pict`) is backed by Charm via `CharmBridge`. Use `Plot` as its PICT-facing export helper.
  - `Plot.png()` no longer requires JavaFX toolkit initialization.

**Breaking Changes**
  - **`se.alipsa.matrix.charts.charmfx` removed.** Deleted classes: `CharmChartFx`, `ChartPane`, `LegendPane`, `PlotPane`, `TitlePane`, `Position`, `HorizontalLegendPane`, `VerticalLegendPane`. Use Charm core + `chartexport` instead.
  - **`Plot.jfx()` return type changed** from `javafx.scene.chart.Chart` to `javafx.scene.Node`. Code using `view()` or similar methods that accept `Node` is unaffected.
  - **Legacy backend packages removed:** `se.alipsa.matrix.charts.jfx`, `se.alipsa.matrix.charts.swing`, `se.alipsa.matrix.charts.png`, `se.alipsa.matrix.charts.svg`, and `se.alipsa.matrix.charts.util.StyleUtil`. Use `chartexport` classes (`ChartToPng`, `ChartToJfx`, `ChartToSwing`, `ChartToJpeg`, `ChartToImage`) instead.
  - **`org.knowm.xchart:xchart` dependency removed.** If you depended on xchart transitively, add it directly.
  - Public builder APIs now prefer typed overloads for mapping, layer `stat`, layer `position`, `fontface`, bin counts, and segment/curve arrows. Unsupported argument types now fail earlier through Groovy method dispatch instead of broad `Object` catch-all methods.
  - **`ExportFormat.fromExtension()` now throws for unknown or empty extensions.** Previously any unrecognized extension silently returned SVG; now it throws `IllegalArgumentException` listing the supported extensions. Extensionless files (no dot) still default to SVG. Update any code that relied on the old silent-SVG fallback.
  - **`PlotGrid` constructor now validates inputs eagerly.** Null chart entries, mismatched weight-list sizes, and null/zero/negative individual weight values now throw `IllegalArgumentException` at construction time instead of being silently patched by the renderer.
  - **Faceted plots reject layer-specific data.** Combining `geomXxx().data(matrix)` with a non-`NONE` facet spec now throws `CharmValidationException` at `build()` time. Layer-specific data with facets was previously accepted but produced misleading charts.

**New Features**
  - Charm closure DSL for idiomatic Groovy chart specifications (`Charts.plot(data) { ... }`).
  - Immutable compiled chart models (`Chart`) with deterministic lifecycle (spec -> build -> render).
  - Typed column references via `col` proxy (`col.name`, `col['name']`).
  - `@CompileStatic` support throughout Charm core.
  - Charm export overloads added to the chartexport classes.
  - `ChartToPdf.export(String, File)` and `ChartToPdf.export(String, OutputStream)` now accept raw SVG XML strings, matching the PNG export API.
  - `PlotGrid.writeTo(File, int, int)` and `PlotGrid.writeTo(String, int, int)` now export grid layouts with explicit output dimensions.
  - Segment and curve geoms now support rendered arrowheads through `ArrowSpec.start(...)`, `ArrowSpec.end(...)`, and `ArrowSpec.both(...)`.
  - Charm `stylesheet(String)` injects raw CSS into rendered SVG, and PICT `Style.css` now uses that path.
  - `verifyGgRegression` Gradle task for pre-merge gg test regression gating.
  - `ChartToSvg.export(Svg, File)`, `export(Svg, OutputStream)`, and `export(Svg, Writer)` allow writing an already-rendered `Svg` without re-rendering the chart.
  - `ChartToPng.export(Svg, File, Number scale)` and `export(Svg, OutputStream, Number scale)` export PNG at an explicit scale factor relative to the SVG's natural size.
  - All file-based exporters (`ChartToSvg`, `ChartToPng`, `ChartToPdf`, `ChartToJpeg`) now create missing parent directories automatically; `chart.writeTo(…)` and `plotGrid.writeTo(…)` are consistent across all formats.
  - `Charts.plot(Map)` and `chart(Map)` now accept `Map<String, ? extends List<?>>`, removing raw-type friction when passing typed column maps from Java or `@CompileStatic` Groovy.

**Compatibility and Rendering Fixes**
  - PDF export now closes partially-created PDF documents if image embedding fails, and PDF page sizes now convert screen pixels to PDF points at 96 DPI.
  - `Chart.render()` now preserves an existing `CharmRenderException` instead of wrapping it in a second `CharmRenderException`.
  - Temporal scale fallbacks and spatial geometry parse fallbacks now emit logger diagnostics instead of failing silently.
  - Legacy PICT `AxisScale`, `Style.yLabels`, and `Style.css` settings are applied by the Charm bridge.
  - Legacy histogram bin counting preserves exact internal bin boundaries and rounds labels only for display.
  - Facet composite keys now correctly distinguish `null` from the string `"null"` and from values containing the `` separator; each distinct combination of facet variable values produces exactly one panel.
  - Column validation in `PlotSpec` now checks each layer's mapping against the matrix that layer actually uses (layer-specific or root), so valid layer-local columns are no longer rejected because they are absent from an unused root matrix.
  - `Chart.layers` getters (`geomSpec`, `statSpec`, `positionSpec`, `scales`) now return defensive copies; mutating the returned objects does not affect subsequent renders or reads.

**Documentation**
  - Added [charm.md](docs/charm.md) with comprehensive Charm DSL guide and migration notes.
  - Updated [README.md](README.md) to position Charm as the core API.
  - Updated [ggPlot.md](docs/ggPlot.md) with charm-backed implementation note.
  - Refreshed `examples/charm/SimpleCharmChart.groovy` to use the new Charm DSL.

## v0.4.0, 2026-01-31

This release introduces a ggplot2-style charting module. See [ggPlot.md](ggPlot.md) for more details.

**API and Architecture Improvements**
  - Refactored the ChartBuilder API to use setLegend, setGridLines, setTitle, setSubTitle, setCoordinateSystem, and a new setStyle method instead of multiple add* methods, making the API more consistent and extensible (ChartBuilder.groovy).
  - Introduced a new Style class and made Title and SubTitle extend a new abstract Text class, improving the internal structure and potential for future styling features (Style.groovy, Title.groovy, SubTitle.groovy, Text.groovy).
  - GGplot class is the entrace point for the ggplot2 inspired chart api.
  - Annotated the classes with @CompileStatic for performance and type safety.

**Dependency and Version Updates**
  - Updated the matrix-charts version to 0.4.0-SNAPSHOT in both build.gradle and the BOM, signaling a breaking or significant feature release (build.gradle, bom.xml). [1] [2]
  - Upgraded the gsvg dependency from 0.2.0 to 1.0.0 and changed its scope from implementation to api to ensure consumers get the correct version transitively (build.gradle).
  - Commented out the jfreechart dependency, indicating a shift in chart rendering strategy (build.gradle).

**Examples and Usage**
  - Added a new Groovy example script demonstrating how to create a scatter plot with a regression line using the updated API and dependencies (scatterWithRegressionLine.groovy).

## v0.3.1, 2025-07-19
- Upgrade dependencies
  - org.jfree:jfreechart [1.5.5 -> 1.5.6]

Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-charts/0.3.1/matrix-charts-0.3.1.jar)

## v0.3.0, 2025-04-01
- Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-charts/0.3.0/matrix-charts-0.3.0.jar)
- 
- enable fluent interaction

## v0.2, 2025-03-12
- require JDK 21

## v0.1, 2025-02-16
- initial release
