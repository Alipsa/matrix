package se.alipsa.matrix.core.util

/** Shared numeric key bucketing with first-seen raw representatives. */
final class Grouping {

  /**
   * Groups row positions using mathematical numeric equality, merging signed zeros.
   * @param columns key columns in grouping order
   * @param rowCount number of rows to group
   * @return row buckets indexed by immutable first-seen raw compound keys
   */
  @SuppressWarnings('DuplicateNumberLiteral') // Float and Double need distinct signed-zero constants.
  static Map<List<?>, List<Integer>> rowBuckets(List<List<?>> columns, int rowCount) {
    List[] keyColumns = columns.toArray(new List[0])
    boolean[] homogeneous = new boolean[keyColumns.length]
    for (int col = 0; col < keyColumns.length; col++) {
      List<?> column = keyColumns[col]
      Object first = column.find { it != null }
      Class type = first?.getClass()
      homogeneous[col] = type in [Byte, Short, Integer, Long, Float, Double] &&
          column.every { it == null || it.getClass() == type }
    }
    Map<List<?>, List<Integer>> normalized = [:]
    Map<List<?>, List<Integer>> representatives = [:]
    List<Object> probe = CompoundKeyUtil.createProbe(columns.size())
    for (int row = 0; row < rowCount; row++) {
      for (int col = 0; col < columns.size(); col++) {
        Object value = keyColumns[col].get(row)
        if (homogeneous[col]) {
          // Same runtime types already share equality, except floating signed zero.
          if (value instanceof Double && Double.compare(value.doubleValue(), -0.0d) == 0) {
            value = 0.0d
          } else if (value instanceof Float && Float.compare(value.floatValue(), -0.0f) == 0) {
            value = 0.0f
          }
          probe.set(col, value)
        } else {
          probe.set(col, ValueComparison.normalizeKey(value))
        }
      }
      List<Integer> bucket = normalized.get(probe)
      if (bucket == null) {
        bucket = []
        normalized.put(Collections.unmodifiableList(new ArrayList<>(probe)), bucket)
        List<Object> raw = new ArrayList<>(keyColumns.length)
        for (int col = 0; col < keyColumns.length; col++) {
          raw.add(keyColumns[col].get(row))
        }
        representatives.put(Collections.unmodifiableList(raw), bucket)
      }
      bucket.add(row)
    }
    representatives
  }

  private Grouping() { }
}
