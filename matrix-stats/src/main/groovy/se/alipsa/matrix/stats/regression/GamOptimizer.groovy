package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.stats.solver.BoundedBrentMinimizer
import se.alipsa.matrix.stats.solver.MultivariateObjective
import se.alipsa.matrix.stats.solver.NelderMeadOptimizer

import java.util.function.DoubleUnaryOperator

/** Internal optimizer adapter; both probe implementations use precisely the same Gaussian criteria. */
@SuppressWarnings(['DuplicateNumberLiteral'])
final class GamOptimizer {

  private static final int EVALUATION_BUDGET = 4000

  private GamOptimizer() {}

  /**
   * Selects smoothing using the simple or exact-derivative Newton probe.
   * @param kernel shared criterion and fitted-design state
   * @param method REML or GCV.Cp
   * @param newton true selects safeguarded Newton; false selects Brent/Nelder-Mead
   * @return optimizer result including raw coordinate copy and evaluation counts
   */
  static Result select(GamKernel kernel, String method, boolean newton) {
    int count = kernel.smoothCount
    if (newton || count == 0) {
      def result = GamNewtonOptimizer.minimize(kernel, method, EVALUATION_BUDGET)
      return new Result(result.rho(), result.score(), result.evaluations(), result.iterations(), result.converged(), 'Newton', result.status())
    }
    if (count == 1) {
      DoubleUnaryOperator objective = { double rho -> kernel.evaluateRho([rho] as double[], method, false).score() } as DoubleUnaryOperator
      def result = BoundedBrentMinimizer.minimize(objective, -20, 30, EVALUATION_BUDGET, 1e-10)
      return new Result([result.argument] as double[], result.value, result.evaluations, result.evaluations, result.converged, 'Brent')
    }
    MultivariateObjective objective = { double[] rho -> kernel.evaluateRho(rho, method, false).score() } as MultivariateObjective
    def result = NelderMeadOptimizer.minimize(objective, new double[count], ([2.0d] * count) as double[],
      EVALUATION_BUDGET, 1e-10d, 1e-10d)
    new Result(result.point, result.value, result.evaluations, result.iterations, result.converged, 'Nelder-Mead')
  }

  /** Immutable internal optimizer result; coordinates are log normalized-sp, not raw lambda. */
  static final class Result {
    private final double[] rho
    final double score
    final int evaluations
    final int iterations
    final boolean converged
    final String optimizer
    final String status

    @SuppressWarnings('ParameterCount')
    Result(double[] rho, double score, int evaluations, int iterations, boolean converged, String optimizer,
           String status = 'search did not converge') {
      this.rho = rho.clone()
      this.score = score
      this.evaluations = evaluations
      this.iterations = iterations
      this.converged = converged
      this.optimizer = optimizer
      this.status = converged ? 'converged' : status
    }

    /** @return defensive log normalized-sp coordinates */
    double[] getRho() {
      rho.clone()
    }
  }
}
