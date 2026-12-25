package se.alipsa.matrix.stats.timeseries

/** Immutable design-aware Durbin-Watson inference options. */
final class DurbinWatsonOptions {

  final String alternative
  final Boolean exact
  final Boolean includeIntercept

  /**
   * Creates inference options.
   * @param alternative greater (positive autocorrelation, default), less (negative), or two.sided
   * @param exact null selects exact at n<100, true requests exact (normal approximation with a warning above 1000 observations), false forces normal approximation
   * @param includeIntercept null uses the frame's intercept, or true for the raw response/design API
   */
  DurbinWatsonOptions(String alternative = 'greater', Boolean exact = null, Boolean includeIntercept = null) {
    if (!(alternative in ['greater', 'less', 'two.sided'])) {
      throw new IllegalArgumentException("Alternative must be 'greater', 'less', or 'two.sided'")
    }
    this.alternative = alternative
    this.exact = exact
    this.includeIntercept = includeIntercept
  }
}
