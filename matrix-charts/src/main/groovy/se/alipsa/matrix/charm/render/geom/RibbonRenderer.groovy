package se.alipsa.matrix.charm.render.geom

import se.alipsa.groovy.svg.G
import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.RenderContext

/**
 * Renders ribbon geometry from ymin/ymax bounds across x.
 */
@SuppressWarnings('DuplicateNumberLiteral')
class RibbonRenderer {

  static void render(G dataLayer, RenderContext context, LayerSpec layer, List<LayerData> layerData) {
    if (layerData.size() < 2) {
      return
    }

    int elementIndex = 0
    Map<Object, List<LayerData>> groups = GeomUtils.groupSeries(layerData)
    groups.each { Object key, List<LayerData> groupData ->
      List<LayerData> sorted = GeomUtils.sortByX(groupData)
      String pathD = BoundedAreaPath.create(context, sorted)
      if (pathD == null) {
        return
      }

      LayerData first = sorted.first()
      String fill = GeomUtils.resolveFill(context, layer, first)
      String stroke = GeomUtils.resolveStroke(context, layer, first)
      BigDecimal alpha = GeomUtils.resolveAlpha(context, layer, first, 0.5)
      String dashArray = GeomUtils.dashArray(GeomUtils.resolveLinetype(context, layer, first))

      def path = dataLayer.addPath().d(pathD.toString())
          .fill(fill)
          .stroke(stroke)
          .styleClass('charm-ribbon')
      if (dashArray != null) {
        path.addAttribute('stroke-dasharray', dashArray)
      }
      if (alpha < 1.0) {
        path.addAttribute('fill-opacity', alpha)
      }
      GeomUtils.applyCssAttributes(path, context, layer.geomType.name(), elementIndex, first)
      elementIndex++
    }
  }

}
