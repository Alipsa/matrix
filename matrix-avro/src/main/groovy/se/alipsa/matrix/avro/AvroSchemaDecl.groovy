package se.alipsa.matrix.avro

import groovy.transform.PackageScope

import org.apache.avro.Schema

import se.alipsa.matrix.core.spi.OptionMaps

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Typed declaration for explicit Avro schema overrides on Matrix columns.
 *
 * <p>Use the static factory methods to define a fixed decimal schema, force an
 * array or map value type, or force a record schema for record-like map columns.
 * Instances can be round-tripped through SPI option maps by calling {@link AvroSchemaDecl#toMap()}
 * and {@link AvroSchemaDecl#fromMap(java.util.Map)}.
 */
abstract class AvroSchemaDecl {

  private static final String KEY_KIND = 'kind'
  private static final String KIND_SCALAR = 'scalar'
  private static final String KIND_DECIMAL = 'decimal'
  private static final String KIND_BIG_INTEGER = 'biginteger'
  private static final String KIND_ARRAY = 'array'
  private static final String KIND_MAP = 'map'
  private static final String KIND_RECORD = 'record'
  private static final String KEY_PRECISION = 'precision'
  private static final int DEFAULT_BIG_INTEGER_PRECISION = 19

  private static final Map<Class<?>, AvroScalarTypeDecl> SCALAR_TYPE_BY_CLASS = [
      (String)        : AvroScalarTypeDecl.STRING,
      (Boolean)       : AvroScalarTypeDecl.BOOLEAN,
      (boolean.class) : AvroScalarTypeDecl.BOOLEAN,
      // Avro has no dedicated BYTE or SHORT scalar, so both widen to INT on write.
      (Integer)       : AvroScalarTypeDecl.INT,
      (int.class)     : AvroScalarTypeDecl.INT,
      (Short)         : AvroScalarTypeDecl.INT,
      (short.class)   : AvroScalarTypeDecl.INT,
      (Byte)          : AvroScalarTypeDecl.INT,
      (byte.class)    : AvroScalarTypeDecl.INT,
      (Long)          : AvroScalarTypeDecl.LONG,
      (long.class)    : AvroScalarTypeDecl.LONG,
      (Float)         : AvroScalarTypeDecl.FLOAT,
      (float.class)   : AvroScalarTypeDecl.FLOAT,
      (Double)        : AvroScalarTypeDecl.DOUBLE,
      (double.class)  : AvroScalarTypeDecl.DOUBLE,
      (byte[].class)  : AvroScalarTypeDecl.BYTES,
      (LocalDate)     : AvroScalarTypeDecl.DATE,
      (java.sql.Date) : AvroScalarTypeDecl.DATE,
      (LocalTime)     : AvroScalarTypeDecl.TIME_MILLIS,
      (java.sql.Time) : AvroScalarTypeDecl.TIME_MILLIS,
      (Instant)       : AvroScalarTypeDecl.TIMESTAMP_MILLIS,
      (Date)          : AvroScalarTypeDecl.TIMESTAMP_MILLIS,
      (LocalDateTime) : AvroScalarTypeDecl.LOCAL_TIMESTAMP_MICROS,
      (UUID)          : AvroScalarTypeDecl.UUID
  ].asImmutable() as Map<Class<?>, AvroScalarTypeDecl>
  /**
   * Creates a scalar schema declaration.
   *
   * @param scalarType the scalar Avro type to use
   * @return a scalar schema declaration
   */
  static AvroSchemaDecl scalar(AvroScalarTypeDecl scalarType) {
    if (scalarType == null) {
      throw new IllegalArgumentException('scalarType must not be null')
    }
    new ScalarAvroSchemaDecl(scalarType)
  }
  /**
   * Creates a scalar schema declaration from a supported Java type.
   *
   * <p>Use {@link #decimal(int, int)} for {@link BigDecimal} instead of this method.
   * {@link BigInteger} uses a lossless scale-zero decimal with precision 19, which
   * covers the range previously supported by Avro {@code long}.
   * Use {@link #array(AvroSchemaDecl)}, {@link #map(AvroSchemaDecl)}, or
   * {@link #record(Map)} for nested collection types.
   *
   * @param javaType the Java type to map to an Avro scalar declaration
   * @return a scalar schema declaration
   */
  static AvroSchemaDecl type(Class<?> javaType) {
    if (javaType == null) {
      throw new IllegalArgumentException('javaType must not be null')
    }
    if (javaType == BigDecimal) {
      throw new IllegalArgumentException('Use AvroSchemaDecl.decimal(precision, scale) for BigDecimal declarations')
    }
    if (javaType == BigInteger) {
      return bigInteger(DEFAULT_BIG_INTEGER_PRECISION)
    }
    if (javaType == List || javaType == Map || javaType == Object || javaType == Number) {
      throw new IllegalArgumentException(
          "Use array(...), map(...), or record(...) declarations instead of type(${javaType.simpleName})"
      )
    }
    scalar(toScalarType(javaType))
  }
  /**
   * Creates a fixed decimal schema declaration.
   *
   * @param precision the decimal precision
   * @param scale the decimal scale
   * @return a decimal schema declaration
   */
  static AvroSchemaDecl decimal(int precision, int scale) {
    validateDecimal(precision, scale, KIND_DECIMAL)
    new DecimalAvroSchemaDecl(precision, scale)
  }
  /**
   * Creates a fixed decimal schema declaration for a Matrix column.
   *
   * @param precision the decimal precision
   * @param scale the decimal scale
   * @return a decimal schema declaration
   */
  static AvroSchemaDecl decimalColumn(int precision, int scale) {
    decimal(precision, scale)
  }
  /**
   * Creates a scale-zero decimal declaration that preserves {@link BigInteger} values.
   *
   * @param precision the required decimal precision
   * @return a BigInteger declaration
   */
  static AvroSchemaDecl bigInteger(int precision) {
    validateDecimal(precision, 0, displayName(KIND_BIG_INTEGER))
    new BigIntegerAvroSchemaDecl(precision)
  }
  /**
   * Creates an array schema declaration.
   *
   * @param elementType the schema declaration for array elements
   * @return an array schema declaration
   */
  static AvroSchemaDecl array(AvroSchemaDecl elementType) {
    if (elementType == null) {
      throw new IllegalArgumentException('array elementType must not be null')
    }
    new ArrayAvroSchemaDecl(elementType)
  }
  /**
   * Creates an array schema declaration from a supported Java element type.
   *
   * @param elementType the Java element type
   * @return an array schema declaration
   */
  static AvroSchemaDecl arrayOf(Class<?> elementType) {
    array(type(elementType))
  }
  /**
   * Creates an array schema declaration from an Avro scalar element type.
   *
   * @param elementType the Avro scalar element type
   * @return an array schema declaration
   */
  static AvroSchemaDecl arrayOf(AvroScalarTypeDecl elementType) {
    array(scalar(elementType))
  }
  /**
   * Creates a map schema declaration.
   *
   * @param valueType the schema declaration for map values
   * @return a map schema declaration
   */
  static AvroSchemaDecl map(AvroSchemaDecl valueType) {
    if (valueType == null) {
      throw new IllegalArgumentException('map valueType must not be null')
    }
    new MapAvroSchemaDecl(valueType)
  }
  /**
   * Creates a map schema declaration from a supported Java value type.
   *
   * @param valueType the Java value type
   * @return a map schema declaration
   */
  static AvroSchemaDecl mapOf(Class<?> valueType) {
    map(type(valueType))
  }
  /**
   * Creates a map schema declaration from an Avro scalar value type.
   *
   * @param valueType the Avro scalar value type
   * @return a map schema declaration
   */
  static AvroSchemaDecl mapOf(AvroScalarTypeDecl valueType) {
    map(scalar(valueType))
  }
  /**
   * Creates a record schema declaration using the default nested record name for the column.
   *
   * @param fields the record fields and their schema declarations
   * @return a record schema declaration
   */
  static AvroSchemaDecl record(Map<String, AvroSchemaDecl> fields) {
    record(null, fields)
  }
  /**
   * Creates a record schema declaration.
   *
   * @param recordName optional Avro record name override for the nested record
   * @param fields the record fields and their schema declarations
   * @return a record schema declaration
   */
  static AvroSchemaDecl record(String recordName, Map<String, AvroSchemaDecl> fields) {
    new RecordAvroSchemaDecl(recordName, validateFields(fields))
  }
  /**
   * Parses a schema declaration from an SPI-friendly nested map.
   *
   * @param value the map representation of a schema declaration
   * @return the parsed schema declaration
   */
  static AvroSchemaDecl fromMap(Map<String, ?> value) {
    if (value == null) {
      throw new IllegalArgumentException('Schema declaration must not be null')
    }
    Map<String, Object> normalized = normalizeNestedKeys(value)
    String kind = OptionMaps.stringValueOrNull(normalized.kind)
    if (kind == null) {
      throw new IllegalArgumentException("Schema declaration must include 'kind'")
    }
    switch (kind.toLowerCase(Locale.ROOT)) {
      case KIND_SCALAR -> parseScalarDecl(normalized)
      case KIND_DECIMAL -> parseDecimalDecl(normalized)
      case KIND_BIG_INTEGER -> parseBigIntegerDecl(normalized)
      case KIND_ARRAY -> parseArrayDecl(normalized)
      case KIND_MAP -> parseMapDecl(normalized)
      case KIND_RECORD -> parseRecordDecl(normalized)
      default -> throw new IllegalArgumentException("Unsupported schema declaration kind '$kind'")
    }
  }
  /**
   * Converts this declaration to an SPI-friendly nested map.
   *
   * @return map representation of this schema declaration
   */
  abstract Map<String, ?> toMap()
  @PackageScope
  abstract Schema toAvroSchema(String defaultName, String namespace)
  /**
   * Parses the nested `columnSchemas` SPI option map used by {@link AvroWriteOptions}.
   */
  @PackageScope
  static Map<String, AvroSchemaDecl> columnSchemasValue(Object value, String optionName) {
    if (!(Map.isInstance(value))) {
      throw new IllegalArgumentException("$optionName must be a Map<String, AvroSchemaDecl> but was ${value?.class}")
    }
    Map<String, AvroSchemaDecl> result = [:]
    ((Map<?, ?>) value).each { key, item ->
      String columnName = requireName(String.valueOf(key), optionName)
      result[columnName] = schemaDeclValue(item, "$optionName[$columnName]")
    }
    result
  }
  /**
   * Serializes typed column schema declarations back to the SPI map shape used by {@link AvroWriteOptions}.
   */
  @PackageScope
  static Map<String, ?> columnSchemasToMap(Map<String, AvroSchemaDecl> value) {
    Map<String, Object> result = [:]
    value.each { String key, AvroSchemaDecl item ->
      result[key] = item.toMap()
    }
    result
  }
  @PackageScope
  static AvroScalarTypeDecl scalarTypeForClass(Class<?> javaType) {
    SCALAR_TYPE_BY_CLASS[javaType]
  }
  private static AvroScalarTypeDecl toScalarType(Class<?> javaType) {
    AvroScalarTypeDecl scalarType = scalarTypeForClass(javaType)
    if (scalarType != null) {
      return scalarType
    }
    throw new IllegalArgumentException("Unsupported scalar Java type '${javaType.name}' for explicit Avro schema control")
  }
  private static Map<String, Object> normalizeNestedKeys(Map<String, ?> value) {
    Map<String, Object> normalized = [:]
    value.each { key, item ->
      normalized[String.valueOf(key).toLowerCase(Locale.ROOT)] = item
    }
    normalized
  }
  private static AvroSchemaDecl schemaDeclValue(Object value, String optionName) {
    if (AvroSchemaDecl.isInstance(value)) {
      return value as AvroSchemaDecl
    }
    if (AvroScalarTypeDecl.isInstance(value)) {
      return scalar(value as AvroScalarTypeDecl)
    }
    if (Map.isInstance(value)) {
      return fromMap(value as Map<String, ?>)
    }
    if (value != null) {
      String text = String.valueOf(value)
      try {
        return scalar(AvroScalarTypeDecl.valueOf(text.toUpperCase(Locale.ROOT)))
      } catch (IllegalArgumentException ignored) {
        // fall through
      }
    }
    throw new IllegalArgumentException(
        "$optionName must be an AvroSchemaDecl, AvroScalarTypeDecl, or declaration Map but was ${value?.class}"
    )
  }
  private static Map<String, AvroSchemaDecl> recordFieldsValue(Object value, String optionName) {
    if (!(Map.isInstance(value))) {
      throw new IllegalArgumentException("$optionName must be a Map<String, AvroSchemaDecl> but was ${value?.class}")
    }
    Map<String, AvroSchemaDecl> result = [:]
    ((Map<?, ?>) value).each { key, item ->
      String fieldName = requireName(String.valueOf(key), optionName)
      result[fieldName] = schemaDeclValue(item, "$optionName[$fieldName]")
    }
    if (result.isEmpty()) {
      throw new IllegalArgumentException("$optionName must contain at least one field")
    }
    result
  }
  private static Map<String, AvroSchemaDecl> validateFields(Map<String, AvroSchemaDecl> fields) {
    if (fields == null || fields.isEmpty()) {
      throw new IllegalArgumentException('record fields must contain at least one field')
    }
    Map<String, AvroSchemaDecl> result = [:]
    fields.each { String key, AvroSchemaDecl value ->
      String fieldName = requireName(key, 'record fields')
      if (value == null) {
        throw new IllegalArgumentException("record fields[$fieldName] must not be null")
      }
      result[fieldName] = value
    }
    result
  }
  private static String requireName(String value, String optionName) {
    String trimmed = value?.trim()
    if (trimmed == null || trimmed.isEmpty()) {
      throw new IllegalArgumentException("$optionName must not contain blank names")
    }
    trimmed
  }
  private static AvroScalarTypeDecl scalarTypeValue(Object value, String optionName) {
    if (AvroScalarTypeDecl.isInstance(value)) {
      return value as AvroScalarTypeDecl
    }
    String text = OptionMaps.stringValueOrNull(value)
    if (text == null) {
      throw new IllegalArgumentException("$optionName must not be null")
    }
    try {
      return AvroScalarTypeDecl.valueOf(text.toUpperCase(Locale.ROOT))
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Unsupported $optionName value '$text'", e)
    }
  }
  private static int intValue(Object value, String optionName) {
    try {
      return new BigDecimal(String.valueOf(value)).intValueExact()
    } catch (Exception e) {
      throw new IllegalArgumentException("$optionName must be an integer but was $value", e)
    }
  }
  private static void validateDecimal(int precision, int scale, String optionName) {
    if (precision <= 0) {
      throw new IllegalArgumentException("$optionName precision must be > 0 but was $precision")
    }
    if (scale < 0) {
      throw new IllegalArgumentException("$optionName scale must be >= 0 but was $scale")
    }
    if (scale > precision) {
      throw new IllegalArgumentException("$optionName scale must be <= precision but was $scale > $precision")
    }
  }
  private static String displayName(String kind) {
    kind == KIND_BIG_INTEGER ? 'bigInteger' : kind
  }
  private static void ensureOnlyKeys(Map<String, Object> value, String optionName, Set<String> allowedKeys) {
    List<String> unexpected = value.keySet().findAll { String key -> !allowedKeys.contains(key) }.sort()
    if (!unexpected.isEmpty()) {
      throw new IllegalArgumentException(
          "$optionName declaration does not support keys ${unexpected}; allowed keys are ${allowedKeys.sort()}"
      )
    }
  }
  private static AvroSchemaDecl parseScalarDecl(Map<String, Object> normalized) {
    ensureOnlyKeys(normalized, KIND_SCALAR, [KEY_KIND, 'scalartype'] as Set<String>)
    scalar(scalarTypeValue(normalized.scalartype, 'scalar.scalarType'))
  }
  private static AvroSchemaDecl parseDecimalDecl(Map<String, Object> normalized) {
    ensureOnlyKeys(normalized, KIND_DECIMAL, [KEY_KIND, KEY_PRECISION, 'scale'] as Set<String>)
    decimal(intValue(normalized.precision, 'decimal.precision'),
        intValue(normalized.scale, 'decimal.scale'))
  }
  private static AvroSchemaDecl parseBigIntegerDecl(Map<String, Object> normalized) {
    ensureOnlyKeys(normalized, KIND_BIG_INTEGER, [KEY_KIND, KEY_PRECISION] as Set<String>)
    bigInteger(intValue(normalized.precision, 'bigInteger.precision'))
  }
  private static AvroSchemaDecl parseArrayDecl(Map<String, Object> normalized) {
    ensureOnlyKeys(normalized, KIND_ARRAY, [KEY_KIND, 'elementtype'] as Set<String>)
    array(schemaDeclValue(normalized.elementtype, 'array.elementType'))
  }
  private static AvroSchemaDecl parseMapDecl(Map<String, Object> normalized) {
    ensureOnlyKeys(normalized, KIND_MAP, [KEY_KIND, 'valuetype'] as Set<String>)
    map(schemaDeclValue(normalized.valuetype, 'map.valueType'))
  }
  private static AvroSchemaDecl parseRecordDecl(Map<String, Object> normalized) {
    ensureOnlyKeys(normalized, KIND_RECORD, [KEY_KIND, 'recordname', 'fields'] as Set<String>)
    record(OptionMaps.stringValueOrNull(normalized.recordname), recordFieldsValue(normalized.fields, 'record.fields'))
  }

}
