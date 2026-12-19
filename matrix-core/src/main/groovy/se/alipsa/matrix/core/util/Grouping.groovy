package se.alipsa.matrix.core.util

/** Shared numeric key bucketing with first-seen raw representatives. */
final class Grouping {

  /**
   * Groups row positions using mathematical numeric equality, merging signed zeros.
   * @param columns key columns in grouping order
   * @param rowCount number of rows to group
   * @return row buckets indexed by immutable first-seen raw compound keys
   */
  static Map<List<?>, List<Integer>> rowBuckets(List<List<?>> columns, int rowCount) {
    List[] keyColumns = columns.toArray(new List[0])
    NumericKeyStrategy[] strategies = new NumericKeyStrategy[keyColumns.length]
    for (int col = 0; col < keyColumns.length; col++) {
      strategies[col] = new NumericKeyStrategy(keyColumns[col])
    }
    Map<List<?>, List<Integer>> normalized = [:]
    Map<List<?>, List<Integer>> representatives = [:]
    List<Object> probe = CompoundKeyUtil.createProbe(columns.size())
    for (int row = 0; row < rowCount; row++) {
      for (int col = 0; col < columns.size(); col++) {
        Object value = keyColumns[col].get(row)
        probe.set(col, strategies[col].key(value))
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
