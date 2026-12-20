package se.alipsa.matrix.stats.util

import java.math.MathContext

/**
 * Internal significant-precision moments and t-test arithmetic, independent of core rounding defaults.
 * Callers retain responsibility for input validation. Moment operations omit null and non-finite values,
 * matching core Stat; hypothesis-test boundaries reject non-finite observations before counting samples.
 *
 * <p><strong>Internal API:</strong> public visibility permits use across stats implementation packages.
 * This class is not a supported consumer API and may change without compatibility guarantees.
 * It bridges older compatible core versions until the minimum-core consolidation decision is made.</p>
 */
final class DecimalStats {

  static final MathContext CONTEXT = MathContext.DECIMAL128

  private DecimalStats() {
  }

  /**
   * Computes a mean without fixed decimal-place rounding.
   * @param values numeric observations; null and non-finite entries are omitted
   * @return the mean, or null for an empty sample
   */
  static BigDecimal mean(List<? extends Number> values) {
    meanOf(finiteValues(values))
  }

  /**
   * Computes a centered variance using exact squared deviations and DECIMAL128 division.
   * @param values numeric observations; null and non-finite entries are omitted
   * @param sample use the sample denominator n-1 (default true), otherwise n
   * @return variance, or null if the denominator is not positive
   */
  static BigDecimal variance(List<? extends Number> values, boolean sample = true) {
    List<BigDecimal> observed = finiteValues(values)
    centeredVariance(observed, meanOf(observed), sample)
  }

  /**
   * Computes standard deviation with DECIMAL128 square-root precision.
   * @param values numeric observations; null and non-finite entries are omitted
   * @param sample use sample variance (default true), otherwise population variance
   * @return standard deviation, or null if variance is undefined
   */
  static BigDecimal sd(List<? extends Number> values, boolean sample = true) {
    variance(values, sample)?.sqrt(CONTEXT)
  }

  /**
   * Computes SD about an already computed mean, avoiding a second mean calculation during PCA preparation.
   * @param values numeric observations; null and non-finite entries are omitted
   * @param center mean of the eligible observations
   * @param sample use sample variance (default true), otherwise population variance
   * @return standard deviation, or null if variance is undefined
   */
  static BigDecimal sd(List<? extends Number> values, BigDecimal center, boolean sample = true) {
    centeredVariance(finiteValues(values), center, sample)?.sqrt(CONTEXT)
  }

  /**
   * Computes the standard error of a sample mean.
   * @param variance sample variance
   * @param size validated positive sample size
   * @return standard error
   */
  static BigDecimal standardError(BigDecimal variance, int size) {
    variance.divide(size as BigDecimal, CONTEXT).sqrt(CONTEXT)
  }

  /**
   * Computes a t-statistic from validated moments.
   * @param difference mean minus the comparison mean
   * @param standardError nonzero standard error
   * @return the t-statistic
   * @throws IllegalArgumentException if standard error is zero (essentially constant data)
   */
  static BigDecimal statistic(BigDecimal difference, BigDecimal standardError) {
    if (standardError == 0) {
      throw new IllegalArgumentException('data are essentially constant')
    }
    difference.divide(standardError, CONTEXT)
  }

  /**
   * Computes the standard error of the difference of two independent means.
   * @param firstVariance first sample variance (or pooled variance for Student's test)
   * @param firstSize first sample size, at least two
   * @param secondVariance second sample variance (or pooled variance for Student's test)
   * @param secondSize second sample size, at least two
   * @return standard error
   */
  static BigDecimal twoSampleStandardError(BigDecimal firstVariance, int firstSize, BigDecimal secondVariance, int secondSize) {
    (firstVariance.divide(firstSize as BigDecimal, CONTEXT) +
        secondVariance.divide(secondSize as BigDecimal, CONTEXT)).sqrt(CONTEXT)
  }

  /**
   * Computes Welch-Satterthwaite degrees of freedom.
   * @param firstVariance first sample variance
   * @param firstSize first sample size, at least two
   * @param secondVariance second sample variance
   * @param secondSize second sample size, at least two
   * @return degrees of freedom; at least one sample variance must be positive
   */
  static BigDecimal welchDf(BigDecimal firstVariance, int firstSize, BigDecimal secondVariance, int secondSize) {
    BigDecimal first = firstVariance.divide(firstSize as BigDecimal, CONTEXT)
    BigDecimal second = secondVariance.divide(secondSize as BigDecimal, CONTEXT)
    BigDecimal sum = first + second
    BigDecimal denominator = (first * first).divide((firstSize - 1) as BigDecimal, CONTEXT) +
        (second * second).divide((secondSize - 1) as BigDecimal, CONTEXT)
    (sum * sum).divide(denominator, CONTEXT)
  }

  private static List<BigDecimal> finiteValues(List<? extends Number> values) {
    values.findAll { Number value -> NumericConversion.isFinite(value) }
        .collect { Number value -> value as BigDecimal }
  }

  private static BigDecimal meanOf(List<BigDecimal> observed) {
    if (observed.isEmpty()) {
      return null
    }
    BigDecimal sum = observed.sum() as BigDecimal
    sum.divide(observed.size() as BigDecimal, CONTEXT)
  }

  private static BigDecimal centeredVariance(List<BigDecimal> observed, BigDecimal center, boolean sample) {
    int denominator = observed.size() - (sample ? 1 : 0)
    if (denominator <= 0) {
      return null
    }
    BigDecimal sum = 0G
    observed.each { BigDecimal value ->
      BigDecimal difference = value - center
      sum += difference * difference
    }
    sum.divide(denominator as BigDecimal, CONTEXT)
  }
}
