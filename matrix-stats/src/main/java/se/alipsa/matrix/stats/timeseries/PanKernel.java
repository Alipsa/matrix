package se.alipsa.matrix.stats.timeseries;

import java.util.Arrays;

/**
 * Internal Farebrother AS 153 / AS R52 quadrature for Pan's Gaussian quadratic-form ratio CDF.
 * References: Pan (1968), Farebrother (1984), and the lmtest 0.9.40 pan reference implementation.
 * Implements the DW case with zero additive constant; the eigenvalue endpoint behavior is retained.
 */
public final class PanKernel {
  private PanKernel() {}

  /**
   * Evaluate P(sum(lambda_i z_i squared) / sum(z_i squared) <= statistic).
   * @param statistic observed ratio
   * @param eigenvalues positive residual-space eigenvalues, in any order
   * @param iterations quadrature terms, normally 15
   * @return CDF, possibly NaN at a singular endpoint; callers must apply the documented fallback
   */
  public static double cumulative(double statistic, double[] eigenvalues, int iterations) {
    if (eigenvalues == null || eigenvalues.length == 0 || iterations < 1 || !Double.isFinite(statistic)) {
      throw new IllegalArgumentException("Pan requires finite statistic, nonempty eigenvalues and positive iterations");
    }
    int m = eigenvalues.length;
    double[] a = new double[m + 1];
    a[0] = statistic;
    System.arraycopy(eigenvalues, 0, a, 1, m);
    Arrays.sort(a, 1, m + 1);
    int nu = 1;
    while (nu <= m && a[nu] < statistic) nu++;
    if (nu > m) return 1;
    if (nu == 1) return 0;
    nu--;
    int h = m - nu;
    int d, j1, j2, j3, j4;
    int direction = 1;
    if (h - nu >= 0) {
      d = 2;
      h = nu;
      direction = -1;
      j1 = 0; j2 = 2; j3 = 3; j4 = 1;
    } else {
      d = -2;
      nu++;
      j1 = m - 2; j2 = m - 1; j3 = m + 1; j4 = m;
    }
    double angle = Math.PI / (2 * iterations);
    double sum = 0.5 * (direction + 1);
    double sign = (double) direction / iterations;
    for (int integral = h % 2; integral >= 0; integral--) {
      for (int l = j2; d > 0 ? l <= nu : l >= nu; l += d) {
        double u = 0.5 * (a[j4] + a[l]);
        double v = 0.5 * (a[j4] - a[l]);
        double subtotal = 0;
        for (int i = 1; i < 2 * iterations; i += 2) {
          double y = u - v * Math.cos(i * angle);
          double numerator = y - statistic;
          // Preserve AS 153 endpoint NaN so callers can fall back to approximation.
          double product = numerator == 0 ? Double.NaN : 1;
          for (int k = 1; k <= j1; k++) product *= numerator / (y - a[k]);
          for (int k = j3; k <= m; k++) product *= numerator / (y - a[k]);
          subtotal += Math.sqrt(Math.abs(product));
        }
        sign = -sign;
        sum += sign * subtotal;
        j1 += d;
        j3 += d;
        j4 += d;
      }
      if (d == 2) j3--; else j1++;
      j2 = 0;
      nu = 0;
    }
    return sum;
  }
}
