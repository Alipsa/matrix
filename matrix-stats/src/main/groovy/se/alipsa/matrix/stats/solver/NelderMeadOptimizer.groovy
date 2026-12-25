package se.alipsa.matrix.stats.solver

import se.alipsa.matrix.stats.util.LeastSquaresKernel
import se.alipsa.matrix.stats.util.NumericConversion

/**
 * Native Nelder-Mead simplex optimizer for low-dimensional derivative-free minimization.
 *
 * <p>This optimizer intentionally keeps its simplex state in primitive double arrays.
 * That keeps the implementation close to the standard algorithm and avoids boxing or
 * BigDecimal overhead inside hot optimization loops.</p>
 */
@SuppressWarnings('DuplicateNumberLiteral')
final class NelderMeadOptimizer {

  private static final double REFLECTION = 1.0d
  private static final double EXPANSION = 2.0d
  private static final double CONTRACTION = 0.5d
  private static final double SHRINK = 0.5d

  private NelderMeadOptimizer() {
  }

  /**
   * Minimizes a multivariate objective using a Nelder-Mead simplex.
   *
   * <p>The evaluation budget is a hard cap, including intermediate simplex operations.
   * Iterations count evaluated reflections, including partially completed iterations;
   * initial simplex construction alone counts as zero. On exhaustion the best evaluated point is returned.</p>
   *
   * @param objective objective function to minimize
   * @param initialGuess initial simplex anchor point
   * @param stepSizes axis-aligned simplex edge sizes
   * @param maxEvaluations maximum objective evaluations
   * @param relativeThreshold relative convergence threshold
   * @param absoluteThreshold absolute convergence threshold
   * @return best point and value found by the optimizer
   */
  static OptimizationResult minimize(
      MultivariateObjective objective,
      double[] initialGuess,
      double[] stepSizes,
      int maxEvaluations,
      double relativeThreshold,
      double absoluteThreshold
  ) {
    validateInputs(objective, initialGuess, stepSizes, maxEvaluations)

    int dimension = initialGuess.length
    double[][] simplex = new double[dimension + 1][dimension]
    double[] values = new double[dimension + 1]

    initializeSimplex(objective, simplex, values, initialGuess, stepSizes)
    int evaluations = dimension + 1

    int iterations = 0
    int recoveryAttempts = 0
    boolean converged = false
    while (evaluations < maxEvaluations) {
      sortSimplex(simplex, values)
      if (values.any { double value -> !Double.isFinite(value) }) {
        double[] candidate = recoveryPoint(simplex, values, initialGuess, stepSizes, recoveryAttempts++)
        double candidateValue = objective.value(candidate)
        evaluations++
        if (Double.isFinite(candidateValue) && independentRecoveryPoint(simplex, values, candidate)) {
          simplex[dimension] = candidate
          values[dimension] = candidateValue
        }
        continue
      }
      if (hasConverged(simplex, values, relativeThreshold, absoluteThreshold)) {
        converged = true
        break
      }
      double[] centroid = centroid(simplex, dimension)
      double[] reflected = transform(centroid, simplex[dimension], REFLECTION)
      double reflectedValue = objective.value(reflected)
      evaluations++
      iterations++
      if (evaluations >= maxEvaluations) {
        if (reflectedValue < values[dimension]) {
          simplex[dimension] = reflected
          values[dimension] = reflectedValue
        }
        break
      }

      if (reflectedValue < values[0]) {
        double[] expanded = transform(centroid, simplex[dimension], EXPANSION)
        double expandedValue = objective.value(expanded)
        evaluations++
        if (expandedValue < reflectedValue) {
          simplex[dimension] = expanded
          values[dimension] = expandedValue
        } else {
          simplex[dimension] = reflected
          values[dimension] = reflectedValue
        }
        continue
      }

      if (reflectedValue < values[dimension - 1]) {
        simplex[dimension] = reflected
        values[dimension] = reflectedValue
        continue
      }

      boolean outside = reflectedValue < values[dimension]
      double[] contracted = outside ?
          contract(centroid, reflected, CONTRACTION) :
          contract(centroid, simplex[dimension], CONTRACTION)
      double contractedValue = objective.value(contracted)
      evaluations++

      if ((outside && contractedValue <= reflectedValue) || (!outside && contractedValue < values[dimension])) {
        simplex[dimension] = contracted
        values[dimension] = contractedValue
        continue
      }

      for (int i = 1; i <= dimension; i++) {
        if (evaluations >= maxEvaluations) {
          break
        }
        simplex[i] = shrink(simplex[0], simplex[i], SHRINK)
        values[i] = objective.value(simplex[i])
        evaluations++
      }
    }

    sortSimplex(simplex, values)
    new OptimizationResult(point: simplex[0], value: values[0], evaluations: evaluations, iterations: iterations,
      converged: converged, status: converged ? 'converged' :
        (Double.isFinite(values[0]) ? 'evaluation budget exhausted' : 'no admissible point'))
  }

  /**
   * Minimizes an objective from idiomatic numeric vectors.
   *
   * <p>The evaluation budget is a hard cap, including intermediate simplex operations.
   * Iterations count evaluated reflections, including partially completed iterations;
   * initial simplex construction alone counts as zero. On exhaustion the best evaluated point is returned.</p>
   *
   * @param objective objective function to minimize
   * @param initialGuess initial simplex anchor point
   * @param stepSizes axis-aligned simplex edge sizes
   * @param maxEvaluations maximum objective evaluations
   * @param relativeThreshold relative convergence threshold
   * @param absoluteThreshold absolute convergence threshold
   * @return best point and value found by the optimizer
   */
  static OptimizationResult minimize(
      MultivariateObjective objective,
      List<? extends Number> initialGuess,
      List<? extends Number> stepSizes,
      int maxEvaluations,
      Number relativeThreshold,
      Number absoluteThreshold
  ) {
    minimize(
      objective,
      NumericConversion.toDoubleArray(initialGuess, 'initialGuess'),
      NumericConversion.toDoubleArray(stepSizes, 'stepSizes'),
      maxEvaluations,
      NumericConversion.toFiniteDouble(relativeThreshold, 'relativeThreshold'),
      NumericConversion.toFiniteDouble(absoluteThreshold, 'absoluteThreshold')
    )
  }

  private static void validateInputs(MultivariateObjective objective, double[] initialGuess,
                                     double[] stepSizes, int maxEvaluations) {
    if (objective == null) {
      throw new IllegalArgumentException('Objective function cannot be null')
    }
    if (initialGuess == null || initialGuess.length == 0) {
      throw new IllegalArgumentException('Initial guess must contain at least one dimension')
    }
    if (stepSizes == null || stepSizes.length != initialGuess.length) {
      throw new IllegalArgumentException('Step sizes must match the initial guess length')
    }
    if (initialGuess.any { double value -> !Double.isFinite(value) } ||
        stepSizes.any { double value -> !Double.isFinite(value) || value <= 0.0d }) {
      throw new IllegalArgumentException('Initial coordinates must be finite and step sizes finite and positive')
    }
    if (maxEvaluations < initialGuess.length + 1) {
      throw new IllegalArgumentException('maxEvaluations is too small for the simplex dimension')
    }
  }

  private static void initializeSimplex(MultivariateObjective objective, double[][] simplex, double[] values,
                                        double[] initialGuess, double[] stepSizes) {
    for (int vertex = 0; vertex < simplex.length; vertex++) {
      simplex[vertex] = copyOf(initialGuess)
      if (vertex > 0) {
        simplex[vertex][vertex - 1] += stepSizes[vertex - 1]
      }
      values[vertex] = objective.value(simplex[vertex])
    }
  }

  private static boolean independentRecoveryPoint(double[][] simplex, double[] values, double[] candidate) {
    int finiteCount = values.count { double value -> Double.isFinite(value) }.intValue()
    if (finiteCount == 0) {
      return true
    }
    int dimension = candidate.length
    double[][] differences = new double[dimension][finiteCount]
    for (int coordinate = 0; coordinate < dimension; coordinate++) {
      for (int vertex = 1; vertex < finiteCount; vertex++) {
        differences[coordinate][vertex - 1] = simplex[vertex][coordinate] - simplex[0][coordinate]
      }
      differences[coordinate][finiteCount - 1] = candidate[coordinate] - simplex[0][coordinate]
    }
    LeastSquaresKernel.factorize(differences).rank == finiteCount
  }

  private static double[] recoveryPoint(double[][] simplex, double[] values, double[] initial,
                                        double[] steps, int attempt) {
    int dimension = initial.length
    int axis = attempt % dimension
    int cycle = attempt.intdiv(dimension)
    double[] point = Double.isFinite(values[0]) ? copyOf(simplex[0]) : copyOf(initial)
    int magnitude = cycle.intdiv(2)
    double scale = Double.isFinite(values[0]) ? Math.scalb(1.0d, -Math.min(magnitude, 50)) :
      Math.scalb(1.0d, Math.min(magnitude, 50))
    point[axis] += (cycle % 2 == 0 ? 1.0d : -1.0d) * scale * steps[axis]
    point
  }

  private static double[] centroid(double[][] simplex, int dimension) {
    double[] centroid = new double[dimension]
    for (int i = 0; i < dimension; i++) {
      for (int j = 0; j < dimension; j++) {
        centroid[j] += simplex[i][j]
      }
    }
    for (int j = 0; j < dimension; j++) {
      centroid[j] /= dimension
    }
    centroid
  }

  private static double[] transform(double[] centroid, double[] worst, double factor) {
    double[] transformed = new double[centroid.length]
    for (int i = 0; i < centroid.length; i++) {
      transformed[i] = centroid[i] + factor * (centroid[i] - worst[i])
    }
    transformed
  }

  private static double[] contract(double[] centroid, double[] point, double factor) {
    double[] contracted = new double[centroid.length]
    for (int i = 0; i < centroid.length; i++) {
      contracted[i] = centroid[i] + factor * (point[i] - centroid[i])
    }
    contracted
  }

  private static double[] shrink(double[] best, double[] point, double factor) {
    double[] shrunk = new double[best.length]
    for (int i = 0; i < best.length; i++) {
      shrunk[i] = best[i] + factor * (point[i] - best[i])
    }
    shrunk
  }

  private static boolean hasConverged(double[][] simplex, double[] values, double relativeThreshold, double absoluteThreshold) {
    if (values.any { double value -> !Double.isFinite(value) }) {
      return false
    }
    double bestValue = values[0]
    double maxValueSpread = 0.0d
    for (int i = 1; i < values.length; i++) {
      maxValueSpread = Math.max(maxValueSpread, Math.abs(values[i] - bestValue))
    }
    double valueTolerance = absoluteThreshold + relativeThreshold * Math.max(1.0d, Math.abs(bestValue))
    if (maxValueSpread > valueTolerance) {
      return false
    }

    for (int i = 1; i < simplex.length; i++) {
      for (int j = 0; j < simplex[i].length; j++) {
        double coordinateTolerance = absoluteThreshold + relativeThreshold * Math.max(1.0d, Math.abs(simplex[0][j]))
        if (Math.abs(simplex[i][j] - simplex[0][j]) > coordinateTolerance) {
          return false
        }
      }
    }
    true
  }

  private static void sortSimplex(double[][] simplex, double[] values) {
    for (int i = 0; i < values.length - 1; i++) {
      int minIndex = i
      for (int j = i + 1; j < values.length; j++) {
        if (Double.isFinite(values[j]) && (!Double.isFinite(values[minIndex]) || values[j] < values[minIndex])) {
          minIndex = j
        }
      }
      if (minIndex != i) {
        double[] point = simplex[i]
        simplex[i] = simplex[minIndex]
        simplex[minIndex] = point
        double value = values[i]
        values[i] = values[minIndex]
        values[minIndex] = value
      }
    }
  }

  private static double[] copyOf(double[] values) {
    double[] copy = new double[values.length]
    System.arraycopy(values, 0, copy, 0, values.length)
    copy
  }

  static class OptimizationResult {
    /** Best parameter vector found. */
    double[] point
    /** Objective value at {@link #point}. */
    double value
    /** Number of objective evaluations performed. */
    int evaluations
    /** Whether all convergence checks passed at finite vertices. */
    boolean converged
    /** Converged, budget exhausted, or no admissible point. */
    String status
    /** Number of simplex iterations performed. */
    int iterations

    List<BigDecimal> getPointValues() {
      Double.isFinite(value) ? NumericConversion.toBigDecimalList(point, 'point') : null
    }

    BigDecimal getObjectiveValue() {
      Double.isFinite(value) ? BigDecimal.valueOf(value) : null
    }
  }
}
