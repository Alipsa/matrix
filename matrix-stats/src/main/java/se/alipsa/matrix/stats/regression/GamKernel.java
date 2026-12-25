package se.alipsa.matrix.stats.regression;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.ejml.simple.SimpleMatrix;
import se.alipsa.matrix.stats.util.LeastSquaresKernel;

/** Internal Gaussian penalized-QR fitting and shared analytically differentiated REML/GCV criteria. */
public final class GamKernel {
  /** Raw constrained penalty block in expanded-design column order. */
  public record PenaltyBlock(String label, int[] columns, double[][] penalty, int rank, double scale) {}
  /** Complete numerical evaluation; non-null failure denotes an inadmissible fit or automatic criterion point. */
  public record Evaluation(double[] coefficients, double[] standardErrors, double[] fitted, double[] residuals,
      double[] smoothEdf, double edf, double scale, double remlScale, double score, int penaltyRank,
      int penaltyNullity, double penaltyLogDet, double[] gradient, double[][] hessian, String failure) {
    /** @return whether the fit is admissible (fixed REML may have an undefined score) */
    public boolean valid() { return failure == null; }
  }
  private final int n, p, count;
  private final double[] response, basePenalty, scales;
  private final double[][] design, transform;
  private final int[] owner, ranks;
  private final List<String> labels;

  /**
   * Freeze a Gaussian model and lambda-free penalty supports before criterion searches.
   * @param predictors finite design including any intercept
   * @param response finite response
   * @param blocks disjoint constrained smooth blocks and their construction ranks/scales
   */
  public GamKernel(double[][] predictors, double[] response, List<PenaltyBlock> blocks) {
    n = response.length;
    p = predictors[0].length;
    if (p == 0 || n == 0 || predictors.length != n) throw new IllegalArgumentException("GAM requires a nonempty aligned design");
    this.response = response.clone();
    count = blocks.size();
    basePenalty = new double[p]; owner = new int[p]; Arrays.fill(owner, -1);
    scales = new double[count]; ranks = new int[count]; labels = new ArrayList<>();
    double[][] rotation = SimpleMatrix.identity(p).toArray2();
    for (int block = 0; block < count; block++) {
      PenaltyBlock source = blocks.get(block);
      labels.add(source.label);
      scales[block] = source.scale;
      ranks[block] = source.rank;
      var spectrum = new SimpleMatrix(source.penalty).eig();
      int q = source.columns.length;
      Integer[] order = new Integer[q];
      for (int i = 0; i < q; i++) order[i] = i;
      Arrays.sort(order, Comparator.comparingDouble((Integer i) -> -spectrum.getEigenvalue(i).getReal()));
      for (int j = 0; j < q; j++) {
        int column = source.columns[j];
        if (owner[column] != -1) throw new IllegalArgumentException("GAM smooth penalty blocks overlap");
        owner[column] = block;
        SimpleMatrix vector = spectrum.getEigenVector(order[j]);
        if (vector == null) throw new IllegalStateException("Smooth penalty eigenproblem did not yield real eigenvectors");
        if (j < source.rank) {
          double eigenvalue = spectrum.getEigenvalue(order[j]).getReal();
          if (!(eigenvalue > 0)) throw new IllegalStateException("Nonpositive structural smooth penalty direction");
          basePenalty[column] = eigenvalue;
        }
        for (int i = 0; i < q; i++) rotation[source.columns[i]][column] = vector.get(i);
      }
    }
    transform = rotation;
    design = new SimpleMatrix(predictors).mult(new SimpleMatrix(rotation)).toArray2();
  }

  /** @return number of independently selected smooth multipliers */
  public int getSmoothCount() { return count; }
  /** @return immutable smooth labels in penalty order */
  public List<String> getLabels() { return List.copyOf(labels); }
  /** @return defensive normalization factors, defined on unconstrained training bases */
  public double[] getScales() { return scales.clone(); }

  /**
   * Convert log normalized-sp coordinates to public raw-penalty multipliers.
   * @param rho one log normalized multiplier per smooth
   * @return raw multipliers
   */
  public double[] rawMultipliers(double[] rho) {
    if (rho.length != count) throw new IllegalArgumentException("Smoothing parameter count does not match smooth count");
    double[] result = new double[count];
    for (int j = 0; j < count; j++) result[j] = Math.exp(rho[j]) / scales[j];
    return result;
  }

  /**
   * Evaluate bounded log normalized-sp coordinates, treating invalid candidates as inadmissible.
   * @param rho one coordinate per smooth, within [-20,30]
   * @param method REML or GCV.Cp
   * @param derivatives whether exact derivatives are required
   * @return finite criterion evaluation or explicit inadmissibility
   */
  public Evaluation evaluateRho(double[] rho, String method, boolean derivatives) {
    for (double value : rho) if (!Double.isFinite(value) || value < -20 || value > 30) return invalid("Smoothing coordinate outside bounds");
    double[] raw = rawMultipliers(rho);
    for (double value : raw) if (!Double.isFinite(value)) return invalid("Smoothing multiplier outside finite scale");
    return evaluate(raw, method, derivatives, true);
  }

  /**
   * Evaluate a fixed vector of raw multipliers, optionally with exact derivatives in log-multiplier coordinates.
   * @param lambda finite nonnegative raw multipliers in smooth order
   * @param method REML or GCV.Cp
   * @param derivatives whether gradient and Hessian are needed
   * @return fitted state and score (NaN for undefined fixed REML), or an explicit inadmissibility reason
   */
  public Evaluation evaluate(double[] lambda, String method, boolean derivatives) {
    return evaluate(lambda, method, derivatives, false);
  }

  private Evaluation evaluate(double[] lambda, String method, boolean derivatives, boolean selecting) {
    if (lambda.length != count) throw new IllegalArgumentException("Smoothing multiplier count mismatch");
    double[] diagonal = new double[p];
    int rank = 0;
    double logDetPenalty = 0;
    for (int j = 0; j < count; j++) {
      if (!Double.isFinite(lambda[j]) || lambda[j] < 0) throw new IllegalArgumentException("GAM multipliers must be finite and nonnegative");
      if (lambda[j] > 0) rank += ranks[j];
    }
    for (int i = 0; i < p; i++) {
      if (owner[i] >= 0 && basePenalty[i] > 0 && lambda[owner[i]] > 0) {
        diagonal[i] = lambda[owner[i]] * basePenalty[i];
        if (!(diagonal[i] > 0) || !Double.isFinite(diagonal[i])) return invalid("GAM penalty is outside finite numerical scale");
        logDetPenalty += Math.log(lambda[owner[i]]) + Math.log(basePenalty[i]);
      }
    }
    double[][] augmented = new double[n + rank][p];
    double[] augmentedResponse = Arrays.copyOf(response, n + rank);
    for (int i = 0; i < n; i++) augmented[i] = design[i].clone();
    int row = n;
    for (int i = 0; i < p; i++) if (diagonal[i] > 0) augmented[row++][i] = Math.sqrt(diagonal[i]);
    var qr = LeastSquaresKernel.factorize(augmented);
    if (qr.getRank() != p) return invalid("GAM augmented design is rank deficient after identifiability constraints");
    double[] beta = qr.solve(augmentedResponse);
    double[][] covariance = qr.getUnscaledCovariance();
    double[] smoothEdf = new double[count];
    double edf = 0;
    for (int i = 0; i < p; i++) {
      double contribution = 1 - covariance[i][i] * diagonal[i];
      if (contribution < -1e-7 || contribution > 1 + 1e-7) return invalid("GAM influence trace is numerically unstable");
      contribution = Math.max(0, Math.min(1, contribution));
      edf += contribution;
      if (owner[i] >= 0) smoothEdf[owner[i]] += contribution;
    }
    if (!(n - edf > 100.0 * n * Math.ulp(1.0))) {
      return invalid("GAM requires positive residual degrees of freedom (n - total EDF)");
    }
    double[] fitted = multiply(design, beta), residuals = new double[n];
    double rss = 0, penaltyEnergy = 0;
    for (int i = 0; i < n; i++) { residuals[i] = response[i] - fitted[i]; rss += residuals[i] * residuals[i]; }
    for (int i = 0; i < p; i++) penaltyEnergy += diagonal[i] * beta[i] * beta[i];
    double scale = rss / (n - edf), deviance = rss + penaltyEnergy;
    int nullity = p - rank;
    boolean reml = "REML".equals(method);
    boolean undefinedReml = reml && LeastSquaresKernel.perfectFit(response, residuals, false);
    if (selecting && undefinedReml) {
      return invalid("GAM REML is undefined for a perfect or near-perfect fit (negligible residual norm)");
    }
    double remlScale = reml && !undefinedReml ? deviance / (n - nullity) : Double.NaN;
    if (reml && !undefinedReml && (!(n > nullity) || !(remlScale > 0) || !Double.isFinite(remlScale))) {
      return invalid("GAM REML requires finite positive profiled scale and n > penalty nullity");
    }
    double score = undefinedReml ? Double.NaN : reml ? 0.5 * (deviance / remlScale + (n - nullity) * Math.log(2 * Math.PI * remlScale)
        + qr.logDetGram() - logDetPenalty) : n * rss / ((n - edf) * (n - edf));
    if ((!undefinedReml && !Double.isFinite(score)) || !Double.isFinite(scale)) return invalid("GAM criterion or residual scale is not finite");
    double[] coefficients = multiply(transform, beta), standardErrors = new double[p];
    for (int i = 0; i < p; i++) {
      double variance = 0;
      for (int j = 0; j < p; j++) if (transform[i][j] != 0) {
        for (int k = 0; k < p; k++) if (transform[i][k] != 0) variance += transform[i][j] * covariance[j][k] * transform[i][k];
      }
      standardErrors[i] = Math.sqrt(Math.max(0, variance * scale));
    }
    double[] gradient = new double[count];
    double[][] hessian = new double[count][count];
    if (derivatives && count > 0 && !undefinedReml) differentiate(lambda, method, beta, covariance, diagonal, rss, deviance, edf, nullity, gradient, hessian);
    return new Evaluation(coefficients, standardErrors, fitted, residuals, smoothEdf, edf, scale,
        remlScale, score, rank, nullity, logDetPenalty, gradient, hessian, null);
  }

  /**
   * Bound GCV score uncertainty from cancellation in response minus fitted values.
   * Uses the same response-relative roundoff scale as the shared perfect-fit policy.
   * @param evaluation admissible GCV fit
   * @return absolute uncertainty in response-squared score units
   */
  public double gcvRoundoff(Evaluation evaluation) {
    double degrees = n - evaluation.edf();
    return n * rssRoundoff(evaluation) / (degrees * degrees);
  }

  /**
   * Estimate REML score uncertainty from cancellation in the profiled residual scale.
   * @param evaluation admissible automatic REML fit
   * @return absolute uncertainty in profiled log-variance score units
   */
  public double remlRoundoff(Evaluation evaluation) {
    double degrees = n - evaluation.penaltyNullity();
    double deviance = evaluation.remlScale() * degrees;
    return 0.5 * degrees * Math.log1p(rssRoundoff(evaluation) / deviance);
  }

  private double rssRoundoff(Evaluation evaluation) {
    double responseNorm = 0, residualNorm = 0;
    for (int i = 0; i < n; i++) {
      responseNorm = Math.hypot(responseNorm, response[i]);
      residualNorm = Math.hypot(residualNorm, evaluation.residuals()[i]);
    }
    double error = 100.0 * n * Math.ulp(1.0) * responseNorm;
    return 2 * residualNorm * error + error * error;
  }

  private Evaluation invalid(String reason) {
    return new Evaluation(new double[0], new double[0], new double[0], new double[0], new double[0],
        Double.NaN, Double.NaN, Double.NaN, Double.POSITIVE_INFINITY, 0, 0, Double.NaN, new double[count], new double[count][count], reason);
  }

  private void differentiate(double[] lambda, String method, double[] beta, double[][] c, double[] d,
      double rss, double deviance, double edf, int nullity, double[] gradient, double[][] hessian) {
    double[][] m = new double[count][p], b = new double[count][p], v = new double[count][p];
    double[] energy = new double[count], trace = new double[count], totalB = new double[p];
    for (int i = 0; i < p; i++) if (owner[i] >= 0) {
      int j = owner[i];
      m[j][i] = d[i]; b[j][i] = d[i] * beta[i]; totalB[i] = b[j][i];
      energy[j] += d[i] * beta[i] * beta[i]; trace[j] += c[i][i] * d[i];
    }
    for (int j = 0; j < count; j++) v[j] = multiply(c, b[j]);
    double[][] cross = new double[count][count], coupling = new double[count][count];
    for (int j = 0; j < count; j++) for (int k = 0; k < count; k++) {
      coupling[j][k] = dot(b[j], v[k]);
      for (int a = 0; a < p; a++) if (m[j][a] != 0) {
        for (int z = 0; z < p; z++) if (m[k][z] != 0) cross[j][k] += c[a][z] * c[a][z] * m[j][a] * m[k][z];
      }
    }
    if ("REML".equals(method)) {
      double degrees = n - nullity;
      for (int j = 0; j < count; j++) {
        gradient[j] = 0.5 * (degrees * energy[j] / deviance + trace[j] - ranks[j]);
        for (int k = 0; k < count; k++) {
          double second = (j == k ? energy[j] : 0) - 2 * coupling[j][k];
          hessian[j][k] = 0.5 * (degrees * (second / deviance - energy[j] * energy[k] / (deviance * deviance))
              + (j == k ? trace[j] : 0) - cross[j][k]);
        }
      }
      return;
    }
    double[] edfGradient = new double[count], rssGradient = new double[count], w = multiply(c, totalB);
    for (int j = 0; j < count; j++) {
      edfGradient[j] = -trace[j];
      for (int k = 0; k < count; k++) edfGradient[j] += cross[j][k];
      rssGradient[j] = 2 * dot(totalB, v[j]);
    }
    double[][] csc = new double[p][p];
    for (int a = 0; a < p; a++) for (int z = 0; z < p; z++) {
      for (int i = 0; i < p; i++) csc[a][z] += c[a][i] * d[i] * c[i][z];
    }
    double residualDf = n - edf, df2 = residualDf * residualDf, df3 = df2 * residualDf, df4 = df3 * residualDf;
    for (int j = 0; j < count; j++) {
      gradient[j] = n * (rssGradient[j] / df2 + 2 * rss * edfGradient[j] / df3);
      for (int k = 0; k < count; k++) {
        double triple = 0, rssSecond = 2 * coupling[j][k] + (j == k ? rssGradient[j] : 0);
        for (int a = 0; a < p; a++) {
          rssSecond -= 2 * (v[j][a] * d[a] * v[k][a] + w[a] * (m[k][a] * v[j][a] + m[j][a] * v[k][a]));
          if (m[j][a] != 0) for (int z = 0; z < p; z++) if (m[k][z] != 0) {
            triple += m[j][a] * m[k][z] * c[a][z] * csc[a][z];
          }
        }
        double edfSecond = (j == k ? edfGradient[j] : 0) + 2 * cross[j][k] - 2 * triple;
        hessian[j][k] = n * (rssSecond / df2 + 2 * (rssGradient[j] * edfGradient[k]
            + rssGradient[k] * edfGradient[j] + rss * edfSecond) / df3
            + 6 * rss * edfGradient[j] * edfGradient[k] / df4);
      }
    }
  }

  private static double[] multiply(double[][] matrix, double[] vector) {
    double[] result = new double[matrix.length];
    for (int i = 0; i < matrix.length; i++) for (int j = 0; j < vector.length; j++) result[i] += matrix[i][j] * vector[j];
    return result;
  }
  private static double dot(double[] left, double[] right) {
    double result = 0;
    for (int i = 0; i < left.length; i++) result += left[i] * right[i];
    return result;
  }
}
