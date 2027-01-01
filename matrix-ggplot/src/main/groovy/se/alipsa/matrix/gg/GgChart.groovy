package se.alipsa.matrix.gg


import se.alipsa.groovy.svg.Svg
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gg.aes.Aes
import se.alipsa.matrix.gg.bridge.GgCharmCompiler
import se.alipsa.matrix.gg.coord.Coord
import se.alipsa.matrix.gg.facet.Facet
import se.alipsa.matrix.gg.geom.Geom
import se.alipsa.matrix.gg.layer.Layer
import se.alipsa.matrix.gg.layer.PositionType
import se.alipsa.matrix.gg.layer.StatType
import se.alipsa.matrix.gg.position.Position
import se.alipsa.matrix.gg.scale.NewScaleMarker
import se.alipsa.matrix.gg.scale.Scale
import se.alipsa.matrix.gg.stat.Stats
import se.alipsa.matrix.gg.theme.Theme

/**
 * Main chart container for Grammar of Graphics plots.
 * Collects layers, scales, coordinates, themes, and facets,
 * then renders them to SVG on demand.
 */
class GgChart {

  /** Base dataset for the chart */
  Matrix data

  /** Global aesthetic mappings */
  Aes globalAes

  /** Composition layers */
  List<Layer> layers = []

  /** Coordinate system (default: Cartesian) */
  Coord coord

  /** Scale specifications */
  List<Scale> scales = []

  /** Theme configuration */
  Theme theme

  /** Faceting specification */
  Facet facet

  /** Labels (title, subtitle, axis labels, etc.) */
  Label labels

  /** Guide specifications for legends/colorbars */
  Guides guides

  /** Chart width in pixels */
  int width = 800

  /** Chart height in pixels */
  int height = 600

  /** CSS attribute configuration */
  CssAttributeConfig cssAttributes = new CssAttributeConfig()

  /**
   * Ordered components list that tracks layers, scales, and new-scale markers
   * in insertion order for the compiler to partition per-layer scales.
   */
  List<Object> components = []

  private static final String PARAM_STAT = 'stat'
  private static final String PARAM_POSITION = 'position'
  private static final String PARAM_MAPPING = 'mapping'
  private static final String PARAM_GEOM = 'geom'
  private static final String PARAM_WIDTH = 'width'
  private static final String PARAM_REVERSE = 'reverse'
  private static final String PARAM_SEED = 'seed'

  private static final Set<String> STAT_PARAM_KEYS = [
      'method', 'n', 'se', 'level', 'formula', 'degree',
      'bins', 'binwidth', 'fun', 'fun.y', 'fun.data', 'fun.args', PARAM_WIDTH, 'coef',
      'geometry', 'quantiles', 'xlim', PARAM_SEED
  ] as Set<String>

  private static final Set<String> REVERSE_ONLY_PARAM_KEYS = [PARAM_REVERSE] as Set<String>

  private static final Map<String, StatType> STAT_ALIASES = [
      qqline    : StatType.QQ_LINE,
      sf_coords : StatType.SF_COORDINATES,
      bin_2d    : StatType.BIN2D,
      density2d : StatType.DENSITY_2D,
      summary2d : StatType.SUMMARY_2D,
      binhex    : StatType.BIN_HEX
  ].asImmutable()

  private static final Map<PositionType, Set<String>> POSITION_PARAM_KEYS = [
      (PositionType.DODGE): [PARAM_WIDTH] as Set<String>,
      (PositionType.DODGE2): [PARAM_WIDTH, 'padding', PARAM_REVERSE] as Set<String>,
      (PositionType.STACK): REVERSE_ONLY_PARAM_KEYS,
      (PositionType.FILL): REVERSE_ONLY_PARAM_KEYS,
      (PositionType.JITTER): [PARAM_WIDTH, 'height', PARAM_SEED] as Set<String>,
      (PositionType.NUDGE): ['x', 'y'] as Set<String>
  ]

  /**
   * Create a new chart with data and global aesthetics.
   */
  GgChart(Matrix data, Aes aes) {
    this.data = data
    this.globalAes = aes
    this.theme = GgPlot.theme_get()
  }

  /**
   * Add a geometric layer to the chart.
   * Creates a new Layer with the geom and default stat/position.
   */
  GgChart plus(Geom geom) {
    // Extract stat-related params from geom params
    Map statParams = [:]
    Aes layerAes = null
    StatType statOverride = geom.defaultStat
    PositionType positionOverride = geom.defaultPosition
    Map positionParams = new LinkedHashMap<>(geom.defaultPositionParams)
    if (geom.params) {
      // Copy params that are relevant for stats
      STAT_PARAM_KEYS.each { key ->
        if (geom.params.containsKey(key)) {
          statParams[key] = geom.params[key]
        }
      }
      if (geom.params.containsKey(PARAM_STAT)) {
        StatType parsed = parseStatType(geom.params[PARAM_STAT])
        if (parsed != null) {
          statOverride = parsed
        }
      }
      if (geom.params.containsKey(PARAM_POSITION)) {
        Position positionSpec = parsePositionSpec(geom.params[PARAM_POSITION])
        if (positionSpec != null) {
          positionOverride = positionSpec.positionType
          positionParams.clear()
          if (positionSpec.params) {
            positionParams.putAll(positionSpec.params)
          }
        }
      }
      positionParams.putAll(extractPositionParams(positionOverride, geom.params, positionParams))
      // Extract mapping parameter as layer aes
      if (geom.params.containsKey(PARAM_MAPPING)) {
        def mapping = geom.params[PARAM_MAPPING]
        if (mapping instanceof Aes) {
          layerAes = mapping as Aes
        }
      }
    }

    Layer layer = new Layer(
        geom: geom,
        stat: statOverride,
        position: positionOverride,
        aes: layerAes,  // Layer-specific aesthetics from mapping parameter
        params: geom.params ?: [:],
        statParams: statParams,
        positionParams: positionParams
    )
    layers << layer
    components << layer
    return this
  }

  /**
   * Parse a stat specification into a StatType enum value.
   * <p>
   * This method accepts several input types:
   * <ul>
   *   <li>A {@link StatType} enum value (returned as-is)</li>
   *   <li>A {@link Stats} object (extracts its statType property)</li>
   *   <li>A string or CharSequence (case-insensitive matching to known stat names)</li>
   * </ul>
   * Supported stat names are: 'identity', 'count', 'bin', 'boxplot', 'smooth',
   * 'summary', 'density', 'ydensity', 'bin2d', 'contour', 'ecdf', 'qq', 'qq_line',
   * 'unique', 'sample', 'function', 'sf', and 'sf_coordinates'.
   *
   * @param stat the stat specification to parse (may be null, StatType, Stat, or String)
   * @return the corresponding StatType, or null if the input is null
   * @throws IllegalArgumentException if the stat string is not recognized or the type is unsupported
   */
  private static StatType parseStatType(Object stat) {
    if (stat == null) {
      return null
    }
    if (stat instanceof StatType) {
      return stat as StatType
    }
    if (stat instanceof Stats) {
      return (stat as Stats).statType
    }
    if (stat instanceof CharSequence) {
      String key = stat.toString().trim().toLowerCase(Locale.ROOT)
      StatType alias = STAT_ALIASES[key]
      if (alias != null) {
        return alias
      }
      try {
        return StatType.valueOf(key.toUpperCase(Locale.ROOT))
      } catch (IllegalArgumentException ignored) {
        throw new IllegalArgumentException(
            "Unsupported stat: ${stat}. Known stats: ${StatType.values()*.name()*.toLowerCase(Locale.ROOT).sort()}")
      }
    }
    throw new IllegalArgumentException("Unsupported stat type: ${stat.getClass().name}")
  }

  private static Position parsePositionSpec(def position) {
    if (position == null) {
      return null
    }
    if (position instanceof Position) {
      return position as Position
    }
    if (position instanceof PositionType) {
      return new Position(position as PositionType)
    }
    if (position instanceof CharSequence) {
      PositionType parsed = parsePositionType(position.toString())
      if (parsed != null) {
        return new Position(parsed)
      }
    }
    return null
  }

  private static PositionType parsePositionType(String position) {
    if (position == null) {
      return null
    }
    return switch (position.toLowerCase(Locale.ROOT)) {
      case 'identity' -> PositionType.IDENTITY
      case 'dodge' -> PositionType.DODGE
      case 'dodge2' -> PositionType.DODGE2
      case 'stack' -> PositionType.STACK
      case 'fill' -> PositionType.FILL
      case 'jitter' -> PositionType.JITTER
      case 'nudge' -> PositionType.NUDGE
      default -> throw new IllegalArgumentException(
          "Unknown position type: '${position}'. Supported types: identity, dodge, dodge2, stack, fill, jitter, nudge")
    }
  }

  private static Map extractPositionParams(PositionType positionType, Map params, Map existing = [:]) {
    if (positionType == null || params == null) {
      return existing
    }
    Set<String> keys = POSITION_PARAM_KEYS[positionType]
    if (keys == null || keys.isEmpty()) {
      return existing
    }
    Map result = new LinkedHashMap<>(existing)
    keys.each { key ->
      if (params.containsKey(key) && !result.containsKey(key)) {
        result[key] = params[key]
      }
    }
    return result
  }

  /**
   * Add multiple components (geoms, stats, scales, themes, etc.) in a single step.
   * Nested lists are flattened.
   */
  GgChart plus(Iterable<?> parts) {
    if (parts == null) {
      return this
    }
    for (Object part : parts) {
      if (part == null) {
        continue
      }
      if (part instanceof Iterable) {
        this + (part as Iterable<?>)
        continue
      }
      if (part instanceof Geom) {
        this + (part as Geom)
        continue
      }
      if (part instanceof Annotate) {
        this + (part as Annotate)
        continue
      }
      if (part instanceof Theme) {
        this + (part as Theme)
        continue
      }
      if (part instanceof Layer) {
        this + (part as Layer)
        continue
      }
      if (part instanceof Scale) {
        this + (part as Scale)
        continue
      }
      if (part instanceof Facet) {
        this + (part as Facet)
        continue
      }
      if (part instanceof Coord) {
        this + (part as Coord)
        continue
      }
      if (part instanceof Label) {
        this + (part as Label)
        continue
      }
      if (part instanceof Guides) {
        this + (part as Guides)
        continue
      }
      if (part instanceof Stats) {
        this + (part as Stats)
        continue
      }
      if (part instanceof NewScaleMarker) {
        this + (part as NewScaleMarker)
        continue
      }
      throw new IllegalArgumentException("Unsupported gg component: ${part.getClass().name}")
    }
    return this
  }

  /**
   * Set or merge the theme for the chart.
   * If a theme is already set, the new theme is merged with it
   * (new theme's non-null properties override existing ones).
   */
  GgChart plus(Theme theme) {
    if (this.theme == null) {
      this.theme = theme
    } else {
      // Merge with existing theme
      this.theme = this.theme + theme
    }
    return this
  }

  /**
   * Add a pre-built layer.
   */
  GgChart plus(Layer layer) {
    if (layer == null) {
      return this
    }
    layers << layer
    components << layer
    return this
  }

  /**
   * Add an annotation object.
   */
  GgChart plus(Annotate annotate) {
    if (annotate == null) {
      return this
    }
    Layer annotateLayer = annotate.toLayer()
    layers << annotateLayer
    components << annotateLayer
    return this
  }

  /**
   * Add a scale specification.
   */
  GgChart plus(Scale scale) {
    if (scale == null) {
      return this
    }
    scales << scale
    components << scale
    return this
  }

  /**
   * Add a new-scale marker for per-layer scale partitioning.
   */
  GgChart plus(NewScaleMarker marker) {
    if (marker == null) {
      return this
    }
    components << marker
    return this
  }

  /**
   * Set the faceting specification.
   */
  GgChart plus(Facet facet) {
    this.facet = facet
    return this
  }

  /**
   * Set the coordinate system.
   */
  GgChart plus(Coord coord) {
    this.coord = coord
    return this
  }

  /**
   * Set labels (title, subtitle, axis labels, etc.)
   */
  GgChart plus(Label labels) {
    if (labels == null) {
      return this
    }
    if (this.labels == null) {
      this.labels = labels
      return this
    }
    if (labels.title) {
      this.labels.title = labels.title
    }
    if (labels.subTitle) {
      this.labels.subTitle = labels.subTitle
    }
    if (labels.caption) {
      this.labels.caption = labels.caption
    }
    if (labels.legendTitles) {
      this.labels.legendTitles = this.labels.legendTitles + labels.legendTitles
    }
    if (labels.xSet) {
      this.labels.x = labels.x
      this.labels.xSet = true
    }
    if (labels.ySet) {
      this.labels.y = labels.y
      this.labels.ySet = true
    }
    return this
  }

  /**
   * Add guide specifications for legends/colorbars.
   */
  GgChart plus(Guides guides) {
    if (guides == null) {
      return this
    }
    if (this.guides == null) {
      this.guides = guides
    } else {
      this.guides = this.guides + guides
    }
    return this
  }

  /**
   * Set CSS attribute configuration.
   */
  GgChart plus(CssAttributeConfig cssConfig) {
    if (cssConfig == null) {
      return this
    }
    this.cssAttributes = cssConfig
    return this
  }

  /**
   * Add a statistical transformation.
   * Creates a new layer with the stat applied.
   * Note: In ggplot2, stats can create their own geom (e.g., stat_summary with geom: "line")
   */
  GgChart plus(Stats stat) {
    if (stat == null) {
      return this
    }

    Map statParams = [:]
    Map geomParams = [:]
    if (stat.params) {
      stat.params.each { key, value ->
        if (STAT_PARAM_KEYS.contains(key as String)) {
          statParams[key] = value
        } else {
          geomParams[key] = value
        }
      }
    }
    Object mappingParam = geomParams.remove(PARAM_MAPPING)
    Aes layerAes = null
    if (mappingParam instanceof Aes) {
      layerAes = mappingParam as Aes
    } else if (mappingParam != null) {
      throw new IllegalArgumentException("stat mapping must be an aes(), got ${mappingParam.getClass().simpleName}")
    }
    Geom geom = null
    Object geomParam = statParams.remove(PARAM_GEOM) ?: geomParams.remove(PARAM_GEOM)
    if (geomParam instanceof Geom) {
      geom = geomParam as Geom
    } else if (geomParam instanceof String) {
      geom = geomFromName(geomParam as String, geomParams)
    }

    Layer layer = new Layer(
        geom: geom,
        stat: stat.statType ?: StatType.IDENTITY,
        position: geom?.defaultPosition ?: PositionType.IDENTITY,
        positionParams: new LinkedHashMap<>(geom?.defaultPositionParams ?: [:]),
        aes: layerAes,
        params: geom?.params ?: [:],
        statParams: statParams
    )
    layers << layer
    components << layer
    return this
  }

  private static Geom geomFromName(String name, Map params = [:]) {
    String key = name?.trim()?.toLowerCase(Locale.ROOT)
    Closure<Geom> factory = GeomRegistry.GEOM_REGISTRY[key]
    if (factory == null) {
      throw new IllegalArgumentException(
          "Unknown geom '${name}'. Known names: ${GeomRegistry.GEOM_REGISTRY.keySet().sort()}")
    }
    factory(params ?: [:])
  }

  /**
   * Render the chart to SVG.
   * Always produces a new Svg object.
   * @return The rendered SVG object
   */
  Svg render() {
    new GgCharmCompiler().render(this)
  }
}
