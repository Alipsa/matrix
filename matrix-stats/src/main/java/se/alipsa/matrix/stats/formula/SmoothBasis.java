package se.alipsa.matrix.stats.formula;

import java.util.Arrays;
import java.util.Comparator;
import org.ejml.simple.SimpleMatrix;
import se.alipsa.matrix.stats.util.LeastSquaresKernel;

/**
 * Internal immutable cr/tp smooth basis, raw curvature penalty and training identifiability constraint.
 * Thin-plate truncation follows Wood (2003); the legacy SplineBasisExpander remains independent.
 */
public final class SmoothBasis {
  private final double[] knots;
  private final double[][] constraint, penalty;
  private final double scale;
  private final int rank;
  private final Evaluator evaluator;
  private interface Evaluator { double[][] evaluate(double[] x); }

  private SmoothBasis(double[] knots, double[][] rawPenalty, double[][] rawDesign, Evaluator evaluator,
      double[] trainingX, boolean constrainLinear) {
    this.knots = knots.clone();
    this.evaluator = evaluator;
    int k = rawPenalty.length;
    rank = k - 2;
    double center = Arrays.stream(trainingX).average().orElseThrow();
    double[][] constraints = new double[k][constrainLinear ? 2 : 1];
    double maxRowSum = 0;
    for (int i = 0; i < rawDesign.length; i++) {
      double rowSum = 0;
      for (int j = 0; j < k; j++) {
        double value = rawDesign[i][j];
        constraints[j][0] += value;
        if (constrainLinear) constraints[j][1] += value * (trainingX[i] - center);
        rowSum += Math.abs(value);
      }
      maxRowSum = Math.max(maxRowSum, rowSum);
    }
    double maxColumnSum = 0;
    for (int j = 0; j < k; j++) {
      double sum = 0;
      for (int i = 0; i < k; i++) sum += Math.abs(rawPenalty[i][j]);
      maxColumnSum = Math.max(maxColumnSum, sum);
    }
    scale = maxColumnSum / (maxRowSum * maxRowSum);
    constraint = nullBasis(constraints);
    SimpleMatrix z = new SimpleMatrix(constraint);
    penalty = z.transpose().mult(new SimpleMatrix(rawPenalty)).mult(z).toArray2();
    for (int i = 0; i < penalty.length; i++) {
      for (int j = 0; j < i; j++) penalty[i][j] = penalty[j][i] = 0.5 * (penalty[i][j] + penalty[j][i]);
    }
  }

  /**
   * Validate dimensions without constructing or decomposing a potentially large basis.
   * @param k unconstrained requested dimension
   * @param uniqueCount number of distinct finite training predictors
   * @param basis cr or tp
   */
  public static void validateDimension(int k, int uniqueCount, String basis) {
    if (!"cr".equals(basis) && !"tp".equals(basis)) throw new IllegalArgumentException("Smooth basis must be cr or tp");
    int limit = "tp".equals(basis) ? Math.min(uniqueCount, 2000) : uniqueCount;
    if (k < 3 || k > limit) throw new IllegalArgumentException("Smooth k must be between 3 and unique predictor/knot limit " + limit);
  }

  /**
   * Construct a centered fitted smooth from its training predictor.
   * @param x finite training values
   * @param k dimension before constraints
   * @param basis cr or tp, both univariate
   * @return frozen basis and penalty
   */
  public static SmoothBasis fit(double[] x, int k, String basis) { return fit(x, k, basis, false); }

  /**
   * Construct a smooth with an additional linear constraint when a parametric term already spans it.
   * @param x finite training values
   * @param k dimension before constraints
   * @param basis cr or tp
   * @param constrainLinear whether to remove the already represented unpenalized linear direction
   * @return frozen basis and penalty
   */
  public static SmoothBasis fit(double[] x, int k, String basis, boolean constrainLinear) {
    if (x == null || x.length == 0) throw new IllegalArgumentException("Smooth predictor cannot be empty");
    for (double value : x) if (!Double.isFinite(value)) throw new IllegalArgumentException("Smooth predictor must be finite");
    double[] unique = Arrays.stream(x).map(value -> value == 0 ? 0 : value).sorted().distinct().toArray();
    validateDimension(k, unique.length, basis);
    return "cr".equals(basis) ? cubic(x, unique, k, constrainLinear) : thinPlate(x, unique, k, constrainLinear);
  }

  private static SmoothBasis cubic(double[] x, double[] unique, int k, boolean constrainLinear) {
    double[] knots = new double[k];
    for (int j = 0; j < k; j++) {
      double position = j * (unique.length - 1.0) / (k - 1.0);
      int lower = (int) Math.floor(position), upper = Math.min(unique.length - 1, lower + 1);
      knots[j] = unique[lower] + (position - lower) * (unique[upper] - unique[lower]);
    }
    double[][] difference = new double[k - 2][k], integral = new double[k - 2][k - 2];
    for (int i = 0; i < k - 2; i++) {
      double left = knots[i + 1] - knots[i], right = knots[i + 2] - knots[i + 1];
      difference[i][i] = 1 / left;
      difference[i][i + 1] = -1 / left - 1 / right;
      difference[i][i + 2] = 1 / right;
      integral[i][i] = (left + right) / 3;
      if (i + 1 < k - 2) integral[i][i + 1] = integral[i + 1][i] = right / 6;
    }
    SimpleMatrix d = new SimpleMatrix(difference), interior = new SimpleMatrix(integral).solve(d);
    double[][] second = new double[k][k];
    for (int i = 1; i < k - 1; i++) for (int j = 0; j < k; j++) second[i][j] = interior.get(i - 1, j);
    Evaluator evaluator = values -> cardinal(values, knots, second);
    return new SmoothBasis(knots, d.transpose().mult(interior).toArray2(), evaluator.evaluate(x), evaluator, x, constrainLinear);
  }

  /**
   * Select deterministic, evenly spaced unique order statistics, with a 2000-knot cap.
   * @param sortedUnique sorted finite unique training covariates
   * @return defensive selected knots; differs from R's seeded sampling above the cap
   */
  public static double[] selectThinPlateKnots(double[] sortedUnique) {
    if (sortedUnique == null || sortedUnique.length < 3) throw new IllegalArgumentException("At least three unique knots are required");
    for (int i = 0; i < sortedUnique.length; i++) {
      if (!Double.isFinite(sortedUnique[i]) || (i > 0 && sortedUnique[i] <= sortedUnique[i - 1])) {
        throw new IllegalArgumentException("Knots must be finite, sorted and unique");
      }
    }
    int count = Math.min(sortedUnique.length, 2000);
    double[] result = new double[count];
    for (int i = 0; i < count; i++) result[i] = sortedUnique[(int) Math.round(i * (sortedUnique.length - 1.0) / (count - 1.0))];
    return result;
  }

  private static SmoothBasis thinPlate(double[] x, double[] unique, int k, boolean constrainLinear) {
    double center = Arrays.stream(x).average().orElseThrow();
    double[] knots = selectThinPlateKnots(unique);
    int count = knots.length;
    double[] centered = new double[count];
    for (int i = 0; i < count; i++) centered[i] = knots[i] - center;
    double[][] e = new double[count][count];
    for (int i = 0; i < count; i++) for (int j = 0; j < i; j++) e[i][j] = e[j][i] = radial(centered[i] - centered[j]);
    SimpleMatrix u;
    if (count == k) u = SimpleMatrix.identity(k);
    else {
      var spectrum = new SimpleMatrix(e).eig();
      Integer[] order = new Integer[count];
      for (int i = 0; i < count; i++) order[i] = i;
      Arrays.sort(order, Comparator.comparingDouble((Integer i) -> -Math.abs(spectrum.getEigenvalue(i).getReal())));
      u = new SimpleMatrix(count, k);
      for (int j = 0; j < k; j++) {
        SimpleMatrix vector = spectrum.getEigenVector(order[j]);
        if (vector == null) throw new IllegalStateException("Thin-plate eigenproblem did not yield real eigenvectors");
        for (int i = 0; i < count; i++) u.set(i, j, vector.get(i));
      }
    }
    double[][] t = new double[k][2];
    for (int j = 0; j < k; j++) for (int i = 0; i < count; i++) {
      t[j][0] += u.get(i, j);
      t[j][1] += centered[i] * u.get(i, j);
    }
    SimpleMatrix radialMap = u.mult(new SimpleMatrix(nullBasis(t)));
    SimpleMatrix radialPenalty = radialMap.transpose().mult(new SimpleMatrix(e)).mult(radialMap);
    double[][] penalty = new double[k][k];
    for (int i = 0; i < k - 2; i++) for (int j = 0; j < k - 2; j++) penalty[i][j] = radialPenalty.get(i, j);
    double[][] mapping = radialMap.toArray2();
    double[][] rawDesign = evaluateThinPlate(x, centered, center, mapping, 1);
    double[] rms = new double[k];
    for (int j = 0; j < k; j++) {
      for (double[] row : rawDesign) rms[j] += row[j] * row[j];
      rms[j] = Math.sqrt(rms[j] / x.length);
      if (!(rms[j] > 0) || !Double.isFinite(rms[j])) throw new IllegalStateException("Thin-plate basis cannot be normalized");
      for (double[] row : rawDesign) row[j] /= rms[j];
    }
    for (int i = 0; i < k; i++) for (int j = 0; j < k; j++) penalty[i][j] /= rms[i] * rms[j];
    for (double[] row : mapping) for (int j = 0; j < k - 2; j++) row[j] /= rms[j];
    Evaluator evaluator = values -> evaluateThinPlate(values, centered, center, mapping, rms[k - 1]);
    return new SmoothBasis(knots, penalty, rawDesign, evaluator, x, constrainLinear);
  }

  private static double[][] evaluateThinPlate(double[] x, double[] knots, double center, double[][] mapping, double linearScale) {
    int k = mapping[0].length + 2;
    double[][] result = new double[x.length][k];
    for (int row = 0; row < x.length; row++) {
      double value = x[row] - center;
      if (!Double.isFinite(value)) throw new IllegalArgumentException("Thin-plate prediction value must be finite");
      for (int i = 0; i < knots.length; i++) {
        double weight = radial(value - knots[i]);
        for (int j = 0; j < k - 2; j++) result[row][j] += weight * mapping[i][j];
      }
      result[row][k - 2] = 1;
      result[row][k - 1] = value / linearScale;
    }
    return result;
  }

  private static double radial(double distance) { double r = Math.abs(distance); return r * r * r / 12; }

  private static double[][] nullBasis(double[][] constraints) {
    int k = constraints.length;
    var qr = LeastSquaresKernel.factorize(constraints);
    int rank = constraints[0].length;
    if (qr.getRank() != rank) throw new IllegalArgumentException("Smooth constraints are dependent");
    double[][] result = new double[k][k - rank];
    for (int j = rank; j < k; j++) {
      double[] unit = new double[k]; unit[j] = 1;
      double[] vector = qr.applyQ(unit);
      for (int i = 0; i < k; i++) result[i][j - rank] = vector[i];
    }
    return result;
  }

  /** @return constrained smooth-column count */
  public int getDimension() { return constraint[0].length; }
  /** @return structural curvature-penalty rank, independent of positive lambda */
  public int getRank() { return rank; }
  /** @return normalization factor computed before constraint absorption */
  public double getScale() { return scale; }
  /** @return defensive original-coordinate knot positions */
  public double[] getKnots() { return knots.clone(); }
  /** @return defensive raw constrained curvature penalty */
  public double[][] getPenalty() { return copy(penalty); }
  /**
   * Evaluate a frozen basis without rebuilding knots or constraints.
   * @param x finite prediction values
   * @return constrained design rows
   */
  public double[][] evaluate(double[] x) {
    if (x.length == 0) return new double[0][getDimension()];
    return new SimpleMatrix(evaluator.evaluate(x)).mult(new SimpleMatrix(constraint)).toArray2();
  }

  private static double[][] cardinal(double[] x, double[] knots, double[][] second) {
    int k = knots.length;
    double[][] result = new double[x.length][k];
    for (int row = 0; row < x.length; row++) {
      double value = x[row];
      if (!Double.isFinite(value)) throw new IllegalArgumentException("Smooth predictor must be finite");
      int interval = Arrays.binarySearch(knots, value);
      if (interval < 0) interval = -interval - 2;
      interval = Math.max(0, Math.min(k - 2, interval));
      double h = knots[interval + 1] - knots[interval];
      if (value < knots[0] || value > knots[k - 1]) {
        int endpoint = value < knots[0] ? 0 : k - 1;
        for (int j = 0; j < k; j++) {
          double slope = ((j == interval + 1 ? 1 : 0) - (j == interval ? 1 : 0)) / h;
          slope += value < knots[0] ? -h * second[1][j] / 6 : h * second[k - 2][j] / 6;
          result[row][j] = (j == endpoint ? 1 : 0) + (value - knots[endpoint]) * slope;
        }
      } else {
        double left = (knots[interval + 1] - value) / h;
        double right = (value - knots[interval]) / h;
        for (int j = 0; j < k; j++) {
          result[row][j] = (j == interval ? left : 0) + (j == interval + 1 ? right : 0)
              + h * h / 6 * ((left * left * left - left) * second[interval][j]
              + (right * right * right - right) * second[interval + 1][j]);
        }
      }
    }
    return result;
  }

  private static double[][] copy(double[][] values) {
    return Arrays.stream(values).map(double[]::clone).toArray(double[][]::new);
  }
}
