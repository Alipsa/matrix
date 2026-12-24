package se.alipsa.matrix.stats.solver

import se.alipsa.matrix.stats.util.NumericConversion

import java.util.function.DoubleUnaryOperator

/**
 * Bounded scalar minimization with safeguarded parabolic and golden-section steps.
 * Nonfinite objective values denote inadmissible points, never a converged optimum.
 */
@SuppressWarnings('DuplicateNumberLiteral')
final class BoundedBrentMinimizer {

  private BoundedBrentMinimizer() {}

  /**
   * Minimizes an approximately unimodal objective on a closed finite interval.
   * @param objective scalar numerical objective; nonfinite results are inadmissible
   * @param lower lower bound
   * @param upper upper bound, strictly greater than lower
   * @param maxEvaluations hard objective-evaluation budget, default 300, at least 3
   * @param tolerance relative coordinate tolerance, default 1e-10, finite and positive
   * @return best finite sample and convergence status; no finite sample means not converged
   */
  static Result minimize(DoubleUnaryOperator objective, Number lower, Number upper,
                         int maxEvaluations = 300, Number tolerance = 1e-10) {
    double a = NumericConversion.toFiniteDouble(lower, 'lower')
    double b = NumericConversion.toFiniteDouble(upper, 'upper')
    double tol = NumericConversion.toFiniteDouble(tolerance, 'tolerance')
    if (objective == null || a >= b || tol <= 0.0d || maxEvaluations < 3) {
      throw new IllegalArgumentException('Require an objective, lower < upper, positive tolerance and budget >= 3')
    }
    BoundedBrentKernel.Result result = BoundedBrentKernel.minimize(objective, a, b, maxEvaluations, tol)
    new Result(result.argument(), result.value(), result.evaluations(), result.converged())
  }

  /** Immutable numerical-kernel result with decimal-facing accessors. */
  static final class Result {
    final double argument
    final double value
    final int evaluations
    final boolean converged

    private Result(double argument, double value, int evaluations, boolean converged) {
      this.argument = argument
      this.value = value
      this.evaluations = evaluations
      this.converged = converged
    }

    /** @return best argument, or null if no admissible sample was found */
    BigDecimal getArgumentValue() {
      Double.isFinite(value) ? BigDecimal.valueOf(argument) : null
    }

    /** @return objective at the best argument, or null if no admissible sample was found */
    BigDecimal getObjectiveValue() {
      Double.isFinite(value) ? BigDecimal.valueOf(value) : null
    }
  }
}
