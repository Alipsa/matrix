package charm.render

import static se.alipsa.matrix.charm.Charts.plot

import org.junit.jupiter.api.Test

import se.alipsa.groovy.svg.io.SvgWriter
import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.render.CharmRenderer
import se.alipsa.matrix.core.Matrix

class SeriesDefaultsRenderTest {

  private static final Matrix DATA = Matrix.builder().columnNames('x', 'g')
      .rows([[0, 'a'], [0, 'a'], [0, 'a'], [0, 'b'], [1, 'a'], [1, 'b']]).build()

  private static List rects(Chart chart, String cssClass = 'charm-histogram') {
    chart.render().descendants().findAll { it.getAttribute('class')?.contains(cssClass) }
  }

  private static BigDecimal number(Object element, String attribute) {
    element.getAttribute(attribute) as BigDecimal
  }

  @Test
  void multipleHistogramSeriesStackByDefault() {
    def chart = plot(DATA) {
      mapping(x: 'x', fill: 'g')
      layers { geomHistogram().bins(2) }
    }.build()
    def data = new CharmRenderer().computeLayerData(chart)[0].data
    assert data*.ymin == [0, 3, 0, 1] && data*.ymax == [3, 4, 1, 2]
  }

  @Test
  void singleSeriesAndExplicitIdentityAreNotStacked() {
    def single = plot(DATA) {
      mapping(x: 'x')
      layers { geomHistogram().bins(2) }
    }.build()
    def identity = plot(DATA) {
      mapping(x: 'x', fill: 'g')
      layers { geomHistogram().bins(2).position(CharmPositionType.IDENTITY) }
    }.build()
    assert new CharmRenderer().computeLayerData(single)[0].data*.y == [4, 2]
    assert new CharmRenderer().computeLayerData(identity)[0].data*.y == [3, 1, 1, 1]
  }

  @Test
  void multipleBarSeriesStackByDefault() {
    def chart = plot(Matrix.builder().data(x: ['A', 'A'], g: ['a', 'b']).build()) {
      mapping(x: 'x', fill: 'g')
      layers { geomBar() }
    }.build()
    assert new CharmRenderer().computeLayerData(chart)[0].data*.ymax == [1, 2]
  }

  @Test
  void dodgedHistogramPlacesSeriesSideBySideWithoutWideningTheAxis() {
    def dodged = rects(plot(DATA) {
      mapping(x: 'x', fill: 'g')
      layers { geomHistogram().bins(2).position(CharmPositionType.DODGE) }
    }.build())
    def pooled = rects(plot(DATA) {
      mapping(x: 'x')
      layers { geomHistogram().bins(2) }
    }.build())
    assert dodged.size() == 4
    assert number(dodged[0], 'x') + number(dodged[0], 'width') <= number(dodged[1], 'x') + 0.001
    assert number(dodged[1], 'x') + number(dodged[1], 'width') < number(dodged[2], 'x')
    assert number(dodged[0], 'x') >= number(pooled[0], 'x')
    assert number(dodged[3], 'x') + number(dodged[3], 'width') <= number(pooled[1], 'x') + number(pooled[1], 'width')
  }

  @Test
  void continuousFillDoesNotCreateSeriesButDiscreteScaleDoes() {
    def matrix = Matrix.builder().data(x: (0..<4000).toList(), f: (0..<4000).toList()).build()
    def continuous = plot(matrix) {
      mapping(x: 'x', fill: 'f', color: 'f')
      layers { geomHistogram() }
    }.build()
    def discrete = plot(Matrix.builder().data(x: [0, 1], f: [1, 2]).build()) {
      mapping(x: 'x', fill: 'f')
      scale { fill = Scale.brewer() }
      layers { geomHistogram().bins(2) }
    }.build()
    assert new CharmRenderer().computeLayerData(continuous)[0].data.size() == 30
    assert new CharmRenderer().computeLayerData(discrete)[0].data.size() == 4
  }

  @Test
  void identityAreaWithMappedBoundsStillStartsAtBaseline() {
    def matrix = Matrix.builder().data(x: [0, 1], y: [2, 3], lo: [1, 1], hi: [5, 5]).build()
    def path = { Map mapped ->
      plot(matrix) {
        mapping(mapped)
        layers { geomArea() }
      }.build().render().descendants().find { it.getAttribute('class')?.contains('charm-area') }.getAttribute('d')
    }
    assert path([x: 'x', y: 'y', ymin: 'lo', ymax: 'hi']).count('L') == 3
  }

  @Test
  void stackedTooltipsReportCountsRatherThanSegmentMidpoints() {
    def bars = plot(DATA) {
      mapping(x: 'x', fill: 'g')
      layers { geomBar().tooltip(true) }
    }.build()
    def histogram = plot(DATA) {
      mapping(x: 'x', fill: 'g')
      layers { geomHistogram().bins(2).tooltip('count {y}') }
    }.build()
    def barTitles = SvgWriter.toXml(bars.render()).findAll(/<title>[^<]*<\/title>/)
    assert barTitles.size() == 4
    assert barTitles.every { it.contains('y: 3,') || it.contains('y: 1,') }
    assert SvgWriter.toXml(histogram.render()).findAll(/count [0-9.]+/) == ['count 3', 'count 1', 'count 1', 'count 1']
  }

  @Test
  void numericStringsAreDiscreteFillValues() {
    def chart = plot(Matrix.builder().data(x: [0, 0], f: ['4', '6']).build()) {
      mapping(x: 'x', fill: 'f')
      layers { geomHistogram().bins(1) }
    }.build()
    assert new CharmRenderer().computeLayerData(chart)[0].data*.fill == ['4', '6']
    assert rects(chart)*.getAttribute('fill').toSet().size() == 2
  }

  @Test
  void flippedStackedBarTooltipsKeepCategoryAndCount() {
    def chart = plot(Matrix.builder().data(x: ['A', 'A', 'B'], g: ['a', 'b', 'a']).build()) {
      mapping(x: 'x', fill: 'g')
      coord { type = CharmCoordType.FLIP }
      layers { geomBar().tooltip(true) }
    }.build()
    def titles = SvgWriter.toXml(chart.render()).findAll(/<title>[^<]*<\/title>/)
    assert titles.size() == 3
    assert titles.every { it.contains('x: 1, y: ') }
    assert titles.count { it.contains('y: A,') } == 2 && titles.count { it.contains('y: B,') } == 1
  }

  @Test
  void nonFiniteValuesDoNotMakeANumericFillDiscrete() {
    [Double.NaN, Double.POSITIVE_INFINITY, Float.NaN].each { missing ->
      List values = (0..<4000).collect { it * 1.5d }
      values[7] = missing
      Matrix matrix = Matrix.builder().data(x: (0..<4000).toList(), f: values).build()
      def histogram = plot(matrix) {
        mapping(x: 'x', fill: 'f', color: 'f')
        layers { geomHistogram() }
      }.build()
      def points = plot(matrix) {
        mapping(x: 'x', y: 'x', color: 'f')
        layers { geomPoint() }
      }.build()
      assert new CharmRenderer().computeLayerData(histogram)[0].data.size() == 30
      def fills = rects(points, 'charm-point')*.getAttribute('fill')
      assert fills.size() == 4000 && fills.toSet().size() > 30
    }
  }
}
