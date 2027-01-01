package se.alipsa.matrix.charm.render.stat

import se.alipsa.matrix.charm.CharmValidationException
import se.alipsa.matrix.charm.render.scale.ScaleUtils

import java.math.MathContext
import java.math.RoundingMode

/** Validated histogram grid descriptor. Bin-sized storage is allocated only after row preflight. */
@SuppressWarnings('DuplicateNumberLiteral')
class BinLayout {

  /** Maximum supplied or derived bin count per layer. Boundary alignment of a bins request may add one. */
  static final int MAX_BINS = 10_000
  /** Maximum bin-by-series output rows per layer. */
  static final int MAX_OUTPUT_ROWS = 100_000

  private static final String DEFAULT_CLOSED = 'right'
  private static final String BINS = 'bins'
  private static final String BINWIDTH = 'binwidth'
  private static final String BOUNDARY = 'boundary'
  private static final MathContext EDGE_CONTEXT = MathContext.DECIMAL128
  private static final MathContext LOWER_CONTEXT = new MathContext(34, RoundingMode.FLOOR)
  private static final MathContext UPPER_CONTEXT = new MathContext(34, RoundingMode.CEILING)

  int binCount
  boolean rightClosed
  List<BigDecimal> edges = []
  List<BigDecimal> centers = []
  private BigDecimal baseNumerator
  private BigDecimal stepNumerator
  private BigDecimal divisor = BigDecimal.ONE
  private BigDecimal dataMin
  private BigDecimal dataMax
  private boolean exactEndpoints

  /**
   * Validates parameters and computes an allocation-free layout descriptor, including empty input.
   * @param params effective stat parameters; bins defaults to 30 and closed to right
   * @param min minimum finite input or null
   * @param max maximum finite input or null
   * @return descriptor with bounded integer bin count
   */
  static BinLayout create(Map<String, Object> params, BigDecimal min, BigDecimal max) {
    BigDecimal requested = numberParam(params, BINS)
    requested = requested == null ? 30 : requested
    if (requested.stripTrailingZeros().scale() > 0) {
      throw new CharmValidationException("Invalid bins: ${params.bins}; expected an integer")
    }
    int requestedBins = checkedBinCount(requested, BINS, params.bins)
    BigDecimal width = numberParam(params, BINWIDTH)
    if (width != null && width <= 0) {
      throw new CharmValidationException("Invalid binwidth: ${params.binwidth}; expected a positive finite number")
    }
    BigDecimal boundary = numberParam(params, BOUNDARY)
    String closed = params.closed == null ? DEFAULT_CLOSED : params.closed.toString()
    if (!(closed in ['left', DEFAULT_CLOSED])) {
      throw new CharmValidationException("Invalid closed: ${params.closed}; expected left or right")
    }
    BinLayout layout = new BinLayout(rightClosed: closed == DEFAULT_CLOSED, dataMin: min, dataMax: max)
    if (min == null || max == null) {
      return layout
    }
    BigDecimal range = max - min
    if (range == 0) {
      BigDecimal span = width == null ? BigDecimal.ONE : width
      layout.baseNumerator = boundary == null ? min - span.divide(2.0) :
          boundary + (min - boundary).divide(span, 0, RoundingMode.FLOOR) * span
      layout.stepNumerator = span
      layout.binCount = 1
    } else if (width != null) {
      layout.baseNumerator = boundary == null ? min :
          boundary + (min - boundary).divide(width, 0, RoundingMode.FLOOR) * width
      layout.stepNumerator = width
      layout.binCount = checkedBinCount((max - layout.baseNumerator).divide(width, 0, RoundingMode.CEILING),
          BINWIDTH, params.binwidth)
    } else {
      BigDecimal count = requestedBins as BigDecimal
      layout.divisor = count
      layout.stepNumerator = range
      if (boundary == null) {
        layout.baseNumerator = min * count
        layout.binCount = requestedBins
        layout.exactEndpoints = true
      } else {
        BigDecimal firstIndex = ((min - boundary) * count).divide(range, 0, RoundingMode.FLOOR)
        BigDecimal lastIndex = ((max - boundary) * count).divide(range, 0, RoundingMode.CEILING)
        layout.baseNumerator = boundary * count + firstIndex * range
        // The span is at most requestedBins + 1, and requestedBins is already validated.
        layout.binCount = (lastIndex - firstIndex).intValueExact()
      }
    }
    layout
  }

  /**
   * Checks the exact bin-by-series product before counters or output are allocated.
   * @param bins grid count
   * @param series known series count or the number discovered so far
   * @param lowerBound true if an input scan can stop before discovering all series
   */
  static void validateOutputRows(Number bins, Number series, boolean lowerBound = false) {
    BigInteger binTotal = (bins as BigDecimal).toBigIntegerExact()
    BigInteger seriesTotal = (series as BigDecimal).toBigIntegerExact()
    BigInteger rows = binTotal * seriesTotal
    if (rows > MAX_OUTPUT_ROWS) {
      String product = formatCount(rows)
      String binText = formatCount(binTotal)
      String seriesText = formatCount(seriesTotal)
      String prefix = lowerBound ? 'at least ' : ''
      throw new CharmValidationException(
          "${prefix}${product} rows (${binText} bins × ${prefix}${seriesText} series) exceeds 100,000")
    }
  }

  /** Allocates shared edges/centers after the caller has validated the bin-by-series product. */
  void initialize() {
    if (binCount == 0) {
      return
    }
    edges = (0..binCount).collect { int index ->
      BigDecimal numerator = baseNumerator + index * stepNumerator
      MathContext context = index == 0 ? LOWER_CONTEXT : (index == binCount ? UPPER_CONTEXT : EDGE_CONTEXT)
      divisor == 1 ? numerator : numerator.divide(divisor, context)
    }
    if (exactEndpoints) {
      edges[0] = dataMin
      edges[binCount] = dataMax
    }
    if (edges.first() > dataMin || edges.last() < dataMax) {
      throw new CharmValidationException('Histogram grid does not contain its input extrema')
    }
    centers = []
    for (int i = 0; i < binCount; i++) {
      if (edges[i] >= edges[i + 1]) {
        throw new CharmValidationException('Histogram grid cannot represent strictly increasing edges at decimal128 precision')
      }
      centers << (edges[i] + edges[i + 1]).divide(2.0, EDGE_CONTEXT)
    }
  }

  /**
   * Finds membership by stored-edge comparisons, including both outer edges exactly once.
   * @param value finite observation in the validated grid
   * @return zero-based bin index
   */
  int indexOf(BigDecimal value) {
    if (value < edges.first() || value > edges.last()) {
      throw new CharmValidationException("Value ${value} is outside the histogram grid")
    }
    if (value == edges.first()) {
      return 0
    }
    int low = 1
    int high = binCount
    while (low < high) {
      int mid = (low + high).intdiv(2)
      boolean beforeEdge = rightClosed ? value <= edges[mid] : value < edges[mid]
      if (beforeEdge) {
        high = mid
      } else {
        low = mid + 1
      }
    }
    low - 1
  }

  private static String formatCount(BigInteger count) {
    String.format(Locale.ROOT, '%,d', count)
  }

  private static BigDecimal numberParam(Map<String, Object> params, String name) {
    if (params[name] == null) {
      return null
    }
    BigDecimal value = ScaleUtils.coerceStrictNumber(params[name])
    if (value == null) {
      throw new CharmValidationException("Invalid ${name}: ${params[name]}; expected a finite number")
    }
    value
  }

  private static int checkedBinCount(BigDecimal count, String param, Object supplied) {
    if (count < 1 || count > MAX_BINS) {
      throw new CharmValidationException(
          "Invalid ${param}: ${supplied} gives a bin count of ${count.toPlainString()}; expected 1 to ${MAX_BINS}")
    }
    count.intValueExact()
  }
}
