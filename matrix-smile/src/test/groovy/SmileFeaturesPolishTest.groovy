import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.data.SmileFeatures

class SmileFeaturesPolishTest {

  @Test
  void testUnknownColumnsAcrossFeatureApis() {
    Matrix data = Matrix.builder().data(x: [1, 2], color: ['red', 'blue']).types(Integer, String).build()
    def label = SmileFeatures.labelEncoder().fit(data, 'color')
    def hot = SmileFeatures.oneHotEncoder().fit(data, 'color')
    List<Closure> calls = [
        { SmileFeatures.standardize(data, ['x', 'missing']) },
        { SmileFeatures.normalize(data, ['missing']) },
        { SmileFeatures.normalize(data, ['missing'], -1d, 1d) },
        { SmileFeatures.logTransform(data, ['missing']) },
        { SmileFeatures.sqrtTransform(data, ['missing']) },
        { SmileFeatures.powerTransform(data, ['missing'], 2) },
        { SmileFeatures.dropna(data, ['missing']) },
        { SmileFeatures.standardScaler().fit(data, ['missing']) },
        { SmileFeatures.minMaxScaler().fit(data, ['missing']) },
        { SmileFeatures.binning(data, 'missing', 2) },
        { SmileFeatures.binning(data, 'missing', [0d, 3d]) },
        { SmileFeatures.fillna(data, 'missing', 0) },
        { SmileFeatures.fillnaMean(data, 'missing') },
        { SmileFeatures.fillnaMedian(data, 'missing') },
        { SmileFeatures.labelEncoder().fit(data, 'missing') },
        { label.transform(data, 'missing') },
        { SmileFeatures.oneHotEncoder().fit(data, 'missing') },
        { hot.transform(data, 'missing') },
        { SmileFeatures.labelEncode(data, 'missing') },
        { SmileFeatures.labelEncode(data, ['color', 'missing']) },
        { SmileFeatures.oneHotEncode(data, 'missing') },
        { SmileFeatures.oneHotEncode(data, ['color', 'missing']) }
    ]
    calls.eachWithIndex { Closure call, int index ->
      def error = assertThrows(IllegalArgumentException, { call() }, "API ${index}")
      assertTrue(error.message.contains('missing'))
    }
  }

  @Test
  void testRequiredNullAndNullEntrySelections() {
    Matrix data = Matrix.builder().data(x: [1, 2]).types(Integer).build()
    List<Closure> calls = [
        { SmileFeatures.normalize(data, (List<String>) null, -1d, 1d) },
        { SmileFeatures.logTransform(data, (List<String>) null) },
        { SmileFeatures.sqrtTransform(data, (List<String>) null) },
        { SmileFeatures.powerTransform(data, null, 2) },
        { SmileFeatures.dropna(data, null) },
        { SmileFeatures.oneHotEncode(data, (List<String>) null) },
        { SmileFeatures.labelEncode(data, (List<String>) null) },
        { SmileFeatures.standardize(data, ['x', null]) }
    ]
    calls.each { Closure call ->
      assertThrows(IllegalArgumentException) { call() }
    }
    assertNotNull(SmileFeatures.standardize(data, (List<String>) null))
    assertNotNull(SmileFeatures.normalize(data, (List<String>) null))
    assertEquals([1, 2], SmileFeatures.dropna(data, []).column('x'))
  }

  @Test
  void testOneHotChainedNamesAndInputImmutability() {
    Matrix data = Matrix.builder().data(color: ['red', 'blue']).types(String).build()
    Matrix result = SmileFeatures.oneHotEncode(data, ['color', 'color_red'])
    assertTrue(result.columnNames().containsAll(['color_blue', 'color_red_0', 'color_red_1']))
    assertThrows(IllegalArgumentException) { SmileFeatures.oneHotEncode(data, ['color', 'missing']) }
    assertEquals(['color'], data.columnNames())
    assertEquals(['red', 'blue'], data.column('color'))
    assertThrows(IllegalStateException) { SmileFeatures.labelEncoder().transform(data, 'missing') }
    assertThrows(IllegalStateException) { SmileFeatures.oneHotEncoder().transform(data, 'missing') }
  }

  @Test
  void testOneHotUsesJavaCategoryEquality() {
    Matrix data = Matrix.builder().data(cat: [1.0, 1.00])
        .types(BigDecimal).build()
    Matrix result = SmileFeatures.oneHotEncode(data, 'cat')
    assertEquals([1, 0], result.column('cat_1.0'))
    assertEquals([0, 1], result.column('cat_1.00'))
  }

  @Test
  void testScalerRefitReplacesStateAtomically() {
    Matrix original = Matrix.builder().data(x: [1d, 3d], y: [10d, 20d]).types(Double, Double).build()
    Matrix invalid = Matrix.builder().data(x: [100d, 200d], y: [10d, 'abc']).types(Double, Object).build()
    [SmileFeatures.standardScaler(), SmileFeatures.minMaxScaler()].each { scaler ->
      scaler.fit(original, ['x'])
      List<?> before = scaler.transform(original).column('x').toList()
      assertThrows(NumberFormatException) { scaler.fit(invalid, ['x', 'y']) }
      assertEquals(before, scaler.transform(original).column('x'))
      scaler.fit(original, ['y'])
      assertEquals([1d, 3d], scaler.transform(original).column('x'))
      scaler.fit(original, ['x'])
      assertEquals([10d, 20d], scaler.transform(original).column('y'))
    }
    [SmileFeatures.standardScaler(), SmileFeatures.minMaxScaler()].each { scaler ->
      assertThrows(NumberFormatException) { scaler.fit(invalid, ['x', 'y']) }
      assertThrows(IllegalStateException) { scaler.transform(original) }
    }
  }

  @Test
  void testBinningRejectsInvalidCountsAndNonfiniteValues() {
    Matrix data = Matrix.builder().data(x: [1d, 2d, 3d]).types(Double).build()
    [0, -2].each { int bins -> assertThrows(IllegalArgumentException) { SmileFeatures.binning(data, 'x', bins) } }
    [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY].each { double invalid ->
      Matrix bad = Matrix.builder().data(x: [1d, invalid, 3d]).types(Double).build()
      def error = assertThrows(IllegalArgumentException) { SmileFeatures.binning(bad, 'x', 2) }
      assertTrue(error.message.contains('x') && error.message.contains('1'))
    }
    [[], [null, null]].each { List<?> values ->
      Matrix bad = Matrix.builder().data(x: values).types(Double).build()
      assertThrows(IllegalArgumentException) { SmileFeatures.binning(bad, 'x', 2) }
      assertThrows(IllegalArgumentException) { SmileFeatures.fillnaMedian(bad, 'x') }
    }
  }

  @Test
  void testBinningDegenerateAndMissingCharacterization() {
    Matrix data = Matrix.builder().data(x: [2d, null, 2d]).types(Double).build()
    assertEquals([0, null, 0], SmileFeatures.binning(data, 'x', 3).column('x'))
    Matrix range = Matrix.builder().data(x: [1d, null, 2d, 3d]).types(Double).build()
    assertEquals([0, null, 0, 0], SmileFeatures.binning(range, 'x', 1).column('x'))
    assertEquals([0, null, 1, 1], SmileFeatures.binning(range, 'x', 2).column('x'))
  }

  @Test
  void testBinningDecimalEdgesBelongToUpperBin() {
    List<Double> edges = [0d, 1.4d, 2.8d, 4.2d, 5.6d, 7d]
    Matrix data = Matrix.builder().data(x: edges).types(Double).build()
    assertEquals([0, 1, 2, 3, 4, 4], SmileFeatures.binning(data, 'x', 5).column('x'))
    List<Double> neighbors = [0d]
    edges[1..4].each { double edge -> neighbors.addAll([Math.nextDown(edge), edge, Math.nextUp(edge)]) }
    neighbors.add(7d)
    Matrix adjacent = Matrix.builder().data(x: neighbors).types(Double).build()
    assertEquals([0, 0, 1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 4, 4],
        SmileFeatures.binning(adjacent, 'x', 5).column('x'))
    assertEquals(edges, data.column('x'))
  }

  @Test
  void testBinningHandlesOverflowingRangeAndSubnormalBoundaries() {
    double large = Double.MAX_VALUE
    Matrix wide = Matrix.builder().data(x: [-large, -large / 2d, 0d, large / 2d, large, null])
        .types(Double).build()
    assertEquals([0, 1, 2, 3, 3, null], SmileFeatures.binning(wide, 'x', 4).column('x'))
    double tiny = Double.MIN_VALUE
    Matrix narrow = Matrix.builder().data(x: [0d, tiny, 2d * tiny, null]).types(Double).build()
    assertEquals([0, 1, 1, null], SmileFeatures.binning(narrow, 'x', 2).column('x'))
    assertEquals([0, 2, 4, null], SmileFeatures.binning(narrow, 'x', 5).column('x'))
    assertEquals([-large, -large / 2d, 0d, large / 2d, large, null], wide.column('x'))
  }

}
