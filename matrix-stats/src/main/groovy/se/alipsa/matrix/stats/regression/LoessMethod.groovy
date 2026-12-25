package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.stats.formula.ModelFrameResult
import se.alipsa.matrix.stats.util.NumericConversion

/**
 * Univariate loess with weighted local polynomial fits and frozen prediction state.
 * Options default to span=0.75, degree=2, surface=interpolate and cell=0.2.
 * Interpolation uses a breadth-first median kd-tree and cubic Hermite blending; direct mode fits
 * every evaluation point and permits extrapolation. Interpolated predictions are null outside the
 * inclusive fitted x range after subset/NA removal, including retained zero-weight rows.
 *
 * Weights are supported; offsets, formula smooth terms and multiple predictors are rejected.
 * There are no global coefficients or inferential standard errors (both arrays are empty).
 * Small cells can exhaust the fixed R-compatible tree budget; a warning records that limitation.
 * A neighborhood of zero width or without positive effective weights is rejected descriptively.
 */
class LoessMethod implements FitMethod {

  private static final String METHOD = 'loess'
  private static final Logger log = Logger.getLogger(LoessMethod)

  @Override
  FitResult fit(ModelFrameResult frame) {
    fit(frame, new LoessOptions())
  }

  /**
   * Fits a weighted direct or interpolated local-regression surface.
   * @param frame frame with exactly one numeric expanded predictor
   * @param options loess options; all four defaults are described above
   * @return immutable result with fitted values, residuals and prediction; no global coefficients
   */
  FitResult fit(ModelFrameResult frame, LoessOptions options) {
    FitUtils.rejectSmooths(frame, METHOD)
    if (options == null) {
      throw new IllegalArgumentException('LoessOptions cannot be null')
    }
    if (frame.offset != null) {
      throw new UnsupportedOperationException('loess does not support offsets')
    }
    if (frame.data.columnCount() != 1) {
      throw new IllegalArgumentException('loess supports only univariate smoothing (1 predictor)')
    }
    double[] y = FitUtils.toDoubleArray(frame.response)
    double[] x = NumericConversion.toDoubleArray(frame.data, frame.predictorNames[0])
    double[] weights = frame.weights == null ? ([1.0d] * y.length) as double[] : FitUtils.toDoubleArray(frame.weights)
    LoessSurface surface = new LoessSurface(x, y, weights, options.span, options.degree,
      options.surface == 'interpolate', options.cell.doubleValue())
    if (surface.vertexCapReached) {
      log.warn('Loess interpolation tree limited by its R-compatible cell/vertex budget')
    }
    double[] fitted = x.collect { double value -> surface.predict(value) } as double[]
    double[] residuals = FitUtils.computeResiduals(y, fitted)
    new FitResult([] as double[], [] as double[], fitted, residuals, FitUtils.computeRSquared(y, residuals), [],
      new LoessPredictor(frame.fittedDesign, surface), null, METHOD)
  }

  @Override
  FitResult fit(ModelFrameResult frame, FitOptions options) {
    if (!(options instanceof LoessOptions)) {
      throw new IllegalArgumentException('loess requires LoessOptions')
    }
    fit(frame, options as LoessOptions)
  }
}
