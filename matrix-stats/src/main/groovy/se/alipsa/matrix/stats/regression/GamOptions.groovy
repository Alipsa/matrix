package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.stats.util.NumericConversion

/**
 * Gaussian GAM smoothing options. The default selects smoothing by REML.
 * A fixed scalar multiplies every raw curvature penalty, without S.scale normalization;
 * its effect depends on predictor units and basis choice. Zero disables penalization.
 */
@SuppressWarnings(['DuplicateStringLiteral'])
final class GamOptions implements FitOptions {
  final BigDecimal lambda
  final String method

  /** Creates automatic REML options. */
  GamOptions() {
    this(null, 'REML', false)
  }

  /**
   * Creates fixed REML options.
   * @param lambda finite nonnegative shared raw penalty multiplier; null is invalid
   */
  GamOptions(Number lambda) {
    this(lambda, 'REML', true)
  }

  private GamOptions(Number lambda, String method, boolean fixed) {
    if (!(method in ['REML', 'GCV.Cp'])) {
      throw new IllegalArgumentException('GAM method must be REML or GCV.Cp')
    }
    this.method = method
    if (fixed) {
      double value = NumericConversion.toFiniteDouble(lambda, 'lambda')
      if (value < 0) {
        throw new IllegalArgumentException('lambda must be finite and nonnegative')
      }
      this.lambda = BigDecimal.valueOf(value)
    } else {
      this.lambda = null
    }
  }

  /**
   * Selects smoothing automatically.
   * @param method REML (default) or GCV.Cp
   * @return automatic options with null lambda
   */
  static GamOptions auto(String method = 'REML') {
    new GamOptions(null, method, false)
  }

  /**
   * Disables smoothing selection and shares one raw multiplier across all smooths.
   * @param lambda finite nonnegative raw multiplier
   * @param method reported criterion, REML (default) or GCV.Cp
   * @return fixed options
   */
  static GamOptions fixed(Number lambda, String method = 'REML') {
    new GamOptions(lambda, method, true)
  }
}
