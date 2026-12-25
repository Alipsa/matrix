package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.stats.formula.ModelFrameResult
import se.alipsa.matrix.stats.formula.SmoothBasis
import se.alipsa.matrix.stats.formula.Terms

/**
 * Gaussian identity-link GAM with univariate cubic/thin-plate curvature penalties.
 * Fits augmented QR systems, with REML (default) or GCV smoothing selection.
 * Frozen training bases support prediction without refitting. Weights, offsets,
 * multivariate smooths and smooth interactions are unsupported.
 */
class GamMethod implements FitMethod {

  @Override
  FitResult fit(ModelFrameResult frame) {
    fit(frame, new GamOptions())
  }

  /**
   * Fits using automatic or fixed raw-penalty smoothing.
   * @param frame filtered response, design and fitted smooth metadata
   * @param options GAM options; defaults are automatic REML
   * @return immutable fit with Gaussian GAM diagnostics
   */
  @SuppressWarnings('DuplicateNumberLiteral')
  FitResult fit(ModelFrameResult frame, GamOptions options) {
    if (options == null) {
      throw new IllegalArgumentException('gam requires non-null GamOptions')
    }
    if (frame.weights != null || frame.offset != null) {
      throw new UnsupportedOperationException('gam does not yet support weights or offsets')
    }
    GamKernel kernel = createKernel(frame)
    GamOptimizer.Result selection = options.lambda == null ? GamOptimizer.select(kernel, options.method, true) : null
    double[] lambda = options.lambda == null ? kernel.rawMultipliers(selection.rho) :
      ([options.lambda.doubleValue()] * kernel.smoothCount) as double[]
    GamKernel.Evaluation evaluation = kernel.evaluate(lambda, options.method, false)
    if (!evaluation.valid()) {
      throw new IllegalArgumentException(evaluation.failure())
    }
    if (selection != null && !selection.converged) {
      throw new IllegalArgumentException("GAM smoothing selection failed: ${selection.status}")
    }
    double rSquared = FitUtils.computeRSquared(FitUtils.toDoubleArray(frame.response), evaluation.residuals())
    // mgcv dev.expl: (null deviance - deviance)/null deviance. For intercept models and for
    // no-intercept REML fits the null deviance is the centered TSS; for no-intercept GCV.Cp
    // fits mgcv uses the uncentered sum of squares (null model with all coefficients zero).
    double devianceExplained = rSquared
    if (!frame.includeIntercept && options.method == 'GCV.Cp') {
      double[] response = FitUtils.toDoubleArray(frame.response)
      double ssTotal = 0.0d
      double rss = 0.0d
      for (int i = 0; i < response.length; i++) {
        ssTotal += response[i] * response[i]
        double residual = evaluation.residuals()[i]
        rss += residual * residual
      }
      devianceExplained = ssTotal == 0 ? 0 : 1 - rss / ssTotal
    }
    GamDiagnostics diagnostics = new GamDiagnostics(kernel, evaluation, lambda, options.method, selection,
      devianceExplained,
      FitUtils.centeredVariance(evaluation.residuals()),
      FitUtils.centeredVariance(FitUtils.toDoubleArray(frame.response)), frame.response.size())
    new FitResult(evaluation.coefficients(), evaluation.standardErrors(), evaluation.fitted(), evaluation.residuals(),
      rSquared, FitUtils.buildPredictorNames(frame.includeIntercept, frame.predictorNames),
      new LinearPredictor(frame.fittedDesign, evaluation.coefficients(), frame.includeIntercept), diagnostics, 'gam')
  }

  /**
   * Builds the shared fixed-structure criterion state used by both optimizer probes.
   * @param frame fitted formula frame with constrained basis metadata
   * @return frozen numerical kernel
   */
  static GamKernel createKernel(ModelFrameResult frame) {
    List<GamKernel.PenaltyBlock> blocks = []
    frame.terms.terms.each { Terms.TermInfo term ->
      if (term.isSmooth && !term.isDropped) {
        SmoothBasis basis = frame.fittedDesign?.smooths?.get(term.label)
        if (basis == null) {
          throw new IllegalArgumentException('GAM smooth terms require fitted basis metadata from ModelFrame')
        }
        int offset = frame.includeIntercept ? 1 : 0
        int[] columns = term.columns.collect { String name ->
          int index = frame.predictorNames.indexOf(name)
          if (index < 0) {
            throw new IllegalArgumentException("GAM smooth column '${name}' is not part of the fitted design")
          }
          index + offset
        } as int[]
        blocks.add(new GamKernel.PenaltyBlock(term.label, columns, basis.penalty, basis.rank, basis.scale))
      }
    }
    new GamKernel(FitUtils.buildDesignArray(frame.data, frame.response.size(), frame.includeIntercept),
      FitUtils.toDoubleArray(frame.response), blocks)
  }

  @Override
  FitResult fit(ModelFrameResult frame, FitOptions options) {
    if (!(options instanceof GamOptions)) {
      throw new IllegalArgumentException('gam requires GamOptions')
    }
    fit(frame, options as GamOptions)
  }
}
