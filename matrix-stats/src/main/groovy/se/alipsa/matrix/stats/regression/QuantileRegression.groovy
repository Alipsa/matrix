package se.alipsa.matrix.stats.regression

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.util.NumericConversion

import java.math.RoundingMode

/**
 * Quantile Regression extends linear regression by modeling conditional quantiles rather than
 * the conditional mean. While ordinary least squares (OLS) regression finds the line through
 * the average of Y given X, quantile regression finds the line through any specified quantile
 * (e.g., median, 25th percentile, 90th percentile), providing a more complete picture of the
 * relationship between variables.
 *
 * <p><b>What is Quantile Regression?</b></p>
 * Quantile regression estimates the relationship between a predictor and a specific quantile of
 * the response distribution. For example, median regression (τ=0.5) finds the line that splits
 * the data so that 50% of observations fall below and 50% above. Unlike OLS which minimizes
 * squared errors symmetrically, quantile regression minimizes an asymmetric loss function that
 * gives different weights to positive and negative residuals based on the target quantile.
 *
 * <p><b>When to use Quantile Regression:</b></p>
 * <ul>
 *   <li>When the response distribution is skewed or has heavy tails (non-normal errors)</li>
 *   <li>When you want robust regression that is less sensitive to outliers (use median regression τ=0.5)</li>
 *   <li>When the relationship varies across the distribution (e.g., effect differs for low vs. high values)</li>
 *   <li>For modeling extreme values (use τ=0.10 or τ=0.90 for tails)</li>
 *   <li>When heteroscedasticity is present (variance changes with X)</li>
 *   <li>For growth charts and reference curves (pediatric height/weight percentiles)</li>
 *   <li>In economics to study income inequality across distribution quantiles</li>
 *   <li>In environmental science to model extreme events (floods, temperatures)</li>
 *   <li>When conditional mean is not the quantity of interest</li>
 * </ul>
 *
 * <p><b>Advantages:</b></p>
 * <ul>
 *   <li>Robust to outliers in Y (especially median regression τ=0.5)</li>
 *   <li>No assumptions about error distribution (non-parametric regarding errors)</li>
 *   <li>Provides complete picture of relationship across entire distribution</li>
 *   <li>Naturally handles heteroscedasticity without transformations</li>
 *   <li>Can model asymmetric relationships (upper vs. lower tail behavior)</li>
 *   <li>Coefficients have direct interpretation at specific quantiles</li>
 *   <li>More informative than mean regression when distribution is skewed</li>
 *   <li>Enables modeling of conditional variability and dispersion</li>
 * </ul>
 *
 * <p><b>Disadvantages:</b></p>
 * <ul>
 *   <li>Computationally more intensive than OLS (requires linear programming solver)</li>
 *   <li>Less efficient than OLS when errors are actually normal</li>
 *   <li>Standard errors and confidence intervals require special methods (bootstrap recommended)</li>
 *   <li>Not unique solution when data points lie exactly on quantile line</li>
 *   <li>May produce crossing quantile lines when multiple quantiles are fitted separately</li>
 *   <li>Interpretation is more nuanced than mean regression</li>
 *   <li>Requires more data to estimate extreme quantiles reliably</li>
 * </ul>
 *
 * <p><b>Example usage:</b></p>
 * <pre>
 * // Median regression (robust to outliers)
 * def x = [1, 2, 3, 4, 5, 6, 7, 8]
 * def y = [2.1, 3.9, 6.2, 7.8, 10.1, 11.9, 14.2, 50.0]  // Last value is outlier
 * def medianReg = new QuantileRegression(x, y, 0.5)  // τ=0.5 for median
 * println medianReg  // Y = 2.05X - 0.15 (τ=0.50)
 *
 * // Compare with different quantiles
 * def q10 = new QuantileRegression(x, y, 0.10)  // 10th percentile (lower tail)
 * def q90 = new QuantileRegression(x, y, 0.90)  // 90th percentile (upper tail)
 *
 * // Predict median value at x=5
 * println medianReg.predict(5)  // Predicted median
 *
 * // Model growth chart percentiles
 * def ages = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10]
 * def heights = [75, 85, 95, 100, 108, 115, 120, 128, 132, 138]
 *
 * // Fit 5th, 50th, and 95th percentile curves
 * def p5 = new QuantileRegression(ages, heights, 0.05)
 * def p50 = new QuantileRegression(ages, heights, 0.50)
 * def p95 = new QuantileRegression(ages, heights, 0.95)
 *
 * println "At age 6:"
 * println "  5th percentile: ${p5.predict(6, 1)} cm"
 * println "  Median: ${p50.predict(6, 1)} cm"
 * println "  95th percentile: ${p95.predict(6, 1)} cm"
 *
 * // Use with Matrix
 * def data = Matrix.builder()
 *   .data(experience: [1, 2, 3, 4, 5], salary: [35, 42, 48, 55, 70])
 *   .build()
 * def qr = new QuantileRegression(data, 'experience', 'salary', 0.75)
 * println "75th percentile salary prediction: ${qr.predict(3)}"
 * </pre>
 *
 * <p><b>Mathematical formulation:</b></p>
 * Quantile regression finds coefficients β0 and β1 that minimize the asymmetric loss function:
 * <pre>
 * minimize: Σ ρτ(yi - β0 - β1*xi)
 *
 * where ρτ(u) = u * (τ - I(u < 0))
 *             = {  τ * u      if u ≥ 0  (positive residuals)
 *               { (τ-1) * u   if u < 0  (negative residuals)
 * </pre>
 * where:
 * <ul>
 *   <li>τ (tau) is the target quantile, τ ∈ (0, 1)</li>
 *   <li>I(u < 0) is an indicator function: 1 if u < 0, otherwise 0</li>
 *   <li>For median regression (τ=0.5), this reduces to minimizing absolute deviations (LAD)</li>
 *   <li>For τ > 0.5, under-predictions are penalized more (pushes line upward)</li>
 *   <li>For τ < 0.5, over-predictions are penalized more (pushes line downward)</li>
 * </ul>
 *
 * <p>The linear program is solved by an O(n*p)-storage Barrodale–Roberts two-stage algorithm:</p>
 * <pre>
 * minimize: τ * Σ(ui+) + (1-τ) * Σ(ui-)
 * subject to: yi = β0 + β1*xi + ui+ - ui-
 *             ui+, ui- ≥ 0
 * </pre>
 * where ui+ and ui- represent positive and negative residuals respectively.
 *
 * <p><b>Interpreting coefficients:</b></p>
 * <ul>
 *   <li><b>β1</b>: Change in the τ-th quantile of Y per unit increase in X</li>
 *   <li><b>β0</b>: The τ-th quantile of Y when X=0 (if X=0 is in range)</li>
 *   <li>Example: If β1=2.0 at τ=0.75, then a 1-unit increase in X raises the 75th percentile of Y by 2.0</li>
 * </ul>
 *
 * <p><b>Common quantile values:</b></p>
 * <ul>
 *   <li><b>τ = 0.10, 0.25</b>: Lower tail, useful for modeling worst-case or low-end scenarios</li>
 *   <li><b>τ = 0.50</b>: Median regression, robust alternative to OLS mean regression</li>
 *   <li><b>τ = 0.75, 0.90</b>: Upper tail, useful for modeling best-case or high-end scenarios</li>
 *   <li><b>Multiple quantiles</b>: Fit several to understand how the relationship varies across distribution</li>
 * </ul>
 *
 * <p><b>Comparing OLS vs. Quantile Regression:</b></p>
 * <ul>
 *   <li><b>OLS</b>: E[Y|X] - estimates conditional mean, optimal when errors are normal</li>
 *   <li><b>Quantile (τ)</b>: Qτ[Y|X] - estimates conditional quantile, robust to outliers and skewness</li>
 *   <li><b>When equal</b>: If Y|X is symmetric and errors are normal, median regression ≈ OLS</li>
 *   <li><b>When different</b>: Skewed distributions show different slopes across quantiles</li>
 * </ul>
 *
 * <p><b>References:</b></p>
 * <ul>
 *   <li>Koenker, R., & Bassett Jr, G. (1978). "Regression Quantiles". Econometrica, 46(1), 33-50.</li>
 *   <li>Koenker, R. (2005). "Quantile Regression". Cambridge University Press.</li>
 *   <li>Hao, L., & Naiman, D. Q. (2007). "Quantile Regression". SAGE Publications.</li>
 *   <li>Cade, B. S., & Noon, B. R. (2003). "A gentle introduction to quantile regression for ecologists". Frontiers in Ecology and the Environment, 1(8), 412-420.</li>
 * </ul>
 *
 * <p><b>Multiple predictors:</b> use the row-oriented {@code fit(predictors, y, tau)} factory
 * and {@code predictRow}/{@code predictRows}. The existing constructors and scalar/batch prediction
 * APIs remain single-predictor conveniences. Fitted values and names are immutable; setters were removed.
 * The quantile parameter τ must be in the open interval (0, 1).</p>
 */
@SuppressWarnings('DuplicateNumberLiteral')
class QuantileRegression {

  private static final String DEFAULT_RESPONSE_NAME = 'Y'
  private static final String DEFAULT_TERM_SEPARATOR = ' '

  private final double[] coefficients
  final BigDecimal tau
  final boolean includeIntercept
  final List<String> predictorNames
  private final String responseName

  /**
   * Fits a single predictor selected from Matrix columns.
   * @param table training data
   * @param x predictor column name
   * @param y response column name
   * @param tau required quantile in (0,1)
   */
  QuantileRegression(Matrix table, String x, String y, Number tau) {
    this(scalarRows(table[x] as List<? extends Number>), table[y] as List<? extends Number>, tau, true, [x], y)
  }

  /**
   * Fits a single predictor with the legacy X/Y display labels and an intercept.
   * @param xValues finite predictor observations
   * @param yValues finite aligned response observations
   * @param tau required quantile in (0,1)
   */
  QuantileRegression(List<? extends Number> xValues, List<? extends Number> yValues, Number tau) {
    this(scalarRows(xValues), yValues, tau, true, ['X'], DEFAULT_RESPONSE_NAME)
  }

  private QuantileRegression(List<? extends List<? extends Number>> predictors, List<? extends Number> response,
                             Number tau, boolean includeIntercept, List<String> names, String responseName) {
    BigDecimal quantile = NumericConversion.toBigDecimal(tau, 'tau')
    if (quantile <= 0 || quantile >= 1) {
      throw new IllegalArgumentException('Quantile tau must be in the open interval (0, 1)')
    }
    double[][] rows = NumericConversion.toDoubleMatrix(predictors, 'predictors')
    double[] y = NumericConversion.toDoubleArray(response, 'response')
    if (rows.length != y.length) {
      throw new IllegalArgumentException('Must have equal number of X and Y data points')
    }
    if (y.length < 2) {
      throw new IllegalArgumentException('Need at least 2 data points')
    }
    int columns = rows[0].length
    double[][] design = new double[rows.length][columns + (includeIntercept ? 1 : 0)]
    for (int i = 0; i < rows.length; i++) {
      int offset = includeIntercept ? 1 : 0
      if (includeIntercept) {
        design[i][0] = 1.0d
      }
      System.arraycopy(rows[i], 0, design[i], offset, columns)
    }
    this.coefficients = BarrodaleRoberts.fit(y, design, quantile.doubleValue())
    this.tau = quantile
    this.includeIntercept = includeIntercept
    this.predictorNames = List.copyOf(names)
    this.responseName = responseName
  }

  /**
   * Fits row-oriented numeric predictors using the specialized BR simplex.
   * Solutions can be non-unique; no inferential standard errors or R-squared are supplied.
   * @param predictors finite rectangular rows, with at least one predictor; intercept omitted
   * @param y aligned response vector
   * @param tau required quantile in (0,1)
   * @param includeIntercept whether to add a constant, default true
   * @return immutable fitted model; predictor names default to x1..xp and response name to Y
   */
  static QuantileRegression fit(List<? extends List<? extends Number>> predictors,
                                List<? extends Number> y, Number tau, boolean includeIntercept = true) {
    if (predictors == null || predictors.isEmpty() || predictors[0] == null) {
      throw new IllegalArgumentException('predictors must contain rectangular numeric rows')
    }
    List<String> names = (0..<predictors[0].size()).collect { int column -> "x${column + 1}".toString() }
    new QuantileRegression(predictors, y, tau, includeIntercept, names, DEFAULT_RESPONSE_NAME)
  }

  /** @return defensive primitive coefficients in intercept-then-predictor order */
  double[] getCoefficients() {
    coefficients.clone()
  }

  /** @return immutable decimal coefficients in intercept-then-predictor order */
  List<BigDecimal> getCoefficientList() {
    List.copyOf(coefficients.collect { double value -> BigDecimal.valueOf(value) })
  }

  /** @return read-only predictor display label, derived from the ordered names */
  String getX() {
    predictorNames.join(', ')
  }

  /** @return read-only response display label */
  String getY() {
    responseName
  }

  /** @return single-predictor slope; unavailable for multi-predictor fits */
  BigDecimal getSlope() {
    requireSinglePredictor()
    BigDecimal.valueOf(coefficients[includeIntercept ? 1 : 0])
  }

  /**
   * Returns the single-predictor slope with optional rounding.
   * @param precision decimal places, negative to retain the unrounded value
   * @return slope
   */
  BigDecimal getSlope(int precision) {
    BigDecimal value = getSlope()
    precision < 0 ? value : value.setScale(precision, RoundingMode.HALF_EVEN)
  }

  /** @return fitted constant; unavailable when includeIntercept=false */
  BigDecimal getIntercept() {
    if (!includeIntercept) {
      throw new IllegalStateException('This fit has no intercept')
    }
    BigDecimal.valueOf(coefficients[0])
  }

  /**
   * Returns the fitted constant with optional rounding.
   * @param precision decimal places, negative to retain the unrounded value
   * @return constant
   */
  BigDecimal getIntercept(int precision) {
    BigDecimal value = getIntercept()
    precision < 0 ? value : value.setScale(precision, RoundingMode.HALF_EVEN)
  }

  /**
   * Predicts one general predictor row.
   * @param predictors finite predictor values in fitting order, without an intercept
   * @return predicted response
   */
  BigDecimal predictRow(List<? extends Number> predictors) {
    if (predictors == null || predictors.size() != predictorNames.size()) {
      throw new IllegalArgumentException("Prediction row must contain ${predictorNames.size()} predictors")
    }
    BigDecimal result = includeIntercept ? BigDecimal.valueOf(coefficients[0]) : BigDecimal.ZERO
    int offset = includeIntercept ? 1 : 0
    predictors.eachWithIndex { Number value, int i ->
      result += BigDecimal.valueOf(coefficients[i + offset]) * NumericConversion.toBigDecimal(value, "predictor ${i}")
    }
    result
  }

  /**
   * Predicts a batch of general predictor rows.
   * @param rows predictor rows without intercept columns
   * @return immutable prediction list
   */
  List<BigDecimal> predictRows(List<? extends List<? extends Number>> rows) {
    if (rows == null) {
      throw new IllegalArgumentException('Prediction rows cannot be null')
    }
    List.copyOf(rows.collect { List<? extends Number> row -> predictRow(row) })
  }

  /**
   * Predicts a scalar x for a single-predictor fit.
   * @param x finite predictor value
   * @return predicted response
   */
  BigDecimal predict(Number x) {
    requireSinglePredictor()
    predictRow([x])
  }

  /**
   * Predicts a scalar x with rounding.
   * @param x finite predictor value
   * @param numberOfDecimals decimal places
   * @return rounded prediction
   */
  BigDecimal predict(Number x, int numberOfDecimals) {
    predict(x).setScale(numberOfDecimals, RoundingMode.HALF_EVEN)
  }

  /**
   * Preserves the legacy batch-of-scalars API; this does not represent a predictor row.
   * @param xValues scalar predictor batch
   * @return predictions
   */
  List<BigDecimal> predict(List<Number> xValues) {
    requireSinglePredictor()
    if (xValues == null) {
      throw new IllegalArgumentException('Prediction values cannot be null')
    }
    List.copyOf(xValues.collect { Number value -> predict(value) })
  }

  /**
   * Predicts a legacy scalar batch with rounding.
   * @param xValues scalar predictor batch
   * @param numberOfDecimals decimal places
   * @return rounded predictions
   */
  List<BigDecimal> predict(List<Number> xValues, int numberOfDecimals) {
    List.copyOf(predict(xValues)*.setScale(numberOfDecimals, RoundingMode.HALF_EVEN))
  }

  /**
   * String representation of the regression equation with explicit per-term signs.
   * Legacy single-predictor fits keep the released format
   * {@code "Y = {slope}X {sign} {intercept} (τ={tau})"}; multi-predictor fits list every
   * coefficient with its predictor name, and the intercept (when fitted) comes last.
   *
   * @return the fitted equation
   */
  @Override
  String toString() {
    String tau = "(τ=${this.tau.setScale(2, RoundingMode.HALF_EVEN)})"
    List<BigDecimal> beta = getCoefficientList()
    int offset = includeIntercept ? 1 : 0
    if (predictorNames.size() == 1) {
      String slope = beta[offset].setScale(2, RoundingMode.HALF_EVEN).toPlainString()
      String equation = slope + predictorNames[0]
      if (includeIntercept) {
        equation += " ${beta[0] >= 0 ? '+' : '-'} ${beta[0].abs().setScale(2, RoundingMode.HALF_EVEN).toPlainString()}"
      }
      return "${responseName} = ${equation} ${tau}"
    }
    List<String> terms = []
    predictorNames.eachWithIndex { String name, int i ->
      BigDecimal coefficient = beta[i + offset]
      String scaled = coefficient.abs().setScale(2, RoundingMode.HALF_EVEN).toPlainString()
      String term = i == 0 ?
        coefficient.setScale(2, RoundingMode.HALF_EVEN).toPlainString() + DEFAULT_TERM_SEPARATOR + name :
        "${coefficient >= 0 ? '+' : '-'} ${scaled} ${name}".toString()
      terms << term
    }
    if (includeIntercept) {
      terms << "${beta[0] >= 0 ? '+' : '-'} ${beta[0].abs().setScale(2, RoundingMode.HALF_EVEN).toPlainString()}".toString()
    }
    "${responseName} = ${terms.join(DEFAULT_TERM_SEPARATOR)} ${tau}"
  }

  private void requireSinglePredictor() {
    if (predictorNames.size() != 1) {
      throw new IllegalStateException('Single-predictor API is unavailable; use predictRow/predictRows for multiple predictors')
    }
  }

  private static List<List<Number>> scalarRows(List<? extends Number> values) {
    if (values == null) {
      throw new IllegalArgumentException('Predictor values cannot be null')
    }
    values.collect { Number value -> Collections.singletonList(value) }
  }
}
