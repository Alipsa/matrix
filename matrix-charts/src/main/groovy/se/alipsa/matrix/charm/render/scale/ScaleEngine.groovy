package se.alipsa.matrix.charm.render.scale

import se.alipsa.matrix.charm.CharmCoordType
import se.alipsa.matrix.charm.Chart
import se.alipsa.matrix.charm.LayerSpec
import se.alipsa.matrix.charm.Scale
import se.alipsa.matrix.charm.ScaleType
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.LayerDataUtil
import se.alipsa.matrix.charm.render.RenderConfig
import se.alipsa.matrix.core.ValueConverter

/**
 * Orchestrates scale training for all aesthetic channels.
 *
 * Takes a compiled {@link Chart}, {@link RenderConfig}, and collected layer data,
 * then produces trained {@link CharmScale} instances for each aesthetic.
 */
@SuppressWarnings('DuplicateNumberLiteral')
@SuppressWarnings('DuplicateStringLiteral')
@SuppressWarnings('IfStatementBraces')
@SuppressWarnings('ImplementationAsType')
@SuppressWarnings('ParameterCount')
@SuppressWarnings('UnnecessaryCollectCall')
class ScaleEngine {

  /**
   * Trains scales for all aesthetic channels.
   *
   * @param chart compiled chart specification
   * @param config render configuration
   * @param xValues collected x values from all layers
   * @param yValues collected y values from all layers
   * @param colorValues collected color values from all layers
   * @param fillValues collected fill values from all layers
   * @param sizeValues collected size values from all layers
   * @param shapeValues collected shape values from all layers
   * @param alphaValues collected alpha values from all layers
   * @return trained scales container
   */
  static TrainedScales train(Chart chart, RenderConfig config,
                              List<Object> xValues, List<Object> yValues,
                              List<Object> colorValues, List<Object> fillValues,
                              List<Object> sizeValues = [],
                              List<Object> shapeValues = [],
                              List<Object> alphaValues = [],
                              List<Object> linetypeValues = []) {
    TrainedScales trained = new TrainedScales()

    trained.x = trainPositionalScale(xValues, chart.scale.x, 0, config.plotWidth())
    trained.y = trainPositionalScale(yValues, chart.scale.y, config.plotHeight(), 0)
    applyFixedCoordScaling(chart, config, trained)

    boolean hasColor = colorValues.any { it != null }
    if (hasColor) {
      trained.color = trainColorScale(colorValues, chart.scale.color)
    }

    boolean hasFill = fillValues.any { it != null }
    if (hasFill) {
      trained.fill = trainColorScale(fillValues, chart.scale.fill)
    }

    boolean hasSize = sizeValues.any { it != null }
    if (hasSize) {
      trained.size = trainSizeScale(sizeValues, chart.scale.size)
    }

    boolean hasShape = shapeValues.any { it != null }
    if (hasShape) {
      trained.shape = trainShapeScale(shapeValues, chart.scale.shape)
    }

    boolean hasAlpha = alphaValues.any { it != null }
    if (hasAlpha) {
      trained.alpha = trainAlphaScale(alphaValues, chart.scale.alpha)
    }

    boolean hasLinetype = linetypeValues.any { it != null }
    if (hasLinetype) {
      trained.linetype = trainLinetypeScale(linetypeValues, chart.scale.linetype)
    }

    trained
  }

  /**
   * Trains per-layer scale overrides for a single layer.
   *
   * <p>Only the aesthetics present in {@code layerScaleSpecs} are trained;
   * others are left null so that {@link se.alipsa.matrix.charm.render.RenderContext}
   * falls back to the global scale.</p>
   *
   * @param layer layer whose data is being trained
   * @param layerScaleSpecs per-layer scale specs keyed by aesthetic name
   * @param config render configuration
   * @param layerData pipeline data for this layer only
   * @param chart compiled chart (for coord info)
   * @return trained scales with only overridden aesthetics populated
   */
  static TrainedScales trainLayerScales(LayerSpec layer, Map<String, Scale> layerScaleSpecs,
                                         RenderConfig config,
                                         List<LayerData> layerData,
                                         Chart chart) {
    TrainedScales trained = new TrainedScales()
    if (layerScaleSpecs == null || layerScaleSpecs.isEmpty()) {
      return trained
    }

    if (layerScaleSpecs.containsKey('x')) {
      boolean flipped = chart?.coord?.type == CharmCoordType.FLIP
      List<Object> xValues = LayerDataUtil.xTrainingValues(layer, layerData, flipped, flipped)
      trained.x = trainPositionalScale(xValues, layerScaleSpecs['x'], 0, config.plotWidth())
    }
    if (layerScaleSpecs.containsKey('y')) {
      boolean flipped = chart?.coord?.type == CharmCoordType.FLIP
      List<Object> yValues = LayerDataUtil.yTrainingValues(layer, layerData, !flipped, flipped)
      trained.y = trainPositionalScale(yValues, layerScaleSpecs['y'], config.plotHeight(), 0)
    }
    if (layerScaleSpecs.containsKey('color')) {
      List<Object> colorValues = layerData.collect { LayerData d -> d.color }
      boolean hasColor = colorValues.any { it != null }
      if (hasColor) {
        trained.color = trainColorScale(colorValues, layerScaleSpecs['color'])
      }
    }
    if (layerScaleSpecs.containsKey('fill')) {
      List<Object> fillValues = layerData.collect { LayerData d -> d.fill }
      boolean hasFill = fillValues.any { it != null }
      if (hasFill) {
        trained.fill = trainColorScale(fillValues, layerScaleSpecs['fill'])
      }
    }
    if (layerScaleSpecs.containsKey('size')) {
      List<Object> sizeValues = layerData.collect { LayerData d -> d.size }
      boolean hasSize = sizeValues.any { it != null }
      if (hasSize) {
        trained.size = trainSizeScale(sizeValues, layerScaleSpecs['size'])
      }
    }
    if (layerScaleSpecs.containsKey('shape')) {
      List<Object> shapeValues = layerData.collect { LayerData d -> d.shape }
      boolean hasShape = shapeValues.any { it != null }
      if (hasShape) {
        trained.shape = trainShapeScale(shapeValues, layerScaleSpecs['shape'])
      }
    }
    if (layerScaleSpecs.containsKey('alpha')) {
      List<Object> alphaValues = layerData.collect { LayerData d -> d.alpha }
      boolean hasAlpha = alphaValues.any { it != null }
      if (hasAlpha) {
        trained.alpha = trainAlphaScale(alphaValues, layerScaleSpecs['alpha'])
      }
    }
    if (layerScaleSpecs.containsKey('linetype')) {
      List<Object> linetypeValues = layerData.collect { LayerData d -> d.linetype }
      boolean hasLinetype = linetypeValues.any { it != null }
      if (hasLinetype) {
        trained.linetype = trainLinetypeScale(linetypeValues, layerScaleSpecs['linetype'])
      }
    }
    if (chart != null && (trained.x != null || trained.y != null)) {
      applyFixedCoordScaling(chart, config, trained)
    }
    trained
  }

  /**
   * Trains per-layer scales without geom-specific positional extent rules.
   *
   * @deprecated use {@link #trainLayerScales(LayerSpec, Map, RenderConfig, List, Chart)}
   */
  @Deprecated
  static TrainedScales trainLayerScales(Map<String, Scale> layerScaleSpecs,
                                         RenderConfig config,
                                         List<LayerData> layerData,
                                         Chart chart) {
    trainLayerScales(null, layerScaleSpecs, config, layerData, chart)
  }

  private static void applyFixedCoordScaling(Chart chart, RenderConfig config, TrainedScales trained) {
    if (chart?.coord?.type != CharmCoordType.FIXED) {
      return
    }
    if (!(trained.x instanceof ContinuousCharmScale) || !(trained.y instanceof ContinuousCharmScale)) {
      return
    }

    ContinuousCharmScale xScale = trained.x as ContinuousCharmScale
    ContinuousCharmScale yScale = trained.y as ContinuousCharmScale

    List<Number> xlim = chart.coord?.xlim
    if (xlim != null && xlim.size() >= 2) {
      BigDecimal xMin = ValueConverter.asBigDecimal(xlim[0])
      BigDecimal xMax = ValueConverter.asBigDecimal(xlim[1])
      if (xMin != null && xMax != null && xMax > xMin) {
        xScale.domainMin = xMin
        xScale.domainMax = xMax
      }
    }
    List<Number> ylim = chart.coord?.ylim
    if (ylim != null && ylim.size() >= 2) {
      BigDecimal yMin = ValueConverter.asBigDecimal(ylim[0])
      BigDecimal yMax = ValueConverter.asBigDecimal(ylim[1])
      if (yMin != null && yMax != null && yMax > yMin) {
        yScale.domainMin = yMin
        yScale.domainMax = yMax
      }
    }

    BigDecimal xDomain = (xScale.domainMax - xScale.domainMin).abs()
    BigDecimal yDomain = (yScale.domainMax - yScale.domainMin).abs()
    if (xDomain <= 0 || yDomain <= 0) {
      return
    }

    BigDecimal ratio = ValueConverter.asBigDecimal(chart.coord?.ratio) ?: 1.0
    if (ratio <= 0) {
      ratio = 1.0
    }
    BigDecimal plotWidth = config.plotWidth()
    BigDecimal plotHeight = config.plotHeight()
    BigDecimal targetWidth = (plotHeight * xDomain) / (ratio * yDomain)

    if (targetWidth < plotWidth) {
      BigDecimal offset = (plotWidth - targetWidth) / 2
      xScale.rangeStart = offset
      xScale.rangeEnd = offset + targetWidth
      yScale.rangeStart = plotHeight
      yScale.rangeEnd = 0
    } else {
      BigDecimal targetHeight = (plotWidth * ratio * yDomain) / xDomain
      BigDecimal offset = (plotHeight - targetHeight) / 2
      xScale.rangeStart = 0
      xScale.rangeEnd = plotWidth
      yScale.rangeStart = offset + targetHeight
      yScale.rangeEnd = offset
    }
  }

  /**
   * Trains a positional (x or y) scale.
   *
   * @param values data values
   * @param spec user-facing scale config
   * @param rangeStart output range start (pixels)
   * @param rangeEnd output range end (pixels)
   * @return trained CharmScale
   */
  static CharmScale trainPositionalScale(List<Object> values, Scale spec,
                                          Number rangeStart, Number rangeEnd) {
    Scale scaleSpec = spec ?: Scale.continuous()
    if (scaleSpec.type == ScaleType.BINNED) {
      return trainBinnedScale(values, scaleSpec, rangeStart as BigDecimal, rangeEnd as BigDecimal)
    }
    boolean discrete = resolveDiscrete(values, spec)
    BigDecimal rStart = rangeStart as BigDecimal
    BigDecimal rEnd = rangeEnd as BigDecimal

    if (discrete) {
      return trainDiscreteScale(values, scaleSpec, rStart, rEnd)
    }
    trainContinuousScale(values, scaleSpec, rStart, rEnd)
  }

  /**
   * Trains a color scale from data values and spec.
   *
   * @param values data values
   * @param spec user-facing scale config
   * @return trained ColorCharmScale
   */
  static ColorCharmScale trainColorScale(List<Object> values, Scale spec) {
    Scale effectiveSpec = spec
    if (effectiveSpec == null) {
      boolean numericValues = values.findAll { !ScaleUtils.isMissingColorValue(it) }
          .every { ScaleUtils.isContinuousColorValue(it) }
      effectiveSpec = numericValues ? Scale.gradient() : Scale.discrete()
    }
    ColorCharmScale colorScale = new ColorCharmScale(
        rangeStart: 0.0,
        rangeEnd: 1.0
    )
    colorScale.trainFromValues(values, effectiveSpec)
    colorScale
  }

  private static ContinuousCharmScale trainContinuousScale(
      List<Object> values, Scale scaleSpec,
      BigDecimal rangeStart, BigDecimal rangeEnd) {

    List<BigDecimal> numeric = values
        .collect { Object value -> coerceScaleValue(value, scaleSpec) }
        .findAll { it != null } as List<BigDecimal>

    // Apply transform to find domain in transformed space
    if (scaleSpec.transformStrategy != null) {
      numeric = numeric
          .collect { scaleSpec.transformStrategy.apply(it) }
          .findAll { it != null } as List<BigDecimal>
    }

    BigDecimal min, max
    if (numeric.isEmpty()) {
      min = 0.0
      max = 1.0
    } else {
      min = numeric.min()
      max = numeric.max()
      if (min == max) max = max + 1
    }

    // Apply limits from params
    List<Number> limits = scaleSpec.params['limits'] as List<Number>
    if (limits != null && limits.size() >= 2) {
      BigDecimal lower = coerceScaleValue(limits[0], scaleSpec)
      BigDecimal upper = coerceScaleValue(limits[1], scaleSpec)
      if (scaleSpec.transformStrategy != null) {
        lower = scaleSpec.transformStrategy.apply(lower)
        upper = scaleSpec.transformStrategy.apply(upper)
      }
      if (lower != null || upper != null) {
        BigDecimal candidateMin = lower != null ? lower : min
        BigDecimal candidateMax = upper != null ? upper : max
        if (candidateMin <= candidateMax) {
          min = candidateMin
          max = candidateMax
        } else {
          min = candidateMax
          max = candidateMin
        }
      }
    }

    // Apply expansion from params
    List<Number> expand = scaleSpec.params['expand'] as List<Number>
    if (expand != null && expand.size() >= 2) {
      BigDecimal mult = expand[0] != null ? expand[0] as BigDecimal : 0.05
      BigDecimal add = expand[1] != null ? expand[1] as BigDecimal : 0
      BigDecimal delta = max - min
      min = min - delta * mult - add
      max = max + delta * mult + add
    }

    new ContinuousCharmScale(
        scaleSpec: scaleSpec,
        rangeStart: rangeStart,
        rangeEnd: rangeEnd,
        domainMin: min,
        domainMax: max,
        expand: expand,
        limits: limits,
        transformStrategy: scaleSpec.transformStrategy
    )
  }

  private static DiscreteCharmScale trainDiscreteScale(
      List<Object> values, Scale scaleSpec,
      BigDecimal rangeStart, BigDecimal rangeEnd) {

    LinkedHashSet<String> unique = new LinkedHashSet<>()
    values.each { Object value ->
      if (value != null) {
        unique << value.toString()
      }
    }

    new DiscreteCharmScale(
        scaleSpec: scaleSpec,
        rangeStart: rangeStart,
        rangeEnd: rangeEnd,
        levels: new ArrayList<>(unique)
    )
  }

  private static BinnedCharmScale trainBinnedScale(
      List<Object> values, Scale scaleSpec,
      BigDecimal rangeStart, BigDecimal rangeEnd) {

    List<BigDecimal> numeric = coerceToNumeric(values, scaleSpec)
    if (numeric.isEmpty()) {
      return new BinnedCharmScale(
          scaleSpec: scaleSpec,
          rangeStart: rangeStart,
          rangeEnd: rangeEnd,
          domainMin: 0.0,
          domainMax: 1.0,
          binBoundaries: [0.0, 1.0],
          binCenters: [0.5]
      )
    }

    BigDecimal min = numeric.min()
    BigDecimal max = numeric.max()
    if (min == max) {
      max = max + 1
    }

    int bins = ValueConverter.asBigDecimal(scaleSpec.params?.bins)?.intValue() ?: 30
    if (bins < 1) {
      bins = 30
    }
    BigDecimal binwidth = ValueConverter.asBigDecimal(scaleSpec.params?.binwidth)
    if (binwidth == null || binwidth <= 0) {
      binwidth = (max - min) / bins
    } else {
      bins = ((max - min) / binwidth).ceil() as int
      bins = bins < 1 ? 1 : bins
      max = min + binwidth * bins
    }

    List<BigDecimal> boundaries = []
    for (int i = 0; i <= bins; i++) {
      boundaries << (min + i * binwidth)
    }
    List<BigDecimal> centers = []
    for (int i = 0; i < bins; i++) {
      centers << (boundaries[i] + boundaries[i + 1]) / 2
    }

    new BinnedCharmScale(
        scaleSpec: scaleSpec,
        rangeStart: rangeStart,
        rangeEnd: rangeEnd,
        domainMin: min,
        domainMax: max,
        binBoundaries: boundaries,
        binCenters: centers
    )
  }

  /**
   * Trains a size scale, respecting discrete endpoints and configured transforms.
   *
   * @param values data values for the size aesthetic
   * @param spec scale specification
   * @return trained scale, or null if continuous values are not numeric
   */
  static CharmScale trainSizeScale(List<Object> values, Scale spec) {
    Scale scaleSpec = spec ?: Scale.continuous()
    List<Number> range = scaleSpec.params?.range as List<Number>
    BigDecimal rangeStart = ValueConverter.asBigDecimal(range != null && range.size() > 0 ? range[0] : null) ?: 2.0
    BigDecimal rangeEnd = ValueConverter.asBigDecimal(range != null && range.size() > 1 ? range[1] : null) ?: 10.0
    if (scaleSpec.type == ScaleType.DISCRETE) {
      DiscreteCharmScale discrete = trainDiscreteScale(values, scaleSpec, rangeStart, rangeEnd) as DiscreteCharmScale
      discrete.interpolateEndpoints = true
      return discrete
    }
    if (scaleSpec.type == ScaleType.BINNED) {
      return trainBinnedScale(values, scaleSpec, rangeStart, rangeEnd)
    }

    if (scaleSpec.params?.identity == true) {
      List<BigDecimal> numeric = coerceToNumeric(values, scaleSpec)
      if (numeric.isEmpty()) {
        return null
      }
      BigDecimal min = numeric.min()
      BigDecimal max = ensureDomainRange(numeric.max(), min)
      return new ContinuousCharmScale(scaleSpec: scaleSpec, rangeStart: min, rangeEnd: max, domainMin: min, domainMax: max)
    }
    if (coerceToNumeric(values, scaleSpec).isEmpty()) {
      return null
    }
    trainPositionalScale(values, scaleSpec, rangeStart, rangeEnd)
  }

  /**
   * Trains a shape scale mapping data values to shape names.
   *
   * @param values data values for shape aesthetic
   * @return trained discrete scale for shape
   */
  private static CharmScale trainShapeScale(List<Object> values, Scale spec) {
    Scale scaleSpec = spec ?: Scale.discrete()
    List<Number> range = scaleSpec.params?.range as List<Number>
    BigDecimal rangeStart = ValueConverter.asBigDecimal(range != null && range.size() > 0 ? range[0] : null) ?: 0.0
    BigDecimal rangeEnd = ValueConverter.asBigDecimal(range != null && range.size() > 1 ? range[1] : null) ?: 1.0
    LinkedHashSet<String> unique = new LinkedHashSet<>()
    values.each { Object value ->
      if (value != null) {
        unique << value.toString()
      }
    }

    new DiscreteCharmScale(
        scaleSpec: scaleSpec,
        rangeStart: rangeStart,
        rangeEnd: rangeEnd,
        levels: new ArrayList<>(unique)
    )
  }

  /**
   * Trains an alpha scale, respecting discrete endpoints and configured transforms.
   *
   * @param values data values for the alpha aesthetic
   * @param spec scale specification
   * @return trained scale, or null if continuous values are not numeric
   */
  static CharmScale trainAlphaScale(List<Object> values, Scale spec) {
    Scale scaleSpec = spec ?: Scale.continuous()
    List<Number> range = scaleSpec.params?.range as List<Number>
    BigDecimal rangeStart = ValueConverter.asBigDecimal(range != null && range.size() > 0 ? range[0] : null) ?: 0.1
    BigDecimal rangeEnd = ValueConverter.asBigDecimal(range != null && range.size() > 1 ? range[1] : null) ?: 1.0
    if (scaleSpec.type == ScaleType.DISCRETE) {
      DiscreteCharmScale discrete = trainDiscreteScale(values, scaleSpec, rangeStart, rangeEnd) as DiscreteCharmScale
      discrete.interpolateEndpoints = true
      return discrete
    }
    if (scaleSpec.type == ScaleType.BINNED) {
      return trainBinnedScale(values, scaleSpec, rangeStart, rangeEnd)
    }

    if (scaleSpec.params?.identity == true) {
      List<BigDecimal> numeric = coerceToNumeric(values, scaleSpec)
      if (numeric.isEmpty()) {
        return null
      }
      BigDecimal min = numeric.min()
      BigDecimal max = ensureDomainRange(numeric.max(), min)
      return new ContinuousCharmScale(scaleSpec: scaleSpec, rangeStart: min, rangeEnd: max, domainMin: min, domainMax: max)
    }
    if (coerceToNumeric(values, scaleSpec).isEmpty()) {
      return null
    }
    trainPositionalScale(values, scaleSpec, rangeStart, rangeEnd)
  }

  private static CharmScale trainLinetypeScale(List<Object> values, Scale spec) {
    Scale scaleSpec = spec ?: Scale.discrete()
    trainDiscreteScale(values, scaleSpec, 0.0, 1.0)
  }

  /** Coerces a list of values to BigDecimal, filtering out nulls and non-numeric values. */
  private static List<BigDecimal> coerceToNumeric(List<Object> values, Scale scaleSpec = null) {
    values
        .collect { Object value -> coerceScaleValue(value, scaleSpec) }
        .findAll { it != null } as List<BigDecimal>
  }

  private static BigDecimal coerceScaleValue(Object value, Scale scaleSpec) {
    if (TemporalScaleUtil.isTemporalTransform(scaleSpec?.transformStrategy)) {
      return TemporalScaleUtil.toCanonicalValue(value, scaleSpec?.transformStrategy, scaleSpec?.params ?: [:])
    }
    ValueConverter.asBigDecimal(value)
  }

  /** Returns max adjusted to avoid zero-width domain (which would cause division by zero). */
  private static BigDecimal ensureDomainRange(BigDecimal max, BigDecimal min) {
    max == min ? max + 1 : max
  }

  /**
   * Determine whether the data should be treated as discrete.
   */
  private static boolean resolveDiscrete(List<Object> values, Scale spec) {
    if (spec?.type == ScaleType.DISCRETE) return true
    if (spec?.type == ScaleType.CONTINUOUS || spec?.type == ScaleType.TRANSFORM || spec?.type == ScaleType.DATE) {
      return false
    }
    // Auto-detect: discrete if any non-null value is not strictly numeric.
    !values.every { Object value ->
      value == null || ScaleUtils.isStrictNumeric(value)
    }
  }

}
