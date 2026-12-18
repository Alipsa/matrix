package se.alipsa.matrix.core.util

/** Copies metadata collection graphs, preserving aliases and rejecting collection cycles. */
final class MetadataCopy {

  /**
   * Copies Lists, Maps and Sets into mutable encounter-ordered collections.
   * Other values (including arrays and Date) are shared. Comparators and wrappers are not retained.
   * @param source original metadata
   * @param target empty destination metadata
   * @throws IllegalArgumentException if the collection graph contains a cycle
   */
  static void copyInto(Map<String, Object> source, Map<String, Object> target) {
    IdentityHashMap<Object, Object> copies = new IdentityHashMap<>()
    Set<Object> active = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>())
    copies.put(source, target)
    active.add(source)
    source.each { String key, Object value -> target[key] = copyValue(value, copies, active) }
  }

  private static Object copyValue(Object value, IdentityHashMap<Object, Object> copies, Set<Object> active) {
    if (!(value instanceof Map || value instanceof List || value instanceof Set)) {
      return value
    }
    if (active.contains(value)) {
      throw new IllegalArgumentException('Cyclic metadata collections are not supported')
    }
    if (copies.containsKey(value)) {
      return copies.get(value)
    }
    active.add(value)
    try {
      if (value instanceof Map) {
        return copyCollection(value, copies, active)
      }
      if (value instanceof List) {
        return copyCollection(value, copies, active)
      }
      copyCollection(value as Set, copies, active)
    } finally {
      active.remove(value)
    }
  }

  private static Map copyCollection(Map source, IdentityHashMap<Object, Object> copies, Set<Object> active) {
    Map result = [:]
    copies.put(source, result)
    source.each { Object key, Object value ->
      Object copiedKey = copyValue(key, copies, active)
      Object copiedValue = copyValue(value, copies, active)
      result.put(copiedKey, copiedValue)
    }
    result
  }

  private static List copyCollection(List source, IdentityHashMap<Object, Object> copies, Set<Object> active) {
    List result = []
    copies.put(source, result)
    source.each { Object value -> result.add(copyValue(value, copies, active)) }
    result
  }

  private static Set copyCollection(Set source, IdentityHashMap<Object, Object> copies, Set<Object> active) {
    Set result = [] as LinkedHashSet
    copies.put(source, result)
    source.each { Object value -> result.add(copyValue(value, copies, active)) }
    result
  }

  private MetadataCopy() { }
}
