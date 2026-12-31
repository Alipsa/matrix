package se.alipsa.matrix.parquet

import static org.junit.jupiter.api.Assertions.*

import org.apache.parquet.io.LocalInputFile
import org.apache.parquet.schema.MessageTypeParser
import org.apache.parquet.schema.PrimitiveType
import org.apache.parquet.schema.Types
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix

import java.time.*

class ParquetPredicateRepresentabilityTest {
  @TempDir File directory

  @Test
  void unrepresentableValuesUseExactResidualsAcrossCompositionsBatchesAndDatasets() {
    def schema = MessageTypeParser.parseMessageType('''message external {
      optional int32 d (DECIMAL(3,2)); optional int32 i;
      optional int64 ts (TIMESTAMP(MILLIS,true)); optional int32 t (TIME(MILLIS,true)); }''')
    File file = ParquetFixFixtures.write(directory, 'values', schema) { writer, factory ->
      writer.write(factory.newGroup().append('d', 123).append('i', 1).append('ts', 0L).append('t', 43200000))
      writer.write(factory.newGroup().append('d', 250).append('i', 2).append('ts', 1L).append('t', 43200001))
    }
    def rows = [[d: 1.23G, i: 1, ts: Instant.EPOCH, t: LocalTime.NOON],
                [d: 2.50G, i: 2, ts: Instant.EPOCH.plusMillis(1), t: LocalTime.NOON.plusNanos(1000000)]]
    [Predicates.gt('d', 1.005G), Predicates.eq('d', 1.005G), Predicates.le('d', 2.505G),
     Predicates.gt('i', 1.5G), Predicates.eq('i', 10_000_000_000L), Predicates.lt('i', 10_000_000_000L),
     Predicates.ne('i', Double.NaN), Predicates.lt('ts', Instant.EPOCH.plusNanos(1000)),
     Predicates.lt('t', LocalTime.NOON.plusNanos(1))].each { predicate ->
      assertNull(predicate.pushdown(schema))
      [predicate, Predicates.and(predicate, Predicates.ge('i', 1)), Predicates.or(predicate, Predicates.eq('i', 2)), Predicates.not(predicate)].each { composed ->
        def expected = rows.findAll { composed.test(it) }*.i
        assertEquals(expected, MatrixParquetReader.builder().filter(composed).read(file).column('i'))
        assertEquals(expected, MatrixParquetReader.builder().filter(composed).read([file]).column('i'))
        List actual = []
        MatrixParquetReader.builder().maxBatchRows(1).filter(composed).batches(file).withCloseable { batches ->
          while (batches.hasNext()) { actual.addAll(batches.next().column('i')) }
        }
        assertEquals(expected, actual)
      }
    }
  }

  @Test
  void exactIntegerDecimalTimeAndDateValuesRemainPushable() {
    def schema = MessageTypeParser.parseMessageType('''message exact {
      optional int32 d (DECIMAL(5,2)); optional int64 big (DECIMAL(12,2));
      optional int32 t (TIME(MILLIS,true)); optional int32 date (DATE); }''')
    File file = ParquetFixFixtures.write(directory, 'exact', schema) { writer, factory ->
      writer.write(factory.newGroup().append('d', 250).append('big', 250L).append('t', 43200000).append('date', 0))
    }
    [Predicates.gt('d', 1.25G), Predicates.gt('big', 1.25G), Predicates.ge('t', LocalTime.NOON), Predicates.eq('date', LocalDate.ofEpochDay(0))].each { predicate ->
      assertNotNull(predicate.pushdown(schema))
      assertEquals(1, MatrixParquetReader.builder().filter(predicate).read(file).rowCount())
    }
  }

  @Test
  void partialAndStillPrunesAndRemainsExactUnderOrAndNot() {
    File file = new File(directory, 'pruning.parquet')
    def data = Matrix.builder().columns(i: (0..<20000).collect { it % 3 }, j: (0..<20000).toList()).build()
    MatrixParquetWriter.builder(data).compressionCodec('UNCOMPRESSED').dictionaryEncoding(false).pageSize(1024).write(file)
    def partial = Predicates.and(Predicates.gt('i', 1.5G), Predicates.eq('j', 19997))
    def schema = ParquetFixFixtures.footer(file.bytes).schema
    assertNotNull(partial.pushdown(schema))
    List<Long> counts = []
    [false, true].each { indexed ->
      def input = new CountingInput(new LocalInputFile(file.toPath()))
      def options = new ParquetReadOptions(filter: partial, useColumnIndexFilter: indexed, useRowGroupFilters: false)
      assertEquals([19997], MatrixParquetReader.readInput(input, options, null).column('j'))
      counts.add(input.totalBytes)
    }
    assertTrue(counts[1] < counts[0])
    [Predicates.or(partial, Predicates.eq('j', 7)), Predicates.not(partial)].each { predicate ->
      assertEquals((0..<20000).findAll { predicate.test([i: it % 3, j: it]) }, MatrixParquetReader.builder().filter(predicate).read(file).column('j'))
    }
  }

  @Test
  void literalDottedColumnNamesAreResidualOnlyAndExact() {
    def data = Matrix.builder().columns(
        'a.b': [1, 2, null, 4],
        'c.d': [10L, 20L, 30L, 40L],
        'e.f': ['x', 'y', null, 'z'],
        'g.h': ['x'.getBytes('UTF-8'), 'y'.getBytes('UTF-8'), 'z'.getBytes('UTF-8'), null],
        id: [1, 2, 3, 4]).build()
    File file = new File(directory, 'dotted.parquet')
    MatrixParquetWriter.write(data, file)
    def schema = ParquetFixFixtures.footer(file.bytes).schema
    List<Map> rowMaps = rowMaps(MatrixParquetReader.read(file))
    def predicates = [
        Predicates.eq('a.b', 1), Predicates.ne('a.b', 1), Predicates.lt('a.b', 3), Predicates.le('a.b', 2),
        Predicates.gt('a.b', 1), Predicates.ge('a.b', 2), Predicates.isNull('a.b'), Predicates.isNotNull('a.b'),
        Predicates.eq('c.d', 20L), Predicates.gt('c.d', 15L), Predicates.lt('c.d', 25L),
        Predicates.eq('e.f', 'z'), Predicates.lt('e.f', 'y'), Predicates.isNull('e.f'), Predicates.isNotNull('e.f'),
        Predicates.eq('g.h', 'y'.getBytes('UTF-8')), Predicates.gt('g.h', 'x'.getBytes('UTF-8')), Predicates.isNull('g.h'),
        Predicates.and(Predicates.eq('a.b', 1), Predicates.eq('c.d', 10L)),
        Predicates.or(Predicates.eq('a.b', 3), Predicates.eq('e.f', 'x')),
        Predicates.not(Predicates.eq('a.b', 1)),
        Predicates.and(Predicates.eq('a.b', 4), Predicates.isNull('g.h')),
    ]
    predicates.each { ParquetPredicate predicate ->
      assertNull(predicate.pushdown(schema), "dotted predicate must not push down: ${predicate.operation} ${predicate.column}")
      List expected = rowMaps.findAll { predicate.test(it) }*.id
      assertEquals(expected, MatrixParquetReader.builder().filter(predicate).read(file).column('id'))
      List batched = []
      MatrixParquetReader.builder().maxBatchRows(1).filter(predicate).batches(file).withCloseable { batches ->
        while (batches.hasNext()) { batched.addAll(batches.next().column('id')) }
      }
      assertEquals(expected, batched)
    }
    // A pushable conjunct in an AND still prunes independently (partial AND).
    def partial = Predicates.and(Predicates.eq('a.b', 2), Predicates.eq('id', 2))
    assertNotNull(partial.pushdown(schema))
    assertEquals([2], MatrixParquetReader.builder().filter(partial).read(file).column('id'))
    // Projection that omits the filter column still filters correctly.
    assertEquals([2], MatrixParquetReader.builder().columns(['id']).filter(Predicates.eq('a.b', 2)).read(file).column('id'))
    assertEquals([4], MatrixParquetReader.builder().columns(['id']).filter(Predicates.isNull('g.h')).read(file).column('id'))
  }

  @Test
  void literalDottedLeafAndStructChildSharingADottedPathDoNotCollide() {
    // MessageTypeParser keeps backquotes as part of the field name, so build the literal 'a.b'
    // field programmatically; the Matrix writer cannot produce a top-level struct with direct
    // children, and the fixture needs a file where both interpretations of 'a.b' exist.
    def int32 = { String name -> Types.optional(PrimitiveType.PrimitiveTypeName.INT32).named(name) }
    def schema = Types.buildMessage()
        .addField(int32('a.b'))
        .addField(Types.optionalGroup().addField(int32('b')).named('a'))
        .named('collision')
    File file = ParquetFixFixtures.write(directory, 'collision', schema) { writer, factory ->
      // addGroup returns the child group, so build each record explicitly and write the top level.
      [[1, 99], [2, 1]].each { ab, b ->
        def row = factory.newGroup()
        row.append('a.b', ab)
        row.addGroup('a').append('b', b)
        writer.write(row)
      }
    }
    def predicate = Predicates.eq('a.b', 1)
    assertNull(predicate.pushdown(ParquetFixFixtures.footer(file.bytes).schema))
    def all = MatrixParquetReader.read(file)
    assertEquals([[b: 99], [b: 1]], all.column('a'))
    List expected = rowMaps(all).findAll { predicate.test(it) }.collect { it['a.b'] }
    assertEquals([1], expected)
    def filtered = MatrixParquetReader.builder().filter(predicate).read(file)
    assertEquals(expected, filtered.column('a.b'))
    // The dotted predicate selects the literal column; struct a's child b must not decide.
    assertEquals([[b: 99]], filtered.column('a'))
    assertEquals(expected, MatrixParquetReader.builder().columns(['a.b']).filter(predicate).read(file).column('a.b'))
    List batched = []
    MatrixParquetReader.builder().maxBatchRows(1).filter(predicate).batches(file).withCloseable { batches ->
      while (batches.hasNext()) { batched.addAll(batches.next().column('a.b')) }
    }
    assertEquals(expected, batched)
  }

  private static List<Map> rowMaps(Matrix matrix) {
    (0..<matrix.rowCount()).collect { int row ->
      matrix.columnNames().collectEntries { String name -> [(name): matrix[row, name]] }
    }
  }
}
