package se.alipsa.matrix.stats.regression;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.TreeSet;
import org.ejml.simple.SimpleMatrix;

/**
 * Internal immutable univariate local-regression surface. Grid rules follow R 4.6.2
 * loessc/loessf (Cleveland, Grosse and Shyu): breadth-first median splitting and cubic Hermite blending.
 */
public final class LoessSurface {
  private final double[] x, y, weights;
  private final int degree, neighbors, cellSize;
  private final boolean interpolate;
  private final double[] vertices, values, slopes;
  private boolean vertexCapReached;
  private record Cell(int lower, int upper, double left, double right) {}

  /**
   * Freeze observations/options and construct an optional interpolation grid.
   * @param predictors finite univariate training values
   * @param response finite aligned responses
   * @param weights finite nonnegative aligned weights, including zero-weight domain extrema
   * @param span neighborhood fraction in (0,1]
   * @param degree polynomial degree, one or two
   * @param interpolate whether to build the interpolated surface
   * @param cell positive grid cell multiplier, normally 0.2
   */
  public LoessSurface(double[] predictors, double[] response, double[] weights, double span,
      int degree, boolean interpolate, double cell) {
    if (predictors.length == 0 || predictors.length != response.length || weights.length != response.length) {
      throw new IllegalArgumentException("Loess requires nonempty aligned predictor, response and weight arrays");
    }
    this.degree = degree;
    this.interpolate = interpolate;
    int n = predictors.length;
    neighbors = Math.min(n, (int) Math.floor(n * span + 1e-5));
    cellSize = (int) Math.floor(n * span * cell);
    if (neighbors <= 0) throw new IllegalArgumentException("Loess span is too small for this sample");
    Integer[] order = new Integer[n];
    for (int i = 0; i < n; i++) order[i] = i;
    Arrays.sort(order, Comparator.comparingDouble(i -> predictors[i]));
    x = new double[n]; y = new double[n]; this.weights = new double[n];
    double totalWeight = 0;
    for (int i = 0; i < n; i++) {
      int original = order[i];
      x[i] = predictors[original]; y[i] = response[original]; this.weights[i] = weights[original];
      if (!Double.isFinite(x[i]) || !Double.isFinite(y[i]) || !Double.isFinite(this.weights[i]) || this.weights[i] < 0) {
        throw new IllegalArgumentException("Loess requires finite input and nonnegative weights");
      }
      totalWeight += this.weights[i];
    }
    if (totalWeight <= 0 || x[0] == x[n - 1]) {
      throw new IllegalArgumentException("Loess requires positive total weight and a varying predictor");
    }
    vertices = interpolate ? buildVertices() : new double[0];
    values = new double[vertices.length]; slopes = new double[vertices.length];
    for (int i = 0; i < vertices.length; i++) {
      double[] fit = local(vertices[i]);
      values[i] = fit[0]; slopes[i] = fit[1];
    }
  }

  /** @return defensive sorted grid vertices, empty for direct mode */
  public double[] getVertices() { return vertices.clone(); }

  /** @return whether the fixed R-compatible cell/vertex budget stopped further splitting */
  public boolean isVertexCapReached() { return vertexCapReached; }

  /** @return target leaf observation count, including zero for tiny cells */
  public int getCellSize() { return cellSize; }

  /**
   * Predict one response, preserving the public training-range restriction of R's predLoess.
   * @param target finite predictor value
   * @return prediction, null outside the inclusive training range in interpolated mode
   */
  public Double predict(double target) {
    if (!Double.isFinite(target)) throw new IllegalArgumentException("Loess prediction value must be finite");
    if (!interpolate) return local(target)[0];
    if (target < x[0] || target > x[x.length - 1]) return null;
    int index = Arrays.binarySearch(vertices, target);
    if (index >= 0) return values[index];
    int right = -index - 1, left = right - 1;
    double width = vertices[right] - vertices[left];
    double h = (target - vertices[left]) / width;
    double complement = 1 - h;
    return complement * complement * (1 + 2 * h) * values[left] + h * h * (3 - 2 * h) * values[right]
        + width * (h * complement * complement * slopes[left] + h * h * (h - 1) * slopes[right]);
  }

  private double[] buildVertices() {
    int n = x.length, budget = Math.max(200, n), cells = 1;
    double margin = 0.005 * Math.max(x[n - 1] - x[0], 1e-10 * Math.max(Math.abs(x[0]), Math.abs(x[n - 1])) + 1e-30);
    double lower = x[0] - margin, upper = x[n - 1] + margin;
    if (!Double.isFinite(lower) || !Double.isFinite(upper) || lower >= upper) {
      throw new IllegalArgumentException("Loess predictor range cannot form a finite interpolation box");
    }
    TreeSet<Double> grid = new TreeSet<>();
    grid.add(lower); grid.add(upper);
    ArrayDeque<Cell> queue = new ArrayDeque<>();
    queue.add(new Cell(0, n - 1, lower, upper));
    while (!queue.isEmpty()) {
      Cell node = queue.removeFirst();
      if (node.upper - node.lower + 1 <= cellSize || node.left == node.right) continue;
      if (cells + 2 > budget || grid.size() + 1 > budget) { vertexCapReached = true; continue; }
      int middle = (node.lower + node.upper) / 2;
      int split = middle;
      int offset = 0;
      while (middle + offset < node.upper && middle + offset >= node.lower) {
        int candidate = middle + offset;
        if (x[candidate] != x[candidate + 1]) { split = candidate; break; }
        offset = -offset;
        if (offset >= 0) offset++;
      }
      double point = x[split];
      if (point == node.left || point == node.right) continue;
      grid.add(point);
      cells += 2;
      queue.add(new Cell(node.lower, split, node.left, point));
      queue.add(new Cell(split + 1, node.upper, point, node.right));
    }
    return grid.stream().mapToDouble(Double::doubleValue).toArray();
  }

  private double[] local(double target) {
    int center = Arrays.binarySearch(x, target);
    if (center < 0) center = -center - 1;
    int left = center - 1, right = center;
    for (int chosen = 0; chosen < neighbors; chosen++) {
      if (left < 0) right++;
      else if (right >= x.length || Math.abs(x[left] - target) <= Math.abs(x[right] - target)) left--;
      else right++;
    }
    int lower = left + 1;
    double radius = Math.max(Math.abs(x[lower] - target), Math.abs(x[right - 1] - target));
    if (!(radius > 0) || !Double.isFinite(radius)) {
      throw new IllegalArgumentException("Loess neighborhood has zero or nonfinite width; increase span or distinct predictor values");
    }
    int columns = degree + 1;
    double[][] design = new double[neighbors][columns];
    double[] response = new double[neighbors], norms = new double[columns];
    for (int row = 0; row < neighbors; row++) {
      int source = lower + row;
      double z = (x[source] - target) / radius;
      double weight = Math.max(0, 1 - Math.pow(Math.abs(z), 3));
      weight = Math.sqrt(weights[source] * weight * weight * weight);
      double value = weight;
      for (int column = 0; column < columns; column++) {
        design[row][column] = value;
        norms[column] = Math.hypot(norms[column], value);
        value *= z;
      }
      response[row] = weight * y[source];
    }
    if (norms[0] == 0) throw new IllegalArgumentException("Loess neighborhood contains no positive effective weights");
    for (int column = 0; column < columns; column++) {
      if (norms[column] == 0) norms[column] = 1;
      for (int row = 0; row < neighbors; row++) design[row][column] /= norms[column];
    }
    var svd = new SimpleMatrix(design).svd(true);
    SimpleMatrix u = svd.getU(), v = svd.getV(), singular = svd.getW();
    double cutoff = singular.get(0, 0) * 100 * Math.ulp(1.0);
    double[] beta = new double[columns];
    for (int direction = 0; direction < Math.min(neighbors, columns); direction++) {
      double value = singular.get(direction, direction);
      if (value <= cutoff) continue;
      double projected = 0;
      for (int row = 0; row < neighbors; row++) projected += u.get(row, direction) * response[row];
      projected /= value;
      for (int column = 0; column < columns; column++) beta[column] += v.get(column, direction) * projected / norms[column];
    }
    double slope = beta[1] / radius;
    if (!Double.isFinite(beta[0]) || !Double.isFinite(slope)) {
      throw new IllegalStateException("Loess local fit is not finite at this numerical scale");
    }
    return new double[] {beta[0], slope};
  }
}
