package se.alipsa.matrix.stats.regression

import groovy.transform.PackageScope

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.FittedDesign

/** Frozen global-coefficient predictor shared by lm, rq and GAM. */
@PackageScope
final class LinearPredictor implements FittedPredictor {

  private final FittedDesign design
  private final double[] coefficients
  private final boolean includeIntercept

  LinearPredictor(FittedDesign design, double[] coefficients, boolean includeIntercept) {
    this.design = design
    this.coefficients = coefficients.clone()
    this.includeIntercept = includeIntercept
  }

  @Override
  List<BigDecimal> predict(Matrix newData) {
    if (coefficients.any { double value -> Double.isNaN(value) }) {
      throw new IllegalStateException('Aliased coefficients prevent prediction for a rank-deficient fit')
    }
    if (design == null) {
      throw new IllegalStateException('Prediction requires training formula and fitted design state')
    }
    Matrix encoded = design.transform(newData)
    double[][] predictors = FitUtils.buildDesignArray(encoded, newData.rowCount(), includeIntercept)
    FitUtils.computeFitted(predictors, coefficients).collect { double value -> BigDecimal.valueOf(value) }
  }
}
