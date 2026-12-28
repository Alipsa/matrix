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
    labels.each { int label ->
      if (label >= 0 && label < Integer.MAX_VALUE && !indices.containsKey(label)) {
        indices[label] = indices.size()
      }
    }
    if (indices.size() < 2) { return ZERO }
    int[] counts = new int[indices.size()]
    int valid = 0
    labels.each { int label ->
      Integer index = indices[label]
      if (index != null) {
        counts[index]++
        valid++
      }
    }
    double total = ZERO
    for (int i = 0; i < data.length; i++) {
      Integer own = indices[labels[i]]
      if (own == null || counts[own] == 1) { continue }
      double[] sums = new double[indices.size()]
      for (int j = 0; j < data.length; j++) {
        Integer other = indices[labels[j]]
        if (j != i && other != null) {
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
