package se.alipsa.matrix.stats.distribution

import se.alipsa.matrix.stats.util.DecimalStats
import se.alipsa.matrix.stats.util.NumericConversion

/**
 * Student's t-distribution implementation.
 * Provides CDF and p-value calculations for t-tests.
 *
 * <p>Uses custom high-precision implementation with no external dependencies.</p>
 */
@SuppressWarnings('DuplicateNumberLiteral')
class TDistribution implements ContinuousDistribution {
  private static final String T_LABEL = 't'

  private final BigDecimal degreesOfFreedom

  TDistribution(BigDecimal degreesOfFreedom) {
    if (degreesOfFreedom <= 0) {
      throw new IllegalArgumentException("Degrees of freedom must be positive, got: $degreesOfFreedom")
    }
    this.degreesOfFreedom = degreesOfFreedom
  }

  TDistribution(double degreesOfFreedom) {
    this(degreesOfFreedom as BigDecimal)
  }

  TDistribution(Number degreesOfFreedom) {
    this(NumericConversion.toBigDecimal(degreesOfFreedom, 'degreesOfFreedom'))
  }

  /**
   * Computes the cumulative distribution function (CDF) of the t-distribution.
   * P(T <= t) where T follows a t-distribution with the specified degrees of freedom.
   *
   * @param t the t-value
   * @return probability P(T <= t)
   */
  double cdf(double t) {
    double x = degreesOfFreedom / (degreesOfFreedom + t * t)
    double beta = SpecialFunctions.regularizedIncompleteBeta(x, degreesOfFreedom / 2.0d, 0.5d)

    if (t >= 0) {
      return 1.0d - 0.5d * beta
    }
    return 0.5d * beta
  }

  BigDecimal cdf(BigDecimal t) {

    BigDecimal x = degreesOfFreedom.divide(degreesOfFreedom + t * t, java.math.MathContext.DECIMAL128)
    BigDecimal beta = SpecialFunctions.regularizedIncompleteBeta(x, degreesOfFreedom / 2.0, 0.5)

    if (t >= 0) {
      return BigDecimal.ONE - 0.5 * beta
    }
    return 0.5 * beta
  }

  BigDecimal cdf(Number t) {
    cdf(NumericConversion.toBigDecimal(t, T_LABEL))
  }

  /** Cumulative probability for the continuous-distribution interface. */
  @Override
  BigDecimal cumulativeProbability(Number t) {
    cdf(t)
  }

  /** Primitive compatibility bridge for cumulative probability. */
  @Override
  @Deprecated
  double cumulativeProbability(double t) {
    cdf(t)
  }

  /** Upper-tail probability evaluated directly through the incomplete beta function. */
  @Override
  BigDecimal survivalProbability(Number t) {
    oneTailedPValueUpper(t)
  }

  /** Primitive compatibility bridge for the upper-tail probability. */
  @Override
  @Deprecated
  double survivalProbability(double t) {
    oneTailedPValueUpper(t)
  }

  /**
   * Computes the two-tailed p-value for a t-statistic.
   * This is 2 * P(T > |t|) = 2 * (1 - CDF(|t|))
   *
   * @param t the t-statistic
   * @return two-tailed p-value
   */
  double twoTailedPValue(double t) {
    double absT = Math.abs(t)
    SpecialFunctions.regularizedIncompleteBeta(degreesOfFreedom / (degreesOfFreedom + absT * absT) as double, degreesOfFreedom / 2.0d as double, 0.5d)
  }

  BigDecimal twoTailedPValue(BigDecimal t) {
    BigDecimal absT = t.abs()
    SpecialFunctions.regularizedIncompleteBeta(degreesOfFreedom.divide(degreesOfFreedom + absT * absT, java.math.MathContext.DECIMAL128), degreesOfFreedom / 2.0, 0.5)
  }

  BigDecimal twoTailedPValue(Number t) {
    twoTailedPValue(NumericConversion.toBigDecimal(t, T_LABEL))
  }

  /**
   * Computes the one-tailed p-value for a t-statistic (upper tail).
   * This is P(T > t) = 1 - CDF(t)
   *
   * @param t the t-statistic
   * @return one-tailed p-value (upper)
   */
  BigDecimal oneTailedPValueUpper(BigDecimal t) {
    cdf(-t)
  }

  BigDecimal oneTailedPValueUpper(Number t) {
    oneTailedPValueUpper(NumericConversion.toBigDecimal(t, T_LABEL))
  }

  double oneTailedPValueUpper(double t) {
    cdf(-t)
  }

  /**
   * Computes the one-tailed p-value for a t-statistic (lower tail).
   * This is P(T < t) = CDF(t)
   *
   * @param t the t-statistic
   * @return one-tailed p-value (lower)
   */
  double oneTailedPValueLower(double t) {
    cdf(t)
  }

  BigDecimal oneTailedPValueLower(Number t) {
    cdf(NumericConversion.toBigDecimal(t, T_LABEL))
  }

  /**
   * Static convenience method for computing two-tailed p-value.
   *
   * @param t the t-statistic
   * @param df degrees of freedom
   * @return two-tailed p-value
   */
  static double pValue(double t, double df) {
    new TDistribution(df).twoTailedPValue(t)
  }

  static BigDecimal pValue(BigDecimal t, BigDecimal df) {
    new TDistribution(df).twoTailedPValue(t)
  }

  static BigDecimal pValue(Number t, Number df) {
    new TDistribution(df).twoTailedPValue(t)
  }

  /**
   * Computes the two-sample t-test p-value (two-tailed).
   *
   * @param sample1 first sample data
   * @param sample2 second sample data
   * @return two-tailed p-value for the difference in means
   */
  static double twoSampleTTest(double[] sample1, double[] sample2) {
    int n1 = sample1.length
    int n2 = sample2.length

    double mean1 = mean(sample1)
    double mean2 = mean(sample2)
    double var1 = variance(sample1, mean1)
    double var2 = variance(sample2, mean2)

    // Welch's t-test (unequal variances)
    double se = Math.sqrt(var1 / n1 + var2 / n2 as double)
    double t = (mean1 - mean2) / se

    // Welch-Satterthwaite degrees of freedom
    double num = Math.pow(var1 / n1 + var2 / n2 as double, 2)
    double denom = Math.pow(var1 / n1 as double, 2) / (n1 - 1) + Math.pow(var2 / n2 as double, 2) / (n2 - 1)
    double df = num / denom

    pValue(t, df)
  }

  /**
   * Computes the two-tailed Welch p-value from decimal samples.
   * @param sample1 first sample; at least two non-null observations
   * @param sample2 second sample; at least two non-null observations
   * @return two-tailed p-value
   * @throws IllegalArgumentException if a sample is null, too short, contains null values,
   *         or the standard error is zero
   */
  static BigDecimal twoSampleTTest(BigDecimal[] sample1, BigDecimal[] sample2) {
    twoSampleTTest(sample1 as List<BigDecimal>, sample2 as List<BigDecimal>)
  }

  /**
   * Computes the two-tailed Welch p-value from numeric lists, without omitting observations.
   * @param sample1 first sample; at least two finite, non-null observations
   * @param sample2 second sample; at least two finite, non-null observations
   * @return two-tailed p-value
   * @throws IllegalArgumentException if a sample is null, too short, has null/non-finite observations,
   *         or the standard error is zero
   */
  static BigDecimal twoSampleTTest(List<? extends Number> sample1, List<? extends Number> sample2) {
    List<BigDecimal> first = validatedSample(sample1, 'sample1')
    List<BigDecimal> second = validatedSample(sample2, 'sample2')
    int n1 = first.size()
    int n2 = second.size()
    BigDecimal mean1 = DecimalStats.mean(first)
    BigDecimal mean2 = DecimalStats.mean(second)
    BigDecimal var1 = DecimalStats.variance(first)
    BigDecimal var2 = DecimalStats.variance(second)
    BigDecimal se = DecimalStats.twoSampleStandardError(var1, n1, var2, n2)
    BigDecimal t = DecimalStats.statistic(mean1 - mean2, se)
    BigDecimal df = DecimalStats.welchDf(var1, n1, var2, n2)
    pValue(t, df)
  }

  /**
   * Computes the one-sample t-test p-value (two-tailed).
   *
   * @param mu the hypothesized population mean
   * @param sample the sample data
   * @return two-tailed p-value
   */
  static double oneSampleTTest(double mu, double[] sample) {
    int n = sample.length
    double mean = mean(sample)
    double sd = Math.sqrt(variance(sample, mean))
    double t = (mean - mu) / (sd / Math.sqrt(n))
    double df = n - 1
    pValue(t, df)
  }

  /**
   * Computes the two-tailed one-sample p-value from decimal observations.
   * @param mu hypothesized population mean
   * @param sample at least two non-null observations
   * @return two-tailed p-value
   * @throws IllegalArgumentException if mu or sample is null, sample is too short/contains nulls,
   *         or the standard error is zero
   */
  static BigDecimal oneSampleTTest(BigDecimal mu, BigDecimal[] sample) {
    oneSampleTTest(mu, sample as List<BigDecimal>)
  }

  /**
   * Computes the two-tailed one-sample p-value without omitting observations.
   * @param mu finite hypothesized population mean
   * @param sample at least two finite, non-null observations
   * @return two-tailed p-value
   * @throws IllegalArgumentException if mu/sample is null or non-finite, sample has fewer than two values,
   *         or the standard error is zero
   */
  static BigDecimal oneSampleTTest(Number mu, List<? extends Number> sample) {
    BigDecimal comparison = NumericConversion.toBigDecimal(mu, 'mu')
    List<BigDecimal> values = validatedSample(sample, 'sample')
    int n = values.size()
    BigDecimal mean = DecimalStats.mean(values)
    BigDecimal variance = DecimalStats.variance(values)
    BigDecimal t = DecimalStats.statistic(mean - comparison, DecimalStats.standardError(variance, n))
    BigDecimal df = n - 1
    pValue(t, df)
  }

  private static List<BigDecimal> validatedSample(List<? extends Number> sample, String label) {
    if (sample == null) {
      throw new IllegalArgumentException("${label.capitalize()} cannot be null")
    }
    if (sample.size() < 2) {
      throw new IllegalArgumentException("${label.capitalize()} requires at least 2 observations")
    }
    List<BigDecimal> values = []
    sample.eachWithIndex { Number value, int index ->
      if (value == null) {
        throw new IllegalArgumentException("${label.capitalize()} value at index ${index} cannot be null")
      }
      values << NumericConversion.toBigDecimal(value, "${label} value at index ${index}")
    }
    values
  }

  private static double mean(double[] values) {
    double sum = 0.0d
    for (double v : values) {
      sum += v
    }
    sum / values.length
  }

  private static double variance(double[] values, double mean) {
    double sum = 0.0d
    for (double v : values) {
      double diff = v - mean
      sum += diff * diff
    }
    sum / (values.length - 1)
  }
}
