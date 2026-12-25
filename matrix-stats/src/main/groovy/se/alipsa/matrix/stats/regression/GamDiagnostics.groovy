package se.alipsa.matrix.stats.regression

/**
 * Immutable Gaussian GAM diagnostics. Total EDF includes parametric terms; per-smooth EDF excludes them.
 * Scale is RSS/(n-total EDF); remlScale is independently profiled Dp/(n-Mp), and null for GCV or undefined fixed-fit REML.
 * Diagnostic maps retain formula/penalty order and are unmodifiable.
 * Smoothing parameters multiply raw penalties. normalizedSp multiplies penalties divided by S.scale.
 */
@SuppressWarnings(['DuplicateNumberLiteral', 'DuplicateStringLiteral'])
final class GamDiagnostics implements FitDiagnostics {
  final String method = 'gam'
  final String criterion
  final BigDecimal edf
  final Map<String, BigDecimal> smoothEdf
  final Map<String, BigDecimal> smoothingParameters
  final Map<String, BigDecimal> normalizedSp
  final BigDecimal scale
  final BigDecimal remlScale
  final BigDecimal score
  final BigDecimal adjustedRSquared
  final BigDecimal devianceExplained
  final int penaltyRank
  final int penaltyNullity
  final int evaluations
  final int iterations
  final String optimizer
  final boolean converged
  final List<String> activeBounds

  /**
   * Captures a successful numerical evaluation and its selection metadata.
   * @param kernel frozen shared criterion state
   * @param evaluation admissible final fit
   * @param lambda raw smoothing multipliers
   * @param criterion REML or GCV.Cp
   * @param selection null for fixed fits, otherwise successful optimizer result
   * @param devianceExplained mgcv-style deviance explained (see GamMethod)
   * @param residualVariance centered variance of the residuals (R {@code var(resid)})
   * @param responseVariance centered variance of the response (R {@code var(y)})
   * @param n number of fitted observations
   */
  @SuppressWarnings('ParameterCount')
  GamDiagnostics(GamKernel kernel, GamKernel.Evaluation evaluation, double[] lambda,
                 String criterion, GamOptimizer.Result selection, double devianceExplained,
                 double residualVariance, double responseVariance, int n) {
    this.criterion = criterion
    edf = BigDecimal.valueOf(evaluation.edf())
    scale = BigDecimal.valueOf(evaluation.scale())
    remlScale = criterion == 'REML' && Double.isFinite(evaluation.remlScale()) ? BigDecimal.valueOf(evaluation.remlScale()) : null
    score = Double.isFinite(evaluation.score()) ? BigDecimal.valueOf(evaluation.score()) : null
    penaltyRank = evaluation.penaltyRank()
    penaltyNullity = evaluation.penaltyNullity()
    List<String> labels = kernel.labels
    double[] factors = kernel.scales
    double[] values = evaluation.smoothEdf()
    Map<String, BigDecimal> edfs = [:]
    Map<String, BigDecimal> raw = [:]
    Map<String, BigDecimal> normalized = [:]
    labels.eachWithIndex { String label, int i ->
      edfs[label] = BigDecimal.valueOf(values[i])
      raw[label] = BigDecimal.valueOf(lambda[i])
      normalized[label] = BigDecimal.valueOf(lambda[i] * factors[i])
    }
    smoothEdf = Collections.unmodifiableMap(edfs)
    smoothingParameters = Collections.unmodifiableMap(raw)
    normalizedSp = Collections.unmodifiableMap(normalized)
    this.devianceExplained = Double.isFinite(devianceExplained) ? BigDecimal.valueOf(devianceExplained) : null
    // mgcv r.sq: 1 - var(residuals)*(n-1)/(var(y)*(n-edf)) with centered variances, so models
    // without an intercept (whose residuals are not mean-zero) are handled correctly.
    adjustedRSquared = Double.isFinite(devianceExplained) && responseVariance > 0 ?
      BigDecimal.valueOf(1 - residualVariance * (n - 1) / (responseVariance * (n - evaluation.edf()))) : null
    evaluations = selection == null ? 1 : selection.evaluations
    iterations = selection == null ? 0 : selection.iterations
    optimizer = selection == null ? 'fixed' : selection.optimizer
    converged = selection == null || selection.converged
    List<String> bounds = []
    if (selection != null) {
      double[] rho = selection.rho
      labels.eachWithIndex { String label, int i ->
        if (rho[i] <= -20 + GamNewtonOptimizer.BOUND_TOLERANCE || rho[i] >= 30 - GamNewtonOptimizer.BOUND_TOLERANCE) {
          bounds.add(label)
        }
      }
    }
    activeBounds = List.copyOf(bounds)
  }

  /** @return REML score, or null for GCV.Cp or undefined fixed-fit REML */
  BigDecimal getReml() { criterion == 'REML' ? score : null }

  /** @return GCV score, or null when the selected criterion is REML */
  BigDecimal getGcv() { criterion == 'GCV.Cp' ? score : null }
}
