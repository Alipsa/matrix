package se.alipsa.matrix.smile.ml

import smile.clustering.*

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.SmileUtil

/**
 * Wrapper for Smile clustering algorithms providing a Matrix-friendly API.
 * Supports KMeans and DBSCAN clustering.
 */
class SmileCluster {

  private static final String CLUSTER_COLUMN = 'cluster'

  private final CentroidClustering<double[], double[]> centroidModel
  private final int[] clusterLabels
  private final String[] featureColumns
  private final int numClusters

  private SmileCluster(CentroidClustering<double[], double[]> centroidModel, int[] clusterLabels, String[] featureColumns, int numClusters) {
    this.centroidModel = centroidModel
    this.clusterLabels = clusterLabels
    this.featureColumns = featureColumns
    this.numClusters = numClusters
  }

  /**
   * Perform K-Means clustering.
   *
   * @param matrix the data to cluster
   * @param k the number of clusters
   * @return a SmileCluster with the clustering result
   */
  static SmileCluster kmeans(Matrix matrix, int k) {
    kmeans(matrix, k, 100)
  }

  /**
   * Perform K-Means clustering with specified max iterations.
   *
   * @param matrix the data to cluster
   * @param k the number of clusters
   * @param maxIter the maximum number of iterations
   * @return a SmileCluster with the clustering result
   */
  static SmileCluster kmeans(Matrix matrix, int k, int maxIter) {
    String[] featureColumns = matrix.columnNames() as String[]
    double[][] data = SmileUtil.matrixToArray(matrix)

    CentroidClustering<double[], double[]> model = KMeans.fit(data, k, maxIter)

    new SmileCluster(model, model.group(), featureColumns, k)
  }

  /**
   * Perform DBSCAN clustering (Density-Based Spatial Clustering).
   *
   * @param matrix the data to cluster
   * @param minPts the minimum number of points required in a neighborhood
   * @param radius the neighborhood radius
   * @return a SmileCluster with the clustering result
   */
  static SmileCluster dbscan(Matrix matrix, int minPts, double radius) {
    String[] featureColumns = matrix.columnNames() as String[]
    double[][] data = SmileUtil.matrixToArray(matrix)

    DBSCAN<double[]> model = DBSCAN.fit(data, minPts, radius)
    int[] labels = model.group()

    new SmileCluster(null, labels, featureColumns, model.k())
  }

  /**
   * Get the cluster labels for the training data.
   *
   * @return array of cluster labels (0-based, outliers may be -1 or MAX_VALUE for DBSCAN)
   */
  int[] getLabels() {
    clusterLabels
  }

  /**
   * Get the number of clusters.
   *
   * @return the number of clusters
   */
  int getNumClusters() {
    numClusters
  }

  /**
   * Get cluster labels as a list.
   *
   * @return list of cluster labels
   */
  List<Integer> getLabelsList() {
    List<Integer> result = new ArrayList<>(clusterLabels.length)
    for (int label : clusterLabels) {
      result.add(label)
    }
    result
  }

  /**
   * Add cluster labels to the original matrix.
   *
   * @param matrix the original training rows in original order (row count must match)
   * @throws IllegalArgumentException if row counts differ or 'cluster' is a trained feature
   * @return a copied Matrix with cluster annotation appended or replaced in place
   */
  Matrix addClusterColumn(Matrix matrix) {
    validateTrainingRows(matrix)
    if (featureColumns.contains(CLUSTER_COLUMN)) {
      throw new IllegalArgumentException("Output column 'cluster' is a trained feature; retrieve labels separately")
    }
    Matrix result = matrix.clone()
    result.putAt(CLUSTER_COLUMN, Integer, getLabelsList())
    result
  }

  /**
   * Predict cluster for new data points.
   * Note: Only available for centroid-based clustering (KMeans).
   *
   * @param matrix data with required features selected by name in training order; extras are ignored
   * @return array of cluster labels
   */
  int[] predict(Matrix matrix) {
    if (centroidModel == null) {
      throw new UnsupportedOperationException('Prediction is not supported for this clustering algorithm')
    }

    double[][] data = SmileUtil.matrixToArray(matrix, featureColumns)
    int[] predictions = new int[data.length]

    for (int i = 0; i < data.length; i++) {
      predictions[i] = centroidModel.predict(data[i])
    }

    predictions
  }

  /**
   * Get cluster centroids.
   * Only available for centroid-based clustering (KMeans).
   *
   * @return the cluster centroids
   * @throws UnsupportedOperationException if the algorithm does not produce centroids
   */
  double[][] getCentroids() {
    if (centroidModel == null) {
      throw new UnsupportedOperationException(
          'Centroids are not available for this clustering algorithm — only centroid-based methods (e.g. KMeans) support this')
    }
    centroidModel.centers()
  }

  /**
   * Get cluster centroids as a Matrix.
   * Only available for centroid-based clustering (KMeans).
   *
   * @return a Matrix containing the cluster centroids
   * @throws UnsupportedOperationException if the algorithm does not produce centroids
   */
  Matrix getCentroidsMatrix() {
    double[][] centroids = getCentroids()

    Map<String, List<?>> data = [:]
    for (int j = 0; j < featureColumns.length; j++) {
      List<Double> col = new ArrayList<>(centroids.length)
      for (int i = 0; i < centroids.length; i++) {
        col.add(centroids[i][j])
      }
      data.put(featureColumns[j], col)
    }

    List<Class<?>> types = []
    for (int i = 0; i < featureColumns.length; i++) {
      types.add(Double)
    }

    Matrix.builder()
        .data(data)
        .types(types)
        .build()
  }

  /**
   * Get the count of points in each cluster.
   *
   * @return a Matrix with cluster counts
   */
  Matrix clusterCounts() {
    Map<Integer, Integer> counts = [:]

    for (int label : clusterLabels) {
      counts.merge(label, 1) { old, v -> old + v }
    }

    List<Integer> clusters = new ArrayList<>(counts.keySet())
    clusters.sort()

    List<Integer> countList = []
    for (int cluster : clusters) {
      countList.add(counts.get(cluster))
    }

    Matrix.builder()
        .data(
            cluster: clusters,
            count: countList
        )
        .types([Integer, Integer])
        .build()
  }

  /**
   * Get the feature column names.
   */
  String[] getFeatureColumns() {
    featureColumns
  }

  /**
   * Get the silhouette coefficient (cluster quality metric).
   * Higher values indicate better-defined clusters.
   *
   * @param matrix training rows in original order; columns are selected by name
   * @return the silhouette coefficient (-1 to 1)
   */
  double silhouette(Matrix matrix) {
    validateTrainingRows(matrix)
    double[][] data = SmileUtil.matrixToArray(matrix, featureColumns)

    // Simple silhouette calculation
    Silhouette.score(data, clusterLabels)
  }

  // Helper methods

  private void validateTrainingRows(Matrix matrix) {
    if (matrix.rowCount() != clusterLabels.length) {
      throw new IllegalArgumentException(
          "Expected ${clusterLabels.length} training rows in original order, but found ${matrix.rowCount()}")
    }
  }

}
