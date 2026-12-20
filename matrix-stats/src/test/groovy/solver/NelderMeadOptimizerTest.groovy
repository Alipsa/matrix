package solver

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.stats.solver.MultivariateObjective
import se.alipsa.matrix.stats.solver.NelderMeadOptimizer

class NelderMeadOptimizerTest {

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
        assertEquals(evaluated.collect { it.value }.min(), result.value)
        assertTrue(evaluated.any { Arrays.equals(it.point as double[], result.point) && it.value == result.value })
        if (budget == 3) {
          assertEquals(0, result.iterations)
        }
      }
    }
  }
}
