package se.alipsa.matrix.core

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.util.NumericKeyStrategy

/** Verifies fast numeric keys retain exact cross-type lookup semantics. */
class NumericKeyStrategyTest {

  @Test
  void testHomogeneousKeysRetainValuesAndMatchCrossTypeProbes() {
    [Byte, Short, Integer, Long, Float, Double].each { Class type ->
      Number value = 1.asType(type)
      NumericKeyStrategy strategy = new NumericKeyStrategy([null, value])
      assertSame(value, strategy.key(value))
      [1, 1L, 1d, 1f, 1.00G, BigInteger.ONE].each { Number probe ->
        assertEquals(strategy.key(value), strategy.probeKey(probe))
      }
      assertNull(strategy.key(null))
      assertNotEquals(strategy.key(value), strategy.probeKey(1.5G))
      Matrix matrix = Matrix.builder().data(k: [null, value], v: ['null', 'one']).build().createIndex('k', 'v')
      assertEquals([1], matrix.lookupIndices(1G))
      assertEquals([1], matrix.lookupIndices(1L, 'one'))
      assertEquals([], matrix.lookupIndices(1.5G))
      assertEquals([], matrix.lookupIndices('1'))
      assertEquals([0], matrix.lookupIndices((Object) null))
    }
  }

  @Test
  void testLossyProbesNeverMatchFullOrPartialIndexKeys() {
    [Integer, Long, Float, Double].each { Class type ->
      Matrix matrix = Matrix.builder().data(k: [1.asType(type)], v: ['one']).build().createIndex('k', 'v')
      [1.0000000000000000001G, 18_446_744_073_709_551_617G].each { Number key ->
        assertEquals([], matrix.lookupIndices(key))
        assertEquals([], matrix.lookupIndices(key, 'one'))
      }
    }
    Matrix large = Matrix.builder().data(k: [9_007_199_254_740_992d], v: ['x']).build().createIndex('k', 'v')
    assertEquals([], large.lookupIndices(9_007_199_254_740_993L))
    assertEquals([], large.lookupIndices(9_007_199_254_740_993L, 'x'))
    Matrix integer = Matrix.builder().data(k: [Integer.MIN_VALUE]).build().createIndex('k')
    assertEquals([], integer.lookupIndices(2_147_483_648L))
    Matrix longs = Matrix.builder().data(k: [Long.MIN_VALUE, Long.MAX_VALUE]).build().createIndex('k')
    assertEquals([0], longs.lookupIndices(-9_223_372_036_854_775_808G))
    assertEquals([1], longs.lookupIndices(9_223_372_036_854_775_807G))
    assertEquals([], longs.lookupIndices(9_223_372_036_854_775_808G))
  }

  @Test
  void testZeroNonfiniteAndMixedRuntimeTypes() {
    [Float, Double].each { Class type ->
      Matrix m = Matrix.builder().data(k: [(-0.0d).asType(type), 0.asType(type), Double.NaN.asType(type)],
          v: ['a', 'b', 'c']).build().createIndex('k', 'v')
      assertEquals([0, 1], m.lookupIndices(0G))
      assertEquals([0], m.lookupIndices(-0.0d, 'a'))
      assertEquals([2], m.lookupIndices(Double.NaN.asType(type)))
      Class otherType = type == Float ? Double : Float
      assertEquals([], m.lookupIndices(Double.NaN.asType(otherType)))
      assertEquals(2, m.info()[0, 'unique'])
    }
    Matrix m = Matrix.builder().data(k: [1L, 2L]).types(Number).build().createIndex('k')
    m[1, 0] = 1.00G
    assertEquals([0, 1], m.lookupIndices(1d))
    assertEquals(1, m.info()[0, 'unique'])
    assertEquals(2, m.groupBy('k').get(1).rowCount())
    m[0, 0] = '1'
    assertEquals([1], m.lookupIndices(1))
    assertEquals([0], m.lookupIndices('1'))
  }
}
