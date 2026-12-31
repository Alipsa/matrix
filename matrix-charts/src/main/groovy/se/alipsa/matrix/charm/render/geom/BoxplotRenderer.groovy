package se.alipsa.matrix.charm.render.geom

import se.alipsa.groovy.svg.G
import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.LayerDataRowAccess
import se.alipsa.matrix.charm.render.RenderContext
import se.alipsa.matrix.charm.render.scale.DiscreteCharmScale
import se.alipsa.matrix.core.ValueConverter

/**
 * Renders boxplot geometry.
 */
@SuppressWarnings('AbcMetric')
@SuppressWarnings('CyclomaticComplexity')
@SuppressWarnings('DuplicateNumberLiteral')
@SuppressWarnings('DuplicateStringLiteral')
@SuppressWarnings('MethodSize')
class BoxplotRenderer {

  /**
   * Render boxplots from stat_boxplot output fields.
   */
  static void render(G dataLayer, RenderContext context, LayerSpec layer, List<LayerData> layerData) {
    if (layerData.isEmpty()) {
      return
    }

    G boxplotGroup = dataLayer.addG().styleClass('geom-boxplot')
    int elementIndex = 0
    boolean discreteX = context.xScaleForLayer(context.layerIndex).isDiscrete()
    BigDecimal baseBoxWidth
    if (discreteX && context.xScaleForLayer(context.layerIndex) instanceof DiscreteCharmScale) {
      DiscreteCharmScale scale = context.xScaleForLayer(context.layerIndex) as DiscreteCharmScale
      BigDecimal step = scale.levels.isEmpty() ? 20 : (scale.rangeEnd - scale.rangeStart) / scale.levels.size()
      baseBoxWidth = step * 0.5
    } else {
      baseBoxWidth = ValueConverter.asBigDecimal(layer.params.boxWidth) ?: 20
    }

    layerData.each { LayerData datum ->
      Object xValue = datum.x == null ? LayerDataRowAccess.value(datum, 'x') : datum.x
      BigDecimal xCenter = context.xScaleForLayer(context.layerIndex).transform(xValue)
      if (xCenter == null) {
        return
      }
      BigDecimal boxWidth = baseBoxWidth
      BigDecimal xmin = ValueConverter.asBigDecimal(datum.xmin == null ? LayerDataRowAccess.value(datum, 'xmin') : datum.xmin)
      BigDecimal xmax = ValueConverter.asBigDecimal(datum.xmax == null ? LayerDataRowAccess.value(datum, 'xmax') : datum.xmax)
      if (xmin != null && xmax != null) {
        BigDecimal x1 = context.xScaleForLayer(context.layerIndex).transform(xmin)
        BigDecimal x2 = context.xScaleForLayer(context.layerIndex).transform(xmax)
        if (x1 != null && x2 != null) {
          boxWidth = (x2 - x1).abs()
          xCenter = (x1 + x2) / 2
        }
      } else {
        BigDecimal relVarWidth = ValueConverter.asBigDecimal(datum.meta.relvarwidth)
        if (relVarWidth != null && relVarWidth > 0) {
          boxWidth = baseBoxWidth * relVarWidth
        }
      }

      Object q1Value = summaryValue(datum, 'q1', ['q1', 'lower'])
      Object medianValue = summaryValue(datum, 'median', ['middle', 'median'])
      Object q3Value = summaryValue(datum, 'q3', ['q3', 'upper'])
      Object whiskerLowValue = summaryValue(datum, 'whiskerLow', ['whiskerLow', 'ymin'])
      Object whiskerHighValue = summaryValue(datum, 'whiskerHigh', ['whiskerHigh', 'ymax'])
      BigDecimal q1 = context.yScaleForLayer(context.layerIndex).transform(q1Value)
      BigDecimal median = context.yScaleForLayer(context.layerIndex).transform(medianValue)
      BigDecimal q3 = context.yScaleForLayer(context.layerIndex).transform(q3Value)
      BigDecimal whiskerLow = context.yScaleForLayer(context.layerIndex).transform(whiskerLowValue)
      BigDecimal whiskerHigh = context.yScaleForLayer(context.layerIndex).transform(whiskerHighValue)
      if ([q1, median, q3, whiskerLow, whiskerHigh].any { it == null }) {
        return
      }

      String fill = GeomUtils.resolveFill(context, layer, datum)
      String stroke = GeomUtils.resolveStroke(context, layer, datum)
      BigDecimal alpha = GeomUtils.resolveAlpha(context, layer, datum)

      BigDecimal xLeft = xCenter - boxWidth / 2
      BigDecimal boxTop = [q1, q3].min()
      BigDecimal boxHeight = (q3 - q1).abs()

      def box = boxplotGroup.addRect(boxWidth, boxHeight)
          .x(xLeft).y(boxTop)
          .fill(fill).stroke(stroke)
          .styleClass('charm-boxplot-box')
      if (alpha < 1.0) {
        box.addAttribute('fill-opacity', alpha)
      }
      GeomUtils.applyCssAttributes(box, context, layer.geomType.name(), elementIndex, datum)
      elementIndex++

      def medianLine = boxplotGroup.addLine(xLeft, median, xLeft + boxWidth, median)
          .stroke(stroke).strokeWidth(2)
          .styleClass('charm-boxplot-median')
      GeomUtils.applyCssAttributes(medianLine, context, layer.geomType.name(), elementIndex, datum)
      elementIndex++
      def highWhisker = boxplotGroup.addLine(xCenter, boxTop, xCenter, whiskerHigh)
          .stroke(stroke).styleClass('charm-boxplot-whisker')
      GeomUtils.applyCssAttributes(highWhisker, context, layer.geomType.name(), elementIndex, datum)
      elementIndex++
      BigDecimal boxBottom = [q1, q3].max()
      def lowWhisker = boxplotGroup.addLine(xCenter, boxBottom, xCenter, whiskerLow)
          .stroke(stroke).styleClass('charm-boxplot-whisker')
      GeomUtils.applyCssAttributes(lowWhisker, context, layer.geomType.name(), elementIndex, datum)
      elementIndex++

      BigDecimal capHalf = boxWidth / 4
      def highCap = boxplotGroup.addLine(xCenter - capHalf, whiskerHigh, xCenter + capHalf, whiskerHigh)
          .stroke(stroke).styleClass('charm-boxplot-cap')
      GeomUtils.applyCssAttributes(highCap, context, layer.geomType.name(), elementIndex, datum)
      elementIndex++
      def lowCap = boxplotGroup.addLine(xCenter - capHalf, whiskerLow, xCenter + capHalf, whiskerLow)
          .stroke(stroke).styleClass('charm-boxplot-cap')
      GeomUtils.applyCssAttributes(lowCap, context, layer.geomType.name(), elementIndex, datum)
      elementIndex++

      Object outlierValue = summaryValue(datum, 'outliers', ['outliers'])
      List outliers = outlierValue instanceof List ? outlierValue as List : []
      outliers.each { Object outlierVal ->
        BigDecimal oy = context.yScaleForLayer(context.layerIndex).transform(outlierVal)
        if (oy != null) {
          def outlier = boxplotGroup.addCircle().cx(xCenter).cy(oy).r(3)
              .fill('none').stroke(stroke)
              .styleClass('charm-boxplot-outlier')
          GeomUtils.applyCssAttributes(outlier, context, layer.geomType.name(), elementIndex, datum)
          elementIndex++
        }
      }
    }
  }

  private static Object summaryValue(LayerData datum, String name, List<String> rowNames) {
    Object stored = datum.meta[name]
    stored != null ? stored : rowNames.findResult { String column -> LayerDataRowAccess.value(datum, column) }
  }

}
