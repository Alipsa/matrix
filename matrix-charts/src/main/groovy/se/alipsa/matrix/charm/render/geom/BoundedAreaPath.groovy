package se.alipsa.matrix.charm.render.geom

import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.RenderContext

/** Shared SVG polygon construction for ribbons and positioned area bands. */
class BoundedAreaPath {

  private BoundedAreaPath() {
  }

  /**
   * Builds a closed upper-forward/lower-reverse polygon from sorted bounded observations.
   * @param context trained layer scales
   * @param sorted series sorted by x
   * @return path data or null when fewer than two valid bounded points remain
   */
  static String create(RenderContext context, List<LayerData> sorted) {
    List<BigDecimal[]> upper = []
    List<BigDecimal[]> lower = []
    sorted.each { LayerData datum ->
      BigDecimal x = context.xScaleForLayer(context.layerIndex).transform(datum.x)
      BigDecimal yMax = context.yScaleForLayer(context.layerIndex).transform(datum.ymax)
      BigDecimal yMin = context.yScaleForLayer(context.layerIndex).transform(datum.ymin)
      if (x != null && yMax != null && yMin != null) {
        upper << ([x, yMax] as BigDecimal[])
        lower << ([x, yMin] as BigDecimal[])
      }
    }
    if (upper.size() < 2) {
      return null
    }
    StringBuilder path = new StringBuilder("M ${upper[0][0]} ${upper[0][1]}")
    upper.drop(1).each { BigDecimal[] point -> path << " L ${point[0]} ${point[1]}" }
    lower.reverseEach { BigDecimal[] point -> path << " L ${point[0]} ${point[1]}" }
    path << ' Z'
    path.toString()
  }
}
