package se.alipsa.matrix.charm.render.stat

import se.alipsa.matrix.charm.render.LayerData

/** Internal, value-based series identity for count/bin outputs; never a public group label. */
final class AggregationSeriesKey {

  /** Reserved metadata slot retained by pipeline copies. */
  static final String META_KEY = '__aggregationSeriesKey'

  private final String kind
  private final List<Object> components

  private AggregationSeriesKey(String kind, List<Object> components) {
    this.kind = kind
    this.components = Collections.unmodifiableList(new ArrayList<>(components))
  }

  /**
   * Resolves explicit group identity or the composite color/fill identity.
   * @param datum valid input observation
   * @return internal key, distinguishing ungrouped data from any user value
   */
  static AggregationSeriesKey of(LayerData datum) {
    if (datum.group != null) {
      return new AggregationSeriesKey('explicit', [datum.group])
    }
    if (datum.color != null || datum.fill != null) {
      return new AggregationSeriesKey('inferred', [datum.color, datum.fill])
    }
    new AggregationSeriesKey('ungrouped', [])
  }

  // Objects.equals avoids Groovy list equality, which compares numeric components without scale.
  @Override
  boolean equals(Object other) {
    if (!(other instanceof AggregationSeriesKey)) {
      return false
    }
    kind == other.kind && Objects.equals(components, other.components)
  }

  @Override
  int hashCode() {
    31 * kind.hashCode() + components.hashCode()
  }
}
