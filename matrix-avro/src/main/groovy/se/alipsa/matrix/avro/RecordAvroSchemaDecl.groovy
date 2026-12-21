package se.alipsa.matrix.avro

import groovy.transform.EqualsAndHashCode
import groovy.transform.PackageScope
import groovy.transform.ToString

import org.apache.avro.Schema

/**
 * Avro schema declaration for record columns.
 */
@PackageScope
@EqualsAndHashCode
@ToString(includeNames = true)
class RecordAvroSchemaDecl extends AvroSchemaDecl {

  final String recordName
  final Map<String, AvroSchemaDecl> fields
  RecordAvroSchemaDecl(String recordName, Map<String, AvroSchemaDecl> fields) {
    this.recordName = recordName
    this.fields = fields.asImmutable()
  }
  @Override
  Map<String, ?> toMap() {
    Map<String, Object> result = [kind: 'record', fields: AvroSchemaDecl.columnSchemasToMap(fields)]
    if (recordName != null) {
      result.recordName = recordName
    }
    result
  }
  @Override
  @PackageScope
  Schema toAvroSchema(String defaultName, String namespace) {
    AvroSchemaContext.standalone(this, defaultName, namespace)
  }

}
