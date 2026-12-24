package se.alipsa.matrix.stats.timeseries

import groovy.transform.PackageScope

import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.stats.distribution.SpecialFunctions
import se.alipsa.matrix.stats.formula.ModelFrameResult
import se.alipsa.matrix.stats.regression.FitUtils
import se.alipsa.matrix.stats.util.NumericConversion
import se.alipsa.matrix.stats.util.NumericTolerance

import java.util.function.DoubleUnaryOperator

/**
 * Durbin-Watson lag-one residual statistic and design-aware Gaussian inference.
 * Exact inference uses Pan/Farebrother quadrature at n<100 by default; other fits use exact-moment
 * normal approximation. greater tests positive autocorrelation (small DW), less tests negative.
 *
 * Saturated/perfect fits have undefined statistic and inference. Genuine noise below
 * 100*n*machine-epsilon*norm(y) is treated as a perfect fit because double arithmetic cannot resolve it.
 * Designs with one residual degree of freedom retain DW but have no p-value, unlike lmtest's
 * rounding-dependent result. Residuals-only testing needs at least three observations and cannot
 * recognize rounding-noise perfect fits without y; only exactly zero residuals are flagged there.
 */
@SuppressWarnings(['DuplicateNumberLiteral', 'DuplicateStringLiteral'])
final class DurbinWatson {

  private static final Logger log = Logger.getLogger(DurbinWatson)

  private DurbinWatson() {}

  /**
   * Computes only DW from finite residuals, without inferential p-values.
   * @param residuals at least three finite, non-null residuals
   * @return immutable statistic-only result, or a not-computed result for exactly all-zero residuals
   */
  static DurbinWatsonResult test(List<? extends Number> residuals) {
    double[] values = NumericConversion.toDoubleArray(residuals, 'residuals')
    if (values.length < 3) {
      throw new IllegalArgumentException('Durbin-Watson residuals-only testing requires at least 3 observations')
    }
    if (NumericTolerance.maxMagnitude(values) == 0.0d) {
      return notComputed(values.length, null, 'perfect fit')
    }
    result(statistic(values), values.length, null, null, 'statistic only')
  }

  /**
   * Fits OLS and tests its residuals using the supplied design.
   * @param response finite response observations
   * @param design rectangular predictor rows omitting the intercept; empty rows permit intercept-only fits
   * @param options inference options, default greater/automatic exact/intercept included
   * @return immutable design-aware result; two-observation designs follow the degeneracy rules above
   */
  static DurbinWatsonResult test(List<? extends Number> response,
                                List<? extends List<? extends Number>> design,
                                DurbinWatsonOptions options = new DurbinWatsonOptions()) {
    testWithExactProbability(response, design, options, null)
  }

  /**
   * Tests an ordinary formula frame using its authoritative intercept setting.
   * @param frame expanded OLS frame; smooth terms, weights and offsets are unsupported
   * @param options inference options; non-null includeIntercept must match the frame
   * @return immutable design-aware result
   */
  static DurbinWatsonResult testModel(ModelFrameResult frame,
                                     DurbinWatsonOptions options = new DurbinWatsonOptions()) {
    requireOptions(options)
    FitUtils.rejectSmooths(frame, 'DurbinWatson.testModel')
    if (frame.weights != null || frame.offset != null) {
      throw new UnsupportedOperationException('DurbinWatson.testModel does not support weights or offsets')
    }
    if (options.includeIntercept != null && options.includeIntercept != frame.includeIntercept) {
      throw new IllegalArgumentException('includeIntercept conflicts with the model frame')
    }
    analyse(FitUtils.toDoubleArray(frame.response),
      FitUtils.buildDesignArray(frame.data, frame.response.size(), frame.includeIntercept),
      frame.includeIntercept, options, null)
  }

  @PackageScope
  static DurbinWatsonResult testWithExactProbability(List<? extends Number> response,
      List<? extends List<? extends Number>> design, DurbinWatsonOptions options, DoubleUnaryOperator exactProbability) {
    requireOptions(options)
    double[] y = NumericConversion.toDoubleArray(response, 'response')
    boolean intercept = options.includeIntercept == null || options.includeIntercept
    analyse(y, designArray(design, y.length, intercept), intercept, options, exactProbability)
  }

  private static double[][] designArray(List<? extends List<? extends Number>> rows, int n, boolean intercept) {
    if (rows == null || rows.size() != n || rows[0] == null) {
      throw new IllegalArgumentException('Design rows must be non-null and match the response length')
    }
    int columns = rows[0].size()
    int p = columns + (intercept ? 1 : 0)
    if (p == 0) {
      throw new IllegalArgumentException('DW requires at least one design column after intercept handling')
    }
    double[][] design = new double[n][p]
    rows.eachWithIndex { List<? extends Number> row, int i ->
      if (row == null || row.size() != columns) {
        throw new IllegalArgumentException('Design rows must have equal length')
      }
      if (intercept) {
        design[i][0] = 1.0d
      }
      row.eachWithIndex { Number value, int j ->
        design[i][j + (intercept ? 1 : 0)] = NumericConversion.toFiniteDouble(value, "design row ${i} column ${j}")
      }
    }
    design
  }

  private static DurbinWatsonResult analyse(double[] y, double[][] design, boolean intercept,
      DurbinWatsonOptions options, DoubleUnaryOperator exactProbability) {
    DurbinWatsonKernel projection = new DurbinWatsonKernel(y, design)
    int n = y.length
    int df = projection.residualDegreesOfFreedom
    if (df == 0) {
      return notComputed(n, options.alternative, 'saturated design')
    }
    double[] residuals = projection.residuals
    if (perfectFit(y, residuals, intercept)) {
      return notComputed(n, options.alternative, 'perfect fit')
    }
    double dw = statistic(residuals)
    if (df == 1) {
      log.warn('Durbin-Watson inference not computed: n − k = 1')
      return result(dw, n, null, options.alternative, 'not computed (n − k = 1)')
    }
    if (options.exact == null ? n < 100 : options.exact) {
      double lower = exactProbability == null ? PanDistribution.cumulative(dw, projection.eigenvalues()) :
        exactProbability.applyAsDouble(dw)
      if (Double.isFinite(lower) && lower >= 0.0d && lower <= 1.0d) {
        return result(dw, n, alternativeProbability(lower, 1.0d - lower, options.alternative), options.alternative, 'exact (Pan)')
      }
      log.warn('exact p value cannot be computed (not in [0,1]), approximate p value will be used')
    }
    double p = approximateProbability(dw, projection, n, design[0].length, options.alternative)
    result(dw, n, p, options.alternative, 'normal approximation')
  }

  private static double approximateProbability(double dw, DurbinWatsonKernel projection, int n, int k, String alternative) {
    if (n < Math.max(5, k)) {
      log.warn('not enough observations for computing an approximate p value, set to 1')
      return 1.0d
    }
    double[] moments = projection.normalMoments()
    double z = (dw - moments[0]) / Math.sqrt(moments[1])
    double tail = 0.5d * SpecialFunctions.regularizedIncompleteGammaQ(0.5d, z * z / 2.0d)
    alternativeProbability(z < 0.0d ? tail : 1.0d - tail, z < 0.0d ? 1.0d - tail : tail, alternative)
  }

  private static double alternativeProbability(double lower, double upper, String alternative) {
    switch (alternative) {
      case 'greater' -> lower
      case 'less' -> upper
      default -> 2.0d * Math.min(lower, upper)
    }
  }

  private static boolean perfectFit(double[] y, double[] residuals, boolean intercept) {
    if (intercept && y.every { double value -> value == y[0] }) {
      return true
    }
    double magnitude = Math.max(NumericTolerance.maxMagnitude(y), NumericTolerance.maxMagnitude(residuals))
    if (magnitude == 0.0d) {
      return true
    }
    double yNorm = 0.0d
    double residualNorm = 0.0d
    for (int i = 0; i < y.length; i++) {
      yNorm = Math.hypot(yNorm, y[i] / magnitude)
      residualNorm = Math.hypot(residualNorm, residuals[i] / magnitude)
    }
    NumericTolerance.isNegligible(residualNorm, yNorm, 100.0d * y.length * Math.ulp(1.0d))
  }

  private static double statistic(double[] residuals) {
    double magnitude = NumericTolerance.maxMagnitude(residuals)
    double numerator = 0.0d
    double denominator = 0.0d
    double previous = 0.0d
    residuals.eachWithIndex { double value, int i ->
      double normalized = value / magnitude
      denominator += normalized * normalized
      if (i > 0) {
        double difference = normalized - previous
        numerator += difference * difference
      }
      previous = normalized
    }
    numerator / denominator
  }

  private static void requireOptions(DurbinWatsonOptions options) {
    if (options == null) {
      throw new IllegalArgumentException('DurbinWatsonOptions cannot be null')
    }
  }

  private static DurbinWatsonResult notComputed(int n, String alternative, String reason) {
    log.warn("Durbin-Watson statistic and inference not computed: ${reason}")
    new DurbinWatsonResult(null, null, n, null, alternative, "not computed (${reason})")
  }

  private static DurbinWatsonResult result(double statistic, int n, Double p, String alternative, String method) {
    new DurbinWatsonResult(BigDecimal.valueOf(statistic), BigDecimal.valueOf(1.0d - statistic / 2.0d), n,
      p == null ? null : BigDecimal.valueOf(p), alternative, method)
  }

  /** Immutable DW result, including explicit null quantities whenever inference or DW is undefined. */
  static final class DurbinWatsonResult {
    final BigDecimal statistic
    final BigDecimal autocorrelation
    final int sampleSize
    final BigDecimal pValue
    final String alternative
    final String method

    /**
     * Creates a result with explicit availability of all quantities.
     * @param statistic DW, null when undefined
     * @param autocorrelation descriptive 1-DW/2 approximation, null when DW is undefined
     * @param sampleSize observations
     * @param pValue inferential p-value, null when unavailable
     * @param alternative inference direction, null for residuals-only results
     * @param method actual inference method or not-computed reason
     */
    DurbinWatsonResult(BigDecimal statistic, BigDecimal autocorrelation, int sampleSize,
                      BigDecimal pValue, String alternative, String method) {
      this.statistic = statistic
      this.autocorrelation = autocorrelation
      this.sampleSize = sampleSize
      this.pValue = pValue
      this.alternative = alternative
      this.method = method
    }

    /** @return descriptive autocorrelation pattern, never a significance claim */
    String interpret() {
      if (statistic == null) {
        return 'Statistic not computed'
      }
      if (statistic < 1.5) {
        return 'Strong positive autocorrelation (DW < 1.5)'
      }
      if (statistic < 1.8) {
        return 'Moderate positive autocorrelation (1.5 ≤ DW < 1.8)'
      }
      if (statistic < 2.2) {
        return 'No pronounced autocorrelation (1.8 ≤ DW ≤ 2.2)'
      }
      if (statistic < 2.5) {
        return 'Moderate negative autocorrelation (2.2 < DW ≤ 2.5)'
      }
      'Strong negative autocorrelation (DW > 2.5)'
    }

    /** @return inference description or an explicit unavailable-inference message */
    String evaluate() {
      pValue == null ? 'Inference not computed' : "DW=${format(statistic)}, p=${format(pValue)} (${alternative}); ${interpret()}"
    }

    @Override
    String toString() {
      "Durbin-Watson Test\n  Sample size: ${sampleSize}\n  Test statistic (DW): ${format(statistic)}\n" +
        "  Autocorrelation: ${format(autocorrelation)}\n  p-value: ${format(pValue)}\n  Method: ${method}\n  ${interpret()}"
    }

    private static String format(BigDecimal value) {
      value == null ? 'not computed' : String.format(Locale.ROOT, '%.4f', value)
    }
  }
}
