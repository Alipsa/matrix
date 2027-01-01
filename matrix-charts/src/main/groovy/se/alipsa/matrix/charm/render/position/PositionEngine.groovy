package se.alipsa.matrix.charm.render.position

import se.alipsa.matrix.charm.CharmPositionType
import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.PositionSpec
import se.alipsa.matrix.charm.Scale
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.stat.AggregationSeriesKey
import se.alipsa.matrix.core.util.Logger

/**
 * Central dispatch hub for position adjustments.
 * Routes position computation to the appropriate position class based on the layer's position type.
 */
class PositionEngine {

  /**
   * Position param that limits the adjustment to layers with more than one counted or binned series.
   * Used for the default stacking of bars and histograms, so single series output is not adjusted.
   */
  static final String MULTI_SERIES_ONLY = 'multiSeriesOnly'

  private static final Logger log = Logger.getLogger(PositionEngine)

  /**
   * Merges layer params with position spec params into a single effective params map.
   * Position spec params take priority over layer params.
   *
   * @param layer layer specification
   * @return merged params map
   */
  static Map<String, Object> effectiveParams(LayerSpec layer) {
    Map<String, Object> merged = new LinkedHashMap<>(layer.params ?: [:])
    PositionSpec positionSpec = layer.positionSpec
    if (positionSpec.params) {
      merged.putAll(positionSpec.params)
    }
    merged
  }

  /**
   * Applies the position adjustment specified by the layer's position type.
   *
   * @param layer layer specification containing position type and params
   * @param data layer data from stat transformation
   * @return position-adjusted layer data
   */
  static List<LayerData> apply(LayerSpec layer, List<LayerData> data) {
    apply(layer, data, null)
  }

  /**
   * Applies the position adjustment specified by the layer's position type.
   *
   * @param layer layer specification containing position type and params
   * @param data layer data from stat transformation
   * @param xScaleSpec effective x scale specification, when explicitly configured
   * @return position-adjusted layer data
   */
  static List<LayerData> apply(LayerSpec layer, List<LayerData> data, Scale xScaleSpec) {
    CharmPositionType positionType = layer.positionType
    if (layer.positionSpec.params[MULTI_SERIES_ONLY] && !hasMultipleSeries(data)) {
      positionType = CharmPositionType.IDENTITY
    }
    switch (positionType) {
      case CharmPositionType.IDENTITY -> IdentityPosition.compute(layer, data)
      case CharmPositionType.DODGE -> DodgePosition.compute(layer, data, xScaleSpec)
      case CharmPositionType.DODGE2 -> Dodge2Position.compute(layer, data)
      case CharmPositionType.STACK -> StackPosition.compute(layer, data)
      case CharmPositionType.FILL -> FillPosition.compute(layer, data)
      case CharmPositionType.JITTER -> JitterPosition.compute(layer, data)
      case CharmPositionType.NUDGE -> NudgePosition.compute(layer, data)
      default -> {
        log.debug("Unimplemented position type ${positionType}, falling back to identity")
        data
      }
    }
  }

  private static boolean hasMultipleSeries(List<LayerData> data) {
    Set<Object> keys = data.collect { LayerData d -> d.meta[AggregationSeriesKey.META_KEY] } as Set<Object>
    keys.size() > 1
  }
}
