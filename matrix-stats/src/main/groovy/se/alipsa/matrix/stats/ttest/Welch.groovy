package se.alipsa.matrix.stats.ttest

import se.alipsa.matrix.stats.distribution.TDistribution
import se.alipsa.matrix.stats.util.DecimalStats
import se.alipsa.matrix.stats.util.NumericConversion

/**
 * Welch's t-test (also called unequal variances t-test) is a two-sample location test
 * which is used to test the hypothesis that two populations have equal means.
 *
 * <p>Unlike Student's t-test, Welch's t-test does not assume that the two populations
 * have equal variances, making it more robust in practice. This is the default behavior
 * of R's t.test() function.</p>
 * Null observations are omitted before computing sample sizes. Non-finite observations are rejected.
 *
 * <p>The test uses the Welch-Satterthwaite equation to compute the degrees of freedom,
 * which may result in non-integer degrees of freedom.</p>
 */
@SuppressWarnings('DuplicateNumberLiteral')
class Welch {

  /**
   * Performs Welch's t-test on two independent samples.
   *
   * <p>This method always uses Welch's t-test which does not assume equal variances.
   * This is generally recommended and follows R's default behavior.</p>
   *
   * @param first the first sample
   * @param second the second sample
   * @return a TtestResult containing all relevant statistics of the t-test
   * @throws IllegalArgumentException if inputs are null, empty, non-finite, or have insufficient observations
   */
  static TtestResult tTest(List<? extends Number> first, List<? extends Number> second) {
    if (first == null || second == null) {
      throw new IllegalArgumentException('Input lists cannot be null')
    }
    NumericConversion.validateFinite(first, 'first sample')
    NumericConversion.validateFinite(second, 'second sample')
    first = first.findAll { it != null }
    second = second.findAll { it != null }
    if (first.isEmpty() || second.isEmpty()) {
      throw new IllegalArgumentException('Input lists cannot be empty')
    }
    if (first.size() < 2 || second.size() < 2) {
      throw new IllegalArgumentException("Each sample must have at least 2 observations, got: first=${first.size()}, second=${second.size()}")
    }

    BigDecimal mean1 = DecimalStats.mean(first)
    BigDecimal mean2 = DecimalStats.mean(second)
    BigDecimal var1 = DecimalStats.variance(first, true)
    BigDecimal var2 = DecimalStats.variance(second, true)
    BigDecimal sd1 = var1.sqrt(DecimalStats.CONTEXT)
    BigDecimal sd2 = var2.sqrt(DecimalStats.CONTEXT)
    int n1 = first.size()
    int n2 = second.size()

    if (var1 == 0 && var2 == 0) {
      throw new IllegalArgumentException('data are essentially constant')
    }

    BigDecimal standardError = DecimalStats.twoSampleStandardError(var1, n1, var2, n2)
    BigDecimal t = DecimalStats.statistic(mean1 - mean2, standardError)
    BigDecimal degreesFreedom = DecimalStats.welchDf(var1, n1, var2, n2)
    def p = TDistribution.pValue(t, degreesFreedom)
    BigDecimal firstMean = mean1
    BigDecimal secondMean = mean2
    BigDecimal firstVariance = var1
    BigDecimal secondVariance = var2
    BigDecimal firstSd = sd1
    BigDecimal secondSd = sd2
    int firstCount = n1
    int secondCount = n2
    new TtestResult(
      description: "Welch's two sample t-test",
      tVal: t,
      df: degreesFreedom,
      mean1: firstMean,
      mean2: secondMean,
      var1: firstVariance,
      var2: secondVariance,
      sd1: firstSd,
      sd2: secondSd,
      n1: firstCount,
      n2: secondCount,
      pVal: p
    )
  }
}
