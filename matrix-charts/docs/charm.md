# Charm Guide

A comprehensive guide to using the `se.alipsa.matrix.charm` package for creating data visualizations in Groovy.

## Table of Contents
- [Introduction](#introduction)
- [Differences from ggplot2](#differences-from-ggplot2)
- [Current Limitations](#current-limitations)
- [Quick Start](#quick-start)
- [Core Concepts](#core-concepts)
- [DSL Reference](#dsl-reference)
- [Layers and Geoms](#layers-and-geoms)
- [Scales](#scales)
  - [Per-Layer Scales](#per-layer-scales)
- [Themes](#themes)
- [Faceting](#faceting)
- [Coordinate Systems](#coordinate-systems)
- [Labels and Annotations](#labels-and-annotations)
- [Animations](#animations)
- [Multi-plot Composition](#multi-plot-composition)
- [Lifecycle](#lifecycle)
- [Output Formats](#output-formats)
- [Static Compilation](#static-compilation)
- [Relationship to gg and charts APIs](#relationship-to-gg-and-charts-apis)
- [Migration Guide](#migration-guide)

## Introduction

Charm is the core Grammar of Graphics engine for matrix-charts. It provides a Groovy-native DSL for building chart specifications that compile into immutable chart models and render to SVG.

There is one engine powering all three charting APIs in matrix-charts:

- **Charm** -- idiomatic Groovy closure DSL (this guide)
- **[gg](ggPlot.md)** -- ggplot2-compatible wrapper for R migration
- **charts** -- familiar chart-type-first API (AreaChart, BarChart, etc.)

All three APIs produce the same SVG output through the Charm renderer.

### Key Features
- Closure-based DSL with `@CompileStatic` support
- Immutable compiled chart models (thread-safe after `build()`)
- Deterministic lifecycle: specification -> compilation -> rendering
- String-based aesthetic mappings (column names as strings)
- SVG output via gsvg, exportable to PNG, JPEG, JavaFX, and Swing

## Differences from ggplot2

Charm intentionally keeps a few behavior differences that are useful in Groovy-first workflows:

- Categorical axes preserve encounter order from data by default instead of reordering alphabetically.
- `xlim`/`ylim` clamp values at boundaries in rendering instead of dropping out-of-range rows.
- Legend and guide APIs are available directly in Charm core (`guides { ... }`, `GuideSpec` factories) without requiring gg wrappers.

## Current Limitations

- Date/time/datetime transforms are available (`date()`, `time()`, `datetime()`), including interval specs like `dateBreaks` / `timeBreaks`.
- Temporal ergonomics are still evolving; for advanced control use scale params (`dateFormat`, `timeFormat`, `zoneId`, `dateBreaks`, `timeBreaks`) explicitly.

## Quick Start

### Dependencies

```groovy
implementation(platform('se.alipsa.matrix:matrix-bom:2.6.0'))
implementation 'se.alipsa.matrix:matrix-core'
implementation 'se.alipsa.matrix:matrix-charts'
implementation 'se.alipsa.matrix:matrix-stats'
```

### Your First Chart

```groovy
import static se.alipsa.matrix.charm.Charts.plot
import se.alipsa.matrix.datasets.Dataset

def chart = plot(Dataset.mpg()) {
  mapping {
    x = 'cty'
    y = 'hwy'
    color = 'class'
  }
  layers {
    geomPoint().size(2).alpha(0.7)
    geomSmooth().method('lm')
  }
  labels {
    title = 'City vs Highway MPG'
    x = 'City MPG'
    y = 'Highway MPG'
  }
}.build()

chart.writeTo('mpg_chart.svg')
```

### Rendering and Exporting

```groovy
import se.alipsa.groovy.svg.Svg
import se.alipsa.matrix.chartexport.ChartToPng

// Render to SVG object (default 800x600)
Svg svg = chart.render()

// Render at custom dimensions
Svg svg = chart.render(640, 420)

// Write to SVG file
chart.writeTo('chart.svg')

// Export to PNG
ChartToPng.export(chart, new File('chart.png'))
```

## Core Concepts

### The Grammar of Graphics

Charm follows the Grammar of Graphics approach where plots are built by composing layers of specification:

```groovy
plot(data) {
  mapping { ... }   // Aesthetic mappings (data -> visual properties)
  layers { ... }    // Geometric objects (how to display)
  scale { ... }     // Scale transformations (data -> coordinates)
  theme { ... }     // Visual styling
  facet { ... }     // Multi-panel layout
  coord { ... }     // Coordinate system
  labels { ... }    // Titles and labels
  annotate { ... }  // Annotations
}
```

### DSL Grammar Rules

Charm uses two syntax forms depending on context:

**Rule 1 -- Inside closures: use property assignment (`=`)**

```groovy
mapping {
  x = 'cty'        // correct
  y = 'hwy'        // correct
}
```

**Rule 2 -- Outside closures: use named arguments (`:`)**

```groovy
spec.mapping(x: 'cty', y: 'hwy')   // correct
spec.addLayer(geomPoint().size(2))
```

Mixing these forms (colon syntax inside closures) will silently fail. The closure form creates property assignments, not map entries.

### Column References

Column references use string column names inside `mapping {}` blocks:

```groovy
mapping {
  x = 'cty'
  y = 'hwy'
  color = 'class'
}
```

You can also look up column names from the data by index:

```groovy
mapping {
  x = data[0].name    // first column name
  y = data[1].name    // second column name
}
```

## DSL Reference

### Entry Points

```groovy
import static se.alipsa.matrix.charm.Charts.plot
import static se.alipsa.matrix.charm.Charts.chart  // alias for import conflicts

// Closure DSL (primary)
PlotSpec spec = plot(data) {
  mapping { x = 'x'; y = 'y' }
  layers { geomPoint() }
}

// Programmatic (for @CompileStatic)
import se.alipsa.matrix.charm.geom.PointBuilder

PlotSpec spec = plot(data)
spec.mapping(x: 'x', y: 'y')
spec.addLayer(new PointBuilder().size(2))
```

### Aesthetics (Mappings)

Map data columns to visual properties. Every value in a `mapping {}` block is a **column name** from your data matrix:

```groovy
mapping {
  x = 'x_column'         // x position
  y = 'y_column'         // y position
  color = 'category'     // point/line color (mapped from column values)
  fill = 'fill_column'   // area fill color (mapped from column values)
  size = 'size_column'   // point/line size
  shape = 'shape_column' // point shape
  group = 'group_column' // grouping variable
}
```

For example, `color = 'class'` means "read values from the `class` column and assign a distinct color to each unique value." The color scale is chosen automatically:

- **Categorical data** (strings) -- each unique value gets a distinct color from a discrete palette
- **Numeric data** -- values are interpolated along a gradient

This is different from setting a **literal color** on a layer (see [Layer Parameters](#layer-parameters) below).

## Layers and Geoms

### Builder DSL

Layers are added inside a `layers {}` block using fluent builder methods:

```groovy
plot(data) {
  mapping { x = 'x'; y = 'y' }
  layers {
    geomPoint()                 // scatter plot
    geomLine()                  // line plot
    geomSmooth().method('lm')   // regression / smoothed line
    geomTile()                  // heatmap tiles
    geomArea()                  // filled area
    geomPie()                   // pie chart
  }
}
```

### Layer Parameters

Configure layers using fluent builder methods. Unlike `mapping {}`, values here are **literal** -- `fill('#336699')` sets all points to that color, rather than mapping from data:

```groovy
layers {
  geomPoint().size(3).alpha(0.5).fill('#336699')
  geomSmooth().method('lm')
  geomHistogram().bins(4).fill('#cc6677')
}
```

Layer params take priority over mapped aesthetics: if both `mapping { fill = 'status' }` and `geomCol().fill('#336699')` are present, the literal layer param wins. This matches ggplot2 behavior.

### Counted Series and Histogram Bins

`geomBar()` counts one observation per non-null x value. Categories use their textual identity:
integer `1` and string `'1'` count together, while decimal `1.0` is category `'1.0'`. Missing x
values are dropped; `0`, `false`, and the empty string remain valid categories. Percentages use
the total number of counted observations, excluding dropped rows.

For COUNT and BIN statistics, an explicit `group` mapping controls series identity. Otherwise,
the combination of discrete color and fill mappings identifies each series. A mapping is discrete
if its scale is discrete or it has non-numeric values (strings count as non-numeric, even when they look like numbers), so numeric codes need `group` or a discrete
scale such as `scale { fill = Scale.brewer() }` to be split into series.

`geomBar()` and `geomHistogram()` stack multiple series by default. Use
`position(CharmPositionType.DODGE)` to place them side by side, or
`position(CharmPositionType.IDENTITY)` to overlap them. Explicit group values remain
unchanged in `data-group` attributes and tooltip values; inferred series keys remain internal.
Categories and series use their first valid appearance in the layer. The same series order is
used at every category/bin for stacking; `reverse: true` reverses that order.

When an explicit group merges observations with different colors/fills, counted bars use the
first observation's color/fill pair within each category/series. Histograms use one pair from
the series' first valid observation in the layer for **every** bin, including empty bins;
frequency polygons use that same representative pair. Null components are retained. For
separate fills to remain separate series, omit the overriding group or map distinct groups.
COUNT and BIN currently ignore mapped `weight`: every valid observation contributes one.
Weighted counting is not supported by these statistics.

Histogram parameters can be supplied with fluent setters or `.params(...)`; explicit stat
parameters take precedence over layer parameters:

| Parameter | Default | Meaning and validation |
| --- | --- | --- |
| `bins` | `30` | Integer target count in `1..10_000`; absent/null uses the default. Invalid values fail even when binwidth overrides bins. |
| `binwidth` | `null` | Positive finite width; overrides bins. Zero, negative, nonfinite, and nonnumeric values fail. |
| `boundary` | `null` | Finite numeric grid anchor. Without an anchor a nonconstant grid starts at the input minimum. Negative offsets use mathematical floor. |
| `closed` | `'right'` | `'right'` assigns interior edges to the lower bin; `'left'` assigns them to the upper bin. Both outer edges are included. Absent/null uses right; other values fail. |

Each series uses the **same stored edges and centers**, including their BigDecimal scale.
Empty bins are retained. Density is count divided by that series' observation count and the
actual interval width. Bin counts/indices are computed using exact rational arithmetic;
stored recurring-decimal edges/centers use decimal128 precision. In bins mode without an
anchor, the first and last edges are the original minimum and maximum exactly. Metadata,
`data-x`, and tooltip values retain stored precision, so long decimals can appear. Axis labels
keep their usual concise formatting.

With both bins and boundary, the original range/count defines the nominal width and alignment
may add bins rather than widen them. For `[0, 10]`, `bins: 5`, `boundary: 1`, width is `2` and
edges are `[-1, 1, 3, 5, 7, 9, 11]` (six bins). For `[1, 2]`, `bins: 3`, `boundary: 0`, exact
indices give three bins starting at `1`, ending at `2`, with interior edges `4/3` and `5/3`.
Without a boundary, bins mode keeps exactly the requested count for nonconstant input.

Constant input uses one bin regardless of bins. Its width is binwidth or `1` by default.
Without a boundary it is centered on the value (`[5]` gives `[4.5, 5.5]`; width `0.1` gives
`[4.95, 5.05]`). With a boundary it follows the same floor-alignment rule as nonconstant data:
value `5`, width `0.1`, boundary `5` gives `[5, 5.1]` for either closure. Empty/all-invalid
input gives no bins, but supplied parameters are still validated.

Besides numbers and decimal strings, x can be a date or time (`LocalDate`, `LocalDateTime`,
`Instant`, `java.util.Date` and similar). These are binned as numbers: epoch days for
`LocalDate`, seconds of day for `LocalTime`, and epoch milliseconds for the others, so
`binwidth` is expressed in that unit (`binwidth: 7` is one week of `LocalDate` values).
Other text, such as `'$5'` or `'1,000'`, is ignored.

A layer is limited to **10,000 bins** and **100,000 bin-by-series output rows**. Supplied bins,
width-derived counts, and boundary-expanded counts are checked before grid/counter/output
allocation. Excessive requests throw `CharmValidationException`; they are not silently reduced.
A stopped series scan reports a lower bound, such as “at least 110,000 rows (10,000 bins × at
least 11 series) exceeds 100,000”.

Complete example, with `[0, 5]` producing counts `[1, 0, 1]` over edges `[0, 2, 4, 6]`:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.charm.Chart
import se.alipsa.matrix.charm.render.CharmRenderer
import static se.alipsa.matrix.charm.Charts.plot

Matrix data = Matrix.builder().data(value: [0, 5]).build()
Chart chart = plot(data) {
  mapping(x: 'value')
  layers {
    geomHistogram().params(binwidth: 2, boundary: 0, closed: 'right').tooltip('{x}: {y}')
  }
}.build()
assert new CharmRenderer().computeLayerData(chart)[0].data*.y == [1, 0, 1]
chart.writeTo('build/histogram.svg')
chart.writeTo('build/histogram.png')
```

For `[0, 1, 2]` with two bins, right closure gives `[2, 1]`; left closure gives `[1, 2]`.
To change closure, replace the example's params with `bins: 2, closed: 'left'` and use those
three input values.

### Stacked Areas and Histograms

![Counted series, histograms, stacked areas, and a zero-whisker boxplot](images/v070-polish.png)

Stacked and normalized (`FILL`) geometries use their full lower/upper bounds. Two series with
values `4` and `6` occupy `0–4` and `4–10`; FILL occupies `0–0.4` and `0.4–1`. Negative values
accumulate separately below zero. Identity areas/histograms retain a zero baseline, also when `ymin`/`ymax` columns are mapped.

`geomArea()` defaults to ALIGN, interpolating series onto shared x values before positioning.
An explicit IDENTITY stat requires already aligned data; it does not interpolate missing x
values. Composite color/fill inference described above applies only to COUNT/BIN. ALIGN and
other existing statistics retain explicit-group, then color, then fill precedence: map an
explicit series group for areas sharing color but having different fills.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.charm.CharmPositionType
import static se.alipsa.matrix.charm.Charts.plot

Matrix data = Matrix.builder().columnNames('x', 'y', 'series')
    .rows([[0, 4, 'a'], [2, 4, 'a'], [0, 6, 'b'], [1, 6, 'b'], [2, 6, 'b']]).build()
def chart = plot(data) {
  mapping(x: 'x', y: 'y', group: 'series', fill: 'series')
  layers { geomArea().position(CharmPositionType.STACK) }
}.build()
chart.writeTo('build/stacked-area.svg')
```

Boxplot numeric zero values are valid: `geomBoxplot().params(coef: 0)` uses quartile whisker
fences instead of the default coefficient `1.5`. Zero-valued whiskers and numeric centers are
retained.

### Segment and Curve Arrows

`geomSegment()` and `geomCurve()` support SVG arrow markers through `ArrowSpec`:

```groovy
import se.alipsa.matrix.charm.ArrowSpec

plot(data) {
  mapping {
    x = 'x'
    y = 'y'
    xend = 'x2'
    yend = 'y2'
  }
  layers {
    geomSegment().arrow(ArrowSpec.end(8, 6)).color('#336699')
    geomCurve().arrow(ArrowSpec.both(7, 5)).curvature(0.25)
  }
}
```

Use `ArrowSpec.start(...)`, `ArrowSpec.end(...)`, or `ArrowSpec.both(...)` to choose
the endpoint markers. Length and width are SVG user-unit pixels. Pass `false` as the
third argument for an open arrowhead, for example `ArrowSpec.end(8, 6, false)`.

### Style Callbacks

For per-datum conditional styling, use the `style {}` callback on a layer. The callback receives a `Row` from the original data matrix and a mutable `StyleOverride` object:

```groovy
def chart = plot(data) {
  mapping { x = 'month'; y = 'pct' }
  layers {
    geomCol().fill('#2ecc71').style { row, s ->
      if (row['pct'] < 50) s.fill = '#e74c3c'
      if (row['month'] == 'February') s.color = 'yellow'
    }
  }
}.build()
```

Available override properties: `fill`, `color`, `alpha` (BigDecimal), `size` (BigDecimal), `shape` (String), `linetype` (String).

Style callback overrides have the highest priority in the resolution chain:

```
1. Style callback override  (style { row, s -> s.fill = 'red' })
2. Layer param              (geomCol().fill('#336699'))
3. Mapped aesthetic + scale (mapping { fill = 'status' })
4. Default                  ('#1f77b4')
```

**Note:** Style callbacks require that the original data row is preserved, so they work with geoms that use stat=IDENTITY (e.g., `geomCol()`, `geomPoint()`, `geomLine()`). Geoms with aggregating stats (e.g., `geomBar()` with stat=COUNT) produce synthetic data that does not retain per-row metadata.

### Tooltips

Charm can emit SVG tooltips via `<title>` elements on rendered geom primitives.

Tooltip output is off by default unless:
- you map a tooltip aesthetic (`mapping { tooltip = 'columnName' }`), or
- you enable it on a layer with `tooltip(true)` or `tooltip('template ...')`.

#### Tooltip mapping

```groovy
plot(data) {
  mapping { x = 'x'; y = 'y'; tooltip = 'details' }
  layers { geomPoint() }
}
```

#### Layer template

Template placeholders use `{columnName}` and can also reference mapped fields like `{x}` and `{y}`:

```groovy
plot(data) {
  mapping { x = 'month'; y = 'value' }
  layers {
    geomCol().tooltip('Month {month}: {value}')
  }
}
```

#### Enable/disable behavior

- `tooltip(true)` enables tooltips and falls back to auto-generated row text when no mapping/template exists.
- `tooltip(false)` disables tooltips for that layer, even if `mapping { tooltip = ... }` is set.

Tooltips are emitted as SVG `<title>` children, so they are shown by browsers/SVG viewers on hover.

### Large Dataset Helpers

Use sampling when plotting very large datasets where full-point rendering is expensive.

```groovy
plot(data) {
  mapping { x = 'x'; y = 'y' }
  layers {
    geomPointSampled(n: 10000, seed: 42, method: 'random')
  }
}
```

You can also override stat explicitly on any layer:

```groovy
layers {
  geomPoint()
      .stat('sample')
      .params(n: 5000, method: 'systematic')
}
```

Sampling parameters:
- `n` sample size (default `10000`)
- `seed` optional deterministic seed
- `method` `random` or `systematic`

### Programmatic addLayer()

For `@CompileStatic` or dynamic layer creation, use `addLayer()` with builder instances:

```groovy
import se.alipsa.matrix.charm.geom.PointBuilder
import se.alipsa.matrix.charm.geom.SmoothBuilder

plot(data) {
  mapping(x: 'x', y: 'y')
  addLayer(new PointBuilder().size(2).alpha(0.7))
  addLayer(new SmoothBuilder().method('lm'))
}
```

Available geom builders: `PointBuilder`, `LineBuilder`, `BarBuilder`, `ColBuilder`, `TileBuilder`,
`HistogramBuilder`, `BoxplotBuilder`, `SmoothBuilder`, `AreaBuilder`, `PieBuilder`, `DensityBuilder`,
`ViolinBuilder`, `TextBuilder`, `LabelBuilder`, `SegmentBuilder`, `HlineBuilder`, `VlineBuilder`,
`AblineBuilder`, `RibbonBuilder`, `ErrorbarBuilder`, `ErrorbarhBuilder`, `PathBuilder`, `StepBuilder`,
`JitterBuilder`, `RugBuilder`, `ContourBuilder`, `HexBuilder`, `Bin2dBuilder`, `RasterBuilder`,
`DotplotBuilder`, `FunctionBuilder`, `CurveBuilder`, `RectBuilder`, `CrossbarBuilder`,
`LinerangeBuilder`, `PointrangeBuilder`, `FreqpolyBuilder`, `QqBuilder`, `QqLineBuilder`,
`QuantileBuilder`, `CountBuilder`, `PolygonBuilder`, `MapBuilder`, `Density2dBuilder`,
`Density2dFilledBuilder`, `ContourFilledBuilder`, `SpokeBuilder`, `MagBuilder`, `ParallelBuilder`,
`LogticksBuilder`, `BlankBuilder`, `RasterAnnBuilder`, `SfBuilder`, `SfLabelBuilder`, `SfTextBuilder`,
`CustomBuilder`.

### Layer-Level Aesthetics

Layers can override plot-level aesthetics:

```groovy
plot(data) {
  mapping { x = 'x'; y = 'y' }
  layers {
    geomPoint()
    geomPoint().inheritMapping(false).mapping(x: 'other_x', y: 'other_y')
  }
}
```

### Fill-Aware Text Contrast

`geomText().autoContrastFill()` chooses black or white text from each datum's resolved
fill colour. Map `fill` on the text layer or the inherited plot mapping; it takes
precedence over `color(...)` and defaults to off.

```groovy
plot(data) {
  mapping { x = 'x'; y = 'y'; label = 'value'; fill = 'value' }
  layers {
    geomTile()
    geomText().autoContrastFill()
  }
  scale { fill = colorGradient('#132B43', '#56B1F7') }
}
```

## Scales

### Built-in Transforms

```groovy
scale {
  x = log10()       // logarithmic x-axis
  y = sqrt()        // square root y-axis
  x = reverse()     // reversed axis
  x = date()        // date axis (epoch-millis internal)
  x = datetime()    // datetime axis (epoch-millis internal)
  x = time()        // time-of-day axis (millis since midnight internal)
  color = continuous()
  fill = discrete()
}
```

### Manual Color Scales

Assign specific colors to data values:

```groovy
scale {
  // Named map: value -> color
  fill = manual(['below': '#e74c3c', 'above': '#2ecc71'])

  // Or a list of colors (assigned in order)
  color = manual(['#e41a1c', '#377eb8', '#4daf4a'])
}
```

### Guide Chaining on Scales

Inside `scale {}` you can use color convenience methods and attach guide specs directly:

```groovy
scale {
  color = colorBrewer('Set1').guide(none())
  fill = colorGradient('#ffffff', '#ff0000').guide(colorbar(title: 'Value'))
}
```

Scale-attached guides are promoted into `guides` at build time. If both are set, explicit
`guides { ... }` entries win for the same aesthetic.

```groovy
scale {
  color = colorBrewer('Set1').guide(none())
}
guides {
  color = legend()   // overrides scale-attached none()
}
```

### Custom Transforms

```groovy
scale {
  x = custom('doubler',
    { BigDecimal v -> v * 2 },    // forward
    { BigDecimal v -> v / 2 }     // inverse
  )
}
```

### Per-Layer Scales

Individual layers can override the global scale for any aesthetic. This enables multiple
layers in the same chart to use different color palettes, transforms, or size mappings.

#### DSL Usage

Use the `scale` method on a layer builder to set per-layer overrides:

```groovy
plot(data) {
  mapping { x = 'x'; y = 'y'; color = 'group' }
  layers {
    geomPoint().scale('color', Scale.manual([A: '#FF0000', B: '#00FF00']))
    geomLine().scale('color', Scale.manual([A: '#0000FF', B: '#FFFF00']))
  }
}.build()
```

Or use the closure DSL for multiple overrides at once:

```groovy
layers {
  geomPoint().scale {
    color Scale.manual([A: 'red', B: 'blue'])
    x Scale.transform('log10')
  }
}
```

#### Resolution Order

When resolving a mapped aesthetic, the renderer checks in this order:

1. **Style callback** -- per-datum override (highest priority)
2. **Layer parameter** -- literal value on the layer builder
3. **Per-layer scale** -- trained from layer data only
4. **Global scale** -- trained from all layers
5. **Default** -- built-in fallback

#### Supported Aesthetics

Per-layer overrides are supported for all aesthetic channels: `x`, `y`, `color`, `fill`,
`size`, `shape`, `alpha`, and `linetype`.

#### Axis Behavior (v1)

In the current version, axis ticks and labels always reflect the **global** scale. Per-layer
positional overrides (x/y) change how data points are mapped to pixel space within that
layer, but the axis remains global. A warning is logged when a per-layer positional scale
diverges significantly from the global axis.

**Caveat:** Using divergent positional transforms (e.g., log10 on one layer, linear on
another) produces valid pixel positions per layer, but the axis labels may be misleading
for one of the layers. For truly independent axes, consider using separate charts in a
grid layout.

#### Split Legends

When a layer overrides a non-positional aesthetic (color, fill, size, etc.), a separate
legend section is rendered for that layer. The legend title defaults to
`"<aesthetic> (layer N)"` unless the per-layer scale has a `name` parameter set.

#### gg Compatibility

The gg API supports the same feature via `new_scale_color()` and `new_scale_fill()` markers:

```groovy
import static se.alipsa.matrix.gg.GgPlot.*

def chart = ggplot(data, aes(x: 'x', y: 'y', color: 'grp')) +
    geom_point() +
    scale_color_manual(values: [A: '#FF0000', B: '#00FF00']) +
    new_scale_color() +
    geom_point() +
    scale_color_manual(values: [A: '#0000FF', B: '#FFFF00'])
```

Scales before any marker are global. After a `new_scale_color()` marker, the next
`scale_color_*()` call applies to the preceding layer as a per-layer override.

## Themes

Configure visual styling with flat property setters:

```groovy
import se.alipsa.matrix.charm.LegendPosition
import se.alipsa.matrix.charm.LegendDirection

theme {
  legendPosition = TOP          // LegendPosition: RIGHT, LEFT, TOP, BOTTOM, NONE
  legendDirection = HORIZONTAL  // LegendDirection: VERTICAL, HORIZONTAL
  axisLineWidth = 0.75
  textSize = 12
  textColor = '#333333'
  gridColor = '#eeeeee'
  baseFamily = 'sans-serif'
  baseSize = 11
}
```

You can also set legend position with a top-level shorthand:

```groovy
legendPosition(LegendPosition.TOP)

// Or with absolute [x, y] coordinates:
legendPosition([100, 200])
```

If both shorthand and `theme { legendPosition = ... }` are used, the last call wins.
Setting an enum position clears any previously set coordinates, and vice versa.

### Where do colors go? Mapping vs Scale vs Theme vs Layer

Colors appear in four places, each with a distinct role:

| Where | What it controls | Example |
|-------|-----------------|---------|
| **mapping** | Which column drives the color | `color = 'class'` |
| **scale** | How data values translate to specific colors | `fill = manual(['low': '#e74c3c'])` |
| **theme** | Styling of non-data elements (background, grid, axes) | `gridColor = '#eeeeee'` |
| **layer** | A constant color for all elements in a layer | `geomBar().fill('#336699')` |

Think of it this way:
- **mapping** answers *"color varies by what?"*
- **scale** answers *"which colors represent which values?"*
- **theme** answers *"what does the chart chrome look like?"*
- **layer parameter** answers *"make everything in this layer one color"*

For example, to color bars by a `status` column with specific colors:

```groovy
mapping { fill = 'status' }             // 1. map fill to data
scale { fill = manual(['ok': 'green', 'bad': 'red']) }  // 2. assign colors
theme { gridColor = '#f0f0f0' }         // 3. style the background (unrelated to data)
```

## Faceting

### Grid Facets

Arrange panels in a grid by row and/or column variables:

```groovy
facet {
  rows = ['year']
  cols = ['drv']
}
```

Setting `rows` and/or `cols` automatically selects GRID mode. This is equivalent to `facet_grid()` in the gg API.

### Wrap Facets

Wrap panels into rows/columns by one or more variables:

```groovy
facet {
  wrap {
    vars = ['drv']
    ncol = 2
  }
}
```

This is equivalent to `facet_wrap()` in the gg API.

Grid and wrap modes cannot be combined in the same `facet {}` block.

### Facet Labellers

Control how facet strip labels are formatted using the `labeller` property:

```groovy
// Value only (default) — shows "setosa"
facet {
  wrap { vars = ['Species'] }
  labeller = value()
}

// Variable and value — shows "Species: setosa"
facet {
  wrap { vars = ['Species'] }
  labeller = both()
}

// Custom closure
facet {
  rows = ['cyl']
  labeller = label { vals -> vals.collect { k, v -> "${v} (${k})" }.join(', ') }
}
```

Built-in labeller factories available inside `facet {}` blocks:

| Factory | Description | Example output |
|---------|-------------|----------------|
| `value()` | Value only (default) | `setosa` |
| `both()` | Variable: value | `Species: setosa` |
| `both(' = ')` | Custom separator | `Species = setosa` |
| `label { ... }` | Custom closure | *(user-defined)* |

The `labeller` can also be set inside `wrap {}`:

```groovy
facet {
  wrap {
    vars = ['drv']
    ncol = 2
    labeller = Labeller.both()
  }
}
```

For programmatic use, the factory methods are also available as static methods on `se.alipsa.matrix.charm.facet.Labeller`.

## Coordinate Systems

```groovy
coord {
  type = 'polar'
  theta = 'y'
  start = 0
}
```

Available types: `CARTESIAN` (default), `POLAR`, and others.

## Labels and Annotations

### Labels

```groovy
labels {
  title = 'City vs Highway MPG'
  subtitle = 'Data from EPA fuel economy'
  caption = 'Source: fueleconomy.gov'
  x = 'City MPG'
  y = 'Highway MPG'
}
```

### Annotations

```groovy
annotate {
  text {
    x = 2
    y = 12
    label = 'Peak'
  }
  rect {
    xmin = 1
    xmax = 3
    ymin = 9
    ymax = 13
    alpha = 0.15
  }
  segment {
    x = 1
    xend = 3
    y = 10
    yend = 10
    color = 'red'
  }
}
```

## Animations

Charm supports optional CSS animation injection for SVG output:

```groovy
plot(data) {
  mapping { x = 'x'; y = 'y' }
  layers { geomPoint() }
  animation {
    selector = '.charm-point'
    name = 'pulse'
    duration = '1.2s'
    keyframes = 'from { opacity: 0.2; } to { opacity: 1; }'
  }
}
```

Available properties in `animation {}`:
- `enabled`
- `selector`
- `name`
- `duration`
- `timingFunction`
- `delay`
- `iterationCount`
- `direction`
- `fillMode`
- `playState`
- `keyframes`

Animation CSS is scoped to the rendered SVG root (`#charm-root`), which Charm adds whenever an animation or stylesheet is present. Consequently, `AnimationSpec.toCss()` is intended for a Charm-rendered SVG; CSS copied into another SVG must either use an element with `id="charm-root"` or have that selector scope removed. CSS `@keyframes` animations are visible only in SVG viewers that support CSS animation. Animation styles are silently stripped when exporting to PNG/JPEG with `ChartToPng`/`ChartToJpeg` because raster output is static.

## Raw SVG Stylesheets

Charm can inject raw CSS text into the rendered SVG:

```groovy
def chart = plot(data) {
  mapping { x = 'x'; y = 'y' }
  layers { geomPoint() }
  stylesheet('.charm-point { stroke-width: 2; }')
}.build()
```

The stylesheet is emitted as an SVG `<style type="text/css">` element. PICT
`Style.css` values use the same mechanism when legacy charts are bridged to Charm.

## Multi-plot Composition

Charm provides `PlotGrid` for arranging multiple independent charts into a single SVG. Each subplot is rendered into a nested `<svg>` element for viewport isolation (independent clipping and coordinate spaces).

### DSL Usage

```groovy
import static se.alipsa.matrix.charm.Charts.plotGrid

PlotGrid grid = plotGrid {
  add chart1, chart2, chart3, chart4
  ncol 2
  title 'Dashboard'
  widths [1.0, 2.0]      // Second column is twice as wide
  heights [1.0, 3.0]     // Second row is three times as tall
  spacing 15              // 15px gap between cells
}
Svg svg = grid.render(1200, 800)
```

### Convenience API

```groovy
// Simple list with column count
PlotGrid grid = plotGrid([chart1, chart2, chart3], 2)
Svg svg = grid.render()  // Default 800x600
```

### gg-layer API

```groovy
import static se.alipsa.matrix.gg.GgPlot.*

def c1 = ggplot(data, aes(x: 'x', y: 'y')) + geom_point()
def c2 = ggplot(data, aes(x: 'x', y: 'y')) + geom_line()

// Map-based API with all options
PlotGrid grid = plot_grid(charts: [c1, c2], ncol: 2, title: 'My Dashboard')

// Convenience overloads
grid = plot_grid([c1, c2], 2)
grid = plot_grid(c1, c2)
```

### Export

`PlotGrid.render()` returns an `Svg` that works with all existing exporters:

```groovy
Svg svg = grid.render(1200, 800)
ChartToPng.export(svg, new File('dashboard.png'))
new File('dashboard.svg').text = SvgWriter.toXml(svg)
```

`PlotGrid.writeTo` also accepts explicit dimensions and chooses the exporter from the
file extension:

```groovy
grid.writeTo('dashboard.png', 1200, 800)
grid.writeTo('dashboard.pdf', 1200, 800)
```

### Options

| Option    | Type              | Default | Description                                           |
|-----------|-------------------|---------|-------------------------------------------------------|
| `ncol`    | `int`             | 1       | Number of columns                                     |
| `nrow`    | `Integer`         | auto    | Number of rows (auto-computed from charts/ncol)        |
| `widths`  | `List<BigDecimal>` | equal  | Fractional column weights (e.g. `[1.0, 2.0]`)        |
| `heights` | `List<BigDecimal>` | equal  | Fractional row weights                                |
| `title`   | `String`          | none    | Overall grid title                                    |
| `spacing` | `int`             | 10      | Pixel gap between cells                               |

### Notes

- v1 renders legends independently per subplot (no cross-subplot legend merging).
- Each subplot is fully isolated in its own `<svg>` viewport with independent clipping.
- SVG IDs are automatically prefixed per cell to prevent collisions across subplots.
- Empty grid slots (when `charts.size < ncol * nrow`) are simply left blank.

## Lifecycle

Charm defines a four-step lifecycle:

### 1. Specification (mutable)

```groovy
PlotSpec spec = plot(data) {
  mapping { x = 'x'; y = 'y' }
  layers { geomPoint() }
}
```

The `PlotSpec` is mutable -- you can add layers, change theme settings, etc.

### 2. Compilation (immutable)

```groovy
Chart chart = spec.build()
```

`build()` validates mappings and facet variables, applies defaults, resolves aesthetics inheritance, and freezes an immutable chart model. After `build()`, modifications to the original `PlotSpec` do not affect the compiled `Chart`.

### 3. Rendering

```groovy
// Default dimensions (800x600)
Svg svgDefault = chart.render()

// Custom dimensions
Svg svgCustom = chart.render(640, 420)
```

Rendering is side-effect free and deterministic. The same chart produces the same SVG every time.

### 4. Writing (convenience)

```groovy
chart.writeTo('plot.svg')
```

`writeTo()` internally calls `render()` and writes the SVG to disk.

### How this differs from gg and charts

The explicit `build()` + `render()` lifecycle is specific to the Charm API. The other
APIs handle these steps internally:

- **gg:** `GgChart.render()` compiles and renders in a single call -- there is no separate `build()` step.
- **charts:** Neither `build()` nor `render()` is called by user code. Export methods like
  `Plot.png(chart, file)` and `ChartToPng.export(chart, file)` handle everything through
  an internal bridge.

### Custom Render Configuration

For simple dimension changes, use `render(width, height)`:

```groovy
Svg svg = chart.render(640, 420)
```

For full control over margins, tick counts, and other rendering parameters, use
the fluent `renderConfig()` builder:

```groovy
Svg svg = chart.renderConfig()
    .width(640)
    .height(420)
    .marginLeft(100)
    .render()
```

## Output Formats

### SVG (default)

```groovy
chart.writeTo('plot.svg')
```

### PNG

```groovy
import se.alipsa.matrix.chartexport.ChartToPng

ChartToPng.export(chart, new File('plot.png'))

// Or to an OutputStream
ByteArrayOutputStream baos = new ByteArrayOutputStream()
ChartToPng.export(chart, baos)
```

### JPEG

```groovy
import se.alipsa.matrix.chartexport.ChartToJpeg

ChartToJpeg.export(chart, new File('plot.jpg'), 0.9)
```

### PDF

```groovy
import se.alipsa.matrix.chartexport.ChartToPdf

ChartToPdf.export(chart, new File('plot.pdf'))

String svgXml = chart.render().toXml()
ChartToPdf.export(svgXml, new File('plot-from-svg.pdf'))
```

PDF pages are sized in points. Chart images are converted from screen pixels at 96 DPI
to PDF's 72 points per inch.

### JavaFX

```groovy
import se.alipsa.matrix.chartexport.ChartToJfx

def svgImage = ChartToJfx.export(chart)
// Use svgImage in your JavaFX application
```

### Swing

```groovy
import se.alipsa.matrix.chartexport.ChartToSwing

def panel = ChartToSwing.export(chart)
// Add panel to your Swing container
```

`ChartToSwing` provides typed overloads for SVG strings, `Svg`, Charm `Chart`, PICT
`Chart`, and `PlotGrid`.

## Static Compilation

Charm core is implemented with `@CompileStatic`. Users writing `@CompileStatic` chart code should use the programmatic API with string mappings:

```groovy
import groovy.transform.CompileStatic
import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.geom.PointBuilder
import static se.alipsa.matrix.charm.Charts.plot

@CompileStatic
class MyCharts {
  Chart createChart(Matrix data) {
    PlotSpec spec = plot(data)
    spec.mapping(x: 'x', y: 'y', color: 'category')
    spec.addLayer(new PointBuilder().size(2).alpha(0.7))
    spec.build()
  }
}
```

Public fluent builder methods use typed overloads for common multi-type settings:
column mappings accept `String` or `ColumnExpr`, `stat` accepts `CharmStatType`,
`StatSpec`, or `String`, `position` accepts `CharmPositionType`, `PositionSpec`, or
`String`, and `fontface` accepts `String` or `int`. Passing unsupported arbitrary
objects now fails through normal Groovy method dispatch.

## Relationship to gg and charts APIs

All three APIs in matrix-charts share the same Charm rendering engine:

```
charm ----renders----> Svg (gsvg)
gg ------adapts------> charm ---renders-> Svg
charts --builds------> charm ---renders-> Svg
         Svg ----exports----> chartexport ------> PNG/JPEG/PDF/JFX/Swing
```

- **Charm** is the core. Use it for new code and when you want the most idiomatic Groovy experience.
- **gg** is a compatibility wrapper that builds the same Charm `PlotSpec` under the hood. Use it when porting R code or when you prefer ggplot2 syntax.
- **charts** (`AreaChart`, `BarChart`, etc.) is a chart-type-first API backed by Charm via `CharmBridge`. Use `Plot` as its PICT-facing export helper.

## Migration Guide

### Migrating from old charts backend

The `charts` package previously used multiple backend-specific converters:

| Old path                                          | Status      | Replacement                                                                                                     |
| ------------------------------------------------- | ----------- | --------------------------------------------------------------------------------------------------------------- |
| `charts.jfx.*` (JfxConverter, JfxBoxChart, ...)   | **Removed** | `ChartToJfx.export(chart)` via chartexport                                                                      |
| `charts.swing.*` (SwingPlot, SwingConverter, ...) | **Removed** | `ChartToSwing.export(chart)` via chartexport                                                                    |
| `charts.png.PngConverter`                         | **Removed** | `ChartToPng.export(chart, file)` via chartexport                                                                |
| `charts.svg.SvgBarChart` / `SvgChart`             | **Removed** | Use Charm DSL or gg API, then `chart.render()` for SVG                                                          |
| `charts.util.StyleUtil`                           | **Removed** | No replacement needed (was JavaFX-specific)                                                                     |
| `Plot.jfx(chart)`                                 | Rewired     | Returns `javafx.scene.Node` (was `javafx.scene.chart.Chart`); deprecated in pict 0.7.0; use `PlotFx.jfx(chart)` |
| `Plot.png(chart, file)`                           | Rewired     | Works as before, no longer requires JavaFX toolkit                                                              |
| `Plot.base64(chart)`                              | Rewired     | Works as before                                                                                                 |

### Breaking changes in this release

- **`se.alipsa.matrix.charts.charmfx` removed.** Classes `CharmChartFx`, `ChartPane`, `LegendPane`, `PlotPane`, `TitlePane`, `Position`, `HorizontalLegendPane`, and `VerticalLegendPane` are deleted. Use Charm core + chartexport instead.
- **`Plot.jfx()` return type changed** from `javafx.scene.chart.Chart` to `javafx.scene.Node`. Code using `inout.view(Plot.jfx(chart))` is unaffected since `view()` accepts `Node`. (Deprecated in pict 0.7.0; use `PlotFx.jfx(chart)`.)
- **`org.knowm.xchart` dependency removed.** The xchart library is no longer a transitive dependency. If you depended on it, add it directly.

### Recommended migration paths

**From `SwingPlot.png(chart, file)` / `PngConverter`:**
```groovy
// Old
SwingPlot.png(chart, file)

// New PICT-facing helper
Plot.png(chart, file)

// New (via chartexport directly)
import se.alipsa.matrix.chartexport.ChartToPng
ChartToPng.export(chart, file)
```

**From direct JFX converter usage:**
```groovy
// Old
import se.alipsa.matrix.charts.jfx.JfxConverter
Node node = JfxConverter.convert(chart)

// New
import se.alipsa.matrix.chartexport.ChartToJfx
def node = ChartToJfx.export(chart)

// Or via the PICT-facing helper
import se.alipsa.matrix.pict.PlotFx
def node = PlotFx.jfx(chart)
```

**From charts API to Charm DSL:**
```groovy
// Old charts API
def barChart = BarChart.createVertical("Sales", data, "month", ChartType.BASIC, "sales")
Plot.png(barChart, new File("chart.png"))

// New Charm DSL
import static se.alipsa.matrix.charm.Charts.plot
import se.alipsa.matrix.chartexport.ChartToPng

def chart = plot(data) {
  mapping { x = 'month'; y = 'sales' }
  layers { geomBar() }
  labels { title = 'Sales' }
}.build()

ChartToPng.export(chart, new File('chart.png'))
```

## Examples

### Scatter Plot with Regression Line

```groovy
import static se.alipsa.matrix.charm.Charts.plot
import se.alipsa.matrix.datasets.Dataset

def chart = plot(Dataset.mpg()) {
  mapping {
    x = 'cty'
    y = 'hwy'
  }
  layers {
    geomPoint()
    geomSmooth().method('lm')
  }
  labels {
    title = 'City vs Highway MPG'
    x = 'City MPG'
    y = 'Highway MPG'
  }
}.build()

chart.writeTo('scatter_regression.svg')
```

### Faceted Plot

```groovy
def chart = plot(Dataset.mpg()) {
  mapping {
    x = 'cty'
    y = 'hwy'
  }
  layers { geomPoint() }
  facet {
    wrap {
      vars = ['drv']
      ncol = 3
    }
  }
  labels { title = 'MPG by Drive Type' }
}.build()

chart.writeTo('faceted.svg')
```

### Heatmap

```groovy
import se.alipsa.matrix.core.Matrix

def data = Matrix.builder().data(
    x: [1, 2, 3, 1, 2, 3, 1, 2, 3],
    y: [1, 1, 1, 2, 2, 2, 3, 3, 3],
    value: [5, 10, 15, 8, 12, 18, 3, 7, 20]
).types(Integer, Integer, Integer).build()

def chart = plot(data) {
  mapping {
    x = 'x'
    y = 'y'
    fill = 'value'
  }
  layers { geomTile() }
  labels { title = 'Heatmap' }
}.build()

chart.writeTo('heatmap.svg')
```

### Multi-Layer Chart with Custom Theme

```groovy
def chart = plot(Dataset.mpg()) {
  mapping {
    x = 'cty'
    y = 'hwy'
    color = 'class'
  }
  layers {
    geomPoint().size(2)
    geomSmooth().method('lm')
  }
  scale {
    x = log10()
  }
  theme {
    legendPosition = TOP
    axisLineWidth = 0.75
  }
  labels {
    title = 'City vs Highway MPG'
    subtitle = 'Log-scaled x-axis'
  }
}.build()

chart.writeTo('styled_chart.svg')
```

### Conditional Coloring

To color bars (or points) based on a threshold, add a derived column to your data
and map `fill` to it:

```groovy
import static se.alipsa.matrix.charm.Charts.plot
import se.alipsa.matrix.core.Matrix

def data = Matrix.builder().data(
    category: ['A', 'B', 'C', 'D', 'E'],
    pct: [72, 45, 88, 30, 51]
).types(String, Integer).build()

// Add a color column based on a threshold
data.addColumn('status', String) { row -> row['pct'] >= 50 ? 'above' : 'below' }

def chart = plot(data) {
  mapping {
    x = 'category'
    y = 'pct'
    fill = 'status'     // maps 'above'/'below' to distinct colors
  }
  layers { geomBar() }
  scale {
    fill = manual(['below': '#e74c3c', 'above': '#2ecc71'])
  }
  labels { title = 'Performance by Category' }
}.build()

chart.writeTo('conditional.svg')
```

Alternatively, use a [style callback](#style-callbacks) for a more direct approach that doesn't require adding a derived column:

```groovy
def chart = plot(data) {
  mapping { x = 'category'; y = 'pct' }
  layers {
    geomCol().fill('#2ecc71').style { row, s ->
      if (row['pct'] < 50) s.fill = '#e74c3c'
    }
  }
  labels { title = 'Performance by Category' }
}.build()
```

## Additional Resources

- **[ggPlot.md](ggPlot.md)** -- ggplot2-compatible API guide (54+ geoms)
- **[charm-specification.md](charm-specification.md)** -- Charm v1 formal specification
- **Examples** -- See `matrix-charts/examples/charm/` for runnable scripts
- **API Documentation** -- [JavaDoc](https://javadoc.io/doc/se.alipsa.matrix/matrix-charts)
