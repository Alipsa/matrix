package solver

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.stats.solver.MultivariateObjective
import se.alipsa.matrix.stats.solver.NelderMeadOptimizer

class NelderMeadOptimizerTest {

  @Test
  void replacesNonfiniteVerticesAndExploresForAFeasibleAnchor() {
    int calls = 0
    MultivariateObjective objective = { double[] point ->
      calls++
      point[0] < 2d || point[1] < -1d ? Double.POSITIVE_INFINITY :
        (point[0] - 3d)**2 + (point[1] - 0.25d)**2
    } as MultivariateObjective
    def result = NelderMeadOptimizer.minimize(objective, [0d, 0d] as double[], [1d, 1d] as double[], 500, 1e-10d, 1e-10d)
    assertTrue(result.converged)
    assertArrayEquals([3d, 0.25d] as double[], result.point, 1e-6d)
    assertEquals(calls, result.evaluations)
    assertTrue(calls <= 500)
    def invalid = NelderMeadOptimizer.minimize({ double[] point -> Double.NaN } as MultivariateObjective,
      [0d, 0d] as double[], [1d, 1d] as double[], 17, 1e-10d, 1e-10d)
    assertFalse(invalid.converged)
    assertEquals('no admissible point', invalid.status)
    assertEquals(17, invalid.evaluations)
    assertNull(invalid.objectiveValue)
  }

  @Test
  void reflectionIsRetainedWhenExpansionHasNoBudget() {
    [false, true].each { boolean lists ->
      int calls = 0
      MultivariateObjective objective = { double[] point ->
        calls++
        (point[0] - 10d) * (point[0] - 10d)
      } as MultivariateObjective
      def result = lists ? NelderMeadOptimizer.minimize(objective, [0G], [1G], 3, 0G, 0G) :
          NelderMeadOptimizer.minimize(objective, [0d] as double[], [1d] as double[], 3, 0d, 0d)
      assertArrayEquals([2d] as double[], result.point)
      assertEquals(64d, result.value)
      assertEquals(3, calls)
      assertEquals(calls, result.evaluations)
      assertEquals(1, result.iterations)
    }
  }

  @Test
  void initialSimplexAndEveryIntermediateOperationRespectTheCap() {
    // These objectives force expansion, inside/outside contraction, and a two-dimensional shrink.
    List<Closure<Double>> objectives = [
        { double[] p -> (p[0] - 10d) * (p[0] - 10d) },
        { double[] p -> p[0] * p[0] + p[1] * p[1] },
        { double[] p -> p[0] == 0d && p[1] == 0d ? 0d : 1d },
        { double[] p -> p[0] == 0d && p[1] == 0d ? 0d : (p[0] + p[1] == 1d ? 2d : 1d) }
    ]
    objectives.each { Closure<Double> evaluate ->
      (3..10).each { int budget ->
        List<Map> evaluated = []
        MultivariateObjective objective = { double[] point ->
          double value = evaluate(point)
          evaluated << [point: point.clone(), value: value]
          value
        } as MultivariateObjective
        def result = NelderMeadOptimizer.minimize(objective, [0G, 0G], [1G, 1G], budget, 0G, 0G)
        assertTrue(evaluated.size() <= budget)
        assertEquals(evaluated.size(), result.evaluations)
        assertEquals(evaluate(result.point), result.value)
        assertEquals(evaluated*.value.min(), result.value)
        assertTrue(evaluated.any { Arrays.equals(it.point as double[], result.point) && it.value == result.value })
        if (budget == 3) {
          assertEquals(0, result.iterations)
        }
      }
    }
  }
}
