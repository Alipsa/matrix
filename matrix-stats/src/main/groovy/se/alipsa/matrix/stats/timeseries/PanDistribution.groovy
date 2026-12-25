package se.alipsa.matrix.stats.timeseries

import groovy.transform.PackageScope

/** Pan (1968) quadratic-ratio CDF, evaluated with Farebrother's AS 153 / AS R52 quadrature. */
@PackageScope
final class PanDistribution {

  private PanDistribution() {}

  static double cumulative(double statistic, double[] eigenvalues, int iterations = 15) {
    PanKernel.cumulative(statistic, eigenvalues, iterations)
  }
}
