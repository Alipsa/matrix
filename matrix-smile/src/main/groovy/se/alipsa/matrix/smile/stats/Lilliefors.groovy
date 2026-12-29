package se.alipsa.matrix.smile.stats

import groovy.transform.PackageScope

import smile.stat.distribution.GaussianDistribution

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

  @PackageScope
  static final int MIN_SAMPLES = 5
  private static final double ZERO = 0.0d
  private static LillieforsTable calibration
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
    p <= 0.1d ? p : calibration().probability(distance, size)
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

  private static synchronized LillieforsTable calibration() {
    if (calibration == null) {
      calibration = LillieforsTable.load()
    }
    calibration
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

}
