package se.alipsa.matrix.stats.dimred

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.linalg.Linalg
import se.alipsa.matrix.stats.linalg.SvdResult
import se.alipsa.matrix.stats.util.DecimalStats

/**
 * Principal Component Analysis (PCA) for dimensionality reduction of Matrix data.
 *
 * <p>PCA transforms a set of possibly correlated numeric columns into a smaller set of
 * uncorrelated columns (principal components) ordered by the amount of variance they
 * explain. The implementation is based on the singular value decomposition (SVD) of the
 * (optionally centered and/or scaled) data matrix, which is numerically stable and
 * equivalent to the eigendecomposition of the covariance matrix.</p>
 *
 * <h3>Basic Usage</h3>
 * <pre>
 * import se.alipsa.matrix.core.Matrix
 * import se.alipsa.matrix.stats.dimred.Pca
 *
 * Matrix data = Matrix.builder()
 *   .columnNames(['height', 'weight', 'age'])
 *   .rows([[170, 65, 30], [180, 80, 45], [160, 55, 25]])
 *   .types([Double, Double, Double])
 *   .build()
 *
 * Pca pca = Pca.fit(data)
 * println pca.explainedVariance()          // variance ratio per component
 * Matrix projected = pca.project(2)        // scores with columns PC1, PC2
 * </pre>
 *
 * <h3>Centering and Scaling</h3>
 * <p>By default columns are centered (mean subtracted) before the decomposition, which is
 * the standard PCA behavior. Set {@code scale} to {@code true} to also divide each column
 * by its standard deviation (z-score), which is recommended when columns are measured on
 * different scales. Scaling requires at least two rows and non-constant columns. The scale is always
 * the centered sample standard deviation, including when {@code center = false}; disabling centering
 * leaves the column mean in the prepared data and does not switch the scale to root mean square.</p>
 *
 * @see Linalg
 * @see SvdResult
 */
class Pca {

  private static final String PROJECTION_NAME = 'PCA projection'
  private static final String JOIN_SEPARATOR = ', '

  private final List<String> columnNames
  private final List<BigDecimal> means
  private final List<BigDecimal> scales
  private final SvdResult svd

  private Pca(List<String> columnNames, List<BigDecimal> means, List<BigDecimal> scales, SvdResult svd) {
    this.columnNames = columnNames.asImmutable()
    this.means = means.asImmutable()
    this.scales = scales.asImmutable()
    this.svd = svd
  }

  /**
   * Fit a PCA model on the numeric columns of a matrix.
   *
   * @param matrix the source data matrix
   * @param columns the columns to use for the decomposition; defaults to all columns
   * @param center whether to subtract the column mean before decomposition (default true)
   * @param scale divide by centered sample SD regardless of center (default false)
   * @return a fitted Pca instance
   * @throws IllegalArgumentException if the matrix is null or empty, the column selection is
   *         empty or contains duplicates, a column is missing, a selected cell is non-numeric
   *         or non-finite, or scaling is requested for fewer than two rows or a constant column
   */
  static Pca fit(Matrix matrix, List<String> columns = null, boolean center = true, boolean scale = false) {
    if (matrix == null || matrix.rowCount() == 0 || matrix.columnCount() == 0) {
      throw new IllegalArgumentException('Matrix must contain data')
    }
    if (columns?.isEmpty()) {
      throw new IllegalArgumentException('Column selection cannot be empty')
    }
    List<String> selected = columns ?: matrix.columnNames()
    List<String> duplicates = selected.findAll { selected.count(it) > 1 }.toUnique()
    if (duplicates) {
      throw new IllegalArgumentException("Column selection contains duplicate columns: ${duplicates.join(JOIN_SEPARATOR)}")
    }
    List<String> missing = selected - matrix.columnNames()
    if (missing) {
      throw new IllegalArgumentException(missingColumns(missing, 'matrix'))
    }
    validateNumericValues(matrix, selected)

    if (scale && matrix.rowCount() < 2) {
      throw new IllegalArgumentException('Scaling requires at least 2 rows')
    }
    List<BigDecimal> means = []
    List<BigDecimal> scales = []
    selected.each { String name ->
      List<Number> values = matrix.column(name) as List<Number>
      BigDecimal columnMean = center || scale ? DecimalStats.mean(values) : BigDecimal.ZERO
      means << (center ? columnMean : BigDecimal.ZERO)
      BigDecimal sd = scale ? DecimalStats.sd(values, columnMean) : BigDecimal.ONE
      if (sd.signum() == 0) {
        throw new IllegalArgumentException(
            "Cannot scale column '${name}': it is constant (standard deviation is zero)")
      }
      scales << sd
    }

    Matrix prepared = prepare(matrix, selected, means, scales)
    new Pca(selected, means, scales, Linalg.compactSvd(prepared))
  }

  /**
   * Fit a PCA model on all columns of a matrix, specifying only centering and scaling.
   *
   * @param matrix the source data matrix
   * @param center whether to subtract the column mean before decomposition
   * @param scale whether to divide by centered sample SD regardless of center
   * @return a fitted Pca instance
   */
  static Pca fit(Matrix matrix, boolean center, boolean scale) {
    fit(matrix, null, center, scale)
  }

  /**
   * The number of principal components, equal to {@code min(rows, fitted columns)}.
   * When centering is enabled, at most {@code min(rows - 1, fitted columns)} components
   * can have non-zero variance.
   *
   * @return the number of principal components
   */
  int componentCount() {
    singularValues.size()
  }

  /**
   * The singular values of the (prepared) data matrix in decreasing order.
   * The variance explained by component {@code i} is proportional to the square of
   * singular value {@code i}.
   *
   * @return the singular values as BigDecimal values
   */
  List<BigDecimal> getSingularValues() {
    svd.singularValues
  }

  /**
   * The fraction of total variance explained by each principal component, in [0, 1].
   * The values are ordered by component and sum to 1 when the prepared data has variance.
   * Degenerate data with no variance returns zero for every component.
   *
   * @return the variance ratio per component
   */
  List<BigDecimal> explainedVariance() {
    varianceRatios(false)
  }

  /**
   * The fraction of total variance explained by a single principal component.
   *
   * @param component the zero-based component index (0 is PC1)
   * @return the variance ratio for the component, in [0, 1]
   * @throws IndexOutOfBoundsException if the component index is out of range
   */
  BigDecimal explainedVariance(int component) {
    validateComponent(component)
    explainedVariance()[component]
  }

  /**
   * The cumulative fraction of variance explained by the first {@code n} components.
   * The last value is 1 when the prepared data has variance, and 0 for degenerate data.
   *
   * @return the cumulative variance ratios, one per component
   */
  List<BigDecimal> cumulativeExplainedVariance() {
    varianceRatios(true)
  }

  private List<BigDecimal> varianceRatios(boolean cumulative) {
    List<BigDecimal> squared = singularValues.collect { BigDecimal value -> value * value }
    BigDecimal total = squared.sum() as BigDecimal
    if (total == 0) {
      return [BigDecimal.ZERO] * squared.size()
    }
    BigDecimal numerator = BigDecimal.ZERO
    squared.collect { BigDecimal value ->
      numerator = cumulative ? numerator + value : value
      numerator.divide(total, DecimalStats.CONTEXT)
    }
  }

  /**
   * The scores (coordinates) of the fitted data on a single principal component.
   *
   * @param component the zero-based component index (0 is PC1)
   * @return the score for each row of the fitted data
   * @throws IndexOutOfBoundsException if the component index is out of range
   */
  List<BigDecimal> scores(int component) {
    validateComponent(component)
    (0..<svd.u.rowCount()).collect { int row ->
      (svd.u.get(row, component) as BigDecimal) * singularValues[component]
    }
  }

  /**
   * Project the fitted data onto the first {@code k} principal components.
   *
   * @param k the number of components to project onto, between 1 and the component count
   * @return a matrix with one row per source row and columns {@code PC1..PCk}
   * @throws IndexOutOfBoundsException if k is out of range
   */
  Matrix project(int k) {
    validateComponent(k - 1)
    List<List<BigDecimal>> rows = (0..<svd.u.rowCount()).collect { int row ->
      (0..<k).collect { int component ->
        (svd.u.get(row, component) as BigDecimal) * singularValues[component]
      }
    }
    Matrix.builder()
        .matrixName(PROJECTION_NAME)
        .columnNames(componentNames(k))
        .rows(rows)
        .types(([BigDecimal] * k) as List<Class>)
        .build()
  }

  /**
   * Project new data onto the first {@code k} principal components using this fitted model.
   * The new data must contain the same columns that the model was fitted on, prepared with
   * the same centering and scaling.
   *
   * @param k the number of components to project onto, between 1 and the component count
   * @param data the data to project; must contain the fitted columns
   * @return a matrix with one row per data row and columns {@code PC1..PCk}
   * @throws IllegalArgumentException if the data is null, a fitted column is missing in the
   *         data, or a data cell is non-numeric or non-finite
   * @throws IndexOutOfBoundsException if k is out of range
   */
  Matrix project(int k, Matrix data) {
    validateComponent(k - 1)
    if (data == null) {
      throw new IllegalArgumentException('Data cannot be null')
    }
    List<String> missing = columnNames - data.columnNames()
    if (missing) {
      throw new IllegalArgumentException(missingColumns(missing, 'data'))
    }
    validateNumericValues(data, columnNames)
    Matrix prepared = prepare(data, columnNames, means, scales)
    List<List<BigDecimal>> rows = (0..<prepared.rowCount()).collect { int row ->
      (0..<k).collect { int component ->
        BigDecimal score = BigDecimal.ZERO
        columnNames.eachWithIndex { String name, int idx ->
          score += (prepared.get(row, idx) as BigDecimal) * (svd.vt.get(component, idx) as BigDecimal)
        }
        score
      }
    }
    Matrix.builder()
        .matrixName(PROJECTION_NAME)
        .columnNames(componentNames(k))
        .rows(rows)
        .types(([BigDecimal] * k) as List<Class>)
        .build()
  }

  /**
   * The loadings matrix: one row per fitted column (feature) and one column per principal
   * component ({@code PC1..PCn}), with the feature name in the leading {@code Feature}
   * column. {@code n} is {@link #componentCount()}, which is at most the number of fitted
   * columns. Each component column is a unit eigenvector of the covariance matrix, so the
   * cell values are unscaled eigenvector coefficients (equivalent to R's {@code prcomp$rotation}),
   * not correlation loadings.
   *
   * @return the loadings matrix with a Feature column and one column per component
   */
  Matrix loadings() {
    int components = componentCount()
    List<List<?>> rows = []
    for (int feature = 0; feature < columnNames.size(); feature++) {
      List<Object> row = [columnNames[feature]]
      for (int component = 0; component < components; component++) {
        row << (svd.vt.get(component, feature) as BigDecimal)
      }
      rows << row
    }
    List<Class> types = [String]
    types.addAll(([BigDecimal] * components) as List<Class>)
    Matrix.builder()
        .matrixName('PCA loadings')
        .columnNames(['Feature'] + componentNames(components))
        .rows(rows)
        .types(types)
        .build()
  }

  private void validateComponent(int component) {
    if (component < 0 || component >= componentCount()) {
      throw new IndexOutOfBoundsException(
          "Component index must be between 0 and ${componentCount() - 1} but was $component")
    }
  }

  private static String missingColumns(List<String> missing, String label) {
    "The following columns does not exist in the ${label}: ${missing.join(JOIN_SEPARATOR)}"
  }

  private static List<String> componentNames(int k) {
    (1..k).collect { int i -> 'PC' + i }
  }

  private static Matrix prepare(Matrix source, List<String> columns, List<BigDecimal> means, List<BigDecimal> scales) {
    Matrix prepared = source.select(columns)
    columns.eachWithIndex { String name, int idx ->
      BigDecimal mean = means[idx]
      BigDecimal scaleFactor = scales[idx]
      prepared.apply(name) { Object value ->
        ((value as BigDecimal) - mean).divide(scaleFactor, DecimalStats.CONTEXT)
      }
    }
    prepared
  }

  private static void validateNumericValues(Matrix source, List<String> columns) {
    columns.each { String name ->
      List<?> values = source.column(name)
      values.eachWithIndex { value, int row ->
        if (!(value instanceof Number)) {
          throw new IllegalArgumentException("Column '${name}' contains a non-numeric value at row ${row}")
        }
        if (!Double.isFinite((value as Number).doubleValue())) {
          throw new IllegalArgumentException("Column '${name}' contains a non-finite value at row ${row}")
        }
      }
    }
  }
}
