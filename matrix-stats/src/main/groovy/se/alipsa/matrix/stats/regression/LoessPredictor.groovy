package se.alipsa.matrix.stats.regression

import groovy.transform.PackageScope

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.FittedDesign
import se.alipsa.matrix.stats.util.NumericConversion

/** Frozen direct/interpolated predictor including the training-range NA contract. */
@PackageScope
final class LoessPredictor implements FittedPredictor {

  private final FittedDesign design
  private final LoessSurface surface

  LoessPredictor(FittedDesign design, LoessSurface surface) {
    this.design = design
    this.surface = surface
  }

  @Override
  List<BigDecimal> predict(Matrix newData) {
    if (design == null) {
      throw new IllegalStateException('Prediction requires training formula and fitted design state')
    }
    Matrix encoded = design.transform(newData)
    (0..<newData.rowCount()).collect { int row ->
      Double value = surface.predict(NumericConversion.toFiniteDouble(encoded[row, 0] as Number, 'predictor'))
      value == null ? null : BigDecimal.valueOf(value)
    }
  }
}
