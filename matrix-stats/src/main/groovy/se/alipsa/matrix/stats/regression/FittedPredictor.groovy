package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.core.Matrix

/** Typed immutable fitted prediction strategy, owned by a FitResult. */
interface FittedPredictor {

  /**
   * Predicts responses from frozen training state.
   * @param newData new predictor rows
   * @return one prediction per row, with null only for documented out-of-domain predictions
   */
  List<BigDecimal> predict(Matrix newData)
}
