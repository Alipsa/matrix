package se.alipsa.matrix.charm.render.geom

import se.alipsa.groovy.svg.G
import se.alipsa.matrix.charm.CharmPositionType
import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.RenderContext

/**
 * Renders area geometry.
 */
@SuppressWarnings('DuplicateNumberLiteral')
class AreaRenderer {

  /**
   * Render filled areas for grouped series.
   */
  static void render(G dataLayer, RenderContext context, LayerSpec layer, List<LayerData> layerData, int panelHeight) {
    if (layerData.size() < 2) {
      return
    }

    int elementIndex = 0
    BigDecimal baseline = context.yScaleForLayer(context.layerIndex).transform(0)
    if (baseline == null) {
      baseline = panelHeight
    }

    // Only stacking positions produce bands; mapped ymin/ymax columns do not change an area's shape.
    boolean stacked = layer.positionType in [CharmPositionType.STACK, CharmPositionType.FILL]
    Map<Object, List<LayerData>> groups = GeomUtils.groupSeries(layerData)
    groups.each { Object key, List<LayerData> groupData ->
      List<LayerData> sorted = GeomUtils.sortByX(groupData)
      String pathD
      if (stacked && sorted.every { LayerData datum -> datum.ymin != null && datum.ymax != null }) {
        pathD = BoundedAreaPath.create(context, sorted)
        if (pathD == null) {
          return
        }
      } else {
        List<BigDecimal[]> points = []
        sorted.each { LayerData datum ->
          BigDecimal px = context.xScaleForLayer(context.layerIndex).transform(datum.x)
          BigDecimal py = context.yScaleForLayer(context.layerIndex).transform(datum.y)
          if (px != null && py != null) {
            points << ([px, py] as BigDecimal[])
          }
        }
        if (points.size() < 2) {
          return
        }
        StringBuilder outline = new StringBuilder("M ${points[0][0]} ${baseline}")
        points.each { BigDecimal[] pt -> outline << " L ${pt[0]} ${pt[1]}" }
        outline << " L ${points.last()[0]} ${baseline} Z"
        pathD = outline.toString()
      }

      LayerData firstDatum = sorted.first()
      String fill = GeomUtils.resolveFill(context, layer, firstDatum)
      String stroke = GeomUtils.resolveStroke(context, layer, firstDatum)
      BigDecimal alpha = GeomUtils.resolveAlpha(context, layer, firstDatum, 0.7)
      String dashArray = GeomUtils.dashArray(firstDatum.linetype ?: layer.params.linetype)

      def path = dataLayer.addPath().d(pathD.toString())
          .fill(fill)
          .stroke(stroke)
          .styleClass('charm-area')
      if (dashArray != null) {
        path.addAttribute('stroke-dasharray', dashArray)
      }
      if (alpha < 1.0) {
        path.addAttribute('fill-opacity', alpha)
      }
      GeomUtils.addTooltip(path, GeomUtils.resolveTooltip(layer, firstDatum))
      GeomUtils.applyCssAttributes(path, context, layer.geomType.name(), elementIndex, firstDatum)
      elementIndex++
    }
  }

}
