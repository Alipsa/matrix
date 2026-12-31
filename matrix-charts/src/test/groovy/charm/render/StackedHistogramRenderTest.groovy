package charm.render

import static charm.render.PolishRenderSupport.*
import static se.alipsa.matrix.charm.Charts.plot

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.render.CharmRenderer
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.geom.HistogramRenderer
import se.alipsa.matrix.charm.render.position.FillPosition
import se.alipsa.matrix.charm.render.position.StackPosition
import se.alipsa.matrix.core.Matrix

class StackedHistogramRenderTest {

  @Test
  void exactStackFillAndReverseRectangleBounds() {
    [false, true].each { reverse ->
      [false, true].each { fill ->
        def spec = layer(CharmGeomType.HISTOGRAM)
        def source = [new LayerData(x: 0.5, y: 4, group: 'a', meta: [binStart: 0, binEnd: 1]),
                      new LayerData(x: 0.5, y: 6, group: 'b', meta: [binStart: 0, binEnd: 1])]
        def data = fill ? FillPosition.compute(spec, source) : StackPosition.compute(spec, source)
        def ctx = context(fill ? 1 : 10, 0, reverse)
        def group = ctx.svg.addG()
        HistogramRenderer.render(group, ctx, spec, data, 100)
        assert group.children.collect { it.getAttribute('height') as BigDecimal } == [40, 60]
        assert group.children.collect { it.getAttribute('y') as BigDecimal } == (reverse ? [0, 40] : [60, 0])
        assert group.children.every { (it.getAttribute('x') as BigDecimal) == 0 && (it.getAttribute('width') as BigDecimal) == 100 }
      }
    }
  }

  @Test
  void negativeIdentityZeroEdgesAndExplicitZeroWidth() {
    def ctx = context(0, -10)
    def group = ctx.svg.addG()
    def spec = layer(CharmGeomType.HISTOGRAM)
    def source = [new LayerData(x: 0.5, y: -4, meta: [binStart: 0, binEnd: 1]),
                  new LayerData(x: 0.5, y: -6, meta: [binStart: 0, binEnd: 1])]
    HistogramRenderer.render(group, ctx, spec, StackPosition.compute(spec, source), 100)
    assert group.children.collect { it.getAttribute('y') as BigDecimal } == [0, 40]
    assert group.children.collect { it.getAttribute('height') as BigDecimal } == [40, 60]
    [null, 0, 8].each { width ->
      def positive = context()
      def target = positive.svg.addG()
      HistogramRenderer.render(target, positive, layer(CharmGeomType.HISTOGRAM, CharmPositionType.IDENTITY, [barWidth: width]),
          [new LayerData(x: 0.5, y: 4)], 100)
      assert target.children.size() == (width == 0 ? 0 : 1)
      if (width != 0) {
        assert (target.children[0].getAttribute('width') as BigDecimal) == (width == null ? 12 : width)
        assert (target.children[0].getAttribute('height') as BigDecimal) == 40
      }
    }
  }

  @Test
  void groupedHistogramPreservesPublicGroupAndSharedStackGeometry() {
    def matrix = Matrix.builder().columnNames('x', 'series')
        .rows([[0, 'a'], [0, 'b'], [1, 'a'], [1, 'b'], [1, 'b']]).build()
    def chart = plot(matrix) {
      mapping(x: 'x', group: 'series', fill: 'series')
      cssAttributes { enabled = true; includeDataAttributes = true }
      layers { geomHistogram().bins(2).position(CharmPositionType.STACK).tooltip('{group}: {x}') }
    }.build()
    def pipeline = new CharmRenderer().computeLayerData(chart)[0].data
    assert pipeline*.ymin == [0, 1, 0, 1] && pipeline*.ymax == [1, 2, 1, 3]
    def svg = chart.render()
    def rectangles = svg.descendants().findAll { it.getAttribute('class')?.contains('gg-histogram') }
    assert rectangles*.getAttribute('data-group') == ['a', 'b', 'a', 'b']
    assert rectangles.collect { it.getAttribute('fill') }.toSet().size() == 2
    assert rectangles[0].getAttribute('x') == rectangles[1].getAttribute('x')
    assert rectangles[2].getAttribute('x') == rectangles[3].getAttribute('x')
    assert (rectangles[0].getAttribute('y') as BigDecimal) ==
        (rectangles[1].getAttribute('y') as BigDecimal) + (rectangles[1].getAttribute('height') as BigDecimal)
    assert rectangles[0].descendants().any { it.getClass().simpleName == 'Title' && it.content.startsWith('a: ') }
    assert !svg.toXml().contains('__aggregationSeriesKey')
  }
}
