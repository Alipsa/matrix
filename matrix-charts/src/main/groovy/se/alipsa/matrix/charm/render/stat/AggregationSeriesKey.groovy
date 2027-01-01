package se.alipsa.matrix.charm.render.stat

import se.alipsa.matrix.charm.Scale
import se.alipsa.matrix.charm.ScaleType
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.scale.ScaleUtils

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
   * Resolves explicit group identity or the composite identity of the discrete color/fill mappings.
   *
   * @param datum valid input observation
   * @param splitByColor true when the color mapping is discrete
   * @param splitByFill true when the fill mapping is discrete
   * @return internal key, distinguishing ungrouped data from any user value
   */
  static AggregationSeriesKey of(LayerData datum, boolean splitByColor, boolean splitByFill) {
    if (datum.group != null) {
      return new AggregationSeriesKey('explicit', [datum.group])
    }
    Object color = splitByColor ? datum.color : null
    Object fill = splitByFill ? datum.fill : null
    if (color != null || fill != null) {
      return new AggregationSeriesKey('inferred', [color, fill])
    }
    new AggregationSeriesKey('ungrouped', [])
  }

  /**
   * Tells whether a color or fill mapping forms series. Like ggplot2, only discrete mappings do:
   * the scale is explicitly discrete, or at least one value is not a number or temporal value. Strings are discrete even when they look
   * numeric.
   *
   * @param values all mapped values of the aesthetic
   * @param scale explicit scale for the aesthetic, or null
   * @return true if the values identify series
   */
  static boolean isDiscrete(List<Object> values, Scale scale) {
    scale?.type == ScaleType.DISCRETE ||
        values.any { Object value -> !ScaleUtils.isMissingColorValue(value) && !ScaleUtils.isContinuousColorValue(value) }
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

  /** For debugging and logging only; not a public group label. */
  @Override
  String toString() {
    "${kind}${components}"
  }
}
