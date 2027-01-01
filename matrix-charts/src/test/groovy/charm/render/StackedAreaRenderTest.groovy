package charm.render

import static charm.render.PolishRenderSupport.*
import static se.alipsa.matrix.charm.Charts.plot

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.render.CharmRenderer
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.geom.AreaRenderer
import se.alipsa.matrix.charm.render.geom.RibbonRenderer
import se.alipsa.matrix.charm.render.position.FillPosition
import se.alipsa.matrix.charm.render.position.StackPosition
import se.alipsa.matrix.core.Matrix

class StackedAreaRenderTest {

  @Test
  void rendersExactStackAndFillBoundariesWithEitherAxisDirection() {
    [false, true].each { reverse ->
      [false, true].each { fill ->
        def spec = layer(CharmGeomType.AREA)
        def data = [new LayerData(x: 0, y: 4, group: 'a'), new LayerData(x: 0, y: 6, group: 'b'),
                    new LayerData(x: 1, y: 4, group: 'a'), new LayerData(x: 1, y: 6, group: 'b')]
        def positioned = fill ? FillPosition.compute(spec, data) : StackPosition.compute(spec, data)
        def ctx = context(fill ? 1 : 10, 0, reverse)
        def group = ctx.svg.addG()
        AreaRenderer.render(group, ctx, spec, positioned, 100)
        def paths = group.children.collect { coordinates(it.getAttribute('d') as String) }
        assert paths == (reverse ? [[0, 40, 100, 40, 100, 0, 0, 0], [0, 100, 100, 100, 100, 40, 0, 40]] :
            [[0, 60, 100, 60, 100, 100, 0, 100], [0, 0, 100, 0, 100, 60, 0, 60]])
        def ribbonGroup = ctx.svg.addG()
        RibbonRenderer.render(ribbonGroup, ctx, layer(CharmGeomType.RIBBON), positioned)
        assert ribbonGroup.children*.getAttribute('d') == group.children*.getAttribute('d')
      }
    }
  }

  @Test
  void negativeStacksAndIdentityAreasUseTheirExpectedBaselines() {
    def spec = layer(CharmGeomType.AREA)
    def data = [new LayerData(x: 0, y: -4, group: 'a'), new LayerData(x: 0, y: -6, group: 'b'),
                new LayerData(x: 1, y: -4, group: 'a'), new LayerData(x: 1, y: -6, group: 'b')]
    def ctx = context(0, -10)
    def group = ctx.svg.addG()
    AreaRenderer.render(group, ctx, spec, StackPosition.compute(spec, data), 100)
    assert coordinates(group.children[0].getAttribute('d') as String) == [0, 0, 100, 0, 100, 40, 0, 40]
    assert coordinates(group.children[1].getAttribute('d') as String) == [0, 40, 100, 40, 100, 100, 0, 100]
    def identityContext = context()
    def identityGroup = identityContext.svg.addG()
    AreaRenderer.render(identityGroup, identityContext, spec,
        [new LayerData(x: 0, y: 4), new LayerData(x: 1, y: 4)], 100)
    assert coordinates(identityGroup.children[0].getAttribute('d') as String) == [0, 100, 0, 60, 100, 60, 100, 100]
  }

  @Test
  void defaultAlignStatInterpolatesMisalignedSeriesBeforeStacking() {
    def matrix = Matrix.builder().columnNames('x', 'y', 'series', 'color')
        .rows([[0, 4, 'a', 'same'], [2, 4, 'a', 'same'],
               [0, 6, 'b', 'same'], [1, 6, 'b', 'same'], [2, 6, 'b', 'same']]).build()
    def chart = plot(matrix) {
      mapping(x: 'x', y: 'y', group: 'series', fill: 'series', color: 'color')
      layers { geomArea().position(CharmPositionType.STACK) }
    }.build()
    def output = new CharmRenderer().computeLayerData(chart)[0].data
    assert output.size() == 6
    output.groupBy { it.x }.each { x, rows ->
      assert rows*.ymin == [0, 4] && rows*.ymax == [4, 10]
      assert Objects.equals(rows[0].x, rows[1].x)
    }
    assert chart.render().descendants().count { it.getAttribute('class')?.contains('charm-area') } == 2
    def inferred = plot(matrix) {
      mapping(x: 'x', y: 'y', fill: 'series', color: 'color')
      layers { geomArea().position(CharmPositionType.STACK) }
    }.build()
    assert new CharmRenderer().computeLayerData(inferred)[0].data.size() == 3
  }
}
