package charm.render

import static se.alipsa.matrix.charm.Charts.plot

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.render.CharmRenderer
import se.alipsa.matrix.charm.render.stat.BinStat
import se.alipsa.matrix.core.Matrix

class CountSeriesRenderTest {

  @Test
  void countedStacksAndDodgesKeepSeriesAndOriginalGroupAttributes() {
    def data = Matrix.builder().columnNames('x', 'g')
        .rows([['A', 'a'], ['A', 'b'], ['B', 'b'], ['B', 'a'], ['B', 'b']]).build()
    [CharmPositionType.STACK, CharmPositionType.DODGE].each { position ->
      def chart = plot(data) {
        mapping(x: 'x', group: 'g', fill: 'g')
        cssAttributes { enabled = true; includeDataAttributes = true }
        layers { geomBar().position(position).tooltip('{group}') }
      }.build()
      def svg = chart.render()
      def bars = svg.descendants().findAll { it.getAttribute('class') == 'gg-bar' }
      assert bars.size() == 4 && bars*.getAttribute('data-group') == ['a', 'b', 'a', 'b']
      assert bars[0].getAttribute('fill') == bars[2].getAttribute('fill')
      assert bars[1].getAttribute('fill') == bars[3].getAttribute('fill')
      assert bars[0].getAttribute('fill') != bars[1].getAttribute('fill')
      if (position == CharmPositionType.DODGE) {
        assert (bars[0].getAttribute('x') as BigDecimal) + (bars[0].getAttribute('width') as BigDecimal) <
            (bars[1].getAttribute('x') as BigDecimal)
      } else {
        assert (bars[0].getAttribute('y') as BigDecimal) ==
            (bars[1].getAttribute('y') as BigDecimal) + (bars[1].getAttribute('height') as BigDecimal)
      }
      assert bars[0].descendants().any { it.getClass().simpleName == 'Title' && it.content == 'a' }
    }
  }

  @Test
  void inferredCompositeSeriesStayPrivateAndSeparateAfterDodge() {
    def data = Matrix.builder().data(x: ['A', 'A'], color: ['c', 'c'], fill: ['a', 'b']).build()
    def chart = plot(data) {
      mapping(x: 'x', color: 'color', fill: 'fill')
      cssAttributes { enabled = true; includeDataAttributes = true }
      layers { geomBar().position(CharmPositionType.DODGE).tooltip(true) }
    }.build()
    def bars = chart.render().descendants().findAll { it.getAttribute('class') == 'gg-bar' }
    assert bars.size() == 2 && bars.every { it.getAttribute('data-group') == null }
    assert bars[0].getAttribute('x') != bars[1].getAttribute('x')
    assert bars[0].getAttribute('fill') != bars[1].getAttribute('fill')
    assert !chart.render().toXml().contains('AggregationSeriesKey')
  }

  @Test
  void histogramAndFrequencyPolygonUseOneRepresentativePairAndFullPrecision() {
    def data = Matrix.builder().columnNames('x', 'g', 'c', 'f')
        .rows([[0, 'a', 'other', 'a'], [0.5, 'b', 'red', 'x'], [1, 'b', 'blue', 'y']]).build()
    def histogram = plot(data) {
      mapping(x: 'x', group: 'g', color: 'c', fill: 'f')
      cssAttributes { enabled = true; includeDataAttributes = true }
      layers { geomHistogram().bins(3).tooltip('{group}: {x}') }
    }.build()
    def polygon = plot(data) {
      mapping(x: 'x', group: 'g', color: 'c', fill: 'f')
      cssAttributes { enabled = true; includeDataAttributes = true }
      layers { geomFreqpoly().params(bins: 3) }
    }.build()
    def bins = new CharmRenderer().computeLayerData(histogram)[0].data
    def points = new CharmRenderer().computeLayerData(polygon)[0].data
    assert bins.collect { [it.x, it.color, it.fill, it.group] } == points.collect { [it.x, it.color, it.fill, it.group] }
    assert bins.findAll { it.group == 'b' }.every { it.color == 'red' && it.fill == 'x' }
    def rects = histogram.render().descendants().findAll { it.getAttribute('class') == 'gg-histogram' && it.getAttribute('data-group') == 'b' }
    def lines = polygon.render().descendants().findAll { it.getAttribute('class') == 'gg-freqpoly' && it.getAttribute('data-group') == 'b' }
    assert rects.size() == 2 && lines.size() == 2
    assert rects*.getAttribute('fill').toSet().size() == 1
    assert lines*.getAttribute('stroke').toSet() == rects*.getAttribute('stroke').toSet()
    def datum = bins.find { it.group == 'b' && it.y > 0 && it.x > 0.6 }
    assert datum.x.precision() == 34
    assert rects.last().getAttribute('data-x') == datum.x.toString()
    assert rects.last().descendants().any { it.getClass().simpleName == 'Title' && it.content == "b: ${datum.x}" }
  }
}
