package se.alipsa.matrix.avro

import static org.junit.jupiter.api.Assertions.*

import org.apache.avro.Schema
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.avro.exceptions.AvroSchemaException
import se.alipsa.matrix.avro.exceptions.AvroValidationException
import se.alipsa.matrix.core.Matrix

class AvroSchemaNamesTest {

  @TempDir
  File directory

  @Test
  void rootAndGeneratedNamesAreUniqueAndStable() {
    Matrix input = Matrix.builder('person_record').columns(person: [[name: 'Alice']]).types(Map).build()
    Schema schema = MatrixAvroWriter.buildSchema(input, false)
    assertEquals('person_record_2', branch(schema, 'person').name)
    assertEquals(schema, MatrixAvroWriter.buildSchema(input, false))
    assertEquals([name: 'Alice'], roundTrip(input)[0, 'person'])
    Matrix ordinary = Matrix.builder('People').columns(person: [[name: 'Alice']]).types(Map).build()
    assertEquals('person_record', branch(MatrixAvroWriter.buildSchema(ordinary, false), 'person').name)
    AvroWriteOptions differentNamespace = new AvroWriteOptions().schemaName('com.x.person_record').namespace('com.y')
    Schema dotted = MatrixAvroWriter.buildSchema(input, differentNamespace)
    assertEquals('com.x.person_record', dotted.fullName)
    assertEquals('com.y.person_record', branch(dotted, 'person').fullName)
    assertEquals([name: 'Alice'], roundTrip(input, differentNamespace)[0, 'person'])
  }

  @Test
  void nestedGeneratedNamesDoNotCollideWithExplicitOrInferredColumns() {
    Matrix input = Matrix.builder('Root').columns(a: [[b: [x: 1]]], a_b: [[y: 2]]).types(Map, Map).build()
    [false, true].each { boolean explicitSecond ->
      AvroWriteOptions options = new AvroWriteOptions().columnSchema('a', AvroSchemaDecl.record([
          b: AvroSchemaDecl.record([x: AvroSchemaDecl.type(Integer)])
      ]))
      if (explicitSecond) {
        options.columnSchema('a_b', AvroSchemaDecl.record([y: AvroSchemaDecl.type(Integer)]))
      }
      Matrix output = roundTrip(input, options)
      assertEquals([b: [x: 1]], output[0, 'a'])
      assertEquals([y: 2], output[0, 'a_b'])
    }
  }

  @Test
  void generatedNamesInsideArraysAndMapsRespectReservedExplicitNames() {
    Matrix input = Matrix.builder('Root').columns(
        a: [[[x: 1]]], b: [[key: [y: 2]]], c: [[z: 3]], d: [[w: 4]]).types(List, Map, Map, Map).build()
    AvroWriteOptions options = new AvroWriteOptions()
        .columnSchema('a', AvroSchemaDecl.array(AvroSchemaDecl.record([x: AvroSchemaDecl.type(Integer)])))
        .columnSchema('b', AvroSchemaDecl.map(AvroSchemaDecl.record([y: AvroSchemaDecl.type(Integer)])))
        .columnSchema('c', AvroSchemaDecl.record('a_item_record', [z: AvroSchemaDecl.type(Integer)]))
        .columnSchema('d', AvroSchemaDecl.record('b_value_record', [w: AvroSchemaDecl.type(Integer)]))
    Schema schema = MatrixAvroWriter.buildSchema(input, options)
    assertEquals('a_item_record_2', branch(schema, 'a').elementType.types[1].name)
    assertEquals('b_value_record_2', branch(schema, 'b').valueType.types[1].name)
    Matrix output = roundTrip(input, options)
    input.columnNames().each { String col -> assertEquals(input[0, col], output[0, col]) }
  }

  @Test
  void equalNamedDeclarationsReuseTheirFirstSchemaIncludingUnnamedChildren() {
    def name = AvroSchemaDecl.type(String)
    def address = AvroSchemaDecl.record([city: name])
    def person = AvroSchemaDecl.record('Person', [name: name, addr: address])
    def reordered = AvroSchemaDecl.record('Person', [addr: AvroSchemaDecl.record([city: name]), name: name])
    assertEquals(person, reordered)
    [person, reordered].each { AvroSchemaDecl second ->
      Matrix input = Matrix.builder('Root').columns(
          p: [[name: 'a', addr: [city: 'x']]], q: [[name: 'b', addr: [city: 'y']]]).types(Map, Map).build()
      AvroWriteOptions options = new AvroWriteOptions().columnSchema('p', person).columnSchema('q', second)
      Schema schema = MatrixAvroWriter.buildSchema(input, options)
      assertSame(branch(schema, 'p'), branch(schema, 'q'))
      assertEquals('p_addr_record', branch(branch(schema, 'p'), 'addr').name)
      Matrix output = roundTrip(input, options)
      assertEquals(input[0, 'p'], output[0, 'p'])
      assertEquals(input[0, 'q'], output[0, 'q'])
    }
  }

  @Test
  void conflictingExplicitNamesFailBeforeOutputIsTouched() {
    Matrix input = Matrix.builder('Root').columns(p: [[x: 1]], q: [[y: 2]]).types(Map, Map).build()
    [new AvroWriteOptions()
         .columnSchema('p', AvroSchemaDecl.record('Same', [x: AvroSchemaDecl.type(Integer)]))
         .columnSchema('q', AvroSchemaDecl.record('Same', [y: AvroSchemaDecl.type(Integer)])),
     new AvroWriteOptions().columnSchema('p', AvroSchemaDecl.record('Root', [x: AvroSchemaDecl.type(Integer)]))
    ].each { AvroWriteOptions options ->
      File file = new File(directory, 'existing.avro')
      file.text = 'original'
      def output = new ByteArrayOutputStream()
      def failure = assertThrows(AvroSchemaException) { MatrixAvroWriter.write(input, file, options) }
      assertTrue(failure.message.contains('p'))
      assertEquals('original', file.text)
      assertThrows(AvroSchemaException) { MatrixAvroWriter.write(input, file.toPath(), options) }
      assertThrows(AvroSchemaException) { MatrixAvroWriter.write(input, output, options) }
      assertEquals(0, output.size())
    }
  }

  @Test
  void nestedConflictsReportDistinctPathsAndTheActualTopLevelColumn() {
    AvroSchemaDecl nested = AvroSchemaDecl.record('P', [x: AvroSchemaDecl.type(Integer)])
    AvroSchemaDecl other = AvroSchemaDecl.record('P', [y: AvroSchemaDecl.type(Integer)])
    [[AvroSchemaDecl.record([b: nested]), 'a_b', 'a.b'],
     [AvroSchemaDecl.array(nested), 'a_item', 'a[]'],
     [AvroSchemaDecl.map(nested), 'a_value', 'a{}']].each { AvroSchemaDecl declaration, String flat, String path ->
      Matrix input = Matrix.builder('Root').columns([a: [null], (flat): [null]]).types(Object, Object).build()
      [false, true].each { boolean nestedLast ->
        Map<String, AvroSchemaDecl> declarations = nestedLast ? [(flat): other, a: declaration] : [a: declaration, (flat): other]
        def options = new AvroWriteOptions().columnSchemas(declarations)
        def failure = assertThrows(AvroSchemaException) { MatrixAvroWriter.buildSchema(input, options) }
        assertEquals(nestedLast ? 'a' : flat, failure.columnName)
        assertTrue(failure.message.contains(nestedLast ? "at $path and $flat" : "at $flat and $path"))
      }
    }
  }

  @Test
  void schemaConflictsDoNotCreateParentDirectoriesAndNullFilesRetainTheirError() {
    Matrix input = Matrix.builder('Root').columns(p: [[x: 1]]).types(Map).build()
    def options = new AvroWriteOptions().columnSchema('p',
        AvroSchemaDecl.record('Root', [x: AvroSchemaDecl.type(Integer)]))
    File file = new File(directory, 'missing/parent/output.avro')
    assertThrows(AvroSchemaException) { MatrixAvroWriter.write(input, file, options) }
    assertFalse(file.parentFile.exists())
    assertThrows(AvroSchemaException) { MatrixAvroWriter.write(input, file.toPath(), options) }
    assertFalse(file.parentFile.exists())
    def failure = assertThrows(AvroValidationException) { MatrixAvroWriter.write(input, (File) null, options) }
    assertTrue(failure.message.contains('file'))
  }

  private static Schema branch(Schema schema, String field) {
    schema.getField(field).schema().types[1]
  }

  private static Matrix roundTrip(Matrix matrix, AvroWriteOptions options = AvroWriteOptions.defaults()) {
    Schema schema = MatrixAvroWriter.buildSchema(matrix, options)
    assertEquals(schema, new Schema.Parser().parse(schema.toString()))
    byte[] bytes = MatrixAvroWriter.writeBytes(matrix, options)
    assertEquals(schema, MatrixAvroReader.schema(bytes))
    MatrixAvroReader.read(bytes)
  }
}
