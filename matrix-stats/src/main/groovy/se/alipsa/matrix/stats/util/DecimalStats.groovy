package se.alipsa.matrix.stats.util

import java.math.MathContext

/**
 * Internal significant-precision moments and t-test arithmetic, independent of core rounding defaults.
 * Callers retain responsibility for input filtering and validation.
 */
final class DecimalStats {

  static final MathContext CONTEXT = MathContext.DECIMAL128

  private DecimalStats() {
  }

  /**
   * Computes a mean without fixed decimal-place rounding.
   * @param values numeric observations; null entries are omitted
   * @return the mean, or null for an empty sample
   */
  static BigDecimal mean(List<? extends Number> values) {
    List<? extends Number> observed = values.findAll { it != null }
    if (observed.isEmpty()) {
      return null
    }
    BigDecimal sum = 0G
    observed.each { Number value -> sum += value as BigDecimal }
    sum.divide(observed.size() as BigDecimal, CONTEXT)
  }

  /**
   * Computes a centered variance using exact squared deviations and DECIMAL128 division.
   * @param values numeric observations; null entries are omitted
   * @param sample use the sample denominator n-1 (default true), otherwise n
   * @return variance, or null if the denominator is not positive
   */
  static BigDecimal variance(List<? extends Number> values, boolean sample = true) {
    List<? extends Number> observed = values.findAll { it != null }
    int denominator = observed.size() - (sample ? 1 : 0)
    if (denominator <= 0) {
      return null
    }
    BigDecimal center = mean(observed)
    BigDecimal sum = 0G
    observed.each { Number value ->
      BigDecimal difference = (value as BigDecimal) - center
      sum += difference * difference
    }
    sum.divide(denominator as BigDecimal, CONTEXT)
  }

  /**
   * Computes standard deviation with DECIMAL128 square-root precision.
   * @param values numeric observations; null entries are omitted
   * @param sample use sample variance (default true), otherwise population variance
   * @return standard deviation, or null if variance is undefined
   */
  static BigDecimal sd(List<? extends Number> values, boolean sample = true) {
    variance(values, sample)?.sqrt(CONTEXT)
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
   */
  static BigDecimal statistic(BigDecimal difference, BigDecimal standardError) {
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
  static BigDecimal welchStandardError(BigDecimal firstVariance, int firstSize, BigDecimal secondVariance, int secondSize) {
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
}
