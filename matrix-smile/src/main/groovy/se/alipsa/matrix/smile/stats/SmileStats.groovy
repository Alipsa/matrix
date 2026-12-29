package se.alipsa.matrix.smile.stats

import smile.stat.distribution.BernoulliDistribution
import smile.stat.distribution.BetaDistribution
import smile.stat.distribution.BinomialDistribution
import smile.stat.distribution.ChiSquareDistribution
import smile.stat.distribution.ExponentialDistribution
import smile.stat.distribution.FDistribution
import smile.stat.distribution.GammaDistribution
import smile.stat.distribution.GaussianDistribution
import smile.stat.distribution.GeometricDistribution
import smile.stat.distribution.LogNormalDistribution
import smile.stat.distribution.PoissonDistribution
import smile.stat.distribution.TDistribution
import smile.stat.distribution.WeibullDistribution
import smile.stat.hypothesis.ChiSqTest
import smile.stat.hypothesis.CorTest
import smile.stat.hypothesis.FTest
import smile.stat.hypothesis.KSTest
import smile.stat.hypothesis.TTest

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.SmileUtil

/**
 * Statistical utilities leveraging Smile's statistics library.
 * Complements matrix-stats with ML-focused statistics including:
 * - Probability distributions
 * - Hypothesis tests
 * - Correlation matrices with significance testing
 */
class SmileStats {

  private static final int MINIMUM_SAMPLES = 2

  // ==================== Probability Distributions ====================

  /**
   * Create a Normal (Gaussian) distribution.
   *
   * @param mean the mean of the distribution (default 0)
   * @param sd the standard deviation (default 1)
   * @return a GaussianDistribution
   */
  static GaussianDistribution normal(double mean = 0.0, double sd = 1.0) {
    new GaussianDistribution(mean, sd)
  }

  /**
   * Fit a Normal distribution to data.
   *
   * @param data the data to fit
   * @return a fitted GaussianDistribution
   */
  static GaussianDistribution normalFit(double[] data) {
    GaussianDistribution.fit(data)
  }

  /**
   * Fit a Normal distribution to a Matrix column.
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @return a fitted GaussianDistribution
   */
  static GaussianDistribution normalFit(Matrix matrix, String column) {
    double[] compacted = compactDoubleArray(toDoubleArray(matrix, column))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, "normalFit on column '$column'")
    normalFit(compacted)
  }

  /**
   * Fit a Normal distribution to a list of numbers.
   * Null elements are excluded before fitting.
   *
   * @param data the data to fit
   * @return a fitted GaussianDistribution
   */
  static GaussianDistribution normalFit(List<? extends Number> data) {
    double[] compacted = compactDoubleArray(toDoubleArrayFromList(data))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, 'normalFit on List data')
    normalFit(compacted)
  }

  /**
   * Create a Poisson distribution.
   *
   * @param lambda the rate parameter (mean)
   * @return a PoissonDistribution
   */
  static PoissonDistribution poisson(double lambda) {
    new PoissonDistribution(lambda)
  }

  /**
   * Fit a Poisson distribution to data.
   *
   * @param data at least two non-negative integer counts
   * @return a fitted PoissonDistribution
   */
  static PoissonDistribution poissonFit(int[] data) {
    requireMinimumCount(data == null ? 0 : data.length, MINIMUM_SAMPLES, 'poissonFit on array data', 'values', '')
    PoissonDistribution.fit(data)
  }

  /**
   * Fit a Poisson distribution to a Matrix column, excluding nulls.
   * Requires at least two finite non-negative integral Number values in the int
   * range; numeric strings and fractions are rejected instead of coerced.
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @return a fitted PoissonDistribution
   */
  static PoissonDistribution poissonFit(Matrix matrix, String column) {
    int[] counts = toIntArray(matrix, column)
    requireMinimumCount(counts.length, MINIMUM_SAMPLES, "poissonFit on column '$column'")
    poissonFit(counts)
  }

  /**
   * Create a Binomial distribution.
   *
   * @param n number of trials
   * @param p probability of success
   * @return a BinomialDistribution
   */
  static BinomialDistribution binomial(int n, double p) {
    new BinomialDistribution(n, p)
  }

  /**
   * Create an Exponential distribution.
   *
   * @param lambda the rate parameter
   * @return an ExponentialDistribution
   */
  static ExponentialDistribution exponential(double lambda) {
    new ExponentialDistribution(lambda)
  }

  /**
   * Fit an Exponential distribution to data.
   *
   * @param data the data to fit
   * @return a fitted ExponentialDistribution
   */
  static ExponentialDistribution exponentialFit(double[] data) {
    ExponentialDistribution.fit(data)
  }

  /**
   * Fit an Exponential distribution to a Matrix column.
   * Null values are excluded before fitting.
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @return a fitted ExponentialDistribution
   */
  static ExponentialDistribution exponentialFit(Matrix matrix, String column) {
    double[] compacted = compactDoubleArray(toDoubleArray(matrix, column))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, "exponentialFit on column '$column'")
    exponentialFit(compacted)
  }

  /**
   * Fit an Exponential distribution to a list of numbers.
   * Null elements are excluded before fitting.
   *
   * @param data the data to fit
   * @return a fitted ExponentialDistribution
   */
  static ExponentialDistribution exponentialFit(List<? extends Number> data) {
    double[] compacted = compactDoubleArray(toDoubleArrayFromList(data))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, 'exponentialFit on List data')
    exponentialFit(compacted)
  }

  /**
   * Create a Gamma distribution.
   *
   * @param shape the shape parameter (k or alpha)
   * @param scale the scale parameter (theta)
   * @return a GammaDistribution
   */
  static GammaDistribution gamma(double shape, double scale) {
    new GammaDistribution(shape, scale)
  }

  /**
   * Fit a Gamma distribution to data.
   *
   * @param data the data to fit
   * @return a fitted GammaDistribution
   */
  static GammaDistribution gammaFit(double[] data) {
    GammaDistribution.fit(data)
  }

  /**
   * Fit a Gamma distribution to a Matrix column.
   * Null values are excluded before fitting.
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @return a fitted GammaDistribution
   */
  static GammaDistribution gammaFit(Matrix matrix, String column) {
    double[] compacted = compactDoubleArray(toDoubleArray(matrix, column))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, "gammaFit on column '$column'")
    gammaFit(compacted)
  }

  /**
   * Fit a Gamma distribution to a list of numbers.
   * Null elements are excluded before fitting.
   *
   * @param data the data to fit
   * @return a fitted GammaDistribution
   */
  static GammaDistribution gammaFit(List<? extends Number> data) {
    double[] compacted = compactDoubleArray(toDoubleArrayFromList(data))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, 'gammaFit on List data')
    gammaFit(compacted)
  }

  /**
   * Create a Beta distribution.
   *
   * @param alpha first shape parameter
   * @param beta second shape parameter
   * @return a BetaDistribution
   */
  static BetaDistribution beta(double alpha, double beta) {
    new BetaDistribution(alpha, beta)
  }

  /**
   * Fit a Beta distribution to data (values must be in [0,1]).
   *
   * @param data the data to fit
   * @return a fitted BetaDistribution
   */
  static BetaDistribution betaFit(double[] data) {
    BetaDistribution.fit(data)
  }

  /**
   * Fit a Beta distribution to a Matrix column.
   * Null values are excluded before fitting. Values must be in [0,1].
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @return a fitted BetaDistribution
   */
  static BetaDistribution betaFit(Matrix matrix, String column) {
    double[] compacted = compactDoubleArray(toDoubleArray(matrix, column))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, "betaFit on column '$column'")
    betaFit(compacted)
  }

  /**
   * Fit a Beta distribution to a list of numbers.
   * Null elements are excluded before fitting. Values must be in [0,1].
   *
   * @param data the data to fit
   * @return a fitted BetaDistribution
   */
  static BetaDistribution betaFit(List<? extends Number> data) {
    double[] compacted = compactDoubleArray(toDoubleArrayFromList(data))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, 'betaFit on List data')
    betaFit(compacted)
  }

  /**
   * Create a Chi-Square distribution.
   *
   * @param df degrees of freedom
   * @return a ChiSquareDistribution
   */
  static ChiSquareDistribution chiSquare(int df) {
    new ChiSquareDistribution(df)
  }

  /**
   * Create a Student's t distribution.
   *
   * @param df degrees of freedom
   * @return a TDistribution
   */
  static TDistribution studentT(int df) {
    new TDistribution(df)
  }

  /**
   * Create an F distribution.
   *
   * @param df1 numerator degrees of freedom
   * @param df2 denominator degrees of freedom
   * @return an FDistribution
   */
  static FDistribution fDistribution(int df1, int df2) {
    new FDistribution(df1, df2)
  }

  /**
   * Generate a random sample from a Uniform distribution.
   * Note: Smile does not include a UniformDistribution class, so this is implemented manually.
   *
   * @param min the lower bound
   * @param max the upper bound
   * @return a random value uniformly distributed between min and max
   */
  static double uniformRandom(double min, double max) {
    Random random = new Random()
    min + random.nextDouble() * (max - min)
  }

  /**
   * Create a Log-Normal distribution.
   *
   * @param mu the mean of the underlying normal distribution
   * @param sigma the standard deviation of the underlying normal distribution
   * @return a LogNormalDistribution
   */
  static LogNormalDistribution logNormal(double mu, double sigma) {
    new LogNormalDistribution(mu, sigma)
  }

  /**
   * Fit a Log-Normal distribution to data.
   *
   * @param data the data to fit
   * @return a fitted LogNormalDistribution
   */
  static LogNormalDistribution logNormalFit(double[] data) {
    LogNormalDistribution.fit(data)
  }

  /**
   * Fit a Log-Normal distribution to a Matrix column.
   * Null values are excluded before fitting.
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @return a fitted LogNormalDistribution
   */
  static LogNormalDistribution logNormalFit(Matrix matrix, String column) {
    double[] compacted = compactDoubleArray(toDoubleArray(matrix, column))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, "logNormalFit on column '$column'")
    logNormalFit(compacted)
  }

  /**
   * Fit a Log-Normal distribution to a list of numbers.
   * Null elements are excluded before fitting.
   *
   * @param data the data to fit
   * @return a fitted LogNormalDistribution
   */
  static LogNormalDistribution logNormalFit(List<? extends Number> data) {
    double[] compacted = compactDoubleArray(toDoubleArrayFromList(data))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, 'logNormalFit on List data')
    logNormalFit(compacted)
  }

  /**
   * Create a Weibull distribution.
   *
   * @param shape the shape parameter (k)
   * @param scale the scale parameter (lambda)
   * @return a WeibullDistribution
   */
  static WeibullDistribution weibull(double shape, double scale) {
    new WeibullDistribution(shape, scale)
  }

  // Note: WeibullDistribution.fit() is not available in Smile 4.x
  // Users can create WeibullDistribution manually with estimated parameters

  /**
   * Create a Bernoulli distribution.
   *
   * @param p the probability of success
   * @return a BernoulliDistribution
   */
  static BernoulliDistribution bernoulli(double p) {
    new BernoulliDistribution(p)
  }

  /**
   * Create a Geometric distribution.
   *
   * @param p the probability of success
   * @return a GeometricDistribution
   */
  static GeometricDistribution geometric(double p) {
    new GeometricDistribution(p)
  }

  // ==================== Hypothesis Tests ====================

  /**
   * One-sample t-test: tests whether the mean of a sample differs from a specified value.
   *
   * @param data the sample data
   * @param mu the hypothesized mean
   * @return a TTest result containing t-statistic, degrees of freedom, and p-value
   */
  static TTest tTestOneSample(double[] data, double mu) {
    TTest.test(data, mu)
  }

  /**
   * One-sample t-test on a Matrix column.
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @param mu the hypothesized mean
   * @return a TTest result
   */
  static TTest tTestOneSample(Matrix matrix, String column, double mu) {
    double[] compacted = compactDoubleArray(toDoubleArray(matrix, column))
    requireMinimumSamples(compacted, MINIMUM_SAMPLES, "tTestOneSample on column '$column'")
    tTestOneSample(compacted, mu)
  }

  /**
   * Two-sample t-test (independent samples): tests whether two samples have the same mean.
   *
   * @param x first sample
   * @param y second sample
   * @param equalVariance whether to assume equal variances (default false = Welch's t-test)
   * @return a TTest result
   */
  static TTest tTestTwoSample(double[] x, double[] y, boolean equalVariance = false) {
    TTest.test(x, y, equalVariance)
  }

  /**
   * Two-sample t-test on Matrix columns.
   *
   * @param matrix the Matrix containing the data
   * @param column1 first column name
   * @param column2 second column name
   * @return a TTest result
   */
  static TTest tTestTwoSample(Matrix matrix, String column1, String column2, boolean equalVariance = false) {
    double[] x = compactDoubleArray(toDoubleArray(matrix, column1))
    double[] y = compactDoubleArray(toDoubleArray(matrix, column2))
    requireMinimumSamples(x, MINIMUM_SAMPLES, "tTestTwoSample on column '$column1'")
    requireMinimumSamples(y, MINIMUM_SAMPLES, "tTestTwoSample on column '$column2'")
    tTestTwoSample(x, y, equalVariance)
  }

  /**
   * Paired t-test: tests whether the mean difference between paired observations is zero.
   *
   * @param x first sample
   * @param y second sample (must be same length as x)
   * @return a TTest result
   */
  static TTest tTestPaired(double[] x, double[] y) {
    TTest.testPaired(x, y)
  }

  /**
   * Paired t-test on Matrix columns.
   *
   * @param matrix the Matrix containing the data
   * @param column1 first column name
   * @param column2 second column name
   * @return a TTest result
   */
  static TTest tTestPaired(Matrix matrix, String column1, String column2) {
    double[][] pair = toPairwiseComplete(toDoubleArray(matrix, column1), toDoubleArray(matrix, column2))
    requireMinimumPairs(pair, MINIMUM_SAMPLES, "tTestPaired on columns '$column1' and '$column2'")
    tTestPaired(pair[0], pair[1])
  }

  /**
   * F-test for equality of variances.
   *
   * @param x first sample
   * @param y second sample
   * @return an FTest result containing F-statistic and p-value
   */
  static FTest fTest(double[] x, double[] y) {
    FTest.test(x, y)
  }

  /**
   * F-test on Matrix columns.
   *
   * @param matrix the Matrix containing the data
   * @param column1 first column name
   * @param column2 second column name
   * @return an FTest result
   */
  static FTest fTest(Matrix matrix, String column1, String column2) {
    double[] x = compactDoubleArray(toDoubleArray(matrix, column1))
    double[] y = compactDoubleArray(toDoubleArray(matrix, column2))
    requireMinimumSamples(x, MINIMUM_SAMPLES, "fTest on column '$column1'")
    requireMinimumSamples(y, MINIMUM_SAMPLES, "fTest on column '$column2'")
    fTest(x, y)
  }

  /**
   * Lilliefors test for normality using sample sd (ddof=1), without mutating data.
   * Uses the Dallal-Wilkinson approximation for small p and statsmodels 0.14.6
   * BSD-licensed table interpolation otherwise. Approximate p-values have a 0.990
   * ceiling, no 0.001 floor; existing calls perform no simulations (O(n log n)).
   * Requires at least five finite, nonconstant observations.
   *
   * @param data at least five finite, nonconstant sample values
   * @return a KSTest result containing the KS statistic and p-value
   */
  static KSTest ksTestNormality(double[] data) {
    double distance = Lilliefors.statistic(data)
    new KSTest('Lilliefors approximation', distance, Lilliefors.probability(distance, data.length))
  }

  /**
   * Lilliefors normality test on a Matrix column, compacting null/NaN values.
   * At least five finite, nonconstant observations must remain; p is capped at
   * 0.990 with no 0.001 floor, as in the array approximation overload.
   *
   * @param matrix the Matrix containing the data
   * @param column the column name
   * @return a KSTest result
   */
  static KSTest ksTestNormality(Matrix matrix, String column) {
    ksTestNormality(normalityColumnData(matrix, column))
  }

  /**
   * Simulated Lilliefors normality calibration; does not mutate data or global RNG state.
   * Uses a stable sample sd (ddof=1) and standard-normal resamples with refitting.
   * Cost is O(resamples * n log n); p=(exceedances+1)/(resamples+1).
   *
   * @param data at least five finite, nonconstant observations
   * @param resamples positive simulation count, required (no default)
   * @param seed local random seed, required (no default)
   * @return KS distance and simulated fitted-normal p-value (not capped at 0.990)
   * @throws IllegalArgumentException for invalid observations or resample count
   */
  static KSTest ksTestNormality(double[] data, int resamples, long seed) {
    double distance = Lilliefors.statistic(data)
    new KSTest('Lilliefors simulation', distance, Lilliefors.simulate(distance, data.length, resamples, seed))
  }

  /**
   * Simulated Lilliefors test on a Matrix column, excluding null/NaN values.
   *
   * @param matrix source data
   * @param column numeric column; at least five finite, nonconstant values must remain
   * @param resamples positive simulation count, required (no default)
   * @param seed local random seed, required (no default)
   * @return KS distance and simulated fitted-normal p-value
   * @throws IllegalArgumentException for invalid observations or resample count
   */
  static KSTest ksTestNormality(Matrix matrix, String column, int resamples, long seed) {
    ksTestNormality(normalityColumnData(matrix, column), resamples, seed)
  }

  /**
   * Two-sample Kolmogorov-Smirnov test. Neither input array is mutated.
   * Tests whether two samples come from the same distribution.
   *
   * @param x first sample
   * @param y second sample
   * @return a KSTest result
   */
  static KSTest ksTestTwoSample(double[] x, double[] y) {
    KSTest.test(x.clone(), y.clone())
  }

  /**
   * Two-sample KS test on Matrix columns.
   *
   * @param matrix the Matrix containing the data
   * @param column1 first column name
   * @param column2 second column name
   * @return a KSTest result
   */
  static KSTest ksTestTwoSample(Matrix matrix, String column1, String column2) {
    double[] x = compactDoubleArray(toDoubleArray(matrix, column1))
    double[] y = compactDoubleArray(toDoubleArray(matrix, column2))
    requireMinimumSamples(x, MINIMUM_SAMPLES, "ksTestTwoSample on column '$column1'")
    requireMinimumSamples(y, MINIMUM_SAMPLES, "ksTestTwoSample on column '$column2'")
    ksTestTwoSample(x, y)
  }

  /**
   * Chi-square goodness of fit test.
   *
   * @param observed observed frequencies (counts)
   * @param expected expected probabilities (must sum to 1.0)
   * @return a ChiSqTest result containing chi-square statistic and p-value
   */
  static ChiSqTest chiSquareTest(int[] observed, double[] expected) {
    ChiSqTest.test(observed, expected)
  }

  /**
   * Chi-square test of independence on a contingency table.
   *
   * @param contingencyTable a 2D array representing the contingency table
   * @return a ChiSqTest result
   */
  static ChiSqTest chiSquareTestIndependence(int[][] contingencyTable) {
    ChiSqTest.test(contingencyTable)
  }

  // ==================== Correlation with Significance ====================

  /**
   * Pearson correlation test with significance.
   *
   * @param x first variable
   * @param y second variable
   * @return a CorTest result containing correlation coefficient, t-statistic, and p-value
   */
  static CorTest correlationTest(double[] x, double[] y) {
    CorTest.pearson(x, y)
  }

  /**
   * Pearson correlation test on Matrix columns.
   *
   * @param matrix the Matrix containing the data
   * @param column1 first column name
   * @param column2 second column name
   * @return a CorTest result
   */
  static CorTest correlationTest(Matrix matrix, String column1, String column2) {
    double[][] pair = toPairwiseComplete(toDoubleArray(matrix, column1), toDoubleArray(matrix, column2))
    requireMinimumPairs(pair, MINIMUM_SAMPLES, "correlationTest on columns '$column1' and '$column2'")
    correlationTest(pair[0], pair[1])
  }

  /**
   * Spearman rank correlation test with significance.
   *
   * @param x first variable
   * @param y second variable
   * @return a CorTest result
   */
  static CorTest spearmanTest(double[] x, double[] y) {
    CorTest.spearman(x, y)
  }

  /**
   * Spearman correlation test on Matrix columns.
   *
   * @param matrix the Matrix containing the data
   * @param column1 first column name
   * @param column2 second column name
   * @return a CorTest result
   */
  static CorTest spearmanTest(Matrix matrix, String column1, String column2) {
    double[][] pair = toPairwiseComplete(toDoubleArray(matrix, column1), toDoubleArray(matrix, column2))
    requireMinimumPairs(pair, MINIMUM_SAMPLES, "spearmanTest on columns '$column1' and '$column2'")
    spearmanTest(pair[0], pair[1])
  }

  /**
   * Kendall rank correlation test with significance.
   *
   * @param x first variable
   * @param y second variable
   * @return a CorTest result
   */
  static CorTest kendallTest(double[] x, double[] y) {
    CorTest.kendall(x, y)
  }

  /**
   * Kendall correlation test on Matrix columns.
   *
   * @param matrix the Matrix containing the data
   * @param column1 first column name
   * @param column2 second column name
   * @return a CorTest result
   */
  static CorTest kendallTest(Matrix matrix, String column1, String column2) {
    double[][] pair = toPairwiseComplete(toDoubleArray(matrix, column1), toDoubleArray(matrix, column2))
    requireMinimumPairs(pair, MINIMUM_SAMPLES, "kendallTest on columns '$column1' and '$column2'")
    kendallTest(pair[0], pair[1])
  }

  /**
   * Compute a correlation matrix with significance for all numeric columns.
   * Returns a Matrix containing the correlation coefficients.
   *
   * @param matrix the input Matrix
   * @param columns optional list of column names to include (all numeric if not specified)
   * @param method correlation method
   * @return a Matrix with correlation coefficients (column names as row/col headers)
   */
  static Matrix correlationMatrix(Matrix matrix, List<String> columns = null, CorrelationMethod method = CorrelationMethod.PEARSON) {
    correlationWithSignificance(matrix, columns, method)['correlation']
  }

  /**
   * Compute a correlation matrix with significance for all numeric columns.
   * Returns a Matrix containing the correlation coefficients.
   *
   * <p><b>Note for {@code @CompileStatic} callers:</b> passing {@code null} as the
   * second argument is ambiguous between {@code List<String>} and
   * {@code CorrelationMethod}. Cast explicitly, e.g.
   * {@code correlationMatrix(matrix, (List<String>) null)}.</p>
   *
   * @param matrix the input Matrix
   * @param method correlation method
   * @return a Matrix with correlation coefficients (column names as row/col headers)
   */
  static Matrix correlationMatrix(Matrix matrix, CorrelationMethod method) {
    correlationMatrix(matrix, null, method)
  }

  /**
   * Compute a correlation matrix with significance for all numeric columns.
   * Returns a Matrix containing the correlation coefficients.
   *
   * @param matrix the input Matrix
   * @param columns optional list of column names to include (all numeric if not specified)
   * @param method correlation method name: "pearson", "spearman", or "kendall"
   * @return a Matrix with correlation coefficients (column names as row/col headers)
   */
  static Matrix correlationMatrix(Matrix matrix, List<String> columns, String method) {
    correlationMatrix(matrix, columns, parseCorrelationMethod(method))
  }

  /**
   * Compute a p-value matrix for correlations.
   * Returns a Matrix containing the p-values for each pair of variables.
   *
   * @param matrix the input Matrix
   * @param columns optional list of column names to include
   * @param method correlation method
   * @return a Matrix with p-values
   */
  static Matrix pValueMatrix(Matrix matrix, List<String> columns = null, CorrelationMethod method = CorrelationMethod.PEARSON) {
    correlationWithSignificance(matrix, columns, method)['pvalue']
  }

  /**
   * Compute a p-value matrix for correlations.
   * Returns a Matrix containing the p-values for each pair of variables.
   *
   * <p><b>Note for {@code @CompileStatic} callers:</b> passing {@code null} as the
   * second argument is ambiguous between {@code List<String>} and
   * {@code CorrelationMethod}. Cast explicitly, e.g.
   * {@code pValueMatrix(matrix, (List<String>) null)}.</p>
   *
   * @param matrix the input Matrix
   * @param method correlation method
   * @return a Matrix with p-values
   */
  static Matrix pValueMatrix(Matrix matrix, CorrelationMethod method) {
    pValueMatrix(matrix, null, method)
  }

  /**
   * Compute a p-value matrix for correlations.
   * Returns a Matrix containing the p-values for each pair of variables.
   *
   * @param matrix the input Matrix
   * @param columns optional list of column names to include
   * @param method correlation method name: "pearson", "spearman", or "kendall"
   * @return a Matrix with p-values
   */
  static Matrix pValueMatrix(Matrix matrix, List<String> columns, String method) {
    pValueMatrix(matrix, columns, parseCorrelationMethod(method))
  }

  /**
   * Compute both correlation matrix and p-value matrix.
   * Returns a Map with keys "correlation" and "pvalue", each containing a Matrix.
   *
   * @param matrix the input Matrix
   * @param columns optional list of column names to include
   * @param method correlation method
   * @return a Map with "correlation" and "pvalue" matrices
   */
  static Map<String, Matrix> correlationWithSignificance(Matrix matrix, List<String> columns = null, CorrelationMethod method = CorrelationMethod.PEARSON) {
    List<String> numericCols = columns ?: SmileUtil.getNumericColumnNames(matrix)
    int n = numericCols.size()

    double[][] corMatrix = new double[n][n]
    double[][] pMatrix = new double[n][n]
    double[][] data = new double[n][]

    // Extract data arrays
    for (int i = 0; i < n; i++) {
      data[i] = toDoubleArray(matrix, numericCols[i])
    }

    // Compute correlations and p-values
    for (int i = 0; i < n; i++) {
      corMatrix[i][i] = 1.0
      pMatrix[i][i] = 0.0
      for (int j = i + 1; j < n; j++) {
        double[][] pair = toPairwiseComplete(data[i], data[j])
        requireMinimumPairs(pair, MINIMUM_SAMPLES,
            "correlation between '${numericCols[i]}' and '${numericCols[j]}'")
        CorTest result = method.correlate(pair[0], pair[1])
        corMatrix[i][j] = result.cor()
        corMatrix[j][i] = result.cor()
        pMatrix[i][j] = result.pvalue()
        pMatrix[j][i] = result.pvalue()
      }
    }

    [
        correlation: matrixFromCorrelation(numericCols, corMatrix),
        pvalue     : matrixFromCorrelation(numericCols, pMatrix)
    ]
  }

  /**
   * Compute both correlation matrix and p-value matrix.
   * Returns a Map with keys "correlation" and "pvalue", each containing a Matrix.
   *
   * <p><b>Note for {@code @CompileStatic} callers:</b> passing {@code null} as the
   * second argument is ambiguous between {@code List<String>} and
   * {@code CorrelationMethod}. Cast explicitly, e.g.
   * {@code correlationWithSignificance(matrix, (List<String>) null)}.</p>
   *
   * @param matrix the input Matrix
   * @param method correlation method
   * @return a Map with "correlation" and "pvalue" matrices
   */
  static Map<String, Matrix> correlationWithSignificance(Matrix matrix, CorrelationMethod method) {
    correlationWithSignificance(matrix, null, method)
  }

  /**
   * Compute both correlation matrix and p-value matrix.
   * Returns a Map with keys "correlation" and "pvalue", each containing a Matrix.
   *
   * @param matrix the input Matrix
   * @param columns optional list of column names to include
   * @param method correlation method name: "pearson", "spearman", or "kendall"
   * @return a Map with "correlation" and "pvalue" matrices
   */
  static Map<String, Matrix> correlationWithSignificance(Matrix matrix, List<String> columns, String method) {
    correlationWithSignificance(matrix, columns, parseCorrelationMethod(method))
  }

  private static CorrelationMethod parseCorrelationMethod(String method) {
    if (method == null) {
      return CorrelationMethod.PEARSON
    }
    try {
      CorrelationMethod.valueOf(method.toUpperCase())
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Unknown correlation method: '$method'. Supported: pearson, spearman, kendall", e)
    }
  }

  // ==================== Distribution Utilities ====================

  /**
   * Generate random samples from a Normal distribution.
   *
   * @param n number of samples
   * @param mean the mean
   * @param sd the standard deviation
   * @return array of random samples
   */
  static double[] randomNormal(int n, double mean = 0.0, double sd = 1.0) {
    GaussianDistribution dist = normal(mean, sd)
    double[] samples = new double[n]
    for (int i = 0; i < n; i++) {
      samples[i] = dist.rand()
    }
    samples
  }

  /**
   * Generate random samples from a Poisson distribution.
   *
   * @param n number of samples
   * @param lambda the rate parameter
   * @return array of random samples
   */
  static int[] randomPoisson(int n, double lambda) {
    PoissonDistribution dist = poisson(lambda)
    int[] samples = new int[n]
    for (int i = 0; i < n; i++) {
      samples[i] = (int) dist.rand()
    }
    samples
  }

  /**
   * Generate random samples from a Binomial distribution.
   *
   * @param sampleCount number of samples
   * @param trials number of trials per sample
   * @param p probability of success
   * @return array of random samples
   */
  static int[] randomBinomial(int sampleCount, int trials, double p) {
    BinomialDistribution dist = binomial(trials, p)
    int[] samples = new int[sampleCount]
    for (int i = 0; i < sampleCount; i++) {
      samples[i] = (int) dist.rand()
    }
    samples
  }

  /**
   * Generate random samples from a Uniform distribution.
   *
   * @param n number of samples
   * @param min lower bound
   * @param max upper bound
   * @return array of random samples
   */
  static double[] randomUniform(int n, double min = 0.0, double max = 1.0) {
    Random random = new Random()
    double range = max - min
    double[] samples = new double[n]
    for (int i = 0; i < n; i++) {
      samples[i] = min + random.nextDouble() * range
    }
    samples
  }

  /**
   * Generate random samples from an Exponential distribution.
   *
   * @param n number of samples
   * @param lambda the rate parameter
   * @return array of random samples
   */
  static double[] randomExponential(int n, double lambda) {
    ExponentialDistribution dist = exponential(lambda)
    double[] samples = new double[n]
    for (int i = 0; i < n; i++) {
      samples[i] = dist.rand()
    }
    samples
  }

  // ==================== Helper Methods ====================

  /**
   * Convert a Matrix column to a double array, mapping null to {@code Double.NaN}.
   * Pre-existing NaN values in the source data are preserved as-is, so downstream
   * helpers ({@code compactDoubleArray}, {@code toPairwiseComplete}) treat both
   * null-originated and pre-existing NaN identically — both are excluded from
   * statistical computations.
   */
  private static double[] toDoubleArray(Matrix matrix, String column) {
    List<?> col = matrix.column(column)
    double[] result = new double[col.size()]
    for (int i = 0; i < col.size(); i++) {
      Object val = col.get(i)
      result[i] = val != null ? val as double : Double.NaN
    }
    result
  }

  private static double[] normalityColumnData(Matrix matrix, String column) {
    double[] compacted = compactDoubleArray(toDoubleArray(matrix, column))
    requireMinimumSamples(compacted, Lilliefors.MIN_SAMPLES, "ksTestNormality on column '$column'")
    compacted
  }

  private static double[] compactDoubleArray(double[] data) {
    double[] buf = new double[data.length]
    int idx = 0
    for (double v : data) {
      if (!Double.isNaN(v)) { buf[idx++] = v }
    }
    if (idx == data.length) { return data }
    Arrays.copyOf(buf, idx)
  }

  private static double[][] toPairwiseComplete(double[] x, double[] y) {
    int n = Math.min(x.length, y.length)
    double[] xBuf = new double[n]
    double[] yBuf = new double[n]
    int idx = 0
    for (int i = 0; i < n; i++) {
      if (!Double.isNaN(x[i]) && !Double.isNaN(y[i])) {
        xBuf[idx] = x[i]
        yBuf[idx] = y[i]
        idx++
      }
    }
    if (idx < n) {
      xBuf = Arrays.copyOf(xBuf, idx)
      yBuf = Arrays.copyOf(yBuf, idx)
    }
    [xBuf, yBuf] as double[][]
  }

  private static void requireMinimumPairs(double[][] pair, int minimum, String context) {
    if (pair[0].length < minimum) {
      throw new IllegalArgumentException(
          "$context requires at least $minimum complete pairs, but found ${pair[0].length}. " +
          'Use SmileFeatures.dropna() or fillna() before computing paired statistics.')
    }
  }

  private static void requireMinimumSamples(double[] data, int minimum, String context) {
    requireMinimumCount(data.length, minimum, context)
  }

  private static void requireMinimumCount(int count, int minimum, String context,
      String valueDescription = 'non-null values',
      String hint = 'Use SmileFeatures.dropna() or fillna() before computing statistics.') {
    if (count < minimum) {
      throw new IllegalArgumentException(
          "$context requires at least $minimum $valueDescription, but found $count." + (hint ? " $hint" : ''))
    }
  }

  private static int[] toIntArray(Matrix matrix, String column) {
    List<?> col = matrix.column(column)
    int[] buf = new int[col.size()]
    int idx = 0
    col.eachWithIndex { Object value, int row ->
      if (value != null) {
        String context = "Poisson count at row $row in column '$column'"
        if (!(value instanceof Number) || !Double.isFinite(value as double)) {
          throw new IllegalArgumentException("$context must be a finite non-negative integer Number: $value")
        }
        BigDecimal count = value as BigDecimal
        if (count < 0) { throw new IllegalArgumentException("$context must be non-negative: $value") }
        try {
          buf[idx++] = count.intValueExact()
        } catch (ArithmeticException cause) {
          throw new IllegalArgumentException("$context must be integral and within the int range: $value", cause)
        }
      }
    }
    idx < col.size() ? Arrays.copyOf(buf, idx) : buf
  }

  private static double[] toDoubleArrayFromList(List<? extends Number> data) {
    double[] buf = new double[data.size()]
    int idx = 0
    for (Number val : data) {
      buf[idx++] = val != null ? val as double : Double.NaN
    }
    buf
  }

  private static Matrix matrixFromCorrelation(List<String> columnNames, double[][] data) {
    Map<String, List<?>> matrixData = [:]

    // First column: row names
    matrixData.put('', columnNames as List<?>)

    // Remaining columns: correlation values
    for (int j = 0; j < columnNames.size(); j++) {
      List<Double> colData = []
      for (int i = 0; i < columnNames.size(); i++) {
        colData << data[i][j]
      }
      matrixData.put(columnNames[j], colData as List<?>)
    }

    Matrix.builder()
        .data(matrixData)
        .matrixName('Correlation Matrix')
        .build()
  }

}
