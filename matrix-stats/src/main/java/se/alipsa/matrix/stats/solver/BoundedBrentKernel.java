package se.alipsa.matrix.stats.solver;

import java.util.function.DoubleUnaryOperator;

/** Internal primitive bounded-minimization kernel; public validation lives in BoundedBrentMinimizer. */
public final class BoundedBrentKernel {
  private static final double GOLDEN = 0.3819660112501051d;

  private BoundedBrentKernel() {}

  /** Immutable result of the numerical kernel. */
  public record Result(double argument, double value, int evaluations, boolean converged) {}

  /**
   * Minimize a validated scalar objective on a finite interval.
   * @param objective objective returning a nonfinite value for inadmissible arguments
   * @param a lower bound
   * @param b upper bound
   * @param maxEvaluations hard evaluation budget
   * @param tol positive relative coordinate tolerance
   * @return the best finite value and convergence status
   */
  public static Result minimize(DoubleUnaryOperator objective, double a, double b, int maxEvaluations, double tol) {
    double x = a + 0.5d * (b - a);
    double fx = Double.POSITIVE_INFINITY;
    int evaluations = 0;
    // Breadth-first dyadic exploration remains deterministic when the whole initial bracket is invalid.
    java.util.ArrayDeque<double[]> intervals = new java.util.ArrayDeque<>();
    intervals.add(new double[] {a, b});
    for (double endpoint : new double[] {a, b}) {
      double f = objective.applyAsDouble(endpoint);
      evaluations++;
      if (Double.isFinite(f) && f < fx) {
        x = endpoint;
        fx = f;
      }
    }
    while (evaluations < maxEvaluations && (!Double.isFinite(fx) || evaluations == 2)) {
      double[] interval = intervals.removeFirst();
      double middle = interval[0] + 0.5d * (interval[1] - interval[0]);
      double f = objective.applyAsDouble(middle);
      evaluations++;
      if (Double.isFinite(f) && f < fx) {
        x = middle;
        fx = f;
      }
      intervals.add(new double[] {interval[0], middle});
      intervals.add(new double[] {middle, interval[1]});
    }
    if (!Double.isFinite(fx)) {
      return new BoundedBrentKernel.Result(x, fx, evaluations, false);
    }
    double w = x;
    double v = x;
    double fw = fx;
    double fv = fx;
    double d = 0.0d;
    double e = 0.0d;
    while (evaluations < maxEvaluations) {
      double midpoint = a + 0.5d * (b - a);
      double tol1 = tol * Math.max(1.0d, Math.abs(x));
      double tol2 = 2.0d * tol1;
      if (Math.abs(x - midpoint) <= tol2 - 0.5d * (b - a)) {
        return new BoundedBrentKernel.Result(x, fx, evaluations, true);
      }
      boolean parabolic = false;
      if (Math.abs(e) > tol1 && Double.isFinite(fw) && Double.isFinite(fv)) {
        double r = (x - w) * (fx - fv);
        double q = (x - v) * (fx - fw);
        double p = (x - v) * q - (x - w) * r;
        q = 2.0d * (q - r);
        if (q > 0.0d) {
          p = -p;
        }
        q = Math.abs(q);
        double previous = e;
        e = d;
        if (q > 0.0d && Double.isFinite(p) && Double.isFinite(q) &&
            Math.abs(p) < Math.abs(0.5d * q * previous) && p > q * (a - x) && p < q * (b - x)) {
          d = p / q;
          double proposal = x + d;
          if (proposal - a < tol2 || b - proposal < tol2) {
            d = Math.copySign(tol1, midpoint - x);
          }
          parabolic = true;
        }
      }
      if (!parabolic) {
        e = x < midpoint ? b - x : a - x;
        d = GOLDEN * e;
      }
      double u = x + (Math.abs(d) >= tol1 ? d : Math.copySign(tol1, d));
      u = Math.max(a, Math.min(b, u));
      double fu = objective.applyAsDouble(u);
      evaluations++;
      if (!Double.isFinite(fu)) {
        if (u < x) {
          a = u;
        } else {
          b = u;
        }
        e = 0.0d;
        continue;
      }
      if (fu <= fx) {
        if (u < x) {
          b = x;
        } else {
          a = x;
        }
        v = w;
        fv = fw;
        w = x;
        fw = fx;
        x = u;
        fx = fu;
      } else {
        if (u < x) {
          a = u;
        } else {
          b = u;
        }
        if (fu <= fw || w == x) {
          v = w;
          fv = fw;
          w = u;
          fw = fu;
        } else if (fu <= fv || v == x || v == w) {
          v = u;
          fv = fu;
        }
      }
    }
    return new BoundedBrentKernel.Result(x, fx, evaluations, false);
  }
}
