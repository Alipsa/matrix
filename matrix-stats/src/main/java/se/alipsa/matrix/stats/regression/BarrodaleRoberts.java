package se.alipsa.matrix.stats.regression;

import java.util.Comparator;
import java.util.PriorityQueue;
import se.alipsa.matrix.stats.util.LeastSquaresKernel;

/**
 * Internal O(n p) tableau implementing the two-stage Barrodale-Roberts L1 simplex.
 * Asymmetric quantile costs follow Koenker and d'Orey (1987), AS 229.
 * Supports fixed-tau fitting, without inferential intervals or a solution path.
 */
public final class BarrodaleRoberts {
  private static final double TOLERANCE = Math.pow(Math.ulp(1.0), 2.0 / 3.0);
  private final int n, p, rhs, auxiliary, ids, costs, baseCosts, derivatives, columnIds;
  private final double[][] table;
  private int firstColumn = 1, firstResidual = 1, pivots;
  private record Candidate(int row, double ratio) {}

  private BarrodaleRoberts(double[] response, double[][] design, double tau) {
    n = response.length;
    p = design[0].length;
    rhs = p + 1;
    auxiliary = p + 3;
    ids = p + 4;
    costs = n + 1;
    baseCosts = n + 2;
    derivatives = n + 3;
    columnIds = n + 4;
    table = new double[n + 5][p + 5];
    table[baseCosts][rhs] = 1;
    for (int row = 1; row <= n; row++) {
      double sign = response[row - 1] < 0 ? -1 : 1;
      for (int column = 1; column <= p; column++) table[row][column] = sign * design[row - 1][column - 1];
      table[row][rhs] = sign * response[row - 1];
      table[row][p + 2] = table[row][rhs];
      table[row][ids] = sign * (p + row);
    }
    for (int column = 1; column <= p; column++) {
      table[columnIds][column] = column;
      for (int row = 1; row <= n; row++) {
        double sign = Math.copySign(1, table[row][ids]);
        table[baseCosts][column] += table[row][column] * (1 - sign);
        table[derivatives][column] += 2 * table[row][column] * sign;
      }
      table[costs][column] = table[baseCosts][column] + tau * table[derivatives][column];
    }
  }

  /**
   * Fit a finite full-rank quantile design with any intercept supplied by the caller.
   * @param response observed responses
   * @param design rectangular predictors in coefficient order
   * @param tau quantile strictly between zero and one
   * @return fitted coefficients in input-column order
   */
  public static double[] fit(double[] response, double[][] design, double tau) {
    if (response == null || design == null || design.length == 0 || response.length != design.length
        || !Double.isFinite(tau) || tau <= 0 || tau >= 1) {
      throw new IllegalArgumentException("Quantile fitting requires aligned finite input and 0 < tau < 1");
    }
    for (double value : response) if (!Double.isFinite(value)) throw new IllegalArgumentException("Quantile response must be finite");
    if (LeastSquaresKernel.factorize(design).getRank() != design[0].length) {
      throw new IllegalArgumentException("Quantile design must have full rank; aliased predictors are unsupported");
    }
    // The tableau uses absolute pivot tolerances; remove predictor units first.
    int columns = design[0].length;
    double[] scales = new double[columns];
    for (double[] row : design) for (int j = 0; j < columns; j++) scales[j] = Math.max(scales[j], Math.abs(row[j]));
    double[][] normalized = new double[design.length][columns];
    for (int i = 0; i < design.length; i++) for (int j = 0; j < columns; j++) normalized[i][j] = design[i][j] / scales[j];
    double[] coefficients = new BarrodaleRoberts(response, normalized, tau).solve();
    for (int j = 0; j < columns; j++) coefficients[j] /= scales[j];
    for (double value : coefficients) if (!Double.isFinite(value)) throw new IllegalStateException("Nonfinite quantile coefficient after rescaling");
    return coefficients;
  }

  private double[] solve() {
    int established = 0;
    while (established + firstColumn < p + 1) {
      int column = chooseColumn(true);
      if (column < 0) throw new IllegalArgumentException("Quantile design is numerically rank deficient");
      if (table[costs][column] < 0) reverseColumn(column, false);
      int row = leavingRow(column);
      if (row < 0) {
        swapColumns(firstColumn++, column);
      } else {
        pivot(row, column);
        established++;
        firstResidual++;
        double[] saved = table[row];
        table[row] = table[established];
        table[established] = saved;
      }
    }
    while (true) {
      int column = chooseColumn(false);
      if (column < 0) break;
      if (table[costs][column] <= 0) reverseColumn(column, true);
      int row = leavingRow(column);
      if (row < 0) throw new IllegalStateException("Quantile simplex could not find a bounded improving step");
      pivot(row, column);
    }
    double[] coefficients = new double[p];
    for (int row = 1; row < firstResidual; row++) {
      int index = (int) Math.abs(table[row][ids]);
      if (index <= p) coefficients[index - 1] = Math.copySign(1, table[row][ids]) * table[row][rhs];
    }
    for (double value : coefficients) if (!Double.isFinite(value)) throw new IllegalStateException("Nonfinite quantile coefficient");
    return coefficients;
  }

  private int chooseColumn(boolean firstStage) {
    double maximum = firstStage ? -1 : TOLERANCE;
    int selected = -1;
    for (int column = firstColumn; column <= p; column++) {
      if (firstStage && Math.abs(table[columnIds][column]) > p) continue;
      double cost = table[costs][column];
      if (firstStage) cost = Math.abs(cost);
      else if (cost < 0) {
        if (cost > -2) continue;
        cost = -cost - 2;
      }
      if (cost > maximum) { maximum = cost; selected = column; }
    }
    return selected;
  }

  private void reverseColumn(int column, boolean oppositeResidual) {
    for (int row = 1; row <= columnIds; row++) table[row][column] = -table[row][column];
    if (oppositeResidual) { table[costs][column] -= 2; table[baseCosts][column] -= 2; }
  }

  private int leavingRow(int column) {
    PriorityQueue<Candidate> candidates = new PriorityQueue<>(Comparator.comparingDouble(Candidate::ratio).thenComparingInt(Candidate::row));
    for (int row = firstResidual; row <= n; row++) {
      double value = table[row][column];
      if (value > TOLERANCE) candidates.add(new Candidate(row, table[row][rhs] / value));
    }
    while (!candidates.isEmpty()) {
      int row = candidates.remove().row();
      if (table[costs][column] - 2 * table[row][column] <= TOLERANCE) return row;
      for (int j = firstColumn; j <= auxiliary; j++) {
        double value = table[row][j];
        table[costs][j] -= 2 * value;
        table[baseCosts][j] -= 2 * value;
        table[row][j] = -value;
      }
      table[row][ids] = -table[row][ids];
    }
    return -1;
  }

  private void pivot(int row, int column) {
    if (++pivots > Math.max(10000L, 100L * (n + p))) throw new IllegalStateException("Quantile simplex exceeded its pivot budget");
    double pivot = table[row][column];
    for (int j = firstColumn; j <= auxiliary; j++) if (j != column) table[row][j] /= pivot;
    for (int i = 1; i <= derivatives; i++) {
      if (i == row) continue;
      double value = table[i][column];
      for (int j = firstColumn; j <= auxiliary; j++) if (j != column) table[i][j] -= value * table[row][j];
      table[i][column] = -value / pivot;
    }
    table[row][column] = 1 / pivot;
    double id = table[row][ids];
    table[row][ids] = table[columnIds][column];
    table[columnIds][column] = id;
  }

  private void swapColumns(int left, int right) {
    for (int row = 1; row <= columnIds; row++) {
      double value = table[row][left]; table[row][left] = table[row][right]; table[row][right] = value;
    }
  }
}
