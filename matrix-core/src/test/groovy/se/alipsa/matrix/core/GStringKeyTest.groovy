package se.alipsa.matrix.core

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test

/** Regression coverage for interpolated text in normalized keys. */
class GStringKeyTest {

  @Test
  @CompileStatic
  void testFrequencyMergesStringAndGStringWithoutLosingCounts() {
    String country = 'SE'
    GString key = "${country}"
    [['SE', key], [key, 'SE'], [key, "${country}"]].each { List<?> values ->
      Matrix frequency = Stat.frequency(values)
      assertEquals(1, frequency.rowCount())
      assertEquals('SE', frequency[0, 'Value'])
      assertEquals(2, frequency[0, 'Frequency', Integer])
      assertEquals(100.0G, frequency[0, 'Percent', BigDecimal])
    }
  }

  @Test
  void testMixedFrequencyPreservesTotalCountsAndLabels() {
    Matrix frequency = Stat.frequency(['1', "${1}", 1, 1.0d, null, 'null'])
    assertEquals(4, frequency.rowCount())
    assertEquals(6.0G, Stat.sum(frequency.column('Frequency')))
    assertEquals(100.0G, Stat.sum(frequency.column('Percent')))
    assertEquals(['1 [Number]', '1 [String]', 'null [String]', 'null [null]'] as Set,
        frequency.column('Value').toSet())
  }

  @Test
  void testTextGroupingAndUniqueCountsAgreeWithIndexes() {
    String country = 'SE'
    GString key = "${country}"
    [['SE', key], [key, 'SE']].each { List<?> values ->
      Matrix matrix = Matrix.builder().data(country: values, v: [1, 2]).types(Object, Integer).build()
      GroupedMatrix grouped = matrix.groupBy('country')
      assertEquals(1, grouped.groupCount())
      assertSame(values[0], grouped.keys()[0][0])
      assertEquals(2, grouped.get(country).rowCount())
      assertSame(grouped.get(country), grouped.get(key))
      assertEquals(1, matrix.split('country').size())
      assertEquals(2, matrix.split('country').values().first().rowCount())
      assertEquals(1, matrix.info()[0, 'unique'])
      assertEquals([false, true], matrix.duplicated(['country']))
      Matrix counts = Stat.countBy(matrix, 'country')
      assertEquals(1, counts.rowCount())
      assertEquals(2, counts[0, 1])
      assertEquals(3.0G, Stat.sumBy(matrix, 'v', 'country')[0, 1])
      assertEquals(1.5G, Stat.meanBy(matrix, 'v', 'country')[0, 1])
      assertEquals(1.5G, Stat.medianBy(matrix, 'v', 'country')[0, 1])
      matrix.createIndex('country')
      assertEquals([0, 1], matrix.lookupIndices(country))
      assertEquals([0, 1], matrix.lookupIndices(key))
    }
  }
}
