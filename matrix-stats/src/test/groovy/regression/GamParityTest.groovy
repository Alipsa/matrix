package regression

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test
import util.ReferenceFixtures

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.formula.SmoothBasis
import se.alipsa.matrix.stats.regression.*

/** Checked-in R references run without an R installation. */
class GamParityTest {

  static final Map<String, List<String>> CASES = [
    P1: ['accel ~ s(times,bs="cr")', 'REML'],
    P2: ['y ~ s(x,bs="cr")', 'REML'],
    P3: ['y ~ s(x,k=40,bs="cr")', 'REML'],
    P4: ['y ~ s(x0,bs="cr") + s(x1,bs="cr") + s(x2,bs="cr") + s(x3,bs="cr")', 'REML'],
    P5: ['y ~ s(x0,bs="cr") + s(x1,bs="cr") + s(x2,bs="cr") + s(x3,bs="cr")', 'GCV.Cp'],
    P6: ['accel ~ s(times)', 'REML'],
    TP5: ['accel ~ s(times,k=5)', 'REML'],
    TP20: ['accel ~ s(times,k=20)', 'REML'],
    TPGCV: ['accel ~ s(times)', 'GCV.Cp']
  ]

  @Test
  void fixedScaleDistinguishesProfiledRemlFromResidualAndJointScale() {
    def frame = ModelFrame.of(CASES.P1[0], ReferenceFixtures.numericMatrix('gam-P1.csv')).evaluate()
    double raw = 1.3627920517439158d / 0.19063358572969996d
    def fit = new GamMethod().fit(frame, GamOptions.fixed(raw))
    GamDiagnostics d = fit.diagnostics as GamDiagnostics
    assertEquals(505.85061362689521d, d.remlScale.doubleValue(), 505.85061362689521d * 1e-7)
    assertEquals(505.84986725107814d, d.scale.doubleValue(), 505.84986725107814d * 1e-7)
    assertTrue(Math.abs(d.remlScale.doubleValue() - d.scale.doubleValue()) > 505.85061362689521d * 1e-7)
    assertTrue(Math.abs(d.remlScale.doubleValue() - 505.84970743186830d) > 505.85061362689521d * 1e-7)
    assertEquals(2, d.penaltyNullity)
    assertEquals(8, d.penaltyRank)
    assertEquals('fixed', d.optimizer)
    assertEquals(0, d.iterations)
    assertThrows(UnsupportedOperationException) { d.smoothingParameters.clear() }
    assertEquals(fit.coefficients.length, fit.predictorNames.size())
    assertTrue(fit.standardErrors.every { Double.isFinite(it) && it >= 0 })
  }

  @Test
  void constructionRankAndPenaltyDeterminantRemainFixedAtSmallLambda() {
    ['cr', 'tp'].each { String bs ->
      def frame = ModelFrame.of("accel ~ s(times,bs=\"${bs}\")", ReferenceFixtures.numericMatrix('gam-P1.csv')).evaluate()
      def kernel = GamMethod.createKernel(frame)
      def baseline = kernel.evaluate([1d] as double[], 'REML', false)
      [-20d, -10d, 0d, 10d, 30d].each { double rho ->
        def e = kernel.evaluate([Math.exp(rho)] as double[], 'REML', false)
        assertTrue(e.valid(), e.failure())
        assertEquals(8, e.penaltyRank())
        assertEquals(2, e.penaltyNullity())
        assertTrue(Double.isFinite(e.penaltyLogDet()))
        assertEquals(baseline.penaltyLogDet() + 8 * rho, e.penaltyLogDet(), 1e-9)
      }
    }
  }

  @Test
  void saturationIsRejectedBeforeScaleAndAutomaticSearchCanRecover() {
    Matrix data = Matrix.builder().columns(x: (1..10).toList(), y: (1..10).collect { Math.sin(it) }).types(Integer, Double).build()
    ['cr', 'tp'].each { String bs ->
      def frame = ModelFrame.of("y ~ s(x,k=10,bs=\"${bs}\")", data).evaluate()
      ['REML', 'GCV.Cp'].each { String method ->
        def ex = assertThrows(IllegalArgumentException) { new GamMethod().fit(frame, GamOptions.fixed(0, method)) }
        assertTrue(ex.message.contains('positive residual degrees of freedom'))
      }
      assertTrue(new GamMethod().fit(frame).diagnostics.converged)
      def smaller = ModelFrame.of("y ~ s(x,k=5,bs=\"${bs}\")", data).evaluate()
      assertTrue(new GamMethod().fit(smaller, GamOptions.fixed(0)).diagnostics.scale > 0)
      def k = GamMethod.createKernel(frame)
      def e = k.evaluate([0d] as double[], 'REML', false)
      assertFalse(e.valid())
      assertEquals(Double.POSITIVE_INFINITY, e.score())
    }
  }

  @Test
  void analyticGradientsAndHessiansMatchFiniteDifferencesForBothCriteria() {
    def frame = ModelFrame.of(CASES.P4[0], ReferenceFixtures.numericMatrix('gam-P4.csv')).evaluate()
    def kernel = GamMethod.createKernel(frame)
    double[] rho = [2d, 3d, 0.4d, 6d]
    ['REML', 'GCV.Cp'].each { String method ->
      def center = kernel.evaluateRho(rho, method, true)
      double step = 1e-4d
      (0..<rho.length).each { int j ->
        double[] plus = rho.clone(), minus = rho.clone()
        plus[j] += step
        minus[j] -= step
        def upper = kernel.evaluateRho(plus, method, true)
        def lower = kernel.evaluateRho(minus, method, true)
        double gradient = (upper.score() - lower.score()) / (2 * step)
        assertEquals(gradient, center.gradient()[j], 1e-6 * Math.max(1, Math.abs(gradient)), "$method gradient $j")
        (0..<rho.length).each { int i ->
          double hessian = (upper.gradient()[i] - lower.gradient()[i]) / (2 * step)
          assertEquals(hessian, center.hessian()[i][j], 1e-6 * Math.max(1, Math.abs(hessian)), "$method Hessian $i $j")
        }
      }
    }
  }

  @Test
  @CompileStatic
  void typedOptionConstructorsHaveDistinctAutomaticAndFixedDefaults() {
    assertNull(new GamOptions().lambda)
    assertEquals('REML', new GamOptions().method)
    assertEquals(1.0G, new GamOptions(1).lambda)
    assertEquals(0.0G, GamOptions.fixed(0).lambda)
    assertNull(GamOptions.auto('GCV.Cp').lambda)
    assertEquals('GCV.Cp', GamOptions.fixed(1, 'GCV.Cp').method)
  }

  @Test
  void optionValidationAndDynamicConstructorDefaults() {
    assertNull(new GamOptions().lambda)
    assertEquals(2.0G, new GamOptions(2).lambda)
    [null, -1, Double.NaN, Double.POSITIVE_INFINITY].each { Number value ->
      assertThrows(IllegalArgumentException) { new GamOptions(value) }
      assertThrows(IllegalArgumentException) { GamOptions.fixed(value) }
    }
    [null, '', 'GCV', 'reml'].each { String method ->
      assertThrows(IllegalArgumentException) { GamOptions.auto(method) }
      assertThrows(IllegalArgumentException) { GamOptions.fixed(1, method) }
    }
    assertThrows(ReadOnlyPropertyException) { new GamOptions().lambda = 2 }
  }

  @Test
  void defaultTpAndExplicitTpHaveIdenticalFrozenPredictions() {
    Matrix data = ReferenceFixtures.numericMatrix('gam-P1.csv')
    def implicit = new GamMethod().fit(ModelFrame.of('accel ~ s(times)', data).evaluate())
    def explicit = new GamMethod().fit(ModelFrame.of('accel ~ s(times, k=10, bs="tp")', data).evaluate())
    assertArrayEquals(implicit.fittedValues, explicit.fittedValues, 1e-10)
    Matrix batch = Matrix.builder().columns(times: [5, 20, 40]).types(Integer).build()
    assertEquals(implicit.predict(batch), explicit.predict(batch))
    assertEquals(implicit.predict(batch)[1], implicit.predict(Matrix.builder().columns(times: [20]).types(Integer).build())[0])
    assertThrows(IllegalArgumentException) { SmoothBasis.validateDimension(2001, 2001, 'tp') }
    SmoothBasis.validateDimension(2000, 2500, 'tp')
    SmoothBasis.validateDimension(2001, 2500, 'cr')
  }
  @Test
  void parametricOverlapAndNoInterceptMatchFixedRawRReferences() {
    Matrix data = ReferenceFixtures.numericMatrix('gam-P1.csv')
    Map<String, String> formulas = [
      'linear-smooth': 'accel ~ times + s(times,bs="cr")',
      'smooth-linear': 'accel ~ s(times,bs="cr") + times',
      'no-intercept': 'accel ~ 0 + s(times,bs="cr")'
    ]
    formulas.each { String name, String formula ->
      def frame = ModelFrame.of(formula, data).evaluate()
      def fit = new GamMethod().fit(frame, GamOptions.fixed(1))
      assertEquals(name == 'no-intercept' ? 9 : 10, fit.coefficients.length)
      def reference = ReferenceFixtures.numericRows("gam-${name}-fitted.csv")*.getAt(0)
      double[] actual = fit.fittedValues
      reference.eachWithIndex { BigDecimal value, int row -> assertEquals(value.doubleValue(), actual[row], 1e-8) }
      def prediction = ReferenceFixtures.numericRows("gam-${name}-predictions.csv")
      def batch = Matrix.builder().columns(times: [5, 20, 40]).types(Integer).build()
      def predicted = fit.predict(batch)
      prediction.eachWithIndex { List<BigDecimal> values, int row -> assertEquals(values[1].doubleValue(), predicted[row].doubleValue(), 1e-8) }
      assertEquals(predicted[1], fit.predict(Matrix.builder().columns(times: [20]).types(Integer).build())[0])
    }
  }

  @Test
  void fixedScalarSharesRawObjectiveAcrossSmooths() {
    def frame = ModelFrame.of(CASES.P4[0], ReferenceFixtures.numericMatrix('gam-P4.csv')).evaluate()
    double lambda = 0.7d
    def fit = new GamMethod().fit(frame, GamOptions.fixed(lambda))
    def x = new org.ejml.simple.SimpleMatrix(FitUtils.buildDesignArray(frame.data, frame.response.size(), true))
    def y = new org.ejml.simple.SimpleMatrix(frame.response.size(), 1, true, FitUtils.toDoubleArray(frame.response))
    def penalty = new org.ejml.simple.SimpleMatrix(x.numCols, x.numCols)
    frame.terms.terms.findAll { it.isSmooth }.each { term ->
      double[][] block = frame.fittedDesign.smooths[term.label].penalty
      term.columns.eachWithIndex { String a, int j ->
        term.columns.eachWithIndex { String b, int k ->
          penalty.set(frame.predictorNames.indexOf(a) + 1, frame.predictorNames.indexOf(b) + 1, lambda * block[j][k])
        }
      }
    }
    // Independent assembled normal equations are only a test oracle, never the fitting path.
    def beta = (x.transpose().mult(x) + penalty).solve(x.transpose().mult(y))
    assertArrayEquals(beta.getDDRM().data, fit.coefficients, 1e-7)
    assertTrue(fit.diagnostics.smoothingParameters.values().every { it == 0.7G })
    def zero = new GamMethod().fit(frame, GamOptions.fixed(0, 'GCV.Cp'))
    assertEquals(fit.coefficients.length, zero.diagnostics.edf.intValue())
    assertNull(zero.diagnostics.remlScale)
    assertNotNull(zero.diagnostics.gcv)
    assertNull(zero.diagnostics.reml)
  }

  @Test
  void knotSelectionIsDeterministicAndDimensionEdgesAreExplicit() {
    double[] unique = (1..3000)*.doubleValue() as double[]
    double[] knots = SmoothBasis.selectThinPlateKnots(unique)
    assertEquals(2000, knots.length)
    assertEquals(1d, knots[0])
    assertEquals(3000d, knots[-1])
    assertArrayEquals(knots, SmoothBasis.selectThinPlateKnots(unique))
    ['cr', 'tp'].each { String bs ->
      assertEquals(2, SmoothBasis.fit([1d, 2d, 3d] as double[], 3, bs).dimension)
      assertThrows(IllegalArgumentException) { SmoothBasis.fit([1d, 2d, 3d] as double[], 4, bs) }
    }
  }

  @Test
  void probeCasesMatchCheckedInMgcvReferencesWithinPlanTolerances() {
    CASES.each { String name, List<String> spec ->
      Matrix data = ReferenceFixtures.numericMatrix("gam-${name}.csv")
      def frame = ModelFrame.of(spec[0], data).evaluate()
      def fit = new GamMethod().fit(frame, GamOptions.auto(spec[1]))
      GamDiagnostics d = fit.diagnostics as GamDiagnostics

      List<BigDecimal> summary = ReferenceFixtures.numericRows("gam-${name}-summary.csv")[0]
      double score = summary[0].doubleValue()
      // The attained score must not be worse than mgcv's beyond the plan gate. It may be
      // lower: in flat directions (P2, P4) mgcv's own outer iteration stops up to ~2e-7
      // (relative) above the criterion minimum, which this tighter Newton then descends.
      assertTrue(d.score.doubleValue() <= score + Math.abs(score) * 1e-8, "$name score ${d.score} > $score")
      assertTrue(d.score.doubleValue() >= score - Math.abs(score) * 1e-5, "$name score ${d.score} far below $score")
      double scale = summary[1].doubleValue()
      assertEquals(scale, d.scale.doubleValue(), Math.abs(scale) * 1e-4, "$name scale")
      assertEquals(summary[2].doubleValue(), d.edf.doubleValue(), 1e-3, "$name total edf")
      assertEquals(summary[3].intValue(), d.penaltyNullity, "$name Mp")
      if (spec[1] == 'REML') {
        double profiled = summary[4].doubleValue()
        assertEquals(profiled, d.remlScale.doubleValue(), Math.abs(profiled) * 1e-4, "$name profiled scale")
      } else {
        assertNull(d.remlScale, "$name remlScale")
      }

      List<List<BigDecimal>> smoothReference = ReferenceFixtures.numericRows("gam-${name}-smooth.csv")
      List<Map.Entry<String, BigDecimal>> edfs = d.smoothEdf.entrySet().sort { it.key }
      List<Map.Entry<String, BigDecimal>> raw = d.smoothingParameters.entrySet().sort { it.key }
      assertEquals(smoothReference.size(), edfs.size(), "$name smooth count")
      edfs.eachWithIndex { Map.Entry<String, BigDecimal> entry, int i ->
        assertEquals(smoothReference[i][0].doubleValue(), entry.value.doubleValue(), 1e-3, "$name ${entry.key} edf")
        // Per plan 3.4c, never compare smoothing parameters in flat directions: once a
        // smooth is driven to its minimum EDF (1 after centering), lambda is arbitrary.
        if (smoothReference[i][0].doubleValue() > 1.05d) {
          double lambdaRaw = smoothReference[i][1].doubleValue() / smoothReference[i][2].doubleValue()
          assertEquals(lambdaRaw, raw[i].value.doubleValue(), Math.abs(lambdaRaw) * 1e-3, "$name ${entry.key} raw lambda")
        }
      }

      List<BigDecimal> fittedReference = ReferenceFixtures.numericRows("gam-${name}-fitted.csv")*.getAt(0)
      assertEquals(fittedReference.size(), fit.fittedValues.length, "$name fitted length")
      fittedReference.eachWithIndex { BigDecimal value, int row ->
        // Automatic fits get an extra absolute floor at near-zero crossings: the references
        // sit ~1e-9 (absolute score) away from the criterion minimum in flat directions, so
        // each optimizer stops at a slightly different lambda; at identical lambda the fitted
        // parity is 1e-13 (see parametricOverlapAndNoInterceptMatchFixedRawRReferences).
        double tolerance = Math.max(1e-6 + 1e-4 * Math.abs(value.doubleValue()), 2e-4)
        assertEquals(value.doubleValue(), fit.fittedValues[row], tolerance, "$name fitted $row")
      }

      if (ReferenceFixtures.getResource("/r-reference/gam-${name}-predictions.csv") != null) {
        List<List<BigDecimal>> predictionReference = ReferenceFixtures.numericRows("gam-${name}-predictions.csv")
        def batch = Matrix.builder().columns(times: [5, 20, 40]).types(Integer).build()
        List<BigDecimal> predicted = fit.predict(batch)
        predictionReference.eachWithIndex { List<BigDecimal> values, int row ->
          assertEquals(values[1].doubleValue(), predicted[row].doubleValue(), 1e-6 + 1e-4 * Math.abs(values[1].doubleValue()), "$name prediction $row")
        }
      }
    }
  }

  @Test
  void simpleOptimizerBranchesConvergeThroughSelectBehindTheNewtonDefault() {
    // GamMethod always selects Newton; the Brent/Nelder-Mead probe branches still must work.
    def single = GamMethod.createKernel(ModelFrame.of(CASES.P1[0], ReferenceFixtures.numericMatrix('gam-P1.csv')).evaluate())
    GamOptimizer.Result brent = GamOptimizer.select(single, 'REML', false)
    GamOptimizer.Result newtonSingle = GamOptimizer.select(single, 'REML', true)
    assertEquals('Brent', brent.optimizer)
    assertTrue(brent.converged)
    assertEquals(newtonSingle.score, brent.score, Math.abs(newtonSingle.score) * 1e-6)

    def multi = GamMethod.createKernel(ModelFrame.of(CASES.P4[0], ReferenceFixtures.numericMatrix('gam-P4.csv')).evaluate())
    GamOptimizer.Result nelderMead = GamOptimizer.select(multi, 'REML', false)
    GamOptimizer.Result newtonMulti = GamOptimizer.select(multi, 'REML', true)
    assertEquals('Nelder-Mead', nelderMead.optimizer)
    assertTrue(nelderMead.converged)
    assertEquals(newtonMulti.score, nelderMead.score, Math.abs(newtonMulti.score) * 1e-6)
  }

  @Test
  void adjustedRsquaredAndDevianceExplainedMatchMgcvWithAndWithoutIntercept() {
    Matrix data = ReferenceFixtures.numericMatrix('gam-P1.csv')
    // mgcv 1.9.5, R 4.6.2, summary(gam(accel ~ s(times), mcycle, method=...)): r.sq, dev.expl
    Map<String, List<Object>> cases = [
      'intercept REML'  : ['accel ~ s(times)', 'REML', 0.78314841226728604d, 0.79731718451668554d],
      'no-intercept REML': ['accel ~ s(times) - 1', 'REML', 0.78218610099814734d, 0.51240564306351333d],
      'intercept GCV'   : ['accel ~ s(times)', 'GCV.Cp', 0.78329883531614197d, 0.79757043641245529d],
      'no-intercept GCV': ['accel ~ s(times) - 1', 'GCV.Cp', 0.78361170760187071d, 0.62082503073126594d]
    ]
    cases.each { String name, List<Object> spec ->
      def frame = ModelFrame.of(spec[0] as String, data).evaluate()
      GamDiagnostics d = new GamMethod().fit(frame, GamOptions.auto(spec[1] as String)).diagnostics as GamDiagnostics
      assertEquals(spec[2] as double, d.adjustedRSquared.doubleValue(), 1e-4, "$name adjustedRSquared")
      assertEquals(spec[3] as double, d.devianceExplained.doubleValue(), 1e-4, "$name devianceExplained")
    }
  }

}
