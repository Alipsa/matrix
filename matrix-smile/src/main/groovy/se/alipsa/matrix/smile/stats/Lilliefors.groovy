package se.alipsa.matrix.smile.stats

import groovy.transform.PackageScope

import smile.stat.distribution.GaussianDistribution

import java.nio.charset.StandardCharsets

/**
 * Internal fitted-normal KS statistic and calibration with sample sd (ddof=1).
 * Small-tail formula: Dallal & Wilkinson (1986), doi:10.1080/00031305.1986.10475419.
 * Large-tail table/interpolation adapted from statsmodels 0.14.6 (BSD-3-Clause),
 * statsmodels/stats/_lilliefors.py, statsmodels/stats/tabledist.py and
 * statsmodels/stats/_lilliefors_critical_values.py.
 * See META-INF/statsmodels-LICENSE.txt for retained copyright and license notices.
 * Stephens (1974), doi:10.1080/01621459.1974.10480196, describes EDF calibration.
 */
@PackageScope
@SuppressWarnings('DuplicateNumberLiteral') // Published calibration coefficients and probability grid.
class Lilliefors {

  private static final int MIN_SAMPLES = 5
  private static final double ZERO = 0.0d
  private static final double[] PROBABILITIES = [0.001d, 0.003d, 0.005d, 0.01d,
      0.025d, 0.05d, 0.075d, 0.1d, 0.25d, 0.5d, 0.75d, 0.9d, 0.95d, 0.99d] as double[]
  private static final List<double[]> TABLE = readCsv('normal-table.csv', true)
  private static final List<double[]> ASYMPTOTIC = readCsv('normal-asymptotic.csv', false)
  private static final GaussianDistribution STANDARD_NORMAL = new GaussianDistribution(ZERO, 1.0d)

  /**
   * @param data at least five finite, nonconstant observations (not mutated)
   * @return fitted-normal KS distance with stable ddof=1 moments
   */
  static double statistic(double[] data) {
    if (data == null || data.length < MIN_SAMPLES) {
      throw new IllegalArgumentException("Normality requires at least $MIN_SAMPLES finite observations")
    }
    distanceInPlace(data.clone())
  }

  /**
   * @param distance fitted-normal KS distance
   * @param size sample size, at least five
   * @return calibrated approximation, capped at 0.990 with no 0.001 floor
   */
  static double probability(double distance, int size) {
    double adjusted = distance
    int n = size
    if (n > 100) {
      adjusted *= Math.pow(n / 100.0d, 0.49d)
      n = 100
    }
    double p = Math.exp(-7.01256d * adjusted * adjusted * (n + 2.78019d) +
        2.99587d * adjusted * Math.sqrt(n + 2.78019d) - 0.122119d +
        0.974598d / Math.sqrt(n) + 1.67997d / n)
    p <= 0.1d ? p : tableProbability(distance, size)
  }

  /**
   * @param observed fitted-normal KS distance of the observed sample
   * @param size sample size, at least five
   * @param resamples positive number of standard-normal simulations
   * @param seed local RNG seed
   * @return simulated tail probability with the plus-one correction
   */
  static double simulate(double observed, int size, int resamples, long seed) {
    if (resamples < 1) {
      throw new IllegalArgumentException("resamples must be positive: was $resamples")
    }
    Random random = new Random(seed)
    double[] sample = new double[size]
    int exceedances = 0
    for (int r = 0; r < resamples; r++) {
      for (int i = 0; i < size; i++) {
        sample[i] = random.nextGaussian()
      }
      if (distanceInPlace(sample) >= observed) { exceedances++ }
    }
    (exceedances + 1.0d) / (resamples + 1.0d)
  }

  private static double distanceInPlace(double[] data) {
    for (double value : data) {
      if (!Double.isFinite(value)) {
        throw new IllegalArgumentException('Normality requires finite observations')
      }
    }
    Arrays.sort(data)
    int n = data.length
    if (data[0] == data[n - 1]) {
      throw new IllegalArgumentException('Normality requires nonconstant observations')
    }
    // Center at an observed value before the two passes to avoid large-offset cancellation.
    double anchor = data[n.intdiv(2)]
    double centeredMean = ZERO
    for (double value : data) { centeredMean += (value - anchor) / n }
    double variance = ZERO
    for (double value : data) {
      double delta = (value - anchor) - centeredMean
      variance += delta * delta / (n - 1)
    }
    double sd = Math.sqrt(variance)
    if (!Double.isFinite(sd) || sd <= ZERO) {
      throw new IllegalArgumentException('Normality sample scale cannot be represented as a finite positive double')
    }
    double distance = ZERO
    for (int i = 0; i < n; i++) {
      double cdf = STANDARD_NORMAL.cdf(((data[i] - anchor) - centeredMean) / sd)
      distance = Math.max(distance, Math.max((i + 1.0d) / n - cdf, cdf - i / (double) n))
    }
    distance
  }

  private static double tableProbability(double distance, int size) {
    double[] critical = criticalValues(size)
    if (distance >= critical[0]) { return PROBABILITIES[0] }
    int last = critical.length - 1
    if (distance <= critical[last]) { return PROBABILITIES[last] }
    for (int i = 1; i < critical.length; i++) {
      if (distance >= critical[i]) {
        double weight = (distance - critical[i]) / (critical[i - 1] - critical[i])
        return PROBABILITIES[i] + weight * (PROBABILITIES[i - 1] - PROBABILITIES[i])
      }
    }
    throw new IllegalStateException('Unable to interpolate Lilliefors probability')
  }

  private static double[] criticalValues(int size) {
    double[] result = new double[PROBABILITIES.length]
    if (size > TABLE.last()[0]) {
      double logSize = Math.log(size)
      for (int i = 0; i < result.length; i++) {
        double[] coefficients = ASYMPTOTIC[i]
        result[i] = Math.exp(coefficients[0] + coefficients[1] * logSize + coefficients[2] * logSize * logSize)
      }
      return result
    }
    int upper = 1
    while (upper < TABLE.size() - 1 && TABLE[upper][0] < size) { upper++ }
    double[] low = TABLE[upper - 1]
    double[] high = TABLE[upper]
    double weight = (size - low[0]) / (high[0] - low[0])
    for (int i = 0; i < result.length; i++) {
      result[i] = low[i + 1] + weight * (high[i + 1] - low[i + 1])
    }
    result
  }

  private static List<double[]> readCsv(String name, boolean header) {
    InputStream stream = Lilliefors.getResourceAsStream("/se/alipsa/matrix/smile/stats/lilliefors/$name")
    if (stream == null) { throw new IllegalStateException("Missing Lilliefors calibration resource: $name") }
    new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).withCloseable { BufferedReader reader ->
      if (header) { reader.readLine() }
      reader.readLines().collect { String line -> line.split(',').collect { it as double } as double[] }
    }
  }

}
