package se.alipsa.matrix.stats.util;

/**
 * Internal primitive least-squares utilities for numerically dense regression paths.
 *
 * <p>The public Groovy-facing APIs in {@code matrix-stats} should continue to accept
 * {@code Number}, {@code List}, {@code Matrix}, and {@code Grid} inputs. This utility keeps
 * the hot floating-point linear algebra loops in Java so those Groovy APIs can remain
 * idiomatic without paying repeated dynamic-loop overhead in solver-heavy call paths.</p>
 *
 * <p>Regression uses Householder QR with order-preserving column selection and a
 * column-relative rank tolerance, following the limited pivoting used by R's lm.</p>
 */
public final class LeastSquaresKernel {

  private static final double RANK_TOLERANCE = 1e-7d;

  private LeastSquaresKernel() {
  }

  /**
   * Detect a residual norm indistinguishable from zero relative to the response.
   * @param response finite response vector
   * @param residuals aligned fitted residuals
   * @param intercept whether the model contains an intercept
   * @return true for exact or numerically negligible residuals
   */
  public static boolean perfectFit(double[] response, double[] residuals, boolean intercept) {
    double magnitude = 0;
    boolean constant = intercept;
    for (int i = 0; i < response.length; i++) {
      constant &= response[i] == response[0];
      magnitude = Math.max(magnitude, Math.max(Math.abs(response[i]), Math.abs(residuals[i])));
    }
    if (constant || magnitude == 0) return true;
    double responseNorm = 0, residualNorm = 0;
    for (int i = 0; i < response.length; i++) {
      responseNorm = Math.hypot(responseNorm, response[i] / magnitude);
      residualNorm = Math.hypot(residualNorm, residuals[i] / magnitude);
    }
    return residualNorm <= 100.0 * response.length * Math.ulp(1.0) * responseNorm;
  }

  /**
   * Fit an ordinary least squares regression model and return the full computation result.
   *
   * @param response the response vector
   * @param predictors the design matrix
   * @return coefficients, standard errors, and residual metrics
   * @throws IllegalArgumentException if the inputs are invalid or the model is not estimable
   */
  public static OlsComputation fitMultipleLinearRegression(double[] response, double[][] predictors) {
    validateMultipleRegressionInputs(response, predictors);

    OlsComputation result = fitRankRevealing(response, predictors);
    requireFullRank(result, predictors[0].length);
    return result;
  }

  /**
   * Fit an ordinary least squares regression and return the coefficient vector.
   *
   * @param response the response vector
   * @param predictors the design matrix
   * @return the fitted coefficients
   * @throws IllegalArgumentException if the inputs are invalid or the normal equations cannot be solved
   */
  public static double[] fitOls(double[] response, double[][] predictors) {
    validateOlsInputs(response, predictors);

    return factorize(predictors).solve(response);
  }

  /**
   * Calculate the residual sum of squares for a fitted linear model.
   *
   * @param response the observed response vector
   * @param predictors the design matrix
   * @param coefficients the fitted coefficient vector
   * @return the residual sum of squares
   * @throws IllegalArgumentException if the inputs are invalid
   */
  public static double calculateResidualSumOfSquares(double[] response, double[][] predictors, double[] coefficients) {
    validateResidualInputs(response, predictors, coefficients);
    return calculateResidualSumOfSquaresUnchecked(response, predictors, coefficients);
  }

  /**
   * Immutable OLS computation result.
   *
   * @param coefficients fitted coefficient vector
   * @param standardErrors coefficient standard errors
   * @param residualSumOfSquares residual sum of squares
   * @param errorVariance residual variance estimate
   */
  public record OlsComputation(
      double[] coefficients,
      double[] standardErrors,
      double residualSumOfSquares,
      double errorVariance,
      int rank,
      boolean[] aliased,
      double[][] unscaledCovariance
  ) {
  }

  private static void validateMultipleRegressionInputs(double[] response, double[][] predictors) {
    if (response == null || predictors == null) {
      throw new IllegalArgumentException("Response vector and design matrix cannot be null");
    }
    if (response.length == 0) {
      throw new IllegalArgumentException("Response vector cannot be empty");
    }
    if (predictors.length != response.length) {
      throw new IllegalArgumentException(
          "Design matrix row count (" + predictors.length + ") must match response length (" + response.length + ")"
      );
    }
    if (predictors.length == 0 || predictors[0].length == 0) {
      throw new IllegalArgumentException("Design matrix must contain at least one predictor");
    }

    int columnCount = predictors[0].length;
    if (response.length <= columnCount) {
      throw new IllegalArgumentException(
          "Ordinary least squares requires more observations (" + response.length + ") than predictors (" + columnCount + ")"
      );
    }
    for (double[] row : predictors) {
      if (row.length != columnCount) {
        throw new IllegalArgumentException("Design matrix rows must all have the same length");
      }
    }
  }

  private static void validateOlsInputs(double[] response, double[][] predictors) {
    if (response == null || predictors == null) {
      throw new IllegalArgumentException("Response vector and design matrix cannot be null");
    }
    if (predictors.length == 0 || predictors[0].length == 0) {
      throw new IllegalArgumentException("Design matrix must contain at least one row and one column");
    }
    if (predictors.length != response.length) {
      throw new IllegalArgumentException(
          "Design matrix row count (" + predictors.length + ") must match response length (" + response.length + ")"
      );
    }

    int columnCount = predictors[0].length;
    for (double[] row : predictors) {
      if (row.length != columnCount) {
        throw new IllegalArgumentException("Design matrix rows must all have the same length");
      }
    }
  }

  private static void validateResidualInputs(double[] response, double[][] predictors, double[] coefficients) {
    if (response == null || predictors == null || coefficients == null) {
      throw new IllegalArgumentException("Response vector, design matrix, and coefficients cannot be null");
    }
    if (predictors.length == 0) {
      throw new IllegalArgumentException("Design matrix must contain at least one row");
    }
    if (predictors.length != response.length) {
      throw new IllegalArgumentException(
          "Design matrix row count (" + predictors.length + ") must match response length (" + response.length + ")"
      );
    }
    if (predictors[0].length != coefficients.length) {
      throw new IllegalArgumentException(
          "Coefficient count (" + coefficients.length + ") must match design matrix column count (" + predictors[0].length + ")"
      );
    }
    for (double[] row : predictors) {
      if (row.length != coefficients.length) {
        throw new IllegalArgumentException("Design matrix rows must all have the same length");
      }
    }
  }

  /**
   * Fits a possibly rank-deficient design, retaining independent columns in input order.
   * Aliased coefficients and standard errors are NaN; residual metrics use only retained columns.
   *
   * @param response finite response values
   * @param predictors finite rectangular design matrix
   * @return coefficients, uncertainty, residual metrics, rank and alias information
   */
  public static OlsComputation fitRankRevealing(double[] response, double[][] predictors) {
    validateOlsInputs(response, predictors);
    QrFactorization factorization = factorize(predictors);
    int n = response.length;
    int p = predictors[0].length;
    int rank = factorization.rank;
    int[] retained = factorization.retained;
    boolean[] aliased = factorization.aliased;
    double[] qty = factorization.transform(response);
    double[] coefficients = factorization.solveTransformed(qty);
    double[] standardErrors = new double[p];
    java.util.Arrays.fill(standardErrors, Double.NaN);
    double[][] covariance = factorization.getUnscaledCovariance();
    double rss = calculateResidualSumOfSquaresUnchecked(response, predictors, coefficients);
    double variance = n > rank ? rss / (n - rank) : Double.NaN;
    for (int i = 0; i < rank; i++) {
      standardErrors[retained[i]] = Math.sqrt(variance * covariance[retained[i]][retained[i]]);
    }
    return new OlsComputation(coefficients, standardErrors, rss, variance, rank, aliased, covariance);
  }

  /**
   * Factor a design once for repeated least-squares solves.
   * @param predictors finite rectangular design matrix
   * @return reusable QR factorization with column-relative rank selection
   */
  public static QrFactorization factorize(double[][] predictors) {
    if (predictors == null) {
      throw new IllegalArgumentException("Design matrix cannot be null");
    }
    validateOlsInputs(new double[predictors.length], predictors);
    return new QrFactorization(predictors);
  }

  /** Reusable immutable Householder QR decomposition for multiple response vectors. */
  public static final class QrFactorization {
    private final double[][] qr;
    private final double[][] reflectors;
    private final double[] reflectorNorms;
    private final int[] retained;
    private final boolean[] aliased;
    private final int rank;

    private QrFactorization(double[][] predictors) {
      int n = predictors.length;
      int p = predictors[0].length;
      qr = new double[n][p];
      reflectors = new double[Math.min(n, p)][];
      reflectorNorms = new double[Math.min(n, p)];
      double[] originalNorm = new double[p];
      for (int i = 0; i < n; i++) {
        for (int j = 0; j < p; j++) {
          double value = predictors[i][j];
          if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Predictor values must be finite");
          }
          qr[i][j] = value;
          originalNorm[j] = Math.hypot(originalNorm[j], value);
        }
      }
      retained = new int[Math.min(n, p)];
      aliased = new boolean[p];
      java.util.Arrays.fill(aliased, true);
      int rank = 0;
      for (int j = 0; j < p && rank < n; j++) {
        double norm = 0.0d;
        for (int i = rank; i < n; i++) {
          norm = Math.hypot(norm, qr[i][j]);
        }
        if (originalNorm[j] == 0.0d || norm / originalNorm[j] < RANK_TOLERANCE) {
          continue;
        }
        double alpha = -Math.copySign(norm, qr[rank][j]);
        double[] v = new double[n - rank];
        for (int i = rank; i < n; i++) {
          v[i - rank] = qr[i][j] / norm;
        }
        v[0] -= alpha / norm;
        double vv = 0.0d;
        for (double value : v) {
          vv += value * value;
        }
        for (int column = j + 1; column < p; column++) {
          double dot = 0.0d;
          for (int i = rank; i < n; i++) {
            dot += v[i - rank] * qr[i][column];
          }
          double factor = 2.0d * dot / vv;
          for (int i = rank; i < n; i++) {
            qr[i][column] -= factor * v[i - rank];
          }
        }
        reflectors[rank] = v;
        reflectorNorms[rank] = vv;
        qr[rank][j] = alpha;
        retained[rank++] = j;
        aliased[j] = false;
      }
      this.rank = rank;
    }

    /** @return the number of independent columns retained in input order */
    public int getRank() {
      return rank;
    }

    /** @return a defensive snapshot of retained input-column indices */
    public int[] getRetainedColumns() {
      return java.util.Arrays.copyOf(retained, rank);
    }

    /**
     * Apply the complete orthogonal transform, including the residual-space complement.
     * @param vector finite vector with one element per design row
     * @return Q times the vector, without modifying the input
     */
    public double[] applyQ(double[] vector) {
      return applyReflectors(vector, true);
    }

    /**
     * Apply the transpose of the complete orthogonal transform.
     * @param vector finite vector with one element per design row
     * @return Q transpose times the vector, without modifying the input
     */
    public double[] applyQt(double[] vector) {
      return applyReflectors(vector, false);
    }

    private double[] transform(double[] response) {
      return applyQt(response);
    }

    private double[] applyReflectors(double[] vector, boolean reverse) {
      if (vector == null || vector.length != qr.length) {
        throw new IllegalArgumentException("Vector length must match design rows");
      }
      double[] result = vector.clone();
      for (double value : result) {
        if (!Double.isFinite(value)) {
          throw new IllegalArgumentException("Vector values must be finite");
        }
      }
      for (int step = 0; step < rank; step++) {
        int k = reverse ? rank - 1 - step : step;
        double[] v = reflectors[k];
        double dot = 0;
        for (int i = k; i < result.length; i++) {
          dot += v[i - k] * result[i];
        }
        double scale = 2 * dot / reflectorNorms[k];
        for (int i = k; i < result.length; i++) {
          result[i] -= scale * v[i - k];
        }
      }
      return result;
    }

    /**
     * Calculate unscaled coefficient covariance from the triangular factors, without normal equations.
     * @return defensive covariance array in original column order; aliased rows/columns remain zero
     */
    public double[][] getUnscaledCovariance() {
      double[][] inverseR = new double[rank][rank];
      for (int i = rank - 1; i >= 0; i--) {
        for (int column = i; column < rank; column++) {
          double rhs = i == column ? 1 : 0;
          for (int j = i + 1; j < rank; j++) rhs -= qr[i][retained[j]] * inverseR[j][column];
          inverseR[i][column] = rhs / qr[i][retained[i]];
        }
      }
      double[][] covariance = new double[qr[0].length][qr[0].length];
      for (int i = 0; i < rank; i++) {
        for (int j = 0; j < rank; j++) {
          for (int k = Math.max(i, j); k < rank; k++) {
            covariance[retained[i]][retained[j]] += inverseR[i][k] * inverseR[j][k];
          }
        }
      }
      return covariance;
    }

    /**
     * Calculate log determinant of the design Gram matrix from its full-rank QR factors.
     * @return log determinant without forming the Gram matrix
     */
    public double logDetGram() {
      if (rank != qr[0].length) throw new IllegalStateException("Log determinant requires full column rank");
      double result = 0;
      for (int i = 0; i < rank; i++) result += 2 * Math.log(Math.abs(qr[i][retained[i]]));
      return result;
    }

    /**
     * Solve a full-rank least-squares system using the stored decomposition.
     * @param response finite response vector
     * @return coefficient vector
     */
    public double[] solve(double[] response) {
      int p = qr[0].length;
      if (rank < p) {
        throw new IllegalArgumentException("Singular matrix: design rank " + rank + " is less than " + p);
      }
      return solveTransformed(transform(response));
    }

    private double[] solveTransformed(double[] qty) {
      double[] coefficients = new double[qr[0].length];
      java.util.Arrays.fill(coefficients, Double.NaN);
      for (int i = rank - 1; i >= 0; i--) {
        double value = qty[i];
        for (int j = i + 1; j < rank; j++) {
          value -= qr[i][retained[j]] * coefficients[retained[j]];
        }
        coefficients[retained[i]] = value / qr[i][retained[i]];
      }
      return coefficients;
    }
  }

  private static void requireFullRank(OlsComputation result, int columns) {
    if (result.rank() < columns) {
      throw new IllegalArgumentException("Singular matrix: design rank " + result.rank() + " is less than " + columns);
    }
  }

  private static double calculateResidualSumOfSquaresUnchecked(double[] response, double[][] predictors, double[] coefficients) {
    double rss = 0.0d;
    for (int row = 0; row < response.length; row++) {
      double fitted = 0.0d;
      for (int column = 0; column < coefficients.length; column++) {
        if (!Double.isNaN(coefficients[column])) {
          fitted += predictors[row][column] * coefficients[column];
        }
      }
      double residual = response[row] - fitted;
      rss += residual * residual;
    }
    return rss;
  }

}
