package solver

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.stats.solver.BoundedBrentMinimizer

class BoundedBrentMinimizerTest {

  @Test
  void minimizesInteriorAndBoundaryObjectives() {
    def interior = BoundedBrentMinimizer.minimize({ double x -> (x - 1.75d)**2 }, -4, 8)
    assertTrue(interior.converged)
    assertEquals(1.75d, interior.argument, 1e-7d)
    def boundary = BoundedBrentMinimizer.minimize({ double x -> -x }, -20, 30)
    assertTrue(boundary.converged)
    assertEquals(30.0d, boundary.argument, 1e-7d)
  }

  @Test
  void recoversFromInadmissibleBracketsWithoutExceedingBudget() {
    int calls = 0
    def result = BoundedBrentMinimizer.minimize({ double x ->
      calls++
      x < 0.6d || x > 0.9d ? Double.POSITIVE_INFINITY : (x - 0.73d)**2
    }, 0, 1, 150)
    assertTrue(result.converged)
    assertEquals(0.73d, result.argument, 1e-7d)
    assertEquals(calls, result.evaluations)
    assertTrue(calls <= 150)
  }

  @Test
  void allInvalidAndExhaustedSearchesAreNotConverged() {
    def invalid = BoundedBrentMinimizer.minimize({ double x -> Double.NaN }, -1, 1, 11)
    assertFalse(invalid.converged)
    assertEquals(11, invalid.evaluations)
    assertNull(invalid.argumentValue)
    assertNull(invalid.objectiveValue)
    def exhausted = BoundedBrentMinimizer.minimize({ double x -> (x - 0.13d)**2 }, -1, 1, 3)
    assertFalse(exhausted.converged)
    assertEquals(3, exhausted.evaluations)
  }
}
