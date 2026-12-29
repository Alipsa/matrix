import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.SmileUtil
import se.alipsa.matrix.smile.data.SmileData
import se.alipsa.matrix.smile.ml.SmileClassifier
import se.alipsa.matrix.smile.ml.SmileCluster
import se.alipsa.matrix.smile.ml.SmileDimensionality
import se.alipsa.matrix.smile.ml.SmileRegression

class SmileModelPolishTest {

  private static Matrix points() {
    Matrix.builder().data(x: [0d, 0.1d, 0.2d, 10d, 10.1d, 10.2d],
        y: [10d, 10.2d, 10.1d, 0d, 0.1d, 0.2d]).types(Double, Double).build()
  }

  @Test
  void testKmeansAndPcaBindFeaturesByName() {
    Matrix data = points()
    Matrix reversed = data.select('y', 'x')
    Matrix extra = reversed.clone()
    extra.addColumn('unused', String, ['a'] * data.rowCount())
    def cluster = SmileCluster.kmeans(data, 2)
    assertArrayEquals(cluster.predict(data), cluster.predict(reversed))
    assertArrayEquals(cluster.predict(data), cluster.predict(extra))
    assertEquals(cluster.silhouette(data), cluster.silhouette(reversed), 1e-12d)
    [SmileDimensionality.pca(data, 1), SmileDimensionality.pcaCorrelation(data, 1),
        SmileDimensionality.pcaByVariance(data, 0.9d)].each { pca ->
      double[][] expected = pca.transformValues(data)
      [reversed, extra].each { Matrix input ->
        double[][] actual = pca.transformValues(input)
        expected.eachWithIndex { double[] row, int i -> assertArrayEquals(row, actual[i], 1e-12d) }
        assertEquals(pca.transform(data).column('PC1'), pca.transform(input).column('PC1'))
      }
      assertThrows(IllegalArgumentException) { pca.transform(data.select('x')) }
      assertThrows(IllegalArgumentException) { pca.transformValues(data.select('x')) }
    }
    assertThrows(IllegalArgumentException) { cluster.predict(data.select('x')) }
    Matrix missing = data.clone()
    missing.column('x')[0] = null
    assertThrows(IllegalArgumentException) { cluster.predict(missing) }
    assertThrows(IllegalArgumentException) { SmileDimensionality.pca(data, 1).transform(missing) }
    assertThrows(IllegalArgumentException) { cluster.silhouette(data.top(2)) }
  }

  @Test
  void testClassifierEvaluationIncludesUnobservedClasses() {
    Matrix train = Matrix.builder()
        .data(x: (0..<30).collect { it as double },
            target: (0..<30).collect { it < 10 ? 'A' : it < 20 ? 'B' : 'C' })
        .types(Double, String).build()
    def classifier = SmileClassifier.decisionTree(train, 'target')
    [train.top(5), train.top(15)].each { Matrix test ->
      Matrix counts = classifier.confusionMatrix(test)
      Matrix metrics = classifier.evaluate(test)
      assertEquals(3, counts.rowCount())
      assertEquals(['actual', 'pred_A', 'pred_B', 'pred_C'], counts.columnNames())
      assertEquals(3, metrics.rowCount())
      assertEquals(0, metrics.column('support')[2])
      assertEquals(0d, metrics.column('recall')[2])
      assertEquals([0, 0, 0], counts.column('pred_C'))
    }
    Matrix mislabelled = Matrix.builder().data(x: [25d], target: ['A']).types(Double, String).build()
    Matrix counts = classifier.confusionMatrix(mislabelled)
    assertEquals([1, 0, 0], counts.column('pred_C'))
    assertEquals([1, 0, 0], classifier.evaluate(mislabelled).column('support'))
    assertEquals(['x'], SmileUtil.extractFeatureColumns(train, 'target').toList())
  }

  @Test
  void testSingletonSilhouetteHasZeroContribution() {
    Matrix data = Matrix.builder().data(x: [0d, 1d, 10d]).types(Double).build()
    def model = SmileCluster.kmeans(data, 2)
    assertEquals(model.labels[0], model.labels[1])
    assertNotEquals(model.labels[0], model.labels[2])
    assertEquals((0.9d + 8d / 9d) / 3d, model.silhouette(data), 1e-12d)
    Matrix identical = Matrix.builder().data(x: [0d, 0d, 0d]).types(Double).build()
    assertEquals(0d, model.silhouette(identical), 1e-12d)
    def noise = SmileCluster.dbscan(data, 2, 0.01d)
    assertEquals(0d, noise.silhouette(data), 1e-12d)
  }

  @Test
  void testSplitsRejectEmptyTrainingAndNonfiniteRatios() {
    Matrix data = points()
    assertThrows(IllegalArgumentException) { SmileData.trainTestSplit(data.top(2), 0.99d, false) }
    Matrix ten = Matrix.builder().data(x: (0..<10).toList()).types(Integer).build()
    assertEquals(1, SmileData.trainTestSplit(ten, 0.9d, false)[0].rowCount())
    Matrix labelled = Matrix.builder().data(x: [1, 2, 3, 4], label: ['A', 'A', 'B', 'B'])
        .types(Integer, String).build()
    [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY].each { double ratio ->
      assertThrows(IllegalArgumentException) { SmileData.trainTestSplit(labelled, ratio) }
      assertThrows(IllegalArgumentException) { SmileData.trainTestSplit(labelled, ratio, true, 42L) }
      assertThrows(IllegalArgumentException) { SmileData.trainTestSplit([testRatio: ratio], labelled) }
      assertThrows(IllegalArgumentException) { SmileData.stratifiedSplit(labelled, 'label', ratio) }
      assertThrows(IllegalArgumentException) { SmileData.stratifiedSplit(labelled, 'label', ratio, 42L) }
    }
  }

  @Test
  void testOutputColumnsReplaceAnnotationsAndRejectModelNames() {
    Matrix train = Matrix.builder().data(x: (0..<30).collect { it as double },
        target: (0..<30).collect { it < 15 ? 'A' : 'B' }).types(Double, String).build()
    def classifier = SmileClassifier.decisionTree(train, 'target')
    Matrix annotated = train.clone().withMatrixName('annotated')
    annotated.addColumn('prediction', Integer, [0] * train.rowCount())
    Matrix result = classifier.predict(annotated)
    assertEquals(annotated.columnNames(), result.columnNames())
    assertEquals(String, result.type(result.columnNames().indexOf('prediction')))
    assertEquals('annotated', result.matrixName)
    assertEquals(result.column('prediction'), classifier.predict(result).column('prediction'))
    assertEquals([0] * train.rowCount(), annotated.column('prediction'))
    Matrix targetNamedPrediction = train.clone().rename('target', 'prediction')
    def classifierTargetCollision = SmileClassifier.decisionTree(targetNamedPrediction, 'prediction')
    assertThrows(IllegalArgumentException) { classifierTargetCollision.predict(targetNamedPrediction) }
    Matrix protectedTrain = train.clone()
    protectedTrain.addColumn('prediction', Double, (0..<30).collect { it as double })
    def protectedClassifier = SmileClassifier.decisionTree(protectedTrain, 'target')
    assertThrows(IllegalArgumentException) { protectedClassifier.predict(protectedTrain) }
    assertEquals(30, protectedClassifier.predictLabels(protectedTrain).size())

    Matrix regressionData = Matrix.builder().data(x: [0d, 1d, 2d, 3d, 4d, 5d],
        target: [0.1d, 2d, 4d, 6d, 8d, 10d]).types(Double, Double).build()
    def regression = SmileRegression.ols(regressionData, 'target')
    Matrix oldPrediction = regressionData.clone()
    oldPrediction.addColumn('prediction', String, ['old'] * regressionData.rowCount())
    assertEquals(Double, regression.predict(oldPrediction).type(2))
    assertEquals(['old'] * regressionData.rowCount(), oldPrediction.column('prediction'))
    Matrix regressionFeature = regressionData.clone()
    regressionFeature.addColumn('prediction', Double, [0d, 1d, 4d, 9d, 16d, 25d])
    def regressionFeatureCollision = SmileRegression.ols(regressionFeature, 'target')
    assertThrows(IllegalArgumentException) { regressionFeatureCollision.predict(regressionFeature) }
    assertEquals(6, regressionFeatureCollision.predictValues(regressionFeature).length)
    def targetCollision = SmileRegression.ols(regressionData.clone().rename('target', 'prediction'), 'prediction')
    assertThrows(IllegalArgumentException) { targetCollision.predict(regressionData) }
  }

  @Test
  void testClusterAnnotationValidatesCountsAndProtectedNames() {
    Matrix data = points()
    [SmileCluster.kmeans(data, 2), SmileCluster.dbscan(data, 2, 0.5d)].each { cluster ->
      Matrix annotated = data.clone()
      annotated.addColumn('cluster', String, ['old'] * data.rowCount())
      Matrix result = cluster.addClusterColumn(annotated)
      assertEquals(3, result.columnCount())
      assertEquals(Integer, result.type(2))
      assertEquals(['old'] * data.rowCount(), annotated.column('cluster'))
      assertEquals(result.column('cluster'), cluster.addClusterColumn(result).column('cluster'))
      assertThrows(IllegalArgumentException) { cluster.addClusterColumn(data.top(2)) }
      assertThrows(IllegalArgumentException) { cluster.addClusterColumn(data.clone().addRows(data.rowList())) }
    }
    Matrix protectedData = data.clone().rename('x', 'cluster')
    [SmileCluster.kmeans(protectedData, 2), SmileCluster.dbscan(protectedData, 2, 0.5d)].each { cluster ->
      assertThrows(IllegalArgumentException) { cluster.addClusterColumn(protectedData) }
    }
  }

  @Test
  void testPcaByVarianceRetainsEnoughComponents() {
    Matrix balanced = Matrix.builder().data(x: [-1d, -1d, 1d, 1d], y: [-1d, 1d, -1d, 1d])
        .types(Double, Double).build()
    assertEquals(1, SmileDimensionality.pcaByVariance(balanced, 0.4d).numComponents)
    assertEquals(2, SmileDimensionality.pcaByVariance(balanced, 0.9d).numComponents)
    assertEquals(2, SmileDimensionality.pcaByVariance(balanced, 1d).numComponents)
  }

}
