package se.alipsa.matrix.core.util

/** Copies metadata collection graphs, preserving aliases and sharing cyclic or specialized values. */
final class MetadataCopy {

  /**
   * Copies acyclic standard mutable Lists, Maps and Sets into encounter-ordered collections.
   * Cyclic graphs, specialized collections (including Range, Column and Row), immutable
   * wrappers and other values are shared. Comparators on copied sorted collections are not retained.
   * @param source original metadata
   * @param target empty destination metadata
   */
  static void copyInto(Map<String, Object> source, Map<String, Object> target) {
    IdentityHashMap<Object, Object> copies = new IdentityHashMap<>()
    Set<Object> active = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>())
    copies.put(source, target)
    source.each { String key, Object value ->
      target[key] = isAcyclic(value, active, Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>()))
          ? copyValue(value, copies, active) : value
    }
  }

  private static boolean isStandardCollection(Object value) {
    value != null && value.getClass() in [ArrayList, LinkedList, HashMap, LinkedHashMap,
        TreeMap, HashSet, LinkedHashSet, TreeSet]
  }

  private static boolean isAcyclic(Object value, Set<Object> active, Set<Object> completed) {
    if (!isStandardCollection(value) || completed.contains(value)) {
      return true
    }
    if (!active.add(value)) {
      return false
    }
    try {
      boolean acyclic
      if (value instanceof Map) {
        acyclic = value.entrySet().every { Map.Entry entry ->
          isAcyclic(entry.key, active, completed) && isAcyclic(entry.value, active, completed)
        }
      } else {
        acyclic = (value as Collection).every { Object item -> isAcyclic(item, active, completed) }
      }
      if (acyclic) {
        completed.add(value)
      }
      acyclic
    } finally {
      active.remove(value)
    }
  }

  private static Object copyValue(Object value, IdentityHashMap<Object, Object> copies, Set<Object> active) {
    if (!isStandardCollection(value)) {
      return value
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
