package se.alipsa.matrix.json

import se.alipsa.matrix.core.spi.OptionDescriptor
import se.alipsa.matrix.core.spi.OptionMaps

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Typed options for JSON read operations via the SPI.
 */
class JsonReadOptions {

  private static final String OPT_CHARSET = 'charset'
  private static final String OPT_MATRIX_NAME = 'matrixname'
  private static final String OPT_TYPES = 'types'
  private static final String OPT_ALLOW_DUPLICATE_PROPERTIES = 'allowDuplicateProperties'

  boolean allowDuplicateProperties = false
  Charset charset = StandardCharsets.UTF_8
  String matrixName = null
  List<Class> types = null
  String dateTimeFormat = null

  /**
   * Allows repeated JSON property names for trusted input, keeping the last value.
   * @param value true to disable duplicate detection (default false)
   * @return this options instance
   */
  JsonReadOptions allowDuplicateProperties(boolean value) {
    this.allowDuplicateProperties = value
    this
  }

  JsonReadOptions charset(Charset value) {
    this.charset = Objects.requireNonNull(value, 'charset cannot be null')
    this
  }

  JsonReadOptions charset(String value) {
    this.charset = Charset.forName(value)
    this
  }

  /**
   * Set the name for the resulting Matrix, overriding any file-derived name.
   *
   * @param value the matrix name
   * @return this options instance for chaining
   */
  JsonReadOptions matrixName(String value) {
    this.matrixName = value
    this
  }

  /**
   * Set column types for automatic conversion after parsing.
   *
   * @param value list of column type classes
   * @return this options instance for chaining
   */
  JsonReadOptions types(List<Class> value) {
    validateTypes(value)
    this.@types = value
    this
  }

  /**
   * Set column types for automatic conversion after parsing.
   *
   * @param value list of column type classes
   */
  void setTypes(List<Class> value) {
    types(value)
  }

  /**
   * Set the date/time format pattern used during type conversion.
   *
   * @param value date/time format pattern (e.g. 'yyyy-MM-dd')
   * @return this options instance for chaining
   */
  JsonReadOptions dateTimeFormat(String value) {
    this.dateTimeFormat = value
    this
  }

  static JsonReadOptions fromMap(Map<String, ?> options) {
    JsonReadOptions result = new JsonReadOptions()
    Map<String, Object> normalized = OptionMaps.normalizeKeys(options)
    Boolean allowDuplicates = OptionMaps.booleanValueOrNull(normalized.get(OPT_ALLOW_DUPLICATE_PROPERTIES.toLowerCase(Locale.ROOT)),
        OPT_ALLOW_DUPLICATE_PROPERTIES)
    if (allowDuplicates != null) {
      result.allowDuplicateProperties(allowDuplicates)
    }
    if (normalized.containsKey(OPT_CHARSET)) {
      Object value = normalized.get(OPT_CHARSET)
      if (value instanceof Charset) {
        result.charset(value as Charset)
      } else if (value instanceof CharSequence) {
        result.charset(String.valueOf(value))
      } else if (value != null) {
        throw new IllegalArgumentException("${OPT_CHARSET} must be a Charset or String but was ${value?.class}")
      }
    }
    if (normalized.containsKey(OPT_MATRIX_NAME) || normalized.containsKey('tablename')) {
      String key = normalized.containsKey(OPT_MATRIX_NAME) ? OPT_MATRIX_NAME : 'tablename'
      Object val = normalized[key]
      if (val != null) {
        result.matrixName(String.valueOf(val))
      }
    }
    if (normalized.containsKey(OPT_TYPES)) {
      Object value = normalized.get(OPT_TYPES)
      if (value instanceof List) {
        result.types(value as List<Class>)
      } else if (value != null && value.class.isArray()) {
        if (value.class != Class[]) {
          throw new IllegalArgumentException("types must be a List<Class> or Class[] but was ${value.class}")
        }
        result.types((value as Class[]).toList())
      } else if (value != null) {
        throw new IllegalArgumentException("types must be a List<Class> or Class[] but was ${value.class}")
      }
    }
    if (normalized.containsKey('datetimeformat')) {
      Object value = normalized.datetimeformat
      if (value != null) {
        result.dateTimeFormat(String.valueOf(value))
      }
    }
    result
  }

  private static void validateTypes(List value) {
    if (value == null) {
      return
    }
    value.eachWithIndex { Object element, int index ->
      if (!(element instanceof Class)) {
        throw new IllegalArgumentException("types[${index}] must be a Class but was ${element?.class}")
      }
    }
  }

  Map<String, ?> toMap() {
    Map<String, Object> m = [charset: (Object) charset, allowDuplicateProperties: allowDuplicateProperties]
    if (matrixName != null) {
      m.matrixName = matrixName
    }
    if (types != null) {
      m.types = types
    }
    if (dateTimeFormat != null) {
      m.dateTimeFormat = dateTimeFormat
    }
    m
  }

  static String describe() {
    OptionDescriptor.describe(descriptors())
  }

  static List<OptionDescriptor> descriptors() {
    [
        new OptionDescriptor(OPT_ALLOW_DUPLICATE_PROPERTIES, Boolean, String.valueOf(Boolean.FALSE), 'Allow duplicate property names in trusted JSON (last value wins)'),
        new OptionDescriptor(OPT_CHARSET, Charset, 'UTF-8', 'The character encoding to use when reading JSON'),
        new OptionDescriptor('matrixName', String, null, 'Override the name for the resulting Matrix (default: derived from filename). Also accepted as tableName'),
        new OptionDescriptor(OPT_TYPES, List, null, 'List of column types for automatic conversion after parsing'),
        new OptionDescriptor('dateTimeFormat', String, null, 'Date/time format pattern for type conversion')
    ]
  }
}
