package se.alipsa.matrix.stats.ttest

import se.alipsa.matrix.stats.distribution.TDistribution
import se.alipsa.matrix.stats.util.DecimalStats
import se.alipsa.matrix.stats.util.NumericConversion

import java.math.RoundingMode

/**
 * Student's t-test is a statistical hypothesis test used to compare the means of two populations.
 * This class implements the orthodox Student's t-test (also known as the independent samples t-test)
 * which assumes equal variances between the two populations.
 * Null observations are omitted; paired tests omit incomplete pairs. Non-finite observations are rejected.
 *
 * <p>For the two-sample t-test with equal variance assumption, the pooled variance formula is used:</p>
 *
 * <p>s<sub>p</sub><sup>2</sup> = [(n<sub>1</sub>-1)s<sub>1</sub><sup>2</sup> + (n<sub>2</sub>-1)s<sub>2</sub><sup>2</sup>] / (n<sub>1</sub>+n<sub>2</sub>-2)</p>
 *
 * <p>The t-statistic is then calculated as:</p>
 *
 * <p>t = (x̄<sub>1</sub> - x̄<sub>2</sub>) / (s<sub>p</sub> × √(1/n<sub>1</sub> + 1/n<sub>2</sub>))</p>
 *
 * <p>Degrees of freedom: df = n<sub>1</sub> + n<sub>2</sub> - 2</p>
 *
 * <p>where:</p>
 * <ul>
 *   <li>x̄<sub>1</sub> is the mean of the first sample</li>
 *   <li>x̄<sub>2</sub> is the mean of the second sample</li>
 *   <li>s<sub>1</sub><sup>2</sup> is the variance of the first sample</li>
 *   <li>s<sub>2</sub><sup>2</sup> is the variance of the second sample</li>
 *   <li>s<sub>p</sub><sup>2</sup> is the pooled variance</li>
 *   <li>n<sub>1</sub> is the size of the first sample</li>
 *   <li>n<sub>2</sub> is the size of the second sample</li>
 * </ul>
 *
 * <p>Note: The tTest() method can also perform Welch's t-test when equalVariance=false is specified,
 * which does not assume equal variances. For a cleaner API that always uses Welch's t-test,
 * see the {@link Welch} class.</p>
 */
@SuppressWarnings(['DuplicateNumberLiteral', 'DuplicateStringLiteral'])
class Student {

  private static final int SCALE = 15

  /**
   * The paired samples t-test is used to compare the means between two related groups of samples.
   * In this case, you have two values (i.e., pair of values) for the same samples.
   *
   * @param first the values for the first condition
   * @param second the values for the second condition
   * @return a PairedResult containing all relevant statistics of the t-test
   * @throws IllegalArgumentException if inputs are null, empty, of different sizes, or contain non-finite values
   */
  static PairedResult pairedTTest(List<? extends Number> first, List<? extends Number> second) {
    if (first == null || second == null) {
      throw new IllegalArgumentException('Input lists cannot be null')
    }
    if (first.isEmpty() || second.isEmpty()) {
      throw new IllegalArgumentException('Input lists cannot be empty')
    }
    Integer n1 = first.size()
    Integer n2 = second.size()
    if (n1 != n2) {
      throw new IllegalArgumentException('The two lists of values are of different size')
    }
    NumericConversion.validateFinite(first, 'first sample')
    NumericConversion.validateFinite(second, 'second sample')
    List<Integer> complete = (0..<n1).findAll { int i -> first[i] != null && second[i] != null }
    first = complete.collect { int i -> first[i] }
    second = complete.collect { int i -> second[i] }
    n1 = first.size()
    n2 = second.size()
    if (n1 < 2) {
      throw new IllegalArgumentException("Paired t-test requires at least 2 pairs of observations, got: $n1")
    }
    BigDecimal mean1 = DecimalStats.mean(first)
    BigDecimal mean2 = DecimalStats.mean(second)
    BigDecimal var1 = DecimalStats.variance(first, true)
    BigDecimal var2 = DecimalStats.variance(second, true)
    BigDecimal sd1 = var1.sqrt(DecimalStats.CONTEXT)
    BigDecimal sd2 = var2.sqrt(DecimalStats.CONTEXT)
    def df = n1 - 1

    List<BigDecimal> differences = (0..<n1).collect { int i -> (first[i] as BigDecimal) - (second[i] as BigDecimal) }
    BigDecimal differenceVariance = DecimalStats.variance(differences)
    BigDecimal sd = differenceVariance.sqrt(DecimalStats.CONTEXT)
    BigDecimal standardError = DecimalStats.standardError(differenceVariance, n1)
    if (sd == 0) {
      throw new IllegalArgumentException('data are essentially constant')
    }
    BigDecimal t = DecimalStats.statistic(DecimalStats.mean(differences), standardError)

    // Use native TDistribution for p-value calculation
    def p = TDistribution.pValue(t, df)
    int firstCount = n1
    int secondCount = n2
    BigDecimal firstMean = mean1.stripTrailingZeros()
    BigDecimal secondMean = mean2.stripTrailingZeros()
    BigDecimal firstVariance = var1
    BigDecimal secondVariance = var2
    BigDecimal differenceSd = sd
    BigDecimal firstSd = sd1
    BigDecimal secondSd = sd2
    BigDecimal degreesFreedom = df
    new PairedResult(
      description: 'Paired t-test',
      tVal: t,
      n1: firstCount,
      n2: secondCount,
      mean1: firstMean,
      mean2: secondMean,
      var1: firstVariance,
      var2: secondVariance,
      sd: differenceSd,
      sd1: firstSd,
      sd2: secondSd,
      pVal: p,
      df: degreesFreedom
    )
  }

  /**
   * Performs Student's t-test comparing the means of two independent samples.
   *
   * <p>This method implements the orthodox Student's t-test using pooled variance,
   * which assumes equal population variances. If variances are unequal, use {@link Welch#tTest} instead.</p>
   *
   * <p>The equalVariance parameter controls the behavior:</p>
   * <ul>
   *   <li><b>true</b>: Performs Student's t-test with pooled variance (assumes equal variances)</li>
   *   <li><b>false</b>: Throws exception directing user to use {@link Welch#tTest}</li>
   *   <li><b>null</b>: Auto-detect using rule of thumb max(var1, var2) / min(var1, var2) &lt; 4.
   *       If unequal variance is detected, throws exception</li>
   * </ul>
   *
   * @param first the first sample
   * @param second the second sample
   * @param equalVariance whether to assume equal variance (default: null = auto-detect)
   * @return a Result containing all relevant statistics of the t-test
   * @throws IllegalArgumentException if inputs are invalid or non-finite, if equalVariance=false,
   *         or if auto-detect determines unequal variance
   * @see Welch#tTest for Welch's t-test when variances are unequal
   */
  static Result tTest(List<? extends Number> first, List<? extends Number> second, Boolean equalVariance = null) {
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

    // Determine if we should assume equal variance
    boolean isEqualVariance
    if (equalVariance == null) {
      // Auto-detect using rule of thumb: https://www.statology.org/equal-variance-assumption/
      isEqualVariance = hasEqualVariance(var1, var2)
      if (!isEqualVariance) {
        throw new IllegalArgumentException(
          "Student's t-test requires equal variances. Variances differ significantly (var1=${var1}, var2=${var2}). " +
          'Use se.alipsa.matrix.stats.ttest.Welch.tTest() instead for unequal variances.'
        )
      }
    } else if (!equalVariance) {
      throw new IllegalArgumentException(
        "Student's t-test requires equal variances (equalVariance=true). " +
        'Use se.alipsa.matrix.stats.ttest.Welch.tTest() instead for unequal variances.'
      )
    } else {
      isEqualVariance = true
    }

    // Student's t-test with pooled variance
    BigDecimal pooledVar = ((n1 - 1) * var1 + (n2 - 1) * var2)
        .divide((n1 + n2 - 2) as BigDecimal, DecimalStats.CONTEXT)
    if (pooledVar == 0) {
      throw new IllegalArgumentException('data are essentially constant')
    }
    BigDecimal standardError = DecimalStats.twoSampleStandardError(pooledVar, n1, pooledVar, n2)
    BigDecimal t = DecimalStats.statistic(mean1 - mean2, standardError)
    BigDecimal degreesFreedom = n1 + n2 - 2
    def p = TDistribution.pValue(t, degreesFreedom)
    int firstCount = n1
    int secondCount = n2
    BigDecimal firstMean = mean1
    BigDecimal secondMean = mean2
    BigDecimal firstVariance = var1
    BigDecimal secondVariance = var2
    BigDecimal firstSd = sd1
    BigDecimal secondSd = sd2
    new Result(
      description: "Student's two sample t-test",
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

  /**
   * A One sample t-test tests the mean of a single group against a known mean.
   * t= (m−μ) / s/sqrt(n)
   * where
   * <ul>
   *  <li>m is the sample mean</li>
   *  <li>n is the sample size</li>
   *  <li>s is the sample standard deviation with n−1 degrees of freedom</li>
   *  <li>μ is the theoretical mean value</li>
   * </ul>
   *
   * @param values the sample values
   * @param comparison the theoretical mean to test against
   * @return a SingleResult containing all relevant statistics of the t-test
   * @throws IllegalArgumentException if input is null, empty, non-finite, or has insufficient observations
   */
  static SingleResult tTest(List<? extends Number> values, Number comparison) {
    if (values == null) {
      throw new IllegalArgumentException('Input list cannot be null')
    }
    NumericConversion.validateFinite(values, 'sample')
    values = values.findAll { it != null }
    if (values.isEmpty()) {
      throw new IllegalArgumentException('Input list cannot be empty')
    }
    if (comparison == null) {
      throw new IllegalArgumentException('Comparison value cannot be null')
    }

    NumericConversion.toBigDecimal(comparison, 'comparison')
    int n = values.size()
    if (n < 2) {
      throw new IllegalArgumentException("One-sample t-test requires at least 2 observations, got: $n")
    }
    BigDecimal mean = DecimalStats.mean(values)
    BigDecimal variance = DecimalStats.variance(values)
    BigDecimal sd = variance.sqrt(DecimalStats.CONTEXT)
    BigDecimal divisor = DecimalStats.standardError(variance, n)
    if (divisor == 0) {
      throw new IllegalArgumentException('data are essentially constant')
    }
    BigDecimal t = DecimalStats.statistic(mean - (comparison as BigDecimal), divisor)
    int degreesFreedom = n - 1
    def p = TDistribution.pValue(t, degreesFreedom)
    BigDecimal sampleMean = mean
    BigDecimal sampleVariance = variance
    BigDecimal sampleSd = sd
    int sampleSize = n
    new SingleResult(
      description: 'One Sample t-test',
      tVal: t,
      mean: sampleMean,
      var: sampleVariance,
      sd: sampleSd,
      n: sampleSize,
      df: degreesFreedom,
      pVal: p
    )
  }

  private static boolean hasEqualVariance(BigDecimal var1, BigDecimal var2) {
    if (var1 == 0 && var2 == 0) {
      return true
    }
    if (var1 == 0 || var2 == 0) {
      return false
    }
    BigDecimal larger = var1 > var2 ? var1 : var2
    BigDecimal smaller = var1 > var2 ? var2 : var1
    larger.divide(smaller, SCALE, RoundingMode.HALF_EVEN) < 4
  }

  /**
   * Result object for Student's two-sample t-test.
   * Extends TtestResult to maintain backwards compatibility.
   */
  static class Result extends TtestResult {
    // All properties and methods inherited from TtestResult
  }

  static class SingleResult {
    Integer n
    BigDecimal mean
    BigDecimal var
    BigDecimal sd
    BigDecimal tVal
    BigDecimal pVal
    Integer df
    String description

    SingleResult() {
    }

    SingleResult(String description) {
      this.description = description
    }

    BigDecimal getT() {
      tVal
    }

    BigDecimal getT(int numberOfDecimals) {
      getT().setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
    }

    BigDecimal getP() {
      pVal
    }

    BigDecimal getP(int numberOfDecimals) {
      getP().setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
    }

    Integer getDf() {
      df
    }

    BigDecimal getMean() {
      mean
    }

    BigDecimal getMean(int numberOfDecimals) {
      getMean().setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
    }


    BigDecimal getVar() {
      var
    }

    BigDecimal getVar(int numberOfDecimals) {
      getVar().setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
    }

    BigDecimal getSd() {
      sd
    }

    BigDecimal getSd(int numberOfDecimals) {
      getSd().setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
    }

    Integer getN() {
      n
    }

    String getDescription() {
      description
    }

    @Override
    String toString() {
      """
      ${getDescription()}
      t = ${getT(3)}, df = ${getDf()}, p = ${getP(3)}
      mean = ${getMean(3)}, size = ${getN()}, sd = ${getSd(3)}
      """.stripIndent()
    }
  }

  static class PairedResult extends Result {
    BigDecimal sd

    /**
     * @return the sample standard deviation of the differences
     */
    BigDecimal getSd() {
      sd
    }

    BigDecimal getSd(int numberOfDecimals) {
      getSd().setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
    }

    /**
     * Returns the standard error of the mean difference, using the number of complete pairs.
     * @return sample SD of differences divided by sqrt(n1)
     */
    BigDecimal getStandardError() {
      sd.divide((n1 as BigDecimal).sqrt(DecimalStats.CONTEXT), DecimalStats.CONTEXT)
    }

    /**
     * Returns the standard error rounded for display.
     * @param numberOfDecimals requested decimal places
     * @return rounded standard error of the mean difference
     */
    BigDecimal getStandardError(int numberOfDecimals) {
      getStandardError().setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
    }

    @Override
    String toString() {
      """
      ${getDescription()}
      t = ${getT(3)}, df = ${getDf()}, p = ${getP(4)}, sd diff = ${getSd(3)}, se diff = ${getStandardError(3)}
      x: mean = ${getMean1(3)}, size = ${getN1()}, sd = ${getSd1(3)}
      y: mean = ${getMean2(3)}, size = ${getN2()}, sd = ${getSd2(3)}
      """.stripIndent()
    }
  }
}
