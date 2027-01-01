package charm.render.stat

import static org.junit.jupiter.api.Assertions.assertThrows

import org.junit.jupiter.api.Test

import se.alipsa.matrix.charm.CharmValidationException
import se.alipsa.matrix.charm.render.LayerData
import se.alipsa.matrix.charm.render.LayerDataUtil
import se.alipsa.matrix.charm.render.stat.AggregationSeriesKey
import se.alipsa.matrix.charm.render.stat.BinLayout

class BinLayoutTest {

  @Test
  void rowPreflightUsesExactArithmeticAndKnownCounts() {
    BinLayout.validateOutputRows(10_000, 10)
    def failure = assertThrows(CharmValidationException) { BinLayout.validateOutputRows(10_000, 11) }
    assert failure.message == '110,000 rows (10,000 bins × 11 series) exceeds 100,000'
    def huge = assertThrows(CharmValidationException) { BinLayout.validateOutputRows(2_000_000_000, 2_000_000_000) }
    assert huge.message.startsWith('4,000,000,000,000,000,000 rows')
  }

  @Test
  void keysHaveJavaValueEqualityAndSurvivePositionCopies() {
    def explicit = AggregationSeriesKey.of(new LayerData(group: 'A'), true, true)
    def same = AggregationSeriesKey.of(new LayerData(group: 'A', fill: 'ignored'), true, true)
    assert explicit == same && explicit.hashCode() == same.hashCode()
    assert [(explicit): true].containsKey(same)
    def inferred = AggregationSeriesKey.of(new LayerData(color: 'A'), true, true)
    def ungrouped = AggregationSeriesKey.of(new LayerData(), true, true)
    def sentinel = AggregationSeriesKey.of(new LayerData(group: '__all__'), true, true)
    assert explicit.toString() == 'explicit[A]'
    assert [explicit, inferred, ungrouped, sentinel].toSet().size() == 4
    def datum = new LayerData(group: 'A', meta: [(AggregationSeriesKey.META_KEY): explicit])
    def copy = LayerDataUtil.copyDatum(datum)
    assert copy.group == 'A' && copy.meta[AggregationSeriesKey.META_KEY].is(explicit)
    assert !copy.meta.is(datum.meta)
    def scaled = [1.0G, 1.00G].collect { AggregationSeriesKey.of(new LayerData(group: it), true, true) }
    assert scaled[0] != scaled[1]
  }
}
