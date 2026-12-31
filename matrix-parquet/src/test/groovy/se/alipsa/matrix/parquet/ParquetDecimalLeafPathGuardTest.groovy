package se.alipsa.matrix.parquet

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix

import java.lang.reflect.Method

/**
 * Guard for the duplicate-key collector: the decimal leaf paths MatrixParquetWriter's collector
 * records must be exactly the decimal leaf paths the schema builder consumes, over a varied set
 * of shapes (dotted literal columns, LIST, LIST-of-LIST, MAP key/value, the MAP-to-STRUCT
 * fallback, STRUCT, non-String keys and BigDecimal leaves).
 *
 * <p>The collector mirrors the builder's LIST/MAP/STRUCT decisions. If the builder's shape rules
 * change and the mirror does not, a decimalMeta key could be missed (losing ambiguity protection)
 * or falsely reported (blocking a valid setting). For each shape this test therefore compares
 * (1) the paths the collector records, including multiplicity, read directly via reflection,
 * with (2) the paths the builder actually consumes, observed end to end: a setting for a recorded
 * path is applied (the write succeeds), a setting for any other candidate path is rejected as
 * unknown/non-decimal, and a known-collision key is rejected as ambiguous.</p>
 */
class ParquetDecimalLeafPathGuardTest {

  @Test
  void collectorRecordsExactlyThePathsTheBuilderConsumes() {
    cases().each { Map shape ->
      String name = shape.name as String
      Matrix matrix = shape.matrix as Matrix

      Map<String, List<String>> collected = collectedLeaves(matrix)
      assertEquals(shape.paths, collected.keySet(), "recorded leaf paths for '$name'")
      collected.each { String path, List<String> identities ->
        if ((shape.ambiguous as Set).contains(path)) {
          assertTrue(identities.size() > 1, "expected '$path' to be recorded more than once for '$name': $identities")
        } else {
          assertEquals(1, identities.size(), "path '$path' recorded more than once for '$name': $identities")
        }
      }

      shape.candidates.each { Map candidate ->
        verifyCandidate(name, matrix, candidate)
      }
    }
  }

  @Test
  void ambiguityCheckSkipsNestedValuesForFlatKeysAndUnrelatedColumns() {
    // Resolving these nested values would throw a DATE overflow. The ambiguity check has
    // no reason to inspect them when only price or the unrelated dotted column is configured.
    def tooLarge = java.time.LocalDate.ofEpochDay(Integer.MAX_VALUE + 1L)
    Matrix matrix = Matrix.builder().columns(price: [1.0], 'a.b': [2.0], unrelated: [[tooLarge]]).build()
    Map<String, ColumnTypePolicy> types = matrix.columnNames().collectEntries { String col ->
      [(col): ColumnTypePolicy.resolve(col, matrix.column(col), matrix.type(col))]
    }
    Method reject = MatrixParquetWriter.declaredMethods.find { it.name == 'rejectAmbiguousDecimalKeys' }
    assertNotNull(reject)
    reject.accessible = true
    [[price: [10, 2] as int[]], ['a.b': [10, 2] as int[]], ['absent.element': [10, 2] as int[]]].each { settings ->
      reject.invoke(null, matrix, types, new DecimalSchemaPolicy(settings))
    }
  }

  private static void verifyCandidate(String name, Matrix matrix, Map candidate) {
    String path = candidate.path as String
    int[] setting = candidate.setting as int[]
    String outcome = candidate.outcome as String
    String context = "candidate '$path' ($outcome) for '$name'"
    switch (outcome) {
      case 'applied' -> assertNotNull(
          MatrixParquetWriter.writeBytes(matrix, new ParquetWriteOptions().decimalMeta([(path): setting])), context)
      case 'unknown' -> {
        def failure = assertThrows(IllegalArgumentException) {
          MatrixParquetWriter.writeBytes(matrix, new ParquetWriteOptions().decimalMeta([(path): setting]))
        }
        assertTrue(failure.message.contains('Unknown/non-decimal metadata paths'), context + ': ' + failure.message)
        assertTrue(failure.message.contains(path), context + ': ' + failure.message)
      }
      case 'ambiguous' -> {
        def failure = assertThrows(IllegalArgumentException) {
          MatrixParquetWriter.writeBytes(matrix, new ParquetWriteOptions().decimalMeta([(path): setting]))
        }
        assertTrue(failure.message.contains('Ambiguous decimal metadata key'), context + ': ' + failure.message)
      }
      default -> fail("unknown outcome '$outcome' for $context")
    }
  }

  /** Runs the private collector directly and returns the decimal leaf paths it records. */
  private static Map<String, List<String>> collectedLeaves(Matrix matrix) {
    Method collect = MatrixParquetWriter.declaredMethods.find { it.name == 'collectDecimalLeaves' }
    assertNotNull(collect, 'decimal-leaf collector missing; re-check its contract against this guard')
    collect.accessible = true
    Map<String, List<String>> leaves = [:]
    matrix.columnNames().each { String col ->
      ColumnTypePolicy resolved = ColumnTypePolicy.resolve(col, matrix.column(col), matrix.type(col))
      DecimalSchemaPolicy decimals = new DecimalSchemaPolicy([:], true).child(col)
      collect.invoke(null, matrix.column(col), resolved, decimals, "column '$col'".toString(), false, 'row', leaves)
    }
    leaves
  }

  private static List<Map> cases() {
    [
        [name: 'top-level BigInteger', matrix: Matrix.builder().columns(big: [123G]).build(),
         paths: ['big'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'big', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'big.x', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'x', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'dotted literal column', matrix: Matrix.builder().columns('a.b': [123G]).build(),
         paths: ['a.b'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'a.b', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'a', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'a.b.x', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'LIST of BigInteger', matrix: Matrix.builder().types(List).columns(v: [[123G, 456G]]).build(),
         paths: ['v.element'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'v.element', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'v', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'v.list', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'v.key', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'LIST of LIST', matrix: Matrix.builder().types(List).columns(ll: [[[1G], [2G, 3G]]]).build(),
         paths: ['ll.element.element'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'll.element.element', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'll.element', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'll', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'MAP with BigInteger keys', matrix: Matrix.builder().types(Map).columns(m: [[(123G): 'a']]).build(),
         paths: ['m.key'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'm.key', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'm.value', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'm.key_value', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'm', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'MAP with BigInteger values', matrix: Matrix.builder().types(Map).columns(mv: [[k: 123G]]).build(),
         paths: ['mv.value'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'mv.value', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'mv.key', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'mv', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'LIST of MAP as STRUCT', matrix: Matrix.builder().types(List).columns(s: [[[k: 123G]]]).build(),
         paths: ['s.element.k'] as Set, ambiguous: [] as Set,
         candidates: [[path: 's.element.k', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 's.element', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 's.k', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 's', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'MAP with mixed values as STRUCT', matrix: Matrix.builder().columns(sm: [[a: 123G, b: 'x'], [a: 456G, b: 'y']]).build(),
         paths: ['sm.a'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'sm.a', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'sm.b', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'sm', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'MAP with Integer keys (no decimal leaves)', matrix: Matrix.builder().types(Map).columns(ik: [[(1): 'a']]).build(),
         paths: [] as Set, ambiguous: [] as Set,
         candidates: [[path: 'ik.key', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'ik.value', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'ik', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'top-level BigDecimal', matrix: Matrix.builder().columns(bd: [1.5G, 2.25G]).build(),
         paths: ['bd'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'bd', setting: [4, 2] as int[], outcome: 'applied'],
                      [path: 'bd.x', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'LIST of BigDecimal', matrix: Matrix.builder().types(List).columns(lb: [[1.5G, 2.25G]]).build(),
         paths: ['lb.element'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'lb.element', setting: [4, 2] as int[], outcome: 'applied'],
                      [path: 'lb', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'MAP with BigDecimal key', matrix: Matrix.builder().types(Map).columns(mk: [[(1.5G): 'a']]).build(),
         paths: ['mk.key'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'mk.key', setting: [4, 2] as int[], outcome: 'applied'],
                      [path: 'mk.value', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'MAP with LIST value', matrix: Matrix.builder().types(Map).columns(mx: [[k: [1G, 2G]]]).build(),
         paths: ['mx.value.element'] as Set, ambiguous: [] as Set,
         candidates: [[path: 'mx.value.element', setting: [30, 0] as int[], outcome: 'applied'],
                      [path: 'mx.value', setting: [7, 3] as int[], outcome: 'unknown'],
                      [path: 'mx.key', setting: [7, 3] as int[], outcome: 'unknown']]],
        [name: 'dotted collision (literal column vs LIST element)',
         matrix: Matrix.builder().columns('v.element': [123G], v: [[456G]]).build(),
         paths: ['v.element'] as Set, ambiguous: ['v.element'] as Set,
         candidates: [[path: 'v.element', setting: [3, 0] as int[], outcome: 'ambiguous'],
                      [path: 'v', setting: [7, 3] as int[], outcome: 'unknown']]],
    ]
  }
}
