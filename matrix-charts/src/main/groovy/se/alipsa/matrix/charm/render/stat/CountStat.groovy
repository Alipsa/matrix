package se.alipsa.matrix.charm.render.stat

import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.render.LayerData

/** Counts textual categories per explicit group or composite color/fill series. Missing x is dropped. */
class CountStat {

  /**
   * Counts unit observations in global first-appearance category/series order; weight is ignored.
   * @param layer layer specification
   * @param data mapped observations
   * @return synthetic counts with original public groups and percentages of all valid rows
   */
  @SuppressWarnings(['UnusedMethodParameter', 'UnnecessaryToString'])
  static List<LayerData> compute(LayerSpec layer, List<LayerData> data) {
    Map<String, Map<AggregationSeriesKey, List<LayerData>>> categories = [:]
    Map<String, Object> representatives = [:]
    Map<AggregationSeriesKey, Integer> seriesOrder = [:]
    int total = 0
    data.each { LayerData datum ->
      if (datum.x == null) {
        return
      }
      String category = datum.x.toString()
      AggregationSeriesKey key = AggregationSeriesKey.of(datum)
      if (!categories.containsKey(category)) {
        categories[category] = [:]
        representatives[category] = datum.x
      }
      Map<AggregationSeriesKey, List<LayerData>> buckets = categories[category]
      if (!buckets.containsKey(key)) {
        buckets[key] = []
      }
      buckets[key] << datum
      if (!seriesOrder.containsKey(key)) {
        seriesOrder[key] = seriesOrder.size()
      }
      total++
    }
    List<LayerData> result = []
    categories.each { String category, Map<AggregationSeriesKey, List<LayerData>> buckets ->
      List<AggregationSeriesKey> orderedKeys = new ArrayList<>(buckets.keySet())
      orderedKeys.sort { AggregationSeriesKey a, AggregationSeriesKey b -> seriesOrder[a] <=> seriesOrder[b] }
      orderedKeys.each { AggregationSeriesKey key ->
        List<LayerData> observations = buckets[key]
        LayerData template = observations.first()
        LayerData datum = new LayerData(x: representatives[category], y: observations.size(),
            group: template.group, color: template.color, fill: template.fill, rowIndex: -1)
        datum.meta.percent = observations.size() * 100.0 / total
        datum.meta[AggregationSeriesKey.META_KEY] = key
        result << datum
      }
    }
    result
  }
}
