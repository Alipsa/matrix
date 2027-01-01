package se.alipsa.matrix.charm.render.geom

import se.alipsa.groovy.svg.G
import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.RenderContext
import se.alipsa.matrix.core.ValueConverter

/**
 * Renders histogram geometry.
 */
@SuppressWarnings(['AbcMetric', 'CyclomaticComplexity', 'DuplicateNumberLiteral'])
class HistogramRenderer {

  /**
   * Render histogram bins.
   */
  static void render(G dataLayer, RenderContext context, LayerSpec layer, List<LayerData> layerData, int panelHeight) {
    if (layerData.isEmpty()) {
      return
    }

    int elementIndex = 0
    BigDecimal baseline = context.yScaleForLayer(context.layerIndex).transform(0)
    if (baseline == null) {
      baseline = panelHeight
    }

    layerData.each { LayerData datum ->
      Object startVal = datum.meta.binStart == null ? datum.meta.xmin : datum.meta.binStart
      Object endVal = datum.meta.binEnd == null ? datum.meta.xmax : datum.meta.binEnd
      BigDecimal xLeft
      BigDecimal width
      if (startVal != null && endVal != null) {
        BigDecimal xStart = context.xScaleForLayer(context.layerIndex).transform(startVal)
        BigDecimal xEnd = context.xScaleForLayer(context.layerIndex).transform(endVal)
        if (xStart == null || xEnd == null) {
          return
        }
        xLeft = [xStart, xEnd].min()
        width = (xEnd - xStart).abs()
        Integer dodgeCount = datum.meta.dodgeCount as Integer
        if (dodgeCount != null && dodgeCount > 1) {
          BigDecimal total = width * (datum.meta.dodgeWidth as BigDecimal)
          BigDecimal slot = total / dodgeCount
          xLeft = xLeft + (width - total) / 2 + (datum.meta.dodgeIndex as int) * slot
          width = slot
        }
      } else {
        BigDecimal xCenter = context.xScaleForLayer(context.layerIndex).transform(datum.x)
        if (xCenter == null) {
          return
        }
        BigDecimal fallbackWidth = ValueConverter.asBigDecimal(layer.params.barWidth)
        fallbackWidth = fallbackWidth == null ? 12 : fallbackWidth
        xLeft = xCenter - fallbackWidth / 2
        width = fallbackWidth
      }

      boolean bounded = datum.ymin != null && datum.ymax != null
      BigDecimal yValue = context.yScaleForLayer(context.layerIndex).transform(bounded ? datum.ymax : datum.y)
      BigDecimal yBase = bounded ? context.yScaleForLayer(context.layerIndex).transform(datum.ymin) : baseline
      if (yValue == null || yBase == null) {
        return
      }

      BigDecimal rectY = [yValue, yBase].min()
      BigDecimal rectHeight = (yValue - yBase).abs()
      if (rectHeight <= 0 || width <= 0) {
        return
      }

      String fill = GeomUtils.resolveFill(context, layer, datum)
      String stroke = GeomUtils.resolveStroke(context, layer, datum, 'white')
      BigDecimal alpha = GeomUtils.resolveAlpha(context, layer, datum)
      BigDecimal strokeWidth = GeomUtils.resolveLineWidth(context, layer, datum, 0.5)

      def rect = dataLayer.addRect(width, rectHeight)
          .x(xLeft)
          .y(rectY)
          .fill(fill)
          .stroke(stroke)
          .addAttribute('stroke-width', strokeWidth)
          .styleClass('charm-histogram')
      if (alpha < 1.0) {
        rect.addAttribute('fill-opacity', alpha)
      }
      GeomUtils.addTooltip(rect, GeomUtils.resolveTooltip(layer, datum))
      GeomUtils.applyCssAttributes(rect, context, layer.geomType.name(), elementIndex, datum)
      elementIndex++
    }
  }

}
