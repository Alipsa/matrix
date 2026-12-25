package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.util.NumericConversion

/**
 * Immutable result of a model fit, containing coefficients, diagnostics, and fitted values.
 *
 * <p>Local methods (e.g. loess) have no global coefficients and return empty arrays
 * for {@code coefficients} and {@code standardErrors}. Consumers should check
 * {@code coefficients.length} before accessing coefficient values.
 * Aliased linear-model coefficients and standard errors are NaN in primitive arrays
 * and null in their list accessors; {@link #getAliased()} identifies these columns.
 */
final class FitResult {

  private final double[] coefficients
  private final double[] standardErrors
  private final double[] fittedValues
  private final double[] residuals
  final double rSquared
  final List<String> predictorNames
  private final FittedPredictor predictor
  final FitDiagnostics diagnostics
  final String method

  /**
   * Creates a fit result.
   *
   * @param coefficients the fitted coefficient vector (intercept first if included)
   * @param standardErrors standard errors for each coefficient
   * @param fittedValues predicted values for each observation
   * @param residuals observed minus fitted for each observation
   * @param rSquared coefficient of determination
   * @param predictorNames names corresponding to each coefficient
   * @param predictor fitted prediction strategy, default null for legacy results
   * @param diagnostics immutable method-specific diagnostics, default null
   * @param method fit method identifier, default null for legacy results
   */
  @SuppressWarnings('ParameterCount')
  FitResult(
    double[] coefficients,
    double[] standardErrors,
    double[] fittedValues,
    double[] residuals,
    double rSquared,
    List<String> predictorNames,
    FittedPredictor predictor = null,
    FitDiagnostics diagnostics = null,
    String method = null
  ) {
    this.coefficients = coefficients.clone()
    this.standardErrors = standardErrors.clone()
    this.fittedValues = fittedValues.clone()
    this.residuals = residuals.clone()
    this.rSquared = rSquared
    this.predictorNames = List.copyOf(predictorNames)
    this.predictor = predictor
    this.diagnostics = diagnostics
    this.method = method
  }

  /**
   * Predicts new rows from frozen training state without fitting again.
   * @param newData predictor rows; the response column is not required
   * @return immutable predictions, with nullable entries only for documented loess domain limits
   * @throws IllegalStateException when fitted prediction state is unavailable or coefficients are aliased
   */
  List<BigDecimal> predict(Matrix newData) {
    if (predictor == null) {
      throw new IllegalStateException('Prediction requires fitted state; legacy manually constructed results cannot predict')
    }
    Collections.unmodifiableList(new ArrayList<BigDecimal>(predictor.predict(newData)))
  }

  /** @return a defensive snapshot of coefficients; cache once before traversing */
  double[] getCoefficients() {
    coefficients.clone()
  }

  /** @return a defensive snapshot of standardErrors; cache once before traversing */
  double[] getStandardErrors() {
    standardErrors.clone()
  }

  /** @return a defensive snapshot of fittedValues; cache once before traversing */
  double[] getFittedValues() {
    fittedValues.clone()
  }

  /** @return a defensive snapshot of residuals; cache once before traversing */
  double[] getResiduals() {
    residuals.clone()
  }

  /**
   * Returns the fitted coefficients as immutable {@code BigDecimal} values.
   *
   * @return coefficient values (null for aliases), or an empty immutable list for local methods
   */
  List<BigDecimal> getCoefficientList() {
    Collections.unmodifiableList(coefficients.collect { double value -> Double.isNaN(value) ? null : BigDecimal.valueOf(value) })
  }

  /**
   * Returns the coefficient standard errors as immutable {@code BigDecimal} values.
   *
   * @return standard errors (null for aliases), or an empty immutable list when unavailable
   */
  List<BigDecimal> getStandardErrorList() {
    Collections.unmodifiableList(standardErrors.collect { double value -> Double.isNaN(value) ? null : BigDecimal.valueOf(value) })
  }

  /** Returns true for each aliased coefficient, in predictor order. */
  List<Boolean> getAliased() {
    Collections.unmodifiableList(coefficients.collect { double value -> Double.isNaN(value) })
  }

  /**
   * Returns the fitted values as immutable {@code BigDecimal} values.
   *
   * @return the fitted values
   */
  List<BigDecimal> getFittedList() {
    NumericConversion.toBigDecimalList(fittedValues, 'fittedValues')
  }

  /**
   * Returns the residuals as immutable {@code BigDecimal} values.
   *
   * @return the residual values
   */
  List<BigDecimal> getResidualList() {
    NumericConversion.toBigDecimalList(residuals, 'residuals')
  }

  /**
   * Returns the coefficient of determination as a {@code BigDecimal}.
   *
   * @return the R-squared value
   */
  BigDecimal getRSquaredValue() {
    if (method == 'rq') {
      throw new IllegalStateException('R-squared is undefined for quantile regression')
    }
    NumericConversion.toBigDecimal(rSquared, 'rSquared')
  }
}
