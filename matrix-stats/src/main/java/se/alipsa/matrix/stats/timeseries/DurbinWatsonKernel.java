package se.alipsa.matrix.stats.timeseries;

import java.util.Arrays;
import org.ejml.simple.SimpleMatrix;
import se.alipsa.matrix.stats.util.LeastSquaresKernel;

/** Internal QR projection and quadratic-form moments shared by exact and approximate DW inference. */
public final class DurbinWatsonKernel {
  private final LeastSquaresKernel.QrFactorization qr;
  private final int n;
  private final int p;
  private final double[] residuals;

  /**
   * Project a response into the full-rank design's residual space.
   * @param response finite observed responses
   * @param design finite design including any intercept
   */
  public DurbinWatsonKernel(double[] response, double[][] design) {
    qr = LeastSquaresKernel.factorize(design);
    n = design.length;
    p = design[0].length;
    if (qr.getRank() != p) throw new IllegalArgumentException("DW requires a full-rank design");
    double[] transformed = qr.applyQt(response);
    Arrays.fill(transformed, 0, p, 0);
    residuals = qr.applyQ(transformed);
  }

  /** @return defensive residual snapshot */
  public double[] getResiduals() { return residuals.clone(); }

  /** @return residual-space dimension */
  public int getResidualDegreesOfFreedom() { return n - p; }

  /** @return eigenvalues of Q_residual transpose A Q_residual, filtered at lmtest's 1e-10 threshold */
  public double[] eigenvalues() {
    int dimension = n - p;
    double[][] basis = new double[dimension][];
    double[][] applied = new double[dimension][];
    for (int column = 0; column < dimension; column++) {
      double[] unit = new double[n];
      unit[p + column] = 1;
      basis[column] = qr.applyQ(unit);
      applied[column] = applyA(basis[column]);
    }
    double[][] symmetric = new double[dimension][dimension];
    for (int i = 0; i < dimension; i++) {
      for (int j = 0; j <= i; j++) symmetric[i][j] = symmetric[j][i] = dot(basis[i], applied[j]);
    }
    var decomposition = new SimpleMatrix(symmetric).eig();
    double[] eigenvalues = new double[dimension];
    for (int i = 0; i < dimension; i++) eigenvalues[i] = decomposition.getEigenvalue(i).getReal();
    return Arrays.stream(eigenvalues).filter(value -> value > 1e-10).sorted().toArray();
  }

  /**
   * Compute exact null mean/variance from low-rank projection traces, without a residual eigenproblem.
   * @return [mean, variance]
   */
  public double[] normalMoments() {
    double[][] basis = new double[p][];
    double[][] applied = new double[p][];
    double trace = 0, traceSquared = 0;
    for (int j = 0; j < p; j++) {
      double[] unit = new double[n];
      unit[j] = 1;
      basis[j] = qr.applyQ(unit);
      applied[j] = applyA(basis[j]);
      trace += dot(basis[j], applied[j]);
      traceSquared += dot(applied[j], applied[j]);
    }
    double smallTraceSquared = 0;
    for (int i = 0; i < p; i++) {
      for (int j = 0; j < p; j++) {
        double entry = dot(basis[i], applied[j]);
        smallTraceSquared += entry * entry;
      }
    }
    double first = 2.0 * (n - 1) - trace;
    double second = 2.0 * (3.0 * n - 4) - 2 * traceSquared + smallTraceSquared;
    int df = n - p;
    double mean = first / df;
    double variance = 2.0 / (df * (df + 2.0)) * (second - first * mean);
    return new double[] {mean, variance};
  }

  private static double[] applyA(double[] vector) {
    int size = vector.length;
    double[] result = new double[size];
    for (int i = 0; i < size; i++) {
      if (i > 0) result[i] += vector[i] - vector[i - 1];
      if (i + 1 < size) result[i] += vector[i] - vector[i + 1];
    }
    return result;
  }

  private static double dot(double[] left, double[] right) {
    double result = 0;
    for (int i = 0; i < left.length; i++) result += left[i] * right[i];
    return result;
  }
}
