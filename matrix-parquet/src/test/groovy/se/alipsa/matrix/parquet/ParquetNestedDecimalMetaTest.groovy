package se.alipsa.matrix.parquet

import static org.junit.jupiter.api.Assertions.*

import org.apache.parquet.schema.LogicalTypeAnnotation
import org.apache.parquet.schema.MessageType
import org.apache.parquet.schema.Type
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix

/** Nested BigInteger decimalMeta is honored at every leaf path; ambiguous raw dotted keys fail. */
class ParquetNestedDecimalMetaTest {
  @TempDir File directory

  @Test
  void listElementSettingsAreAppliedAndInvalidOnesRejected() {
    def data = Matrix.builder().types(List).columns(v: [[12345G, -678G]]).build()
    byte[] bytes = MatrixParquetWriter.writeBytes(data, new ParquetWriteOptions().decimalMeta(['v.element': [6, 0] as int[]]))
    def decimal = decimalOf(ParquetFixFixtures.footer(bytes).schema, 'v', 'list', 'element')
    assertEquals(6, decimal.precision)
    assertEquals(0, decimal.scale)
    def read = MatrixParquetReader.read(bytes)
    assertEquals([12345G, -678G], read.v[0])
    assertInstanceOf(BigInteger, read.v[0][0])
    assertInstanceOf(BigInteger, read.v[0][1])

    def tooSmall = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(data, new ParquetWriteOptions().decimalMeta(['v.element': [2, 0] as int[]]))
    }
    assertTrue(tooSmall.message.contains('v.element') && tooSmall.message.contains('too small'), tooSmall.message)
    def badScale = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(data, new ParquetWriteOptions().decimalMeta(['v.element': [10, 2] as int[]]))
    }
    assertTrue(badScale.message.contains('v.element') && badScale.message.contains('scale must be 0'), badScale.message)

    // A valid wider explicit precision is honored instead of the inferred one.
    byte[] wider = MatrixParquetWriter.writeBytes(data, new ParquetWriteOptions().decimalMeta(['v.element': [10, 0] as int[]]))
    assertEquals(10, decimalOf(ParquetFixFixtures.footer(wider).schema, 'v', 'list', 'element').precision)
    assertEquals(read.v[0], MatrixParquetReader.read(wider).v[0])
  }

  @Test
  void mapKeyAndValueSettingsAreAppliedAndValidKeySettingsAccepted() {
    BigInteger key = 12345678901234567890G
    def keyed = Matrix.builder().types(Map).columns(m: [[(key): 'a']]).build()
    byte[] keyBytes = MatrixParquetWriter.writeBytes(keyed, new ParquetWriteOptions().decimalMeta(['m.key': [20, 0] as int[]]))
    def keyDecimal = decimalOf(ParquetFixFixtures.footer(keyBytes).schema, 'm', 'key_value', 'key')
    assertEquals(20, keyDecimal.precision)
    assertEquals(0, keyDecimal.scale)
    def keyRead = MatrixParquetReader.read(keyBytes)
    assertEquals([(key): 'a'], keyRead.m[0])
    assertInstanceOf(BigInteger, keyRead.m[0].keySet().first())

    def keyTooSmall = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(keyed, new ParquetWriteOptions().decimalMeta(['m.key': [3, 0] as int[]]))
    }
    assertTrue(keyTooSmall.message.contains('m.key') && keyTooSmall.message.contains('too small'), keyTooSmall.message)

    def valued = Matrix.builder().types(Map).columns(m: [[k: 12345G]]).build()
    byte[] valueBytes = MatrixParquetWriter.writeBytes(valued, new ParquetWriteOptions().decimalMeta(['m.value': [6, 0] as int[]]))
    def valueDecimal = decimalOf(ParquetFixFixtures.footer(valueBytes).schema, 'm', 'key_value', 'value')
    assertEquals(6, valueDecimal.precision)
    assertEquals(0, valueDecimal.scale)
    def valueRead = MatrixParquetReader.read(valueBytes)
    assertEquals([k: 12345G], valueRead.m[0])
    assertInstanceOf(BigInteger, valueRead.m[0].k)

    def valueTooSmall = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(valued, new ParquetWriteOptions().decimalMeta(['m.value': [2, 0] as int[]]))
    }
    assertTrue(valueTooSmall.message.contains('m.value') && valueTooSmall.message.contains('too small'), valueTooSmall.message)
    def valueBadScale = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(valued, new ParquetWriteOptions().decimalMeta(['m.value': [10, 2] as int[]]))
    }
    assertTrue(valueBadScale.message.contains('m.value') && valueBadScale.message.contains('scale must be 0'), valueBadScale.message)
  }

  @Test
  void structFieldSettingsAreApplied() {
    def data = Matrix.builder().types(List).columns(s: [[[k: 12345G]]]).build()
    byte[] bytes = MatrixParquetWriter.writeBytes(data, new ParquetWriteOptions().decimalMeta(['s.element.k': [6, 0] as int[]]))
    def decimal = decimalOf(ParquetFixFixtures.footer(bytes).schema, 's', 'list', 'element', 'k')
    assertEquals(6, decimal.precision)
    assertEquals(0, decimal.scale)
    def read = MatrixParquetReader.read(bytes)
    assertEquals([[k: 12345G]], read.s[0])
    assertInstanceOf(BigInteger, read.s[0][0].k)

    def tooSmall = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(data, new ParquetWriteOptions().decimalMeta(['s.element.k': [2, 0] as int[]]))
    }
    assertTrue(tooSmall.message.contains('s.element.k') && tooSmall.message.contains('too small'), tooSmall.message)
  }

  @Test
  void nullEmptyNegativeAndBeyondLongValuesFollowTheSameRules() {
    // Nulls among values: only non-null values constrain the precision.
    def withNulls = Matrix.builder().types(List).columns(v: [[123G, null]]).build()
    byte[] bytes = MatrixParquetWriter.writeBytes(withNulls, new ParquetWriteOptions().decimalMeta(['v.element': [3, 0] as int[]]))
    assertEquals(3, decimalOf(ParquetFixFixtures.footer(bytes).schema, 'v', 'list', 'element').precision)
    def read = MatrixParquetReader.read(bytes)
    assertEquals([123G, null], read.v[0])

    // An all-null LIST element resolves to String, so a decimal setting is a non-decimal path.
    def allNull = Matrix.builder().types(List).columns(v: [[null, null]]).build()
    def nonDecimal = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(allNull, new ParquetWriteOptions().decimalMeta(['v.element': [7, 0] as int[]]))
    }
    assertTrue(nonDecimal.message.contains('Unknown/non-decimal metadata paths'), nonDecimal.message)

    // Empty nested values resolve to a String element without decimal metadata.
    def emptyNested = Matrix.builder().types(List).columns(v: [[]]).build()
    assertEquals([[]], MatrixParquetReader.read(MatrixParquetWriter.writeBytes(emptyNested)).v)

    // Negative values count absolute digits; beyond-Long magnitudes need their full digit count.
    def big = Matrix.builder().types(BigInteger).columns(
        big: [-123456789012345678901234567890G, BigInteger.TEN.pow(30)]).build()
    byte[] bigBytes = MatrixParquetWriter.writeBytes(big, new ParquetWriteOptions().decimalMeta(['big': [31, 0] as int[]]))
    assertEquals(31, decimalOf(ParquetFixFixtures.footer(bigBytes).schema, 'big').precision)
    assertEquals(big.column('big'), MatrixParquetReader.read(bigBytes).column('big'))
    def tight = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(big, new ParquetWriteOptions().decimalMeta(['big': [30, 0] as int[]]))
    }
    assertTrue(tight.message.contains('big') && tight.message.contains('too small'), tight.message)
  }

  @Test
  void boundedLargePrecisionIsAcceptedAtEveryLeafPath() {
    // There is no maximum precision; precision 100 keeps the FIXED_LEN_BYTE_ARRAY width bounded.
    int hundred = 100
    assertEquals(100, decimalOf(footer(MatrixParquetWriter.writeBytes(
        Matrix.builder().types(BigInteger).columns(big: [123G]).build(),
        new ParquetWriteOptions().decimalMeta(['big': [hundred, 0] as int[]]))), 'big').precision)
    assertEquals(100, decimalOf(footer(MatrixParquetWriter.writeBytes(
        Matrix.builder().types(List).columns(v: [[123G]]).build(),
        new ParquetWriteOptions().decimalMeta(['v.element': [hundred, 0] as int[]]))), 'v', 'list', 'element').precision)
    assertEquals(100, decimalOf(footer(MatrixParquetWriter.writeBytes(
        Matrix.builder().types(Map).columns(m: [[(123G): 'a']]).build(),
        new ParquetWriteOptions().decimalMeta(['m.key': [hundred, 0] as int[]]))), 'm', 'key_value', 'key').precision)
    assertEquals(100, decimalOf(footer(MatrixParquetWriter.writeBytes(
        Matrix.builder().types(Map).columns(m: [[k: 123G]]).build(),
        new ParquetWriteOptions().decimalMeta(['m.value': [hundred, 0] as int[]]))), 'm', 'key_value', 'value').precision)
    assertEquals(100, decimalOf(footer(MatrixParquetWriter.writeBytes(
        Matrix.builder().types(List).columns(s: [[[k: 123G]]]).build(),
        new ParquetWriteOptions().decimalMeta(['s.element.k': [hundred, 0] as int[]]))), 's', 'list', 'element', 'k').precision)
  }

  @Test
  void builderLegacyMapAndSpiPathsApplyNestedSettingsAndValidateBeforeOutput() {
    def data = Matrix.builder().types(List).columns(v: [[12345G]]).build()

    File file = new File(directory, 'nested.parquet')
    MatrixParquetWriter.builder(data).decimalMeta(['v.element': [6, 0] as int[]]).write(file)
    assertEquals(6, decimalOf(ParquetFixFixtures.footer(file.bytes).schema, 'v', 'list', 'element').precision)
    assertEquals([12345G], MatrixParquetReader.read(file).v[0])

    byte[] legacy = MatrixParquetWriter.writeBytes(data, ['v.element': [6, 0] as int[]])
    assertEquals(6, decimalOf(ParquetFixFixtures.footer(legacy).schema, 'v', 'list', 'element').precision)

    def spi = ParquetWriteOptions.fromMap([decimalmeta: ['v.element': [6, 0]]])
    byte[] spiBytes = MatrixParquetWriter.writeBytes(data, spi)
    assertEquals(6, decimalOf(ParquetFixFixtures.footer(spiBytes).schema, 'v', 'list', 'element').precision)

    // Invalid settings fail before output creation: a missing parent directory surfaces the
    // validation IllegalArgumentException, not the NoSuchFileException an output-first failure
    // would throw from writeInternal's staging file.
    File missing = new File(new File(directory, 'no-such-dir'), 'nested.parquet')
    def failure = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.write(data, missing, new ParquetWriteOptions().decimalMeta(['v.element': [2, 0] as int[]]))
    }
    assertTrue(failure.message.contains('v.element') && failure.message.contains('too small'), failure.message)
    assertFalse(missing.parentFile.exists())
  }

  @Test
  void ambiguousRawDottedKeysAreRejectedIndependentlyOfValueSize() {
    // Literal BigInteger column 'v.element' next to LIST column 'v': the key matches both.
    def both = Matrix.builder().columns('v.element': [123G], v: [[12345G]]).build()
    def ambiguous = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(both, new ParquetWriteOptions().decimalMeta(['v.element': [3, 0] as int[]]))
    }
    assertTrue(ambiguous.message.contains('Ambiguous'), ambiguous.message)
    assertTrue(ambiguous.message.contains("'v.element'"), ambiguous.message)
    assertTrue(ambiguous.message.contains("column 'v.element'"), ambiguous.message)
    assertTrue(ambiguous.message.contains("column 'v' element"), ambiguous.message)
    assertFalse(ambiguous.message.contains('too small'), ambiguous.message)

    // Both values fit the supplied precision: ambiguity is still rejected, not value-dependent.
    def fits = Matrix.builder().columns('v.element': [12G], v: [[456G]]).build()
    def fitting = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(fits, new ParquetWriteOptions().decimalMeta(['v.element': [3, 0] as int[]]))
    }
    assertTrue(fitting.message.contains('Ambiguous'), fitting.message)

    // The BigDecimal case from the plan: both fit DECIMAL(7, 3) yet the key stays ambiguous.
    def decimalCase = Matrix.builder().columns('v.element': [1.5G], v: [[2.25G]]).build()
    def decimalFailure = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(decimalCase, new ParquetWriteOptions().decimalMeta(['v.element': [7, 3] as int[]]))
    }
    assertTrue(decimalFailure.message.contains('Ambiguous'), decimalFailure.message)

    // A dotted key matching a literal column and a STRUCT field path is ambiguous too.
    def structCase = Matrix.builder().columns('s.element.k': [123G],
        s: [[[k: 456G]]]).build()
    def structFailure = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(structCase, new ParquetWriteOptions().decimalMeta(['s.element.k': [3, 0] as int[]]))
    }
    assertTrue(structFailure.message.contains('Ambiguous'), structFailure.message)
    assertTrue(structFailure.message.contains("column 's.element.k'"), structFailure.message)
    assertTrue(structFailure.message.contains("column 's' element field 'k'"), structFailure.message)

    // A dotted key matching a literal column and a MAP key path is ambiguous too.
    def mapCase = Matrix.builder().columns('m.key': [123G],
        m: [[(456G): 'a']]).build()
    def mapFailure = assertThrows(IllegalArgumentException) {
      MatrixParquetWriter.writeBytes(mapCase, new ParquetWriteOptions().decimalMeta(['m.key': [3, 0] as int[]]))
    }
    assertTrue(mapFailure.message.contains('Ambiguous'), mapFailure.message)
  }

  @Test
  void unambiguousDottedNamesRemainSupported() {
    // A literal dotted column name consumes its own setting without a nested collision.
    def literal = Matrix.builder().types(BigInteger).columns('v.element': [123G]).build()
    byte[] literalBytes = MatrixParquetWriter.writeBytes(literal, new ParquetWriteOptions().decimalMeta(['v.element': [3, 0] as int[]]))
    assertEquals(3, decimalOf(ParquetFixFixtures.footer(literalBytes).schema, 'v.element').precision)
    assertEquals(123G, MatrixParquetReader.read(literalBytes)['v.element'][0])

    // A nested-only dotted path keeps working alongside an unrelated dotted literal column.
    def nested = Matrix.builder().columns('a.b': [7G], v: [[12345G]]).build()
    byte[] nestedBytes = MatrixParquetWriter.writeBytes(nested,
        new ParquetWriteOptions().decimalMeta(['a.b': [1, 0] as int[], 'v.element': [6, 0] as int[]]))
    assertEquals(1, decimalOf(ParquetFixFixtures.footer(nestedBytes).schema, 'a.b').precision)
    assertEquals(6, decimalOf(ParquetFixFixtures.footer(nestedBytes).schema, 'v', 'list', 'element').precision)
    def read = MatrixParquetReader.read(nestedBytes)
    assertEquals(7G, read['a.b'][0])
    assertEquals([12345G], read.v[0])
  }

  @Test
  void emptyColumnNamesRetainAmbiguityChecksForFlatAndDottedKeys() {
    [
        [key: 'element', nested: [2.0]],
        [key: 'element.amount', nested: [[amount: 2.0]]]
    ].each { shape ->
      def data = Matrix.builder().columns([(shape.key): [1.0], '': [shape.nested]]).build()
      def failure = assertThrows(IllegalArgumentException) {
        MatrixParquetWriter.writeBytes(data,
            new ParquetWriteOptions().decimalMeta([(shape.key): [10, 2] as int[]]))
      }
      assertTrue(failure.message.contains("Ambiguous decimal metadata key '${shape.key}'"), failure.message)
      assertTrue(failure.message.contains("column '' element"), failure.message)
    }
  }

  @Test
  void nullMapKeysAreRejectedBeforeInvalidValuesWithOrWithoutDecimalMetadata() {
    def tooLarge = java.time.LocalDate.ofEpochDay(Integer.MAX_VALUE + 1L)
    def data = Matrix.builder().columns(m: [[(null): tooLarge]], price: [1.0]).build()
    [[:], [price: [10, 2] as int[]], ['m.value': [10, 2] as int[]]].each { settings ->
      def failure = assertThrows(IllegalArgumentException) {
        MatrixParquetWriter.writeBytes(data, new ParquetWriteOptions().decimalMeta(settings))
      }
      assertEquals("Map field 'm' cannot contain null keys", failure.message)
    }
  }

  private static MessageType footer(byte[] bytes) {
    ParquetFixFixtures.footer(bytes).schema
  }

  private static LogicalTypeAnnotation.DecimalLogicalTypeAnnotation decimalOf(MessageType schema, String... fieldPath) {
    Type type = schema
    fieldPath.each { String name -> type = type.asGroupType().getType(name) }
    type.asPrimitiveType().logicalTypeAnnotation as LogicalTypeAnnotation.DecimalLogicalTypeAnnotation
  }
}
