package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.stats.util.NumericConversion

/** Immutable quantile-regression options; weights/offsets and inferential standard errors are unsupported. */
final class QuantileOptions implements FitOptions {

  final BigDecimal tau

  /**
   * Creates quantile options.
   * @param tau quantile strictly between zero and one, default 0.5
   */
  QuantileOptions(Number tau = 0.5) {
    BigDecimal quantile = NumericConversion.toBigDecimal(tau, 'tau')
    if (quantile <= 0 || quantile >= 1) {
      throw new IllegalArgumentException('tau must be in the open interval (0, 1)')
    }
    this.tau = quantile
  }
}
