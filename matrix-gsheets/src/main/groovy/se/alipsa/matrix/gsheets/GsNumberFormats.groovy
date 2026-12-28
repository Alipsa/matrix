package se.alipsa.matrix.gsheets

import groovy.transform.PackageScope

/** Shared decimal display policy and defensive input-scale validation. */
@PackageScope
class GsNumberFormats {
  // Library display/resource policies, not Google API limits.
  static final int DISPLAY_DECIMALS = 15
  static final int MAX_INPUT_SCALE = 10_000
  static final int SCIENTIFIC_SCALE = -1
  static final String SCIENTIFIC_PATTERN = '0.' + ('#' * (DISPLAY_DECIMALS - 1)) + 'E+00'

  private GsNumberFormats() { }

  /** Rejects pathological scales before stripping zeros or allocating a format pattern. */
  static void validateScale(BigDecimal value) {
    if (value.scale() > MAX_INPUT_SCALE) {
      throw new IllegalArgumentException("BigDecimal scale exceeds the defensive limit ${MAX_INPUT_SCALE}; explicitly reduce its scale or supply text")
    }
  }

  /**
   * Returns capped fixed decimals, SCIENTIFIC_SCALE when the cap drops significant digits
   * from a value with leading fractional zeros, or zero for automatic. Fixed display may round digits;
   * the original outgoing value is never rounded or rescaled here.
   */
  static int displayScale(BigDecimal value) {
    validateScale(value)
    if (value.scale() <= 0) {
      return 0
    }
    BigDecimal stripped = value.stripTrailingZeros()
    boolean capDropsDigits = stripped.scale() > DISPLAY_DECIMALS
    boolean leadingFractionZeros = stripped.signum() != 0 && stripped.scale() - stripped.precision() > 0
    if (capDropsDigits && leadingFractionZeros) {
      return SCIENTIFIC_SCALE
    }
    Math.min(value.scale(), DISPLAY_DECIMALS)
  }
}
