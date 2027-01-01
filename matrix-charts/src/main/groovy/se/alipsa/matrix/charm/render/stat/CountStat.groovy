package se.alipsa.matrix.charm.render.stat

import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.Scale
import se.alipsa.matrix.charm.render.LayerData

/** Counts textual categories per explicit group or composite discrete color/fill series. Missing x is dropped. */
class CountStat {

  /**
   * Counts unit observations in global first-appearance category/series order; weight is ignored.
   * @param layer layer specification
   * @param data mapped observations
   * @param colorScale explicit color scale, or null
   * @param fillScale explicit fill scale, or null
   * @return synthetic counts with original public groups and percentages of all valid rows
   */
  @SuppressWarnings(['UnusedMethodParameter', 'UnnecessaryToString'])
  static List<LayerData> compute(LayerSpec layer, List<LayerData> data,
      Scale colorScale = layer.scales['color'], Scale fillScale = layer.scales['fill']) {
    boolean splitByColor = AggregationSeriesKey.isDiscrete(data*.color, colorScale)
    boolean splitByFill = AggregationSeriesKey.isDiscrete(data*.fill, fillScale)
    Map<String, Map<AggregationSeriesKey, Bucket>> categories = [:]
    Map<String, Object> representatives = [:]
    Map<AggregationSeriesKey, Integer> seriesOrder = [:]
    int total = 0
    data.each { LayerData datum ->
      if (datum.x == null) {
        return
      }
      String category = datum.x.toString()
      AggregationSeriesKey key = AggregationSeriesKey.of(datum, splitByColor, splitByFill)
      if (!categories.containsKey(category)) {
        categories[category] = [:]
        representatives[category] = datum.x
      }
      Map<AggregationSeriesKey, Bucket> buckets = categories[category]
      if (!buckets.containsKey(key)) {
        buckets[key] = new Bucket(first: datum)
      }
      buckets[key].count++
      if (!seriesOrder.containsKey(key)) {
        seriesOrder[key] = seriesOrder.size()
      }
      total++
    }
    List<LayerData> result = []
    categories.each { String category, Map<AggregationSeriesKey, Bucket> buckets ->
      List<AggregationSeriesKey> orderedKeys = new ArrayList<>(buckets.keySet())
      orderedKeys.sort { AggregationSeriesKey a, AggregationSeriesKey b -> seriesOrder[a] <=> seriesOrder[b] }
      orderedKeys.each { AggregationSeriesKey key ->
        Bucket bucket = buckets[key]
        LayerData template = bucket.first
        LayerData datum = new LayerData(x: representatives[category], y: bucket.count,
            group: template.group, color: template.color, fill: template.fill, rowIndex: -1)
        datum.meta.percent = bucket.count * 100.0 / total
        datum.meta[AggregationSeriesKey.META_KEY] = key
        result << datum
      }
    }
    result
  }

  /** Row count and representative row of one category/series cell. */
  private static class Bucket {

    LayerData first
    int count

  }
}
