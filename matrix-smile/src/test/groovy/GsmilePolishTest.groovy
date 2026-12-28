import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import smile.data.DataFrame
import smile.data.measure.OrdinalScale
import smile.data.type.DataTypes
import smile.data.type.StructField
import smile.data.vector.IntVector
import smile.data.vector.ValueVector

import se.alipsa.matrix.smile.Gsmile

class GsmilePolishTest {

  @Test
  void testFilterAndEmptySlicesPreserveSchema() {
    def field = new StructField('rank', DataTypes.IntType, new OrdinalScale('low', 'medium', 'high'))
    DataFrame frame = new DataFrame(ValueVector.nominal('cat', ['A', 'B', 'A'] as String[]),
        new IntVector(field, [0, 2, 0] as int[]),
        ValueVector.ofNullable('value', [1d, null, 3d] as Double[]))
    [Gsmile.filter(frame) { true }, Gsmile.filter(frame) { it.cat == 0 },
        Gsmile.filter(frame) { false }, Gsmile.head(frame, 0), Gsmile.tail(frame, 0)].each { DataFrame result ->
      assertEquals(frame.schema(), result.schema())
      assertEquals(frame.schema().field('cat').measure(), result.schema().field('cat').measure())
      assertEquals(frame.schema().field('rank').measure(), result.schema().field('rank').measure())
    }
    DataFrame empty = Gsmile.head(frame, 0)
    assertEquals(frame.schema(), Gsmile.filter(empty) { true }.schema())
    assertEquals(3, Gsmile.filter(frame) { true }.nrow())
    assertEquals(0, Gsmile.filter(frame) { false }.nrow())
    assertNull(Gsmile.filter(frame) { true }.get(1).get('value'))
  }

}
