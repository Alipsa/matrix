package se.alipsa.matrix.stats.regression;

import org.ejml.simple.SimpleMatrix;

/** Internal bounded outer Newton iteration using exact Gaussian REML/GCV derivatives. */
public final class GamNewtonOptimizer {
  private GamNewtonOptimizer() {}
  /** Numerical optimization state with explicit convergence and hard evaluation accounting. */
  public record Result(double[] rho, double score, int evaluations, int iterations, boolean converged) {}

  /**
   * Select smoothing parameters using safeguarded outer Newton steps.
   * @param kernel shared penalized-QR criterion implementation
   * @param method REML or GCV.Cp
   * @param maxEvaluations hard criterion-evaluation budget
   * @return best admissible point; exhausted searches never report convergence
   */
  public static Result minimize(GamKernel kernel, String method, int maxEvaluations) {
    int dimension = kernel.getSmoothCount(), evaluations = 1, iterations = 0;
    double[] rho = new double[dimension];
    var current = kernel.evaluateRho(rho, method, true);
    if (!current.valid()) {
      for (int attempt = 1; attempt < 20 && evaluations < maxEvaluations; attempt++) {
        java.util.Arrays.fill(rho, Math.min(30, attempt * 1.5));
        current = kernel.evaluateRho(rho, method, true);
        evaluations++;
        if (current.valid()) break;
      }
    }
    if (!current.valid()) return new Result(rho.clone(), Double.POSITIVE_INFINITY, evaluations, iterations, false);
    if (dimension == 0) return new Result(rho, current.score(), evaluations, 0, true);
    while (evaluations < maxEvaluations && iterations < 200) {
      double[] gradient = current.gradient().clone();
      double maximumGradient = 0;
      for (int j = 0; j < dimension; j++) {
        if ((rho[j] <= -20 && gradient[j] > 0) || (rho[j] >= 30 && gradient[j] < 0)) gradient[j] = 0;
        maximumGradient = Math.max(maximumGradient, Math.abs(gradient[j]));
      }
      if (maximumGradient <= 1e-8 * Math.max(1, Math.abs(current.score()))) {
        return new Result(rho.clone(), current.score(), evaluations, iterations, true);
      }
      SimpleMatrix hessian = new SimpleMatrix(current.hessian());
      var spectrum = hessian.eig();
      double minimum = Double.POSITIVE_INFINITY, maximum = 0;
      for (int j = 0; j < dimension; j++) {
        double eigenvalue = spectrum.getEigenvalue(j).getReal();
        minimum = Math.min(minimum, eigenvalue); maximum = Math.max(maximum, Math.abs(eigenvalue));
      }
      double shift = Math.max(0, Math.max(1e-7, maximum * 1e-7) - minimum);
      for (int j = 0; j < dimension; j++) hessian.set(j, j, hessian.get(j, j) + shift);
      SimpleMatrix g = new SimpleMatrix(dimension, 1);
      for (int j = 0; j < dimension; j++) g.set(j, 0, gradient[j]);
      SimpleMatrix step = hessian.solve(g).negative();
      double largest = 0;
      for (int j = 0; j < dimension; j++) largest = Math.max(largest, Math.abs(step.get(j)));
      double stepScale = largest > 5 ? 5 / largest : 1;
      double descent = 0;
      for (int j = 0; j < dimension; j++) { step.set(j, step.get(j) * stepScale); descent += gradient[j] * step.get(j); }
      boolean accepted = false;
      for (double fraction = 1; fraction >= 1e-10 && evaluations < maxEvaluations; fraction *= 0.5) {
        double[] trial = new double[dimension];
        for (int j = 0; j < dimension; j++) trial[j] = Math.max(-20, Math.min(30, rho[j] + fraction * step.get(j)));
        var candidate = kernel.evaluateRho(trial, method, true);
        evaluations++;
        if (candidate.valid() && candidate.score() <= current.score() + 1e-4 * fraction * descent) {
          rho = trial;
          current = candidate;
          accepted = true;
          break;
        }
      }
      iterations++;
      if (!accepted) return new Result(rho.clone(), current.score(), evaluations, iterations, false);
    }
    return new Result(rho.clone(), current.score(), evaluations, iterations, false);
  }
}
