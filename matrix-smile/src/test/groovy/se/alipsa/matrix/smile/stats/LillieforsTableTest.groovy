package se.alipsa.matrix.smile.stats

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

class LillieforsTableTest {

  private static final String TABLE = 'n,0.2,0.8\n5,0.4,0.2\n10,0.3,0.1\n'
  private static final String COEFFICIENTS = '-1,0,0\n-2,0,0\n'

  @Test
  void testProbabilityGridComesFromHeader() {
    def table = LillieforsTable.read(new StringReader(TABLE), new StringReader(COEFFICIENTS))
    assertEquals(0.8d, table.probability(0d, 5), 1e-12d)
    assertEquals(0.2d, table.probability(1d, 5), 1e-12d)
    assertEquals(0.5d, table.probability(0.3d, 5), 1e-12d)
  }

  @Test
  void testInvalidTableShapesFailBeforeInterpolation() {
    ['', 'n\n5\n', TABLE.replace('5,0.4,0.2', '5,0.4'),
        TABLE.replace('10,0.3,0.1', '10,0.3,0.1,0.05'),
        'n,0.2,0.8\n5,0.4,0.2\n'].each { String input ->
      def error = assertThrows(IllegalStateException) {
        LillieforsTable.read(new StringReader(input), new StringReader(COEFFICIENTS))
      }
      assertTrue(error.message.contains('normal-table.csv'))
    }
    ['', '-1,0,0\n', COEFFICIENTS + '-3,0,0\n', '-1,0\n-2,0,0\n',
        '-1,0,0,0\n-2,0,0\n'].each { String input ->
      def error = assertThrows(IllegalStateException) {
        LillieforsTable.read(new StringReader(TABLE), new StringReader(input))
      }
      assertTrue(error.message.contains('normal-asymptotic.csv'))
    }
  }

  @Test
  void testInvalidNumbersAndOrderingFailDuringLoad() {
    [TABLE.replace('0.2,0.8', '0.8,0.2'), TABLE.replace('0.2,0.8', '0.2,0.2'),
        TABLE.replace('0.2,0.8', '0.2,1.0'), TABLE.replace('0.2,0.8', '0.2,NaN'),
        TABLE.replace('5,0.4,0.2', '5,Infinity,0.2'), TABLE.replace('5,0.4,0.2', '5,abc,0.2'),
        TABLE.replace('10,0.3,0.1', '5,0.3,0.1'), TABLE.replace('10,0.3,0.1', '10,0.1,0.3')].each { String input ->
      assertThrows(IllegalStateException) {
        LillieforsTable.read(new StringReader(input), new StringReader(COEFFICIENTS))
      }
    }
    assertThrows(IllegalStateException) {
      LillieforsTable.read(new StringReader(TABLE), new StringReader(COEFFICIENTS.replace('-1', 'NaN')))
    }
  }

}
