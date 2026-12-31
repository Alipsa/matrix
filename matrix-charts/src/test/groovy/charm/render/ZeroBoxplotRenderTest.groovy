package charm.render

import static charm.render.PolishRenderSupport.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.*
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.geom.BoxplotRenderer
import se.alipsa.matrix.charm.render.scale.DiscreteCharmScale
import se.alipsa.matrix.charm.render.stat.BoxplotStat

class ZeroBoxplotRenderTest {

  @Test
  void rendersZeroWhiskerAndSeparateOutlierAtTrainedCoordinates() {
    def spec = new LayerSpec(GeomSpec.of(CharmGeomType.BOXPLOT), StatSpec.of(CharmStatType.BOXPLOT))
    def data = BoxplotStat.compute(spec, [-100, 0, 0, 1, 2].collect { new LayerData(x: 'A', y: it) })
    def ctx = context(2, -100)
    ctx.xScale = new DiscreteCharmScale(levels: ['A'], rangeStart: 0, rangeEnd: 100)
    ctx.cssAttributes.includeClasses = false
    def group = ctx.svg.addG()
    BoxplotRenderer.render(group, ctx, spec, data)
    def elements = group.descendants()
    assert elements.count { it.getAttribute('class') == 'charm-boxplot-box' } == 1
    def caps = elements.findAll { it.getAttribute('class') == 'charm-boxplot-cap' }
    assert caps.size() == 2
    assert caps.any { (it.getAttribute('y1') as BigDecimal) == ctx.yScale.transform(0).setScale(3, java.math.RoundingMode.HALF_UP) }
    def outliers = elements.findAll { it.getAttribute('class') == 'charm-boxplot-outlier' }
    assert outliers.size() == 1
    assert (outliers[0].getAttribute('cy') as BigDecimal) == ctx.yScale.transform(-100)
  }

  @Test
  void numericZeroCenterIsNotLostToRowFallback() {
    def ctx = context()
    def group = ctx.svg.addG()
    def datum = new LayerData(x: 0, meta: [q1: 1, median: 2, q3: 3, whiskerLow: 0, whiskerHigh: 4, outliers: []])
    BoxplotRenderer.render(group, ctx, layer(CharmGeomType.BOXPLOT), [datum])
    assert group.descendants().count { it.getClass().simpleName == 'Rect' } == 1
  }
}
