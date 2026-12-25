package regression

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileDynamic

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.formula.ModelFrameResult
import se.alipsa.matrix.stats.regression.FitRegistry
import se.alipsa.matrix.stats.regression.FitResult
import se.alipsa.matrix.stats.regression.GamOptions

@CompileDynamic
class GamMethodTest {

  @Test
  void testGamWithSmoothTerms() {
    // Nonlinear relationship: y = sin(x) + noise
    List<List> rows = (0..<30).collect { int i ->
      BigDecimal x = i * 0.2
      BigDecimal y = (Math.sin(x as double) as BigDecimal) + (i % 5 == 0 ? 0.1 : -0.05)
      [x, y]
    }
    Matrix data = Matrix.builder()
      .columnNames(['x', 'y'])
      .rows(rows)
      .types([BigDecimal, BigDecimal])
      .build()

    ModelFrameResult frame = ModelFrame.of('y ~ s(x, k=5, bs="cr")', data).evaluate()
    FitResult result = FitRegistry.instance().get('gam').fit(frame)

    assertEquals(30, result.fittedValues.length)
    assertEquals(30, result.residuals.length)
    // GAM should fit nonlinear data well
    assertTrue(result.rSquared > 0.8, "R-squared should be > 0.8 for sine data, got ${result.rSquared}")
  }

  @Test
  void testGamWithMixedTerms() {
    // y = 2*z + sin(x)
    List<List> rows = (0..<30).collect { int i ->
      BigDecimal x = i * 0.2
      BigDecimal z = i * 0.5
      BigDecimal y = (2.0 * z) + (Math.sin(x as double) as BigDecimal)
      [x, z, y]
    }
    Matrix data = Matrix.builder()
      .columnNames(['x', 'z', 'y'])
      .rows(rows)
      .types([BigDecimal, BigDecimal, BigDecimal])
      .build()

    // Mix of smooth and linear terms
    ModelFrameResult frame = ModelFrame.of('y ~ s(x, k=5, bs="cr") + z', data).evaluate()
    FitResult result = FitRegistry.instance().get('gam').fit(frame)

    // Should have intercept + 4 spline basis + z = 6 coefficients
    assertEquals(frame.data.columnCount() + 1, result.coefficients.length) // +1 for intercept
    assertEquals(result.coefficients.length, result.standardErrors.length)
    assertEquals(frame.response.size(), result.fittedValues.length)
    assertEquals(frame.response.size(), result.residuals.length)
    assertTrue(result.rSquared > 0.95)
  }

  @Test
  void testGamCustomLambda() {
    List<List> rows = (1..20).collect { int i ->
      [i as BigDecimal, (i * i) as BigDecimal]
    }
    Matrix data = Matrix.builder()
      .columnNames(['x', 'y'])
      .rows(rows)
      .types([BigDecimal, BigDecimal])
      .build()

    ModelFrameResult frame = ModelFrame.of('y ~ s(x, k=5, bs="cr")', data).evaluate()
    FitResult lowPenalty = FitRegistry.instance().get('gam').fit(frame, new GamOptions(0.001d))
    FitResult highPenalty = FitRegistry.instance().get('gam').fit(frame, new GamOptions(500.0d))

    // Higher penalty -> smoother -> lower R-squared
    assertTrue(lowPenalty.rSquared >= highPenalty.rSquared,
      "Lower lambda should give equal or higher R-squared: ${lowPenalty.rSquared} vs ${highPenalty.rSquared}")
  }

  @Test
  void testGamSupportsLinearAndSmoothForSameVariable() {
    List<List> rows = (0..<30).collect { int i ->
      BigDecimal x = i * 0.2
      BigDecimal y = (3.0 * x) + (Math.sin(x as double) as BigDecimal)
      [x, y]
    }
    Matrix data = Matrix.builder()
      .columnNames(['x', 'y'])
      .rows(rows)
      .types([BigDecimal, BigDecimal])
      .build()

    ModelFrameResult frame = ModelFrame.of('y ~ x + s(x, k=5, bs="cr")', data).evaluate()
    FitResult result = FitRegistry.instance().get('gam').fit(frame)

    assertEquals(frame.data.columnCount() + 1, result.coefficients.length)
    assertTrue(result.rSquared > 0.95d, "Model should fit combined linear and smooth effects, got ${result.rSquared}")
  }

  @Test
  void testGamRejectsWeights() {
    Matrix data = Matrix.builder()
      .columnNames(['x', 'y', 'w'])
      .rows([
        [1.0, 2.0, 1.0],
        [2.0, 5.0, 2.0],
        [3.0, 10.0, 1.0],
        [4.0, 17.0, 2.0],
      ])
      .types([BigDecimal, BigDecimal, BigDecimal])
      .build()

    ModelFrameResult frame = ModelFrame.of('y ~ s(x, k=3, bs="cr")', data).weights('w').evaluate()
    UnsupportedOperationException ex = assertThrows(UnsupportedOperationException) {
      FitRegistry.instance().get('gam').fit(frame)
    }

    assertTrue(ex.message.contains('weights'))
  }

  @Test
  void testGamRejectsOffsets() {
    Matrix data = Matrix.builder()
      .columnNames(['x', 'y', 'off'])
      .rows([
        [1.0, 2.0, 0.1],
        [2.0, 5.0, 0.2],
        [3.0, 10.0, 0.3],
        [4.0, 17.0, 0.4],
      ])
      .types([BigDecimal, BigDecimal, BigDecimal])
      .build()

    ModelFrameResult frame = ModelFrame.of('y ~ s(x, k=3, bs="cr")', data).offset('off').evaluate()
    UnsupportedOperationException ex = assertThrows(UnsupportedOperationException) {
      FitRegistry.instance().get('gam').fit(frame)
    }

    assertTrue(ex.message.contains('offsets'))
  }

  @Test
  void testGamOptionsAcceptNumberLambda() {
    GamOptions options = new GamOptions(1.5G)

    assertEquals(1.5d, options.lambda, 1e-10d)
  }

  @Test
  void gcvSmoothingIsInvariantToResponseUnits() {
    ['cr', 'tp'].each { String basis ->
      Double expectedEdf = null
      double[] expectedFitted = null
      [1d, 0.01d, 0.001d, 0.0001d, 1e-8d, 1e4d].each { double scale ->
        Matrix data = Matrix.builder().columns(
          x: (0..<80).collect { it * 0.1d },
          y: (0..<80).collect { scale * (Math.sin(it * 0.1d) + 0.1d * Math.cos(it * 1.7d)) }
        ).types(Double, Double).build()
        def frame = ModelFrame.of("y ~ s(x, bs=\"${basis}\")", data).evaluate()
        def result = FitRegistry.instance().get('gam').fit(frame, GamOptions.auto('GCV.Cp'))
        assertTrue(result.diagnostics.converged)
        double edf = result.diagnostics.edf.doubleValue()
        double[] fitted = result.fittedValues.collect { it / scale } as double[]
        if (expectedEdf == null) {
          expectedEdf = edf
          expectedFitted = fitted
        } else {
          assertEquals(expectedEdf, edf, 1e-5d, "${basis}, response scale ${scale}")
          assertArrayEquals(expectedFitted, fitted, 1e-6d)
        }
      }
    }
  }

  @Test
  void remlRejectsNegligibleResidualsWithSpecificMessage() {
    ['cr', 'tp'].each { String basis ->
      [0d, 1e-12d].each { double noise ->
        [false, true].each { boolean constant ->
          Matrix data = Matrix.builder().columns(
            x: (0..<40).toList(),
            y: (0..<40).collect { (constant ? 3d : 2d * it + 1d) + noise * Math.sin(it) }
          ).types(Integer, Double).build()
          def frame = ModelFrame.of("y ~ s(x, bs=\"${basis}\")", data).evaluate()
          def ex = assertThrows(IllegalArgumentException) { FitRegistry.instance().get('gam').fit(frame) }
          assertTrue(ex.message.contains('perfect or near-perfect fit'), ex.message)
          // Fixed GCV remains available when a profiled REML scale is undefined.
          assertNotNull(FitRegistry.instance().get('gam').fit(frame, GamOptions.fixed(1, 'GCV.Cp')))
        }
      }
    }
  }

  @Test
  void optimizerReportsExhaustedBudgetSeparatelyFromInvalidCriterion() {
    Matrix data = Matrix.builder().columns(x: (1..30).toList(),
      y: (1..30).collect { Math.sin(it * 0.2d) }).types(Integer, Double).build()
    def kernel = se.alipsa.matrix.stats.regression.GamMethod.createKernel(ModelFrame.of('y ~ s(x)', data).evaluate())
    def result = se.alipsa.matrix.stats.regression.GamNewtonOptimizer.minimize(kernel, 'REML', 1)
    assertFalse(result.converged())
    assertEquals('evaluation budget exhausted', result.status())
    assertEquals(1, result.evaluations())
  }

  @Test
  void automaticGcvHandlesLinearResponsesAtResidualPrecision() {
    ['cr', 'tp'].each { String basis ->
      [0L, 1L, 7L, 42L].each { long seed ->
        Random random = new Random(seed)
        List<Double> perturbation = (0..<100).collect { random.nextGaussian() }
        [0d, 1e-11d, 1e-10d, 1e-9d, 1e-8d, 1e-7d].each { double noise ->
          [1d, 1e-4d, 1e4d].each { double scale ->
            Matrix data = Matrix.builder().columns(
              x: (0..<100).collect { it * 0.1d },
              y: (0..<100).collect { scale * (2d * it * 0.1d + 1d + noise * perturbation[it]) }
            ).types(Double, Double).build()
            def frame = ModelFrame.of("y ~ s(x, bs=\"${basis}\")", data).evaluate()
            def result = FitRegistry.instance().get('gam').fit(frame, GamOptions.auto('GCV.Cp'))
            String context = "${basis}, seed ${seed}, noise ${noise}, scale ${scale}"
            assertTrue(result.diagnostics.converged, context)
            assertTrue(result.fittedValues.every { Double.isFinite(it) }, context)
            assertTrue(result.residuals.every { Double.isFinite(it) }, context)
            def kernel = se.alipsa.matrix.stats.regression.GamMethod.createKernel(frame)
            def boundary = kernel.evaluateRho([30d] as double[], 'GCV.Cp', false)
            double[] rho = [Math.log(result.diagnostics.normalizedSp.values().first().doubleValue())]
            def selected = kernel.evaluateRho(rho, 'GCV.Cp', false)
            double uncertainty = kernel.gcvRoundoff(boundary) + kernel.gcvRoundoff(selected)
            assertTrue(selected.score() <= boundary.score() + uncertainty, context)
            if (noise == 0d) {
              assertEquals(2d, result.diagnostics.edf.doubleValue(), 0.01d, context)
            }
          }
        }
      }
    }
  }

  @Test
  void fixedRemlReturnsExactFitWithoutUndefinedCriterionDiagnostics() {
    ['cr', 'tp'].each { String basis ->
      [false, true].each { boolean constant ->
        Matrix data = Matrix.builder().columns(x: (0..<40).toList(),
          y: (0..<40).collect { constant ? 3d : 2d * it + 1d }).types(Integer, Double).build()
        def frame = ModelFrame.of("y ~ s(x, bs=\"${basis}\")", data).evaluate()
        def gcv = FitRegistry.instance().get('gam').fit(frame, GamOptions.fixed(1, 'GCV.Cp'))
        [new GamOptions(1), GamOptions.fixed(1)].each { GamOptions options ->
          def fit = FitRegistry.instance().get('gam').fit(frame, options)
          def diagnostics = fit.diagnostics
          assertEquals('fixed', diagnostics.optimizer)
          assertEquals(0, diagnostics.iterations)
          assertEquals('REML', diagnostics.criterion)
          assertTrue(diagnostics.converged)
          assertNull(diagnostics.score)
          assertNull(diagnostics.reml)
          assertNull(diagnostics.remlScale)
          assertNull(diagnostics.gcv)
          assertEquals(gcv.diagnostics.edf, diagnostics.edf)
          assertArrayEquals(gcv.coefficients, fit.coefficients, 1e-12d)
          assertArrayEquals(gcv.fittedValues, fit.fittedValues, 1e-12d)
          assertArrayEquals(gcv.residuals, fit.residuals, 1e-12d)
          assertArrayEquals(gcv.standardErrors, fit.standardErrors, 1e-12d)
          assertEquals(fit.fittedValues.length, fit.predict(data).size())
        }
        def kernel = se.alipsa.matrix.stats.regression.GamMethod.createKernel(frame)
        assertFalse(kernel.evaluateRho([0d] as double[], 'REML', false).valid())
        assertTrue(kernel.evaluate([1d] as double[], 'REML', false).valid())
      }
    }
  }

  @Test
  void automaticRemlHandlesNearLinearResponsesAcrossSeeds() {
    ['cr', 'tp'].each { String basis ->
      (0L..<100L).each { long seed ->
        Random random = new Random(seed)
        List<Double> perturbation = (0..<150).collect { random.nextGaussian() }
        [1e-10d, 1e-9d, 1e-8d, 1e-7d, 1e-6d].each { double noise ->
          List<Double> x = (0..<150).collect { 10d * it / 149d }
          Matrix data = Matrix.builder().columns(x: x,
            y: (0..<150).collect { 2d * x[it] + 1d + noise * perturbation[it] }
          ).types(Double, Double).build()
          def frame = ModelFrame.of("y ~ s(x, bs=\"${basis}\")", data).evaluate()
          String context = "${basis}, seed ${seed}, noise ${noise}"
          def result = FitRegistry.instance().get('gam').fit(frame)
          assertTrue(result.diagnostics.converged, context)
          assertTrue(result.fittedValues.every { Double.isFinite(it) }, context)
          assertTrue(result.residuals.every { Double.isFinite(it) }, context)
          assertNotNull(result.diagnostics.remlScale, context)
          def kernel = se.alipsa.matrix.stats.regression.GamMethod.createKernel(frame)
          double[] rho = [Math.log(result.diagnostics.normalizedSp.values().first().doubleValue())]
          def selected = kernel.evaluateRho(rho, 'REML', false)
          def initial = kernel.evaluateRho([0d] as double[], 'REML', false)
          def boundary = kernel.evaluateRho([30d] as double[], 'REML', false)
          double tolerance = 1e-7d * Math.max(1d, Math.abs(selected.score()))
          assertTrue(selected.score() <= initial.score() + tolerance, context)
          assertTrue(selected.score() <= boundary.score() + tolerance, context)
        }
      }
    }
  }

  @Test
  void diagnosticMapsRetainFormulaOrderAndAreUnmodifiable() {
    Matrix data = Matrix.builder().columns(
      x: (0..<60).collect { it * 0.1d },
      z: (0..<60).collect { ((it * 17) % 61) * 0.1d },
      w: (0..<60).collect { ((it * 31) % 61) * 0.1d },
      y: (0..<60).collect {
        Math.sin(it * 0.1d) + Math.cos(((it * 17) % 61) * 0.1d) +
          0.3d * Math.sin(((it * 31) % 61) * 0.1d) + 0.05d * Math.sin(it * 7d)
      }
    ).types(Double, Double, Double, Double).build()
    [['z', 'x', 'w'], ['w', 'z', 'x'], ['x', 'w', 'z']].each { List<String> order ->
      List<String> labels = order.collect { "s(${it}, k=5, bs=\"cr\")".toString() }
      def frame = ModelFrame.of("y ~ ${labels.join(' + ')}", data).evaluate()
      [GamOptions.fixed(1), GamOptions.auto(), GamOptions.auto('GCV.Cp')].each { GamOptions options ->
        def diagnostics = FitRegistry.instance().get('gam').fit(frame, options).diagnostics
        [diagnostics.smoothEdf, diagnostics.smoothingParameters, diagnostics.normalizedSp].each { Map values ->
          assertEquals(labels, values.keySet().toList())
          assertEquals(labels.collect { values[it] }, values.values().toList())
          assertThrows(UnsupportedOperationException) { values.put(labels.first(), 0G) }
          assertThrows(UnsupportedOperationException) { values.clear() }
        }
      }
    }
  }

  @Test
  void quadraticFitsDoNotExhaustBudgetOnUnchangedLineSearchTrials() {
    List<Map> cases = [
      [basis: 'tp', method: 'GCV.Cp', seed: 5L, noise: 1e-3d],
      [basis: 'cr', method: 'REML', seed: 26L, noise: 1e-6d],
      [basis: 'cr', method: 'REML', seed: 3L, noise: 1e-10d],
      [basis: 'cr', method: 'REML', seed: 23L, noise: 1e-12d]
    ]
    cases.each { Map spec ->
      Random random = new Random(spec.seed as long)
      List<Double> x = (0..<150).collect { 10d * random.nextDouble() }
      double noise = spec.noise as double
      List<Double> y = x.collect { double value ->
        2d * value + 1e-3d * value * value + noise * random.nextGaussian()
      }
      Matrix data = Matrix.builder().columns(x: x, y: y).types(Double, Double).build()
      def frame = ModelFrame.of("y ~ s(x, bs=\"${spec.basis}\")", data).evaluate()
      def kernel = se.alipsa.matrix.stats.regression.GamMethod.createKernel(frame)
      def selection = se.alipsa.matrix.stats.regression.GamOptimizer.select(kernel, spec.method as String, true)
      String context = "${spec.basis}, ${spec.method}, seed ${spec.seed}, noise ${noise}"
      assertTrue(selection.converged, "${context}: ${selection.status}")
      assertTrue(selection.evaluations < 1000, "${context}: ${selection.evaluations} evaluations")
      def selected = kernel.evaluateRho(selection.rho, spec.method as String, false)
      def initial = kernel.evaluateRho([0d] as double[], spec.method as String, false)
      assertTrue(selected.score() <= initial.score() + 1e-10d * Math.max(1d, Math.abs(initial.score())), context)
      GamOptions options = spec.method == 'REML' ? new GamOptions() : GamOptions.auto('GCV.Cp')
      def result = FitRegistry.instance().get('gam').fit(frame, options)
      assertTrue(result.diagnostics.converged, context)
      assertTrue(result.fittedValues.every { Double.isFinite(it) }, context)
      assertTrue(result.diagnostics.evaluations < 1000, context)
      assertArrayEquals(selected.fitted(), result.fittedValues, 1e-12d)
    }
  }

  @Test
  void threeSmoothGcvConvergesWhenACoordinateReachesItsLowerBound() {
    Random random = new Random(19L)
    List<Double> x = (0..<120).collect { 10d * random.nextDouble() }
    List<Double> z = (0..<120).collect { 6d * random.nextDouble() }
    List<Double> w = (0..<120).collect { 3d * random.nextDouble() }
    List<Double> y = (0..<120).collect { int i ->
      2d * x[i] + 1e-3d * x[i] * x[i] + Math.sin(z[i]) + 0.3d * w[i] + 1e-6d * random.nextGaussian()
    }
    Matrix data = Matrix.builder().columns(x: x, z: z, w: w, y: y).types(Double, Double, Double, Double).build()
    def frame = ModelFrame.of('y ~ s(x, bs="tp") + s(z, bs="tp") + s(w, bs="tp")', data).evaluate()
    def kernel = se.alipsa.matrix.stats.regression.GamMethod.createKernel(frame)
    def selection = se.alipsa.matrix.stats.regression.GamOptimizer.select(kernel, 'GCV.Cp', true)
    assertTrue(selection.converged, "${selection.status}: rho=${selection.rho.toList()}")
    assertTrue(selection.evaluations < 1000, "${selection.evaluations} evaluations")
    assertTrue(selection.rho.every { it >= -20d && it <= 30d })
    assertTrue(selection.rho[1] <= -20d + 1e-6d, "z smoothing coordinate ${selection.rho[1]}")
    def selected = kernel.evaluateRho(selection.rho, 'GCV.Cp', false)
    def initial = kernel.evaluateRho([0d, 0d, 0d] as double[], 'GCV.Cp', false)
    assertTrue(selected.score() <= initial.score())
    def result = FitRegistry.instance().get('gam').fit(frame, GamOptions.auto('GCV.Cp'))
    assertTrue(result.diagnostics.converged)
    assertTrue(result.diagnostics.activeBounds.contains(frame.terms.terms[1].label))
    assertTrue(result.fittedValues.every { Double.isFinite(it) })
    assertTrue(result.residuals.every { Double.isFinite(it) })
    assertArrayEquals(selected.fitted(), result.fittedValues, 1e-12d)
  }

  @Test
  void threeSmoothGcvHandlesNegativeHessianCurvature() {
    Random random = new Random(345L)
    List<Double> x = (0..<200).collect { 10d * random.nextDouble() }
    List<Double> z = (0..<200).collect { 6d * random.nextDouble() }
    List<Double> w = (0..<200).collect { 3d * random.nextDouble() }
    List<Double> y = (0..<200).collect { int i ->
      Math.abs(x[i] - 5d) + 0.1d * z[i] + 0.01d * random.nextGaussian()
    }
    Matrix data = Matrix.builder().columns(x: x, z: z, w: w, y: y).types(Double, Double, Double, Double).build()
    def frame = ModelFrame.of('y ~ s(x, k=5, bs="tp") + s(z, k=5, bs="tp") + s(w, k=5, bs="tp")', data).evaluate()
    def kernel = se.alipsa.matrix.stats.regression.GamMethod.createKernel(frame)
    def selection = se.alipsa.matrix.stats.regression.GamOptimizer.select(kernel, 'GCV.Cp', true)
    assertTrue(selection.converged, "${selection.status}: score=${selection.score}, rho=${selection.rho.toList()}")
    assertTrue(selection.iterations < 100, "${selection.iterations} iterations")
    assertTrue(selection.evaluations < 1000, "${selection.evaluations} evaluations")
    def reference = se.alipsa.matrix.stats.regression.GamOptimizer.select(kernel, 'GCV.Cp', false)
    assertTrue(Double.isFinite(reference.score))
    def point = kernel.evaluateRho(selection.rho, 'GCV.Cp', true)
    assertTrue(point.gradient().every { Math.abs(it / point.score()) <= 1e-8d })
    def spectrum = new org.ejml.simple.SimpleMatrix(point.hessian()).eig()
    assertTrue((0..<3).every { spectrum.getEigenvalue(it).getReal() >= -1e-8d * Math.abs(point.score()) })
    // The two methods reach distinct local minima on this nonconvex surface.
    assertTrue(selection.score <= reference.score * 1.01d,
      "Newton score ${selection.score}, Nelder-Mead score ${reference.score}")
    assertTrue(selection.score < 0.02d)
    def selected = kernel.evaluateRho(selection.rho, 'GCV.Cp', false)
    def result = FitRegistry.instance().get('gam').fit(frame, GamOptions.auto('GCV.Cp'))
    assertTrue(result.diagnostics.converged)
    assertTrue(result.fittedValues.every { Double.isFinite(it) })
    assertTrue(result.residuals.every { Double.isFinite(it) })
    assertEquals(selection.score, result.diagnostics.score.doubleValue(), 1e-12d)
    assertArrayEquals(selected.fitted(), result.fittedValues, 1e-12d)
  }

}
