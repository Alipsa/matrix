package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.stats.formula.ModelFrameResult

/**
 * Formula adapter for the specialized BR quantile solver. Coefficients and names follow lm design order.
 * Standard errors are unavailable (empty array); R-squared is undefined (primitive NaN).
 * Weights, offsets, aliased designs and smooth terms are rejected explicitly.
 */
final class QuantileMethod implements FitMethod {

  private static final String METHOD = 'rq'

  @Override
  FitResult fit(ModelFrameResult frame) {
    fit(frame, new QuantileOptions())
  }

  /**
   * Fits a quantile model with explicit options.
   * @param frame expanded formula frame, including subset/NA alignment and intercept selection
   * @param options quantile options; tau defaults to 0.5
   * @return immutable fitted result with prediction state and unavailable inference documented above
   */
  FitResult fit(ModelFrameResult frame, QuantileOptions options) {
    FitUtils.rejectSmooths(frame, METHOD)
    if (frame.weights != null || frame.offset != null) {
      throw new UnsupportedOperationException('rq does not support weights or offsets')
    }
    double[] y = FitUtils.toDoubleArray(frame.response)
    double[][] design = FitUtils.buildDesignArray(frame.data, y.length, frame.includeIntercept)
    double[] beta = BarrodaleRoberts.fit(y, design, options.tau.doubleValue())
    double[] fitted = FitUtils.computeFitted(design, beta)
    double[] residuals = FitUtils.computeResiduals(y, fitted)
    new FitResult(beta, [] as double[], fitted, residuals, Double.NaN,
      FitUtils.buildPredictorNames(frame.includeIntercept, frame.predictorNames),
      new LinearPredictor(frame.fittedDesign, beta, frame.includeIntercept), null, METHOD)
  }

  @Override
  FitResult fit(ModelFrameResult frame, FitOptions options) {
    if (!(options instanceof QuantileOptions)) {
      throw new IllegalArgumentException('rq requires QuantileOptions')
    }
    fit(frame, options as QuantileOptions)
  }
}
