package charm.render.stat

import static org.junit.jupiter.api.Assertions.assertThrows

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.position.StackPosition
import se.alipsa.matrix.charm.render.stat.*

class PolishStatTest {

  @Test
  void countedSeriesAndCategoriesHaveStableIdentity() {
    def data = [new LayerData(x: 1, fill: 'a'), new LayerData(x: '1', fill: 'b'),
                new LayerData(x: 'B', fill: 'b'), new LayerData(x: 'B', fill: 'a')]
    def result = CountStat.compute(layer(CharmStatType.COUNT), data)
    assert result*.fill == ['a', 'b', 'a', 'b']
    assert result*.y == [1, 1, 1, 1]
    assert result[0].x.is(result[1].x)
    assert result.every { it.group == null }
    def stacked = StackPosition.compute(layer(CharmStatType.COUNT), result)
    assert stacked*.ymin == [0, 1, 0, 1]
    def categories = CountStat.compute(layer(CharmStatType.COUNT),
        [0, false, '', null, 1, '1', 1.0G].collect { new LayerData(x: it) })
    assert categories*.y == [1, 1, 1, 2, 1]
    assert categories*.y.sum() == 6
  }

  @Test
  void compositeInferenceAndExplicitGroupsKeepPublicValues() {
    def data = [new LayerData(x: 'A', color: 'c', fill: 'x'),
                new LayerData(x: 'A', color: 'c', fill: 'y'),
                new LayerData(x: 'A', group: '__all__', fill: 'x'), new LayerData(x: 'A')]
    assert CountStat.compute(layer(CharmStatType.COUNT), data).size() == 4
    [0, false, ''].each { key ->
      def grouped = [new LayerData(x: 'A', group: key, color: null, fill: 'x'),
                     new LayerData(x: 'A', group: key, color: 'blue', fill: 'y')]
      def result = CountStat.compute(layer(CharmStatType.COUNT), grouped)
      assert result.size() == 1 && result[0].group == key
      assert result[0].color == null && result[0].fill == 'x' && result[0].y == 2
    }
  }

  @Test
  void exactWidthsClosureAndRationalBoundaryIndices() {
    assert bins([0, 5], [binwidth: 2])*.y == [1, 0, 1]
    assert edges(bins([0, 5], [binwidth: 2])) == [0, 2, 4, 6]
    assert bins([0, 1, 2], [bins: 2])*.y == [2, 1]
    assert bins([0, 1, 2], [bins: 2, closed: 'left'])*.y == [1, 2]
    assert edges(bins([0, 10], [bins: 5, boundary: 1])) == [-1, 1, 3, 5, 7, 9, 11]
    assert edges(bins([-5, 0], [binwidth: 2, boundary: 0])) == [-6, -4, -2, 0]
    def recurring = bins([1, 2], [bins: 3, boundary: 0])
    assert recurring.size() == 3 && edges(recurring).first() == 1 && edges(recurring).last() == 2
    assert recurring*.y == [1, 0, 1]
    def thirds = bins([0, 1], [bins: 3])
    assert thirds*.y == [1, 0, 1] && edges(thirds).last() == 1
    assert thirds[0].meta.binEnd.precision() == 34
    def interior = thirds[0].meta.binEnd
    assert bins([0, interior, 1], [bins: 3])*.y == [2, 0, 1]
    assert bins([0, interior, 1], [bins: 3, closed: 'left'])*.y == [1, 1, 1]
  }

  @Test
  void constantsEmptyAndInvalidValuesHaveDefinedGrids() {
    assert edges(bins([5], [:])) == [4.5, 5.5]
    assert edges(bins([5, 5, 5], [binwidth: 0.1])) == [4.95, 5.05]
    ['left', 'right'].each { closed ->
      assert edges(bins([5], [binwidth: 0.1, boundary: 5, closed: closed])) == [5, 5.1]
      assert bins([5, 5.05], [binwidth: 0.1, boundary: 5, closed: closed])*.y == [2]
    }
    assert bins([], [:]).empty
    assert bins([null, Double.NaN, Double.POSITIVE_INFINITY, 'oops'], [:]).empty
    [[bins: 0], [bins: -1], [bins: 2.5], [bins: 2_000_000_000], [bins: 10_001, binwidth: 1],
     [binwidth: 0], [binwidth: -1], [binwidth: Double.NaN], [closed: 'both'],
     [boundary: 'oops'], [bins: 'bins2']].each { params ->
      assertThrows(CharmValidationException) { bins([], params) }
    }
    assert bins([0, 1], [bins: null, closed: null]).size() == 30
  }

  @Test
  void allocationBudgetsFailBeforeHugeOutputs() {
    def widthError = assertThrows(CharmValidationException) { bins([0, 1_000_000], [binwidth: 0.0001]) }
    assert widthError.message.startsWith('Invalid binwidth: 0.0001 ') && widthError.message.contains('10000000000')
    def binsError = assertThrows(CharmValidationException) { bins([0, 1], [bins: 10_001]) }
    assert binsError.message.startsWith('Invalid bins: 10001 ')
    def boundaryError = assertThrows(CharmValidationException) { bins([0, 10_000], [bins: 10_000, boundary: 0.5]) }
    assert boundaryError.message.startsWith('Invalid boundary: 0.5 ')
    assert bins([0, 1], [bins: 10_000]).size() == 10_000
    def data = (1..12).collect { new LayerData(x: it, group: it) }
    def rowError = assertThrows(CharmValidationException) { BinStat.compute(layer(CharmStatType.BIN, [bins: 10_000]), data) }
    assert rowError.message == 'at least 110,000 rows (10,000 bins × at least 11 series) exceeds 100,000'
  }

  @Test
  void histogramSeriesReuseGridAndOneAestheticPair() {
    def data = [new LayerData(x: 0, group: 'a', fill: 'a'),
                new LayerData(x: 1.0G, group: 'b', color: 'red', fill: 'x'),
                new LayerData(x: 1.00G, group: 'a', fill: 'a'),
                new LayerData(x: 2, group: 'b', color: 'blue', fill: 'y')]
    def result = BinStat.compute(layer(CharmStatType.BIN, [bins: 3]), data)
    assert result*.group == ['a', 'b', 'a', 'b', 'a', 'b']
    assert result.findAll { it.group == 'b' }.every { it.color == 'red' && it.fill == 'x' }
    result.collate(2).each { pair ->
      assert Objects.equals(pair[0].x, pair[1].x)
      assert [(pair[0].x): true].containsKey(pair[1].x)
      assert pair[0].meta.binStart.is(pair[1].meta.binStart)
    }
    def stacked = StackPosition.compute(layer(CharmStatType.BIN), result)
    stacked.collate(2).each { pair -> assert pair[1].ymin == pair[0].ymax }
    result.groupBy { it.group }.each { key, series ->
      def integral = series.collect { it.meta.density * (it.meta.binEnd - it.meta.binStart) }.sum()
      assert (integral - 1).abs() < 1E-30
    }
    assert bins([0, 1], [bins: 2])*.y.sum() == 2
  }

  @Test
  void zeroWhiskersCoefficientAndNumericCenterAreRetained() {
    def low = box([-100, 0, 0, 1, 2], [:])
    assert low.meta.whiskerLow == 0 && low.meta.outliers == [-100]
    def high = box([-2, -1, 0, 0, 100], [:])
    assert high.meta.whiskerHigh == 0 && high.meta.outliers == [100]
    def zero = box([0, 1, 2, 3, 4], [coef: 0])
    assert zero.meta.whiskerLow == 1 && zero.meta.whiskerHigh == 3 && zero.meta.outliers == [0, 4]
    assert box([0, 0, 0], [:]).meta.whiskerLow == 0
    def centered = BoxplotStat.compute(layer(CharmStatType.BOXPLOT),
        [new LayerData(x: -1, y: 1, group: 'g'), new LayerData(x: 1, y: 2, group: 'g')])
    assert centered[0].x == 0
  }

  private static List<LayerData> bins(List values, Map params) {
    BinStat.compute(layer(CharmStatType.BIN, params), values.collect { new LayerData(x: it, weight: 99) })
  }

  private static List edges(List<LayerData> result) {
    result*.meta*.binStart + [result.last().meta.binEnd]
  }

  private static LayerData box(List values, Map params) {
    BoxplotStat.compute(layer(CharmStatType.BOXPLOT, params), values.collect { new LayerData(x: 'A', y: it) }).first()
  }

  private static LayerSpec layer(CharmStatType type, Map params = [:]) {
    new LayerSpec(GeomSpec.of(CharmGeomType.HISTOGRAM), StatSpec.of(type, params))
  }
}
