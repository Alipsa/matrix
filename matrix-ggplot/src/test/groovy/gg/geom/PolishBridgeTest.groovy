package gg.geom

import static se.alipsa.matrix.gg.GgPlot.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.render.CharmRenderer
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gg.bridge.GgCharmCompiler

class PolishBridgeTest {

  @Test
  void countedAndBinnedSeriesSurvivePublicGgCompilation() {
    def data = Matrix.builder().columnNames('x', 'g')
        .rows([[0, 'a'], [0, 'b'], [1, 'a'], [1, 'b'], [1, 'b']]).build()
    [geom_bar(position: 'stack'), geom_histogram(bins: 2, position: 'stack')].each { geom ->
      def gg = ggplot(data, aes(x: 'x', group: 'g', fill: 'g')) + geom
      def compilation = new GgCharmCompiler().adapt(gg)
      assert compilation.delegated
      def rows = new CharmRenderer().computeLayerData(compilation.charmChart)[0].data
      assert rows*.group == ['a', 'b', 'a', 'b']
      assert rows*.ymin == [0, 1, 0, 1] && rows*.ymax == [1, 2, 1, 3]
      assert rows*.fill.toSet().size() == 2
      assert gg.render() != null
    }
  }

  @Test
  void factorMappingsSplitNumericValuesIntoDiscreteSeries() {
    def data = Matrix.builder().columnNames('x', 'cyl')
        .rows([[0, 4], [0, 6], [1, 4], [1, 6], [1, 8]]).build()
    ['fill', 'color'].each { String aesthetic ->
      [(geom_bar()): ['4', '6', '4', '6', '8'], (geom_histogram(bins: 2)): ['4', '6', '8', '4', '6', '8']].each { geom, levels ->
        def gg = ggplot(data, aes([x: 'x', (aesthetic): factor('cyl')])) + geom
        def compilation = new GgCharmCompiler().adapt(gg)
        assert compilation.delegated
        def rows = new CharmRenderer().computeLayerData(compilation.charmChart)[0].data
        assert rows*."$aesthetic" == levels
        def svg = gg.render()
        def colors = svg.descendants().findAll { it.getAttribute('class')?.matches(/.*charm-(bar|histogram).*/) }
            *.getAttribute(aesthetic == 'fill' ? 'fill' : 'stroke')
        assert colors.toSet().size() == 3
      }
    }
  }

  @Test
  void stackedAreaBoundsSurvivePublicGgCompilation() {
    def data = Matrix.builder().columnNames('x', 'y', 'g')
        .rows([[0, 4, 'a'], [1, 4, 'a'], [0, 6, 'b'], [1, 6, 'b']]).build()
    def gg = ggplot(data, aes(x: 'x', y: 'y', group: 'g', fill: 'g')) + geom_area(position: 'stack')
    def compilation = new GgCharmCompiler().adapt(gg)
    assert compilation.delegated
    def rows = new CharmRenderer().computeLayerData(compilation.charmChart)[0].data
    rows.groupBy { it.x }.each { x, points ->
      assert points*.ymin == [0, 4] && points*.ymax == [4, 10]
    }
    assert gg.render().descendants().count { it.getAttribute('class')?.endsWith('-area') } == 2
  }
}
