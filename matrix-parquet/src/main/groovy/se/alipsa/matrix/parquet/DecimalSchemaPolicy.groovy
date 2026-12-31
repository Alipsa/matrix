package se.alipsa.matrix.parquet

import groovy.transform.PackageScope

/** Shared exact-decimal settings for top-level and nested logical field paths. */
@PackageScope
final class DecimalSchemaPolicy {
  final Map<String, int[]> settings
  final boolean infer
  final Integer precision
  final Integer scale
  /** Raw user-facing dotted path used for decimalMeta settings and error messages. */
  final String path
  /** Escaped path used as matrix.nestedTypes key; unambiguous even for dotted or backslash-containing names. */
  final String nestedPath
  final org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit timestampUnit
  final Map<String, String> nestedTypes
  final Set<String> used

  @SuppressWarnings('ParameterCount') // Child policies share write-scoped settings and metadata accumulators.
  DecimalSchemaPolicy(Map<String, int[]> settings, boolean infer = true, Integer precision = null,
      Integer scale = null, String path = '', Set<String> used = new HashSet<>(),
      org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit timestampUnit = org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit.MICROS,
      Map<String, String> nestedTypes = [:], String nestedPath = '') {
    this.timestampUnit = timestampUnit
    this.nestedTypes = nestedTypes
    this.settings = settings
    this.infer = infer
    this.precision = precision
    this.scale = scale
    this.path = path
    this.nestedPath = nestedPath
    this.used = used
  }

  DecimalSchemaPolicy child(String name) {
    String childPath = path.empty ? name : "$path.$name".toString()
    new DecimalSchemaPolicy(settings, infer, precision, scale, childPath, used, timestampUnit, nestedTypes,
        NestedPaths.child(nestedPath, name))
  }

  int[] resolve(List<?> values, int[] supplied) {
    int[] explicit = settings[path] ?: supplied
    if (settings.containsKey(path)) { used.add(path) }
    if (explicit != null) { return explicit }
    if (precision != null) { return [precision, scale] as int[] }
    if (!infer) { throw new IllegalArgumentException("Decimal field '$path' requires explicit precision/scale when inference is disabled") }
    ColumnTypePolicy.decimal(values)
  }

  /**
   * Resolves the {@code [precision, 0]} metadata of a BigInteger leaf shared by top-level,
   * LIST-element, MAP-key, MAP-value and STRUCT-field paths: an explicit setting must have scale
   * zero and a precision sufficient for every non-null value, otherwise precision is inferred
   * from the values. Uniform precision/scale settings do not apply to BigInteger columns.
   *
   * @param values the leaf values used to infer precision when no explicit setting applies
   * @param supplied caller-supplied metadata for this path, or null
   * @return the resolved {@code [precision, 0]} metadata
   * @throws IllegalArgumentException if an explicit setting has nonzero scale or too little precision
   */
  int[] resolveBigInteger(List<?> values, int[] supplied) {
    int[] explicit = settings[path] ?: supplied
    if (settings.containsKey(path)) { used.add(path) }
    if (explicit == null) { return ColumnTypePolicy.inferBigIntegerPrecision(values) }
    ColumnTypePolicy.validateBigInteger(path, explicit, values)
    return explicit
  }
}
