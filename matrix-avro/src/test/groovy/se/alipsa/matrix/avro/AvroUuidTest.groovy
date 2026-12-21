package se.alipsa.matrix.avro

import static org.junit.jupiter.api.Assertions.*

import org.apache.avro.Conversions
import org.apache.avro.LogicalTypes
import org.apache.avro.Schema
import org.apache.avro.file.DataFileStream
import org.apache.avro.file.DataFileWriter
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericDatumReader
import org.apache.avro.generic.GenericDatumWriter
import org.junit.jupiter.api.Test

import se.alipsa.matrix.avro.exceptions.AvroSchemaException
import se.alipsa.matrix.core.Matrix

class AvroUuidTest {

  @Test
  void fixedUuidsReadAsCanonicalStringsAtEveryNestingLevel() {
    Schema fixed = LogicalTypes.uuid().addToSchema(Schema.createFixed('Identifier', null, null, 16))
    Schema nested = Schema.createRecord('Nested', null, null, false)
    nested.fields = [new Schema.Field('id', fixed)]
    ['00112233-4455-6677-8899-aabbccddeeff', '00000000-0000-0000-0000-000000000000',
     'ffffffff-ffff-ffff-ffff-ffffffffffff'].each { String text ->
      def raw = new Conversions.UUIDConversion().toFixed(UUID.fromString(text), fixed, fixed.logicalType)
      def record = new GenericData.Record(nested)
      record.put('id', raw)
      [[fixed, raw, text, String],
       [AvroSchemaUtil.nullableSchema(fixed), raw, text, String],
       [Schema.createArray(fixed), [raw], [text], List],
       [Schema.createMap(fixed), [key: raw], [key: text], Map],
       [nested, record, [id: text], Map]].each { Schema field, datum, expected, Class type ->
        Matrix output = MatrixAvroReader.read(fixture(field, [datum]))
        assertEquals(expected, output[0, 'value'])
        assertEquals(type, output.type('value'))
        assertEquals(type, MatrixAvroReader.read(fixture(field, [])).type('value'))
      }
    }
    Matrix nulls = MatrixAvroReader.read(fixture(AvroSchemaUtil.nullableSchema(fixed), [null]))
    assertNull(nulls[0, 'value'])
    assertEquals(String, nulls.type('value'))
  }

  @Test
  void stringReadsRetainStoredSpelling() {
    Schema string = LogicalTypes.uuid().addToSchema(Schema.create(Schema.Type.STRING))
    ['00112233-4455-6677-8899-AABBCCDDEEFF', 'not-a-uuid'].each { String text ->
      assertEquals(text, MatrixAvroReader.read(fixture(string, [text]))[0, 'value'])
    }
  }

  @Test
  void writesRejectMalformedUuidsWithRowAndColumnContext() {
    def invalid = ['not-a-uuid', '1-1-1-1-1', '0-0-0-0-0',
                   ' 00112233-4455-6677-8899-aabbccddeeff', '00112233-4455-6677-8899-aabbccddeeff\n',
                   '{00112233-4455-6677-8899-aabbccddeeff}',
                   'g0112233-4455-6677-8899-aabbccddeeff', '001122334-455-6677-8899-aabbccddeeff']
    invalid.each { String text ->
      [[text, AvroSchemaDecl.type(UUID)],
       [[text], AvroSchemaDecl.arrayOf(UUID)],
       [[key: text], AvroSchemaDecl.mapOf(UUID)],
       [[id: text], AvroSchemaDecl.record([id: AvroSchemaDecl.type(UUID)])]].each { value, AvroSchemaDecl decl ->
        Matrix matrix = Matrix.builder('Ids').columns(value: [null, value]).types(Object).build()
        def options = new AvroWriteOptions().columnSchema('value', decl)
        def failure = assertThrows(AvroSchemaException) { MatrixAvroWriter.writeBytes(matrix, options) }
        assertEquals('value', failure.columnName)
        assertEquals(1, failure.rowNumber)
        assertTrue(failure.message.contains('Invalid UUID'))
      }
    }
  }

  @Test
  void validStringAndObjectWritesInteroperateWithAvroUuidConversion() {
    String uppercase = '00112233-4455-6677-8899-AABBCCDDEEFF'
    UUID uuid = UUID.fromString(uppercase)
    Matrix matrix = Matrix.builder('Ids').columns(value: [uppercase, uuid]).types(Object).build()
    def options = new AvroWriteOptions().columnSchema('value', AvroSchemaDecl.type(UUID))
    byte[] bytes = MatrixAvroWriter.writeBytes(matrix, options)
    assertEquals(uppercase, MatrixAvroReader.read(bytes)[0, 'value'])
    def model = new GenericData()
    model.addLogicalTypeConversion(new Conversions.UUIDConversion())
    try (def reader = new DataFileStream(new ByteArrayInputStream(bytes), new GenericDatumReader(null, null, model))) {
      assertEquals(uuid, reader.next().get('value'))
      assertEquals(uuid, reader.next().get('value'))
    }
  }

  private static byte[] fixture(Schema field, List values) {
    Schema schema = Schema.createRecord('Ids', null, null, false)
    schema.fields = [new Schema.Field('value', field)]
    def output = new ByteArrayOutputStream()
    try (def writer = new DataFileWriter(new GenericDatumWriter(schema))) {
      writer.create(schema, output)
      values.each { value ->
        def record = new GenericData.Record(schema)
        record.put('value', value)
        writer.append(record)
      }
    }
    output.toByteArray()
  }
}
