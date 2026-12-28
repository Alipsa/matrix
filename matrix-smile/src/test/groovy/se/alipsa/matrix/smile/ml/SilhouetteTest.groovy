package se.alipsa.matrix.smile.ml

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

class SilhouetteTest {

  @Test
  void testCoincidentPointsSingleClusterAndAllNoise() {
    double[][] data = [[0d], [0d], [0d], [0d]] as double[][]
    assertEquals(0d, Silhouette.score(data, [0, 0, 1, 1] as int[]))
    assertEquals(0d, Silhouette.score(data, [0, 0, 0, 0] as int[]))
    assertEquals(0d, Silhouette.score(data, [Integer.MAX_VALUE] * 4 as int[]))
  }

  @Test
  void testNoiseDoesNotContributeToMean() {
    double[][] data = [[0d], [1d], [10d], [1000d]] as double[][]
    assertEquals((0.9d + 8d / 9d) / 3d,
        Silhouette.score(data, [0, 0, 1, Integer.MAX_VALUE] as int[]), 1e-12d)
  }

  @Test
  void testSparseClusterLabelsAndReusableBufferDoNotMixPointSums() {
    double[][] data = [[0d], [1d], [10d], [11d], [20d], [21d], [1000d], [2000d]] as double[][]
    int[] labels = [42, 42, 99, 99, 15, 15, -1, Integer.MAX_VALUE] as int[]
    int[] before = labels.clone()
    double expected = (2d * (1d - 1d / 10.5d) + 4d * (1d - 1d / 9.5d)) / 6d
    assertEquals(expected, Silhouette.score(data, labels), 1e-12d)
    assertArrayEquals(before, labels)
  }

}
