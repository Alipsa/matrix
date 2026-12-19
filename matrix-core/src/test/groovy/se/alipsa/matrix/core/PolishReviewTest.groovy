package se.alipsa.matrix.core

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

/** Regression coverage for the 4.0.0 polish PR review. */
class PolishReviewTest {

  @Test
  void testDiffUsesRawCells() {
    Matrix m = Matrix.builder().data(a: [1, 2], b: [3, 4]).types(Integer, Integer).build()
    m.row(0)[0] = 5_000_000_000L
    assertEquals('', m.diff(m.clone(), true))
    Matrix other = m.clone()
    other[0, 0] = 6_000_000_000L
    assertTrue(m.diff(other, true).contains('Row 0 differs'))
    assertTrue(other.diff(m, true).contains('Row 0 differs'))
  }

  @Test
  void testMetadataSharesSpecializedCollectionsWithoutExpandingRanges() {
    Matrix m = Matrix.builder().data(a: [1]).build()
    m.metaData.range = 1..Integer.MAX_VALUE
    m.metaData.column = m.column(0)
    m.metaData.row = m.row(0)
    m.metaData.immutable = List.of(1, 2)
    List cycle = []
    Map graph = [list: cycle]
    cycle.add(graph)
    m.metaData.cycle = graph
    Matrix copy = m.clone()
    ['range', 'column', 'row', 'immutable', 'cycle'].each { String key ->
      assertSame(m.metaData[key], copy.metaData[key])
    }
  }

  @Test
  void testFrequencyLabelsRemainDistinct() {
    Matrix result = Stat.frequency(['1', 1, 1.0d, null, 'null', '1 [String]'])
    List labels = result.column('Value').toList()
    assertEquals(labels.size(), labels.toSet().size())
    assertTrue(labels.contains('1 [Number]'))
    assertEquals(2, result.column('Frequency')[labels.indexOf('1 [Number]')])
    assertEquals('100', Stat.frequency([100])[0, 'Value'])
    assertEquals(Stat.frequency([1, '1']).column('Value').toSet(),
        Stat.frequency(['1', 1d]).column('Value').toSet())
  }

  @Test
  void testMoveIgnoresUnchangedBadCellsAndPreservesAtomicity() {
    Matrix m = Matrix.builder().data(a: [1], b: [2], c: [3]).types(Integer, Integer, Integer).build()
    m[0, 0] = 'oops'
    m.row(0).move(1, 2)
    assertEquals(['oops', 3, 2], m.row(0).toList())
    m.row(0).move(2, 1)
    assertEquals(['oops', 2, 3], m.row(0).toList())
    assertThrows(IllegalArgumentException) { m.row(0).move(0, 2) }
    assertEquals(['oops', 2, 3], m.row(0).toList())
  }

  @Test
  void testRenamesReuseBuiltIndex() {
    Matrix m = Matrix.builder().data(a: [1, 2], b: [3, 4]).build().createIndex('a')
    def indexField = Matrix.getDeclaredField('indexMap')
    def dirtyField = Matrix.getDeclaredField('indexDirty')
    indexField.accessible = true
    dirtyField.accessible = true
    Object index = indexField.get(m)
    m.rename('b', 'c')
    assertSame(index, indexField.get(m))
    assertFalse(dirtyField.getBoolean(m))
    m.rename('a', 'k')
    assertSame(index, indexField.get(m))
    assertFalse(dirtyField.getBoolean(m))
    assertEquals([0], m.lookupIndices(1))
    m.rename([k: 'c', c: 'k'])
    assertSame(index, indexField.get(m))
    assertEquals([0], m.lookupIndices(1))
  }

  @Test
  void testNumericIndexAndUniqueCountsAgreeWithGrouping() {
    Matrix m = Matrix.builder().data(k: [1L, 1.0d, 1.00G, 2L, null], v: [1, 1, 1, 2, 3])
        .types(Number, Integer).build().createIndex('k', 'v')
    assertEquals([0, 1, 2], m.lookupIndices(1))
    assertEquals([0, 1, 2], m.lookupIndices(1.0G, 1L))
    assertEquals(3, m.lookup(1).rowCount())
    assertEquals(2, m.info()[0, 'unique'])
    assertEquals([4], m.lookupIndices((Object) null))
    m[0, 'k'] = 3
    assertEquals([1, 2], m.lookupIndices(1))
    Matrix zeros = Matrix.builder().data(k: [-0.0d, 0.0d]).types(Double).build().createIndex('k')
    assertEquals([0, 1], zeros.lookupIndices(0))
    assertEquals(1, zeros.info()[0, 'unique'])
  }

  @Test
  void testMatrixSumsWidenAndExplicitTypesRejectOverflow() {
    Matrix m = Matrix.builder().data(a: [2_000_000_000, 2_000_000_000]).types(Integer).build()
    [Stat.sum(m), Stat.sum(m, 'a'), Stat.sum(m, [0]), Stat.sum(m, 0..0)].each { List result ->
      assertInstanceOf(BigDecimal, result[0])
      assertEquals(4_000_000_000G, result[0])
    }
    m[0, 0] = 5_000_000_000L
    assertEquals(7_000_000_000G, Stat.sum(m, 'a')[0])
    [Byte, Short, Integer, Long, byte, short, int, long].each { Class type ->
      Matrix integral = Matrix.builder().data(a: [1, 2]).types(type).build()
      assertEquals(3G, Stat.sum(integral, 'a')[0])
      assertInstanceOf(BigDecimal, Stat.sum(integral, [0])[0])
      assertThrows(IllegalArgumentException) { Stat.sum([Long.MAX_VALUE, 1], type) }
    }
    Matrix longs = Matrix.builder().data(a: [Long.MAX_VALUE, Long.MAX_VALUE]).types(Long).build()
    assertEquals(18_446_744_073_709_551_614G, Stat.sum(longs, 'a')[0])
    def failure = assertThrows(IllegalArgumentException) { Stat.sum([2_000_000_000, 2_000_000_000], Integer) }
    assertTrue(failure.message.startsWith('Value 4000000000 is out of range'))
    Matrix mixed = Matrix.builder().data(a: [1d, Double.NaN], b: ['x', 'y']).types(Double, String).build()
    assertEquals(1G, Stat.sum(mixed)[0])
    assertNull(Stat.sum(mixed)[1])
  }
}
