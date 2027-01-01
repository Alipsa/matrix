package charm.render

import se.alipsa.groovy.svg.Svg
import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.render.RenderConfig
import se.alipsa.matrix.charm.render.RenderContext
import se.alipsa.matrix.charm.render.scale.ContinuousCharmScale

/** Shared fixed-scale fixtures and path inspection for exact SVG geometry regressions. */
class PolishRenderSupport {

  private static final int CANVAS_SIZE = 200

  /** Creates a 100-pixel plot with configurable y limits and direction. */
  static RenderContext context(Number maximum = 10, Number minimum = 0, boolean reverse = false) {
    def chart = new Chart(null, null, [], null, null, null, null, null, null, [],
        new CssAttributesSpec(enabled: true, includeDataAttributes: true))
    def ctx = new RenderContext(chart, new RenderConfig(), new Svg(CANVAS_SIZE, CANVAS_SIZE))
    ctx.xScale = new ContinuousCharmScale(domainMin: 0, domainMax: 1, rangeStart: 0, rangeEnd: 100)
    ctx.yScale = new ContinuousCharmScale(domainMin: minimum, domainMax: maximum,
        rangeStart: reverse ? 0 : 100, rangeEnd: reverse ? 100 : 0)
    ctx
  }

  /** Creates an identity-stat geom specification with the requested position and params. */
  static LayerSpec layer(CharmGeomType geom, CharmPositionType position = CharmPositionType.STACK, Map params = [:]) {
    new LayerSpec(GeomSpec.of(geom), StatSpec.of(CharmStatType.IDENTITY), null, true,
        PositionSpec.of(position), params)
  }

  /** Extracts numeric coordinates from SVG path data for geometry assertions. */
  static List<BigDecimal> coordinates(String path) {
    (path =~ /-?\d+(?:\.\d+)?(?:[Ee][+-]?\d+)?/).collect { new BigDecimal(it as String) }
  }
}
