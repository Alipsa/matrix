package se.alipsa.matrix.smile.ml

import groovy.transform.PackageScope

/** Internal silhouette calculation excluding noise and counting singletons as zero. */
@PackageScope
class Silhouette {

  private static final double ZERO = 0.0d

  /**
   * Score points with corresponding labels; negative/MAX_VALUE labels are noise.
   * @param data points in label order
   * @param labels one cluster label per point
   * @return mean silhouette with singleton and zero-distance contributions of zero
   */
  static double score(double[][] data, int[] labels) {
    Map<Integer, Integer> indices = [:]
    int[] rowClusters = new int[labels.length]
    Arrays.fill(rowClusters, -1)
    for (int row = 0; row < labels.length; row++) {
      int label = labels[row]
      if (label >= 0 && label < Integer.MAX_VALUE) {
        Integer index = indices[label]
        if (index == null) {
          index = indices.size()
          indices[label] = index
        }
        rowClusters[row] = index
      }
    }
    int clusterCount = indices.size()
    if (clusterCount < 2) { return ZERO }
    int[] counts = new int[clusterCount]
    int valid = 0
    for (int cluster : rowClusters) {
      if (cluster >= 0) {
        counts[cluster]++
        valid++
      }
    }
    double[] sums = new double[clusterCount]
    double total = ZERO
    for (int i = 0; i < data.length; i++) {
      int own = rowClusters[i]
      if (own < 0 || counts[own] == 1) { continue }
      Arrays.fill(sums, ZERO)
      for (int j = 0; j < data.length; j++) {
        int other = rowClusters[j]
        if (j != i && other >= 0) {
          sums[other] += distance(data[i], data[j])
        }
      }
      double a = sums[own] / (counts[own] - 1)
      double b = Double.POSITIVE_INFINITY
      for (int cluster = 0; cluster < counts.length; cluster++) {
        if (cluster != own) {
          b = Math.min(b, sums[cluster] / counts[cluster])
        }
      }
      double denominator = Math.max(a, b)
      if (denominator > ZERO) {
        total += (b - a) / denominator
      }
    }
    valid > 0 ? total / valid : ZERO
  }

  private static double distance(double[] a, double[] b) {
    double sum = ZERO
    for (int i = 0; i < a.length; i++) {
      double delta = a[i] - b[i]
      sum += delta * delta
    }
    Math.sqrt(sum)
  }

}
