package se.alipsa.matrix.charm.render.scale

import se.alipsa.matrix.core.ValueConverter

/**
 * Utility methods for scale operations.
 */
@SuppressWarnings('DuplicateNumberLiteral')
@SuppressWarnings('ElseBlockBraces')
@SuppressWarnings('IfStatementBraces')
class ScaleUtils {

  /**
   * Coerce a value to a BigDecimal, handling null/NaN and string representations.
   *
   * @param value the value to coerce
   * @return the BigDecimal value, or null if the value cannot be converted
   */
  static BigDecimal coerceToNumber(Object value) {
    ValueConverter.asBigDecimal(value)
  }

  /**
   * Decide whether a raw data value is numeric for scale-type inference.
   *
   * <p>Unlike {@link ValueConverter#asBigDecimal(Object)}, this only accepts strings whose
   * entire trimmed text is a decimal literal. This keeps labels such as {@code Q1} discrete.</p>
   *
   * @param value raw data value
   * @return true if the value should be treated as numeric
   */
  static boolean isStrictNumeric(Object value) {
    coerceStrictNumber(value) != null || TemporalScaleUtil.isTemporalValue(value)
  }

  /**
   * Decide whether a color or fill value belongs on a continuous scale.
   *
   * <p>Unlike {@link #isStrictNumeric(Object)}, text is never continuous: numeric-looking strings,
   * such as factor levels, are categories.</p>
   *
   * @param value raw data value
   * @return true for numbers and temporal values
   */
  static boolean isContinuousColorValue(Object value) {
    !(value instanceof CharSequence) && isStrictNumeric(value)
  }

  /**
   * Tells whether a color or fill value is missing: null, NaN or infinite. Missing values say
   * nothing about whether a column is continuous.
   *
   * @param value raw data value
   * @return true if the value should be ignored when inferring the scale type
   */
  static boolean isMissingColorValue(Object value) {
    value == null || ((value instanceof Double || value instanceof Float) && !Double.isFinite((value as Number).doubleValue()))
  }

  /**
   * Coerce a raw data value to BigDecimal using strict parsing.
   *
   * @param value raw data value
   * @return the numeric value, or null when the value is not strictly numeric
   */
  static BigDecimal coerceStrictNumber(Object value) {
    if (value == null) {
      return null
    }
    if (value instanceof Double && (value.isNaN() || value.isInfinite())) {
      return null
    }
    if (value instanceof Float && (value.isNaN() || value.isInfinite())) {
      return null
    }
    if (value instanceof Number) {
      return ValueConverter.asBigDecimal(value)
    }
    if (value instanceof CharSequence) {
      String text = value.toString().trim()
      if (text.isEmpty()) {
        return null
      }
      BigDecimal parsed = null
      try {
        parsed = new BigDecimal(text)
      } catch (NumberFormatException ignored) {
        // A non-decimal string is not numeric for scale inference.
      }
      return parsed
    }
    null
  }

  /**
   * Build a list of evenly spaced values across a range.
   *
   * @param n the number of values to generate
   * @param range the output range [min, max]
   * @return list of interpolated Number values
   */
  static List<Number> interpolateRange(int n, List<? extends Number> range) {
    if (n <= 0) return []

    BigDecimal rMin = range[0] as BigDecimal
    BigDecimal rMax = range[1] as BigDecimal
    List<Number> values = []

    if (n == 1) {
      values << (rMin + rMax) / 2
      return values
    }

    def divisor = n - 1
    for (int i = 0; i < n; i++) {
      BigDecimal t = i / divisor
      values << rMin + t * (rMax - rMin)
    }
    values
  }

  /**
   * Perform linear interpolation from domain to range.
   *
   * @param value the value to transform (in domain space)
   * @param domainMin the minimum of the domain
   * @param domainMax the maximum of the domain
   * @param rangeMin the minimum of the range
   * @param rangeMax the maximum of the range
   * @return the transformed value in range space, or null if value is null
   */
  static BigDecimal linearTransform(BigDecimal value, BigDecimal domainMin, BigDecimal domainMax,
                                     BigDecimal rangeMin, BigDecimal rangeMax) {
    if (value == null) return null
    if (domainMax == domainMin) {
      return (rangeMin + rangeMax) / 2
    }
    BigDecimal normalized = (value - domainMin) / (domainMax - domainMin)
    rangeMin + normalized * (rangeMax - rangeMin)
  }

  /**
   * Perform inverse linear interpolation from range to domain.
   *
   * @param value the value to inverse transform (in range space)
   * @param domainMin the minimum of the domain
   * @param domainMax the maximum of the domain
   * @param rangeMin the minimum of the range
   * @param rangeMax the maximum of the range
   * @return the inverse transformed value in domain space, or null if value is null
   */
  static BigDecimal linearInverse(BigDecimal value, BigDecimal domainMin, BigDecimal domainMax,
                                   BigDecimal rangeMin, BigDecimal rangeMax) {
    if (value == null) return null
    if (rangeMax == rangeMin) {
      return (domainMin + domainMax) / 2
    }
    BigDecimal normalized = (value - rangeMin) / (rangeMax - rangeMin)
    domainMin + normalized * (domainMax - domainMin)
  }

  /**
   * Perform reversed linear interpolation from domain to range.
   *
   * @param value the value to transform (in domain space)
   * @param domainMin the minimum of the domain
   * @param domainMax the maximum of the domain
   * @param rangeMin the minimum of the range
   * @param rangeMax the maximum of the range
   * @return the transformed value in range space (reversed), or null if value is null
   */
  static BigDecimal linearTransformReversed(BigDecimal value, BigDecimal domainMin, BigDecimal domainMax,
                                             BigDecimal rangeMin, BigDecimal rangeMax) {
    if (value == null) return null
    if (domainMax == domainMin) {
      return (rangeMin + rangeMax) / 2
    }
    BigDecimal normalized = (value - domainMin) / (domainMax - domainMin)
    rangeMax - normalized * (rangeMax - rangeMin)
  }

  /**
   * Perform reversed inverse linear interpolation from range to domain.
   *
   * @param value the value to inverse transform (in range space)
   * @param domainMin the minimum of the domain
   * @param domainMax the maximum of the domain
   * @param rangeMin the minimum of the range
   * @param rangeMax the maximum of the range
   * @return the inverse transformed value in domain space, or null if value is null
   */
  static BigDecimal linearInverseReversed(BigDecimal value, BigDecimal domainMin, BigDecimal domainMax,
                                           BigDecimal rangeMin, BigDecimal rangeMax) {
    if (value == null) return null
    if (rangeMax == rangeMin) {
      return (domainMin + domainMax) / 2
    }
    BigDecimal normalized = (rangeMax - value) / (rangeMax - rangeMin)
    domainMin + normalized * (domainMax - domainMin)
  }

  /**
   * Calculate the midpoint of two BigDecimal values.
   *
   * @param a first value
   * @param b second value
   * @return the midpoint (a + b) / 2
   */
  static BigDecimal midpoint(BigDecimal a, BigDecimal b) {
    (a + b) / 2
  }

  /**
   * Build a stable break-to-label map where label indices correspond to original configured break indices.
   *
   * <p>When breaks are filtered later (for example, to trained levels), this mapping preserves
   * break/label pairing and avoids index drift.</p>
   *
   * @param breaks configured break values as strings
   * @param labels configured labels
   * @return map of break string to configured label
   */
  static Map<String, String> labelMapForConfiguredBreaks(List<String> breaks, List<String> labels) {
    if (breaks == null || breaks.isEmpty() || labels == null || labels.isEmpty()) {
      return [:]
    }
    Map<String, String> labelByBreak = [:]
    breaks.eachWithIndex { String breakValue, int idx ->
      if (breakValue == null || labelByBreak.containsKey(breakValue)) {
        return
      }
      if (idx < labels.size() && labels[idx] != null) {
        labelByBreak[breakValue] = labels[idx]
      }
    }
    labelByBreak
  }

  /**
   * Coerce configured breaks using a converter, failing fast on uncoercible values.
   *
   * @param configured configured breaks
   * @param converter value converter closure
   * @param context context label used in exception messages
   * @return coerced breaks
   */
  static List<Object> coerceConfiguredBreaksOrThrow(
      List configured,
      Closure<Object> converter,
      String context
  ) {
    if (configured == null || configured.isEmpty()) {
      return []
    }
    List<Object> resolved = []
    configured.eachWithIndex { Object value, int idx ->
      Object converted = converter.call(value)
      if (converted == null) {
        throw new IllegalArgumentException(
            "Unable to coerce configured ${context} break at index ${idx}: ${value}"
        )
      }
      resolved << converted
    }
    resolved
  }

  /**
   * Find a "nice" number approximately equal to x for axis labeling.
   * Based on Wilkinson's algorithm.
   *
   * @param x the number to round
   * @param round if true, round the number; if false, take the ceiling
   * @return a "nice" number close to x
   */
  static BigDecimal niceNum(BigDecimal x, boolean round) {
    if (x == 0) return BigDecimal.ZERO

    BigDecimal absX = x.abs()
    int exp = absX.log10().floor().intValue()
    BigDecimal magnitude = BigDecimal.ONE.scaleByPowerOfTen(exp)
    BigDecimal f = absX / magnitude

    BigDecimal nf
    if (round) {
      if (f < 1.5) nf = 1
      else if (f < 3) nf = 2
      else if (f < 7) nf = 5
      else nf = 10
    } else {
      if (f <= 1) nf = 1
      else if (f <= 2) nf = 2
      else if (f <= 5) nf = 5
      else nf = 10
    }

    BigDecimal result = nf * magnitude
    x < 0 ? -result : result
  }

}
