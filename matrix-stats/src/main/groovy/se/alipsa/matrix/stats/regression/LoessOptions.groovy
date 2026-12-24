package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.stats.util.NumericConversion

/** Immutable univariate loess options; the default interpolated surface matches R. */
final class LoessOptions implements FitOptions {

  final double span
  final int degree
  final String surface
  final BigDecimal cell

  /**
   * Creates local polynomial regression options. All generated arities initialize every field.
   * @param span neighborhood fraction in (0,1], default 0.75
   * @param degree local polynomial degree, one or two, default 2
   * @param surface interpolate (default) or direct; direct mode permits extrapolation
   * @param cell positive interpolation grid multiplier, default 0.2; ignored by direct mode
   */
  LoessOptions(Number span = 0.75, int degree = 2, String surface = 'interpolate', Number cell = 0.2) {
    double normalizedSpan = NumericConversion.toFiniteDouble(span, 'span')
    if (normalizedSpan <= 0.0d || normalizedSpan > 1.0d) {
      throw new IllegalArgumentException('span must be in (0, 1]')
    }
    if (degree < 1 || degree > 2) {
      throw new IllegalArgumentException('degree must be 1 or 2')
    }
    if (!(surface in ['interpolate', 'direct'])) {
      throw new IllegalArgumentException('surface must be interpolate or direct')
    }
    BigDecimal normalizedCell = NumericConversion.toBigDecimal(cell, 'cell')
    if (normalizedCell <= 0 || !Double.isFinite(normalizedCell.doubleValue())) {
      throw new IllegalArgumentException('cell must be finite and positive')
    }
    this.span = normalizedSpan
    this.degree = degree
    this.surface = surface
    this.cell = normalizedCell
  }
}
