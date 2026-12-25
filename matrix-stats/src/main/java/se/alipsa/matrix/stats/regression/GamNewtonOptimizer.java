package se.alipsa.matrix.stats.regression;

import org.ejml.simple.SimpleMatrix;

/** Internal bounded outer Newton iteration using exact Gaussian REML/GCV derivatives. */
public final class GamNewtonOptimizer {
  /** Log-smoothing distance used to classify active bounds in optimization and diagnostics. */
  public static final double BOUND_TOLERANCE = 1e-6;

  private GamNewtonOptimizer() {}
  /** Numerical optimization state with explicit convergence and hard evaluation accounting. */
  public record Result(double[] rho, double score, int evaluations, int iterations, boolean converged, String status) {}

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
    if (!current.valid()) return new Result(rho.clone(), Double.POSITIVE_INFINITY, evaluations, iterations, false, "no admissible criterion point: " + current.failure());
    if (dimension == 0) return new Result(rho, current.score(), evaluations, 0, true, "converged");
    while (evaluations < maxEvaluations && iterations < 200) {
      double[] gradient = current.gradient().clone();
      // GCV and its derivatives have response-squared units. Normalize all Newton
      // quantities together, preserving the step and relative stopping rule.
      double criterionScale = "GCV.Cp".equals(method) ? Math.max(Double.MIN_NORMAL, Math.abs(current.score())) : 1;
      double maximumGradient = 0;
      for (int j = 0; j < dimension; j++) {
        if ((rho[j] <= -20 + BOUND_TOLERANCE && gradient[j] > 0)
            || (rho[j] >= 30 - BOUND_TOLERANCE && gradient[j] < 0)) gradient[j] = 0;
        gradient[j] /= criterionScale;
        maximumGradient = Math.max(maximumGradient, Math.abs(gradient[j]));
      }
      if (maximumGradient <= 1e-8 * ("GCV.Cp".equals(method) ? 1 : Math.max(1, Math.abs(current.score())))) {
        return new Result(rho.clone(), current.score(), evaluations, iterations, true, "converged");
      }
      SimpleMatrix hessian = new SimpleMatrix(current.hessian());
      hessian = hessian.divide(criterionScale);
      hessian = hessian.plus(hessian.transpose()).scale(0.5);
      var spectrum = hessian.eig();
      double maximum = 0;
      for (int j = 0; j < dimension; j++) {
        maximum = Math.max(maximum, Math.abs(spectrum.getEigenvalue(j).getReal()));
      }
      double floor = Math.max(1e-7, maximum * 1e-7);
      SimpleMatrix regularized = new SimpleMatrix(dimension, dimension);
      for (int j = 0; j < dimension; j++) {
        SimpleMatrix vector = spectrum.getEigenVector(j);
        if (vector == null) return new Result(rho.clone(), current.score(), evaluations, iterations, false,
            "Hessian eigendecomposition did not yield real eigenvectors");
        // Reflect negative curvature instead of shifting it nearly to zero,
        // which would inflate that step and throttle every other coordinate.
        double curvature = Math.max(Math.abs(spectrum.getEigenvalue(j).getReal()), floor);
        regularized = regularized.plus(vector.mult(vector.transpose()).scale(curvature));
      }
      SimpleMatrix g = new SimpleMatrix(dimension, 1);
      for (int j = 0; j < dimension; j++) g.set(j, 0, gradient[j]);
      SimpleMatrix step = regularized.solve(g).negative();
      double largest = 0;
      for (int j = 0; j < dimension; j++) largest = Math.max(largest, Math.abs(step.get(j)));
      double stepScale = largest > 5 ? 5 / largest : 1;
      double descent = 0;
      for (int j = 0; j < dimension; j++) { step.set(j, step.get(j) * stepScale); descent += gradient[j] * step.get(j); }
      boolean accepted = false;
      for (double fraction = 1; fraction >= 1e-10 && evaluations < maxEvaluations; fraction *= 0.5) {
        double[] trial = new double[dimension];
        boolean moved = false;
        for (int j = 0; j < dimension; j++) {
          trial[j] = Math.max(-20, Math.min(30, rho[j] + fraction * step.get(j)));
          moved |= trial[j] != rho[j];
        }
        // A rounded or clipped zero step cannot satisfy a meaningful Armijo test.
        if (!moved) break;
        var candidate = kernel.evaluateRho(trial, method, true);
        evaluations++;
        if (candidate.valid() && candidate.score() <= current.score() + 1e-4 * fraction * descent * criterionScale) {
          rho = trial;
          current = candidate;
          accepted = true;
          break;
        }
      }
      iterations++;
      if (!accepted && evaluations < maxEvaluations) {
        boolean gcv = "GCV.Cp".equals(method);
        double roundoff = gcv ? Math.max(1e-10 * Math.abs(current.score()), kernel.gcvRoundoff(current))
            : Math.max(1e-10 * Math.max(1, Math.abs(current.score())), kernel.remlRoundoff(current));
        if (Math.abs(descent) * criterionScale <= roundoff) {
          if (gcv) {
            // At a negligible residual the gradient sign is also roundoff. Prefer
            // the smooth limit there, or along flat decreasing directions, only
            // when its score is indistinguishable at residual precision.
            double[] boundary = rho.clone();
            for (int j = 0; j < dimension; j++) if (roundoff >= Math.abs(current.score()) || gradient[j] < 0) boundary[j] = 30;
            var candidate = kernel.evaluateRho(boundary, method, true);
            evaluations++;
            if (candidate.valid() && candidate.score() <= current.score() + roundoff + kernel.gcvRoundoff(candidate)) {
              rho = boundary;
              current = candidate;
            }
          }
          return new Result(rho.clone(), current.score(), evaluations, iterations, true, "converged at numerical precision");
        }
      }
      if (!accepted) return new Result(rho.clone(), current.score(), evaluations, iterations, false,
          evaluations >= maxEvaluations ? "evaluation budget exhausted" : "line search failed");
    }
    return new Result(rho.clone(), current.score(), evaluations, iterations, false,
        evaluations >= maxEvaluations ? "evaluation budget exhausted" : "iteration limit reached");
  }
}
