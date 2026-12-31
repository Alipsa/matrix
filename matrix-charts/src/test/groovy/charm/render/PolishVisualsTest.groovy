package charm.render

import static se.alipsa.matrix.charm.Charts.plot

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.*
import se.alipsa.matrix.chartexport.*
import se.alipsa.matrix.core.Matrix

class PolishVisualsTest {

  @Test
  void exportsRepresentativeCorrectedCharts() {
    def counts = Matrix.builder().columnNames('x', 'g')
        .rows([['A', 'a'], ['A', 'b'], ['B', 'a'], ['B', 'b'], ['B', 'b']]).build()
    def distribution = Matrix.builder().columnNames('x', 'g')
        .rows([[0, 'a'], [0, 'b'], [1, 'a'], [1, 'b'], [1, 'b'], [2, 'a']]).build()
    def areas = Matrix.builder().columnNames('x', 'y', 'g')
        .rows([[0, 4, 'a'], [2, 4, 'a'], [0, 6, 'b'], [1, 6, 'b'], [2, 6, 'b']]).build()
    def box = Matrix.builder().data(x: ['A'] * 5, y: [-100, 0, 0, 1, 2]).build()
    List<Chart> charts = [
        plot(counts) {
          mapping(x: 'x', fill: 'g')
          layers { geomBar().position(CharmPositionType.STACK) }
          labels { title = 'Counted series' }
        }.build(),
        plot(distribution) {
          mapping(x: 'x', fill: 'g')
          layers { geomHistogram().bins(3).position(CharmPositionType.STACK) }
          labels { title = 'Stacked histogram' }
        }.build(),
        plot(areas) {
          mapping(x: 'x', y: 'y', group: 'g', fill: 'g')
          layers { geomArea().position(CharmPositionType.STACK) }
          labels { title = 'Aligned stacked areas' }
        }.build(),
        plot(counts) {
          mapping(x: 'x', fill: 'g')
          layers { geomBar().position(CharmPositionType.DODGE) }
          labels { title = 'Dodged counted series' }
        }.build(),
        plot(distribution) {
          mapping(x: 'x', fill: 'g')
          layers { geomHistogram().bins(3).position(CharmPositionType.FILL) }
          labels { title = 'Normalized histogram' }
        }.build(),
        plot(box) {
          mapping(x: 'x', y: 'y')
          layers { geomBoxplot() }
          labels { title = 'Zero whisker, separate outlier' }
        }.build()
    ]
    def grid = new PlotGrid(charts, 3)
    def directory = new File('build/polish')
    directory.mkdirs()
    def svg = grid.render(1200, 800)
    assert svg.children.size() == 6
    ChartToSvg.export(svg, new File(directory, 'v070-polish.svg'))
    ChartToPng.export(svg, new File(directory, 'v070-polish.png'))
    ChartToJpeg.export(svg, new File(directory, 'v070-polish.jpg'))
    ChartToPdf.export(svg, new File(directory, 'v070-polish.pdf'))
    assert ChartToImage.export(svg).width == 1200
    assert new File(directory, 'v070-polish.pdf').length() > 0
  }
}
