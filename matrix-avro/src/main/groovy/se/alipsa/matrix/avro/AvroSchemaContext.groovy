package se.alipsa.matrix.avro

import groovy.transform.PackageScope

import org.apache.avro.Schema

import se.alipsa.matrix.avro.exceptions.AvroSchemaException

/** Allocates and reuses named schemas within one schema build. */
@PackageScope
final class AvroSchemaContext {

  private final Map<String, RecordAvroSchemaDecl> declarations = [:]
  private final Map<String, String> locations = [:]
  private final Map<String, Schema> schemas = [:]
  private final Set<String> allocated = [] as Set<String>

  /** Reserves the root fullname, when building a complete Matrix schema. */
  AvroSchemaContext(Schema root = null) {
    if (root != null) {
      locations[root.fullName] = '<root>'
      schemas[root.fullName] = root
      allocated.add(root.fullName)
    }
  }

  /** Builds an isolated declaration with the same naming rules as the Matrix writer. */
  static Schema standalone(AvroSchemaDecl declaration, String name, String namespace) {
    AvroSchemaContext context = new AvroSchemaContext()
    context.reserve(declaration, name, namespace)
    context.build(declaration, name, namespace)
  }

  /** Reserves explicit names recursively, rejecting conflicting declarations before output. */
  void reserve(AvroSchemaDecl declaration, String column, String namespace) {
    reserve(declaration, column, column, namespace)
  }

  private void reserve(AvroSchemaDecl declaration, String column, String path, String namespace) {
    if (declaration instanceof RecordAvroSchemaDecl) {
      if (declaration.recordName) {
        String name = declaration.recordName
        AvroSchemaUtil.validateAvroFieldName(name, path)
        String fullName = fullname(name, namespace)
        if (locations.containsKey(fullName)) {
          if (declarations[fullName] == declaration) {
            return
          }
          throw new AvroSchemaException(
              "Conflicting record '$fullName' at $path and ${locations[fullName]}", column, null, null)
        }
        locations[fullName] = path
        declarations[fullName] = declaration
      }
      declaration.fields.each { String field, AvroSchemaDecl child -> reserve(child, column, "${path}.$field", namespace) }
    } else if (declaration instanceof ArrayAvroSchemaDecl) {
      reserve(declaration.elementType, column, "${path}[]", namespace)
    } else if (declaration instanceof MapAvroSchemaDecl) {
      reserve(declaration.valueType, column, "${path}{}", namespace)
    }
  }

  /** Allocates a generated record name without shadowing reserved or allocated fullnames. */
  Schema generatedRecord(String preferred, String namespace) {
    String name = preferred
    int suffix = 2
    while (locations.containsKey(fullname(name, namespace)) || allocated.contains(fullname(name, namespace))) {
      name = "${preferred}_${suffix++}"
    }
    Schema schema = Schema.createRecord(name, null, namespace, false)
    allocated.add(schema.fullName)
    schema
  }

  /** Builds a declaration, sharing the first schema for equal explicitly named records. */
  Schema build(AvroSchemaDecl declaration, String name, String namespace) {
    if (declaration instanceof RecordAvroSchemaDecl) {
      return buildRecord(declaration, name, namespace)
    }
    if (declaration instanceof ArrayAvroSchemaDecl) {
      return Schema.createArray(AvroSchemaUtil.nullableSchema(build(declaration.elementType, "${name}_item", namespace)))
    }
    if (declaration instanceof MapAvroSchemaDecl) {
      return Schema.createMap(AvroSchemaUtil.nullableSchema(build(declaration.valueType, "${name}_value", namespace)))
    }
    declaration.toAvroSchema(name, namespace)
  }

  private Schema buildRecord(RecordAvroSchemaDecl declaration, String name, String namespace) {
    String explicit = declaration.recordName
    String fullName = explicit ? fullname(explicit, namespace) : null
    if (fullName != null && schemas.containsKey(fullName)) {
      return schemas[fullName]
    }
    Schema record = explicit ? Schema.createRecord(explicit, null, namespace, false) : generatedRecord("${name}_record", namespace)
    if (fullName != null) {
      schemas[fullName] = record
    }
    List<Schema.Field> fields = []
    declaration.fields.each { String field, AvroSchemaDecl child ->
      AvroSchemaUtil.validateAvroFieldName(field, "${name}.$field")
      Schema value = build(child, "${name}_$field", namespace)
      fields.add(new Schema.Field(field, AvroSchemaUtil.nullableSchema(value), null as String, (Object) null))
    }
    record.setFields(fields)
    record
  }

  private static String fullname(String name, String namespace) {
    namespace ? "${namespace}.$name" : name
  }
}
