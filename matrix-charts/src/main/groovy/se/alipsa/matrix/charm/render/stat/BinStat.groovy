package se.alipsa.matrix.charm.render.stat

import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.Scale
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.scale.ScaleUtils
import se.alipsa.matrix.charm.render.scale.TemporalScaleUtil
import se.alipsa.matrix.core.ValueConverter

import java.math.MathContext

/**
 * Bins unit observations per series on a shared grid; mapped weights are ignored.
 * Defaults: bins=30, binwidth=null, boundary=null, closed=right. Positive binwidth overrides bins.
 * Boundary alignment may expand the requested bin count. Constant data produces one bin.
 * Requests exceeding 10,000 bins or 100,000 bin/series output rows fail before grid allocation.
 */
class BinStat {

  /**
   * Computes counts/densities, preserving explicit public groups and one aesthetic pair per discrete series.
   * @param layer effective bins/binwidth/boundary/closed parameters
   * @param data mapped observations; only temporal and finite strictly numeric x values contribute
   * @param colorScale explicit color scale, or null
   * @param fillScale explicit fill scale, or null
   * @return bin-major rows with shared BigDecimal centers and interval metadata
   */
  static List<LayerData> compute(LayerSpec layer, List<LayerData> data,
      Scale colorScale = layer.scales['color'], Scale fillScale = layer.scales['fill']) {
    boolean splitByColor = AggregationSeriesKey.isDiscrete(data*.color, colorScale)
    boolean splitByFill = AggregationSeriesKey.isDiscrete(data*.fill, fillScale)
    List<BigDecimal> values = data.collect { LayerData datum -> binValue(datum.x) }
    BigDecimal min
    BigDecimal max
    values.each { BigDecimal value ->
      if (value != null) {
        min = min == null || value < min ? value : min
        max = max == null || value > max ? value : max
      }
    }
    BinLayout layout = BinLayout.create(StatEngine.effectiveParams(layer), min, max)
    if (layout.binCount == 0) {
      return []
    }
    Map<AggregationSeriesKey, LayerData> templates = [:]
    List<AggregationSeriesKey> keys = []
    data.eachWithIndex { LayerData datum, int index ->
      AggregationSeriesKey key = values[index] == null ? null : AggregationSeriesKey.of(datum, splitByColor, splitByFill)
      keys << key
      if (key != null && !templates.containsKey(key)) {
        templates[key] = datum
        BinLayout.validateOutputRows(layout.binCount, templates.size(), true)
      }
    }
    layout.initialize()
    Map<AggregationSeriesKey, int[]> counts = [:]
    Map<AggregationSeriesKey, Integer> totals = [:]
    templates.keySet().each { AggregationSeriesKey key ->
      counts[key] = new int[layout.binCount]
      totals[key] = 0
    }
    values.eachWithIndex { BigDecimal value, int index ->
      if (value != null) {
        AggregationSeriesKey key = keys[index]
        counts[key][layout.indexOf(value)]++
        totals[key] = totals[key] + 1
      }
    }
    List<LayerData> result = []
    for (int i = 0; i < layout.binCount; i++) {
      BigDecimal start = layout.edges[i]
      BigDecimal end = layout.edges[i + 1]
      templates.each { AggregationSeriesKey key, LayerData template ->
        int count = counts[key][i]
        LayerData datum = new LayerData(x: layout.centers[i], y: count, color: template.color,
            fill: template.fill, group: template.group, rowIndex: -1)
        datum.meta[AggregationSeriesKey.META_KEY] = key
        datum.meta.binStart = start
        datum.meta.binEnd = end
        datum.meta.xmin = start
        datum.meta.xmax = end
        datum.meta.density = (count as BigDecimal).divide(totals[key] * (end - start), MathContext.DECIMAL128)
        result << datum
      }
    }
    result
  }

  /** Temporal values use their epoch based number; anything else must be strictly numeric. */
  private static BigDecimal binValue(Object x) {
    TemporalScaleUtil.isTemporalValue(x) ? ValueConverter.asBigDecimal(x) : ScaleUtils.coerceStrictNumber(x)
  }
}
