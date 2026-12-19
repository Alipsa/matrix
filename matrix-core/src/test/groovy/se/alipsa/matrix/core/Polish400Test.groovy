package se.alipsa.matrix.core

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.spi.FormatRegistry
import se.alipsa.matrix.core.spi.OptionMaps
import se.alipsa.matrix.core.util.ClassUtils
import se.alipsa.matrix.core.util.DecimalColumnProfile
import se.alipsa.matrix.core.util.ValueComparison

import java.math.MathContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAdder

/** Regression coverage for the 4.0.0 polish decisions. */
@SuppressWarnings('LocaleSetDefault') // Restored in finally; exercises the Turkish directive regression.
class Polish400Test {

  @Test
  void testMoveValidatesBeforeWriting() {
    Matrix m = Matrix.builder().data(a: [1], b: ['x']).types(Integer, String).build()
    assertThrows(IllegalArgumentException) { m.row(0).move(0, 1) }
    assertThrows(IllegalArgumentException) { m.moveValue(0, 'a', 'b') }
    assertEquals([1, 'x'], m.row(0).toList())
    m = Matrix.builder().data(a: [null], b: ['x']).types(Object, String).build()
    m.row(0).move(1, 0)
    assertTrue(m.validate(true).isEmpty())
    assertEquals(['x', null], m.row(0).toList())
    m = Matrix.builder().data(a: [1], b: [2]).types(Integer, BigDecimal).build()
    assertThrows(IllegalArgumentException) { m.row(0).move(0, 1) }
    m = Matrix.builder().data(a: [1], b: [2]).build()
    m.row(0).move(0, 1)
    assertEquals([2, 1], m.row(0).toList())
    assertTrue(m.validate(true).isEmpty())
    m = Matrix.builder().data(a: [1], b: [2]).build()
    Row retained = m.row(0)
    m.column(1).type = String
    assertThrows(IllegalArgumentException) { retained.move(0, 1) }
    assertEquals([1, 2], m.row(0).toList())
  }

  @Test
  void testCsvLogicalRecordsAndCommentQuotes() {
    ['\n', '\r\n'].each { rowDelimiter ->
      Matrix m = Matrix.builder('O"Brien').data(a: ['x\ny', '#abc', 'a,b', 'a"b', 'a,"b\nc'], b: [1, 2, 3, 4, 5])
          .types(String, Integer).build()
      m.metaData.note = 'a"quote'
      String csv = m.toCsvString(rowDelimiter: rowDelimiter, includeTypes: true)
      Matrix copy = Matrix.builder().csvString(csv, [rowDelimiter: rowDelimiter]).build()
      assertEquals(m.column('a').toList(), copy.column('a').toList())
      assertEquals(m.column('b').toList(), copy.column('b').toList())
      assertEquals(m.matrixName, copy.matrixName)
      assertEquals(m.metaData, copy.metaData)
    }
    Matrix crlf = Matrix.builder().data(a: ['x\r\ny']).build()
    assertEquals('x\r\ny', Matrix.builder().csvString(crlf.toCsvString(rowDelimiter: '\r\n'), [rowDelimiter: '\r\n']).build()[0, 0])
    Matrix custom = Matrix.builder().data(a: ['!comment']).build()
    assertEquals('!comment', Matrix.builder().csvString(custom.toCsvString(lineComment: '!'), [lineComment: '!']).build()[0, 0])
  }

  @Test
  void testCsvFieldStartRulesAndLimitations() {
    String csv = 'id,desc\n1, "x,y"\n2,5"pipe\n3,"ab"c\n'
    [Matrix.builder().csvString(csv, [quoteString: '"']).build(),
     Matrix.builder().data(new ByteArrayInputStream(csv.bytes), ',', '"').build()].each { m ->
      assertEquals(['x,y', '5"pipe', 'abc'], m.column('desc').toList())
    }
    Matrix tab = Matrix.builder().data(new ByteArrayInputStream('a\t\t"x"\n'.bytes), '\t', '"', false, []).build()
    assertEquals(['a', '', 'x'], tab.row(0).toList())
    Matrix quotes = Matrix.builder().csvString("a,b\n'x,y',1", [quoteString: "'"]).build()
    assertEquals('x,y', quotes[0, 0])
    Matrix recovered = Matrix.builder().csvString('a,b\n1,"open\n2,ok').build()
    assertEquals(2, recovered.rowCount())
    Matrix plain = Matrix.builder().data(new ByteArrayInputStream('a,b\n1,word'.bytes)).build()
    assertEquals('word', plain[0, 'b'])
    assertThrows(IllegalArgumentException) {
      Matrix.builder().data(new ByteArrayInputStream('a,b\n"x\ny",1'.bytes), ',', '"').build()
    }
    Matrix limitations = Matrix.builder().csvString('a,b,c\n" x ","NA","null"').build()
    assertEquals(['x', null, null], limitations.row(0).toList())
  }

  @Test
  void testPrecisionMeanAndVariance() {
    assertEquals(1.5e-20, Stat.mean([1e-20, 2e-20]))
    assertEquals(1e-24, Stat.variance([1e-12, 3e-12, 2e-12]))
    BigDecimal expected = 3.7G.divide(3G, MathContext.DECIMAL128)
    assertEquals(expected, Stat.mean([1.2, 1.2, 1.3]))
    assertEquals(expected, Stat.mean([1.2, 1.2, 1.3] as BigDecimal[]))
    assertEquals(1.23, Stat.mean([1.2, 1.2, 1.3], 2))
    assertEquals(1.23, Stat.mean([1.2, 1.2, 1.3] as BigDecimal[], 2))
    assertEquals([expected], Stat.means([[1.2], [1.2], [1.3]], [0]))
    assertEquals([expected], Stat.means(Matrix.builder().data(a: [1.2, 1.2, 1.3]).build(), ['a']))
    Matrix m = Matrix.builder().data(k: ['x', 'x'], v: ['word', null]).build()
    assertNull(Stat.meanBy(m, 'v', 'k')[0, 'v'])
  }

  @Test
  void testFiniteExtremaAndRollingPopulations() {
    List values = [Double.NaN, 1d, Double.POSITIVE_INFINITY, 2d, Double.NEGATIVE_INFINITY]
    assertEquals(1d, Stat.min(values))
    assertEquals(2d, Stat.max(values))
    assertNull(Stat.min([Double.NaN]))
    assertNull(Stat.max([Double.NaN]))
    assertEquals([null, null], Stat.quartiles([Double.NaN, Double.POSITIVE_INFINITY]))
    assertEquals([2, 3], Stat.quartiles([1, 2, 3, 4]))
    Matrix m = Matrix.builder().data(v: [Double.NaN, 1d, 2d]).types(Double).build()
    assertEquals(1d, Stat.summary(m)['v', 'Min'])
    assertEquals(2d, Stat.summary(m)['v', 'Max'])
    def rolled = m.rolling(window: 2, minPeriods: 1)
    assertEquals([null, 1d, 1d], rolled.min().column('v').toList())
    assertEquals([null, 1d, 2d], rolled.max().column('v').toList())
    assertEquals([null, 1.0G, 1.5G], rolled.mean().column('v').toList())
    assertEquals([null, 1d, 1d], m.column('v').rolling(window: 2, minPeriods: 1).min().toList())
    assertTrue(ValueComparison.isNonFiniteFloatingPoint(Float.NaN))
  }

  @Test
  void testFrequencyUsesNumericKeysAndDeterministicLabels() {
    Matrix m = Stat.frequency([1, 1.0d, 1.00G, 2])
    assertEquals(3, m.findFirstRow('Value', '1')['Frequency'])
    assertEquals(2, Stat.frequency([null, 'null', null]).rowCount())
    assertEquals(2, Stat.frequency([1, '1']).rowCount())
    assertEquals('100', Stat.frequency([100])[0, 'Value'])
    assertEquals(Stat.frequency([1d, 1]).rows()*.toList(), Stat.frequency([1, 1d]).rows()*.toList())
  }

  @Test
  void testCharacterAndEpochConversion() {
    [4294967361L, 65.7G, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e20d].each {
      assertEquals('?' as Character, ValueConverter.asCharacter(it, '?' as Character))
    }
    [65.0d, 65.0G, 65.00G].each { assertEquals('A' as Character, ValueConverter.asCharacter(it)) }
    TimeZone previous = TimeZone.default
    try {
      TimeZone.default = TimeZone.getTimeZone('Europe/Stockholm')
      [Instant.parse('2026-01-15T12:00:00Z'), Instant.parse('2026-07-15T12:00:00Z')].each {
        assertEquals(it.atZone(ZoneId.systemDefault()).toLocalDateTime(), ValueConverter.asLocalDateTime(it.epochSecond))
      }
    } finally {
      TimeZone.default = previous
    }
  }

  @Test
  void testIntegerAccessorsGuardNumericOverflowAndKeepStringErrors() {
    [Byte, Byte.TYPE, Short, Short.TYPE, Integer, Integer.TYPE, Long, Long.TYPE, BigInteger].each { Class type ->
      [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY].each {
        def row = Matrix.builder().data(v: [it]).types(type).build().row(0)
        assertNull(row[0])
        assertNull(row.getAt(0, type))
      }
      [1.5d, -1.5d, 1.5G, -1.5G].each { value ->
        def row = Matrix.builder().data(v: [value]).types(type).build().row(0)
        assertEquals(row.getAt(0, type), row[0])
        assertEquals(row[0], row['v'])
      }
    }
    [[Integer, 3000000000L], [Integer, 1e20d], [Long, 1e20d], [Short, 40000], [Byte, 300]].each { entry ->
      def row = Matrix.builder().data(v: [entry[1]]).types(entry[0]).build().row(0)
      assertThrows(IllegalArgumentException) { row[0] }
    }
    [[Byte, -128, 127], [Short, -32768, 32767], [Integer, Integer.MIN_VALUE, Integer.MAX_VALUE],
     [Long, Long.MIN_VALUE, Long.MAX_VALUE]].each { entry ->
      [entry[1] - 0.9G, entry[2] + 0.5G].each { value ->
        def row = Matrix.builder().data(v: [value]).types(entry[0]).build().row(0)
        assertEquals(row.getAt(0, entry[0]), row[0])
      }
      [entry[1] - 1G, entry[2] + 1G].each { value ->
        def row = Matrix.builder().data(v: [value]).types(entry[0]).build().row(0)
        assertThrows(IllegalArgumentException) { row[0] }
      }
    }
    def row = Matrix.builder().data(v: ['abc']).types(Integer).build().row(0)
    assertThrows(IllegalArgumentException) { row[0] }
    BigInteger big = BigInteger.valueOf(Long.MAX_VALUE) + 10G
    assertEquals(big, Matrix.builder().data(v: [big]).types(BigInteger).build().row(0)[0])
  }

  @Test
  void testFloatingLongBoundariesAndPrimitiveTargets() {
    [Long, Long.TYPE].each { type ->
      [(double) Long.MIN_VALUE, Math.nextDown((double) Long.MAX_VALUE)].each { value ->
        def row = Matrix.builder().data(v: [value]).types(type).build().row(0)
        assertEquals(value.longValue(), row[0])
        assertEquals(row[0], row.getAt(0, type))
      }
      [(double) Long.MAX_VALUE, Math.nextDown((double) Long.MIN_VALUE), 1e20f].each { value ->
        def row = Matrix.builder().data(v: [value]).types(type).build().row(0)
        assertThrows(IllegalArgumentException) { row[0] }
        assertThrows(IllegalArgumentException) { row.getAt(0, type) }
      }
    }
    [Byte.TYPE, Short.TYPE, Integer.TYPE].each { type ->
      def row = Matrix.builder().data(v: [1e20d]).types(type).build().row(0)
      assertThrows(IllegalArgumentException) { row[0] }
    }
  }

  @Test
  void testOtherNumberFallbackAgreesWithTypedAccessors() {
    LongAdder adder = new LongAdder()
    adder.add(Long.MAX_VALUE)
    [new AtomicInteger(Integer.MAX_VALUE), new AtomicLong(Long.MAX_VALUE), adder,
     new OddNumber('1.5', 1.5d), new OddNumber('weird', 1d),
     new OddNumber('weird', Double.NaN), new OddNumber('weird', Double.POSITIVE_INFINITY),
     new OddNumber('weird', Double.NEGATIVE_INFINITY)].each { value ->
      [Long, BigInteger].each { type ->
        def row = Matrix.builder().data(v: [value]).types(type).build().row(0)
        assertEquals(row.getAt(0, type), row[0])
      }
    }
  }

  @Test
  void testRowSelectionsAndConstructorValidation() {
    Matrix m = Matrix.builder().data(a: [1], b: [2], c: [3]).build()
    def row = m.row(0)
    assertEquals([1, 2], row['a', 'b'])
    assertEquals(1, row['a', Integer])
    assertThrows(IllegalArgumentException) { row['a', 1] }
    assertEquals([1, 2], row[0, 1])
    assertEquals([1, 2, 3], row[0..2])
    assertThrows(IllegalArgumentException) { new Row(0, [1], m) }
  }

  @Test
  void testCommonInterfacesAndDecimalProfile() {
    assertEquals(CharSequence, ClassUtils.findClosestCommonSuper(CharSequence, String))
    assertEquals(CharSequence, ClassUtils.findClosestCommonSuper(String, CharSequence))
    assertEquals(Object, ClassUtils.findClosestCommonSuper(CharSequence, Integer))
    assertEquals(Object, ClassUtils.findClosestCommonSuper(CharSequence, Comparable))
    assertEquals(Number, ClassUtils.findClosestCommonSuper(Number, Integer))
    def profile = DecimalColumnProfile.profile([1.25G])
    [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY].each { assertSame(profile, profile.include(it)) }
  }

  @Test
  void testRenamesKeepIndexesAndAreAtomic() {
    [ { m -> m.columnName(0, 'x') }, { m -> m.columnNames(['x', 'b']) },
      { m -> m.rename(0, 'x') }, { m -> m.rename([a: 'x']) } ].each { change ->
      Matrix m = Matrix.builder().data(a: [1], b: [2]).build().createIndex('a')
      change(m)
      assertEquals(['x'], m.indexedColumns())
      assertEquals(1, m.lookup(1).rowCount())
    }
    [ { m -> m.columnNames(['b', 'a']) }, { m -> m.rename([a: 'b', b: 'a']) } ].each { change ->
      Matrix m = Matrix.builder().data(a: [1], b: [2]).build().createIndex('a')
      change(m)
      assertEquals(['b'], m.indexedColumns())
      assertEquals(1, m.lookup(1)[0, 'b'])
    }
    Matrix m = Matrix.builder().data(a: [1], b: [2]).build()
    assertThrows(IllegalArgumentException) { m.rename([a: 'x', zzz: 'y']) }
    assertEquals(['a', 'b'], m.columnNames())
    m.rename([a: 'b', b: 'c'])
    assertEquals(['b', 'c'], m.columnNames())
    m.columnName(-1, 'last')
    assertEquals(['b', 'last'], m.columnNames())
    m.columnNames([1, 2])
    assertEquals(['1', '2'], m.columnNames())
  }

  @Test
  void testCloneCopiesMetadataGraphsAndSharesCycles() {
    Matrix m = Matrix.builder('m').data(a: [1]).build()
    List shared = [[x: [1]], [2] as LinkedHashSet]
    Date date = new Date()
    int[] array = [1] as int[]
    m.metaData.putAll(first: shared, second: shared, date: date, array: array,
        sorted: new TreeMap([z: 1, a: 2]), readonly: Collections.unmodifiableList([3]))
    Matrix copy = m.clone()
    assertSame(copy.metaData.first, copy.metaData.second)
    assertNotSame(shared, copy.metaData.first)
    copy.metaData.first[0].x << 9
    assertEquals([1], shared[0].x)
    assertSame(date, copy.metaData.date)
    assertSame(array, copy.metaData.array)
    assertInstanceOf(ArrayList, copy.metaData.first)
    assertInstanceOf(LinkedHashMap, copy.metaData.get('sorted'))
    assertInstanceOf(LinkedHashSet, copy.metaData.first[1])
    assertEquals(['a', 'z'], copy.metaData.get('sorted').keySet().toList())
    assertSame(m.metaData.readonly, copy.metaData.readonly)
    assertThrows(UnsupportedOperationException) { copy.metaData.readonly << 4 }
    assertTrue(copy.toCsvString().contains('#metadata.first:'))
    List cyclic = []
    cyclic.add(cyclic)
    m.metaData.bad = cyclic
    assertSame(m.metaData.bad, m.clone().metaData.bad)
    m.metaData.bad = m.metaData
    assertSame(m.metaData.bad, m.clone().metaData.bad)
    Set set = [] as LinkedHashSet
    List list = []
    set.add(list)
    list.add(set)
    m.metaData.bad = set
    assertSame(m.metaData.bad, m.clone().metaData.bad)
  }

  @Test
  void testMetadataScopeDiffAlignmentGridAndSummary() {
    Matrix m = Matrix.builder().data(a: [1], b: [2]).build().createIndex('a')
    m.metaData.author = 'Per'
    [m.subset([0]), m.withoutNullRows(), m.subset([]), m.top(0), m.bottom(0),
     m.select('a'), m.selectColumns('a'), m.lookup(1), m.lookup(99), m.cloneEmpty()].each {
      assertTrue(it.metaData.isEmpty())
    }
    Matrix small = Matrix.builder().data(a: [1]).build()
    assertFalse(m.diff(small, true).isEmpty())
    assertFalse(small.diff(m, true).isEmpty())
    Matrix primitives = Matrix.builder().data(a: [1], b: [2]).types(Integer, Integer.TYPE).build()
    assertTrue(primitives.toMarkdown().contains('| ---: | ---: |'))
    assertEquals(4, primitives.toHtml().count('text-align: right'))
    assertThrows(IllegalArgumentException) { new Grid([nrow: 2]) }
    assertThrows(IllegalArgumentException) { new Grid([ncol: 2]) }
    assertNull(Grid.convert(new Grid(2, 2), (Integer) null, Integer))
    assertNull(new Summary().getAt('unknown', 'Mean'))
  }

  @Test
  void testLocaleRegistryOptionsAndBuilderReset() {
    Locale previous = Locale.default
    try {
      Locale.default = Locale.forLanguageTag('tr')
      Matrix m = Matrix.builder().csvString('#INDEX: a\na,b\n1,2').build()
      assertEquals(['a'], m.indexedColumns())
      assertEquals('csv', FormatRegistry.extractExtension('FILE.CSV'))
    } finally {
      Locale.default = previous
    }
    assertEquals('', FormatRegistry.extractExtension('/tmp/.gitignore'))
    assertEquals('csv', FormatRegistry.extractExtension('/tmp/.file.csv'))
    assertEquals([key: 2, 'null': 3], OptionMaps.normalizeKeys(['KEY': 1, key: 2, (null): 3]))
    def builder = Matrix.builder().rows([[]]).columns([[1, 2]])
    assertEquals(2, builder.build().rowCount())
    assertEquals(0, builder.columns([]).columnNames([]).types([]).build().rowCount())
    builder = Matrix.builder().rows([[]]).addRow([1])
    assertEquals(0, builder.columns([]).columnNames([]).types([]).build().rowCount())
    builder = Matrix.builder().rows([[]])
    builder.columns = []
    assertEquals(0, builder.build().rowCount())
  }

  @Test
  void testGroupingNumericFamiliesSignedZeroAndRawSplitLookup() {
    [[1.0d, 1, 1.00G], [1.0G, 1.00G, 1]].each { keys ->
      Matrix m = Matrix.builder().data(k: keys, v: [1, 2, 3]).build()
      def groups = Stat.groupBy(m, 'k')
      assertEquals(1, groups.groupCount())
      assertEquals(3, groups.get(1).rowCount())
      assertSame(keys[0], groups.keys()[0][0])
      assertEquals(1, m.split('k').size())
      assertEquals(3, Stat.countBy(m, 'k')[0, 1])
      assertEquals(6G, Stat.sumBy(m, 'v', 'k')[0, 1])
    }
    [Double, Float].each { type ->
      [[0.0d, -0.0d, 1.0d], [-0.0d, 0.0d, 1.0d]].each { keys ->
        keys = keys*.asType(type)
        Matrix m = Matrix.builder().data(k: keys).types(type).build()
        def groups = Stat.groupBy(m, 'k')
        assertEquals(2, groups.groupCount())
        assertEquals(2, groups.get(0).rowCount())
        assertSame(groups.get(0d), groups.get(-0d))
        assertEquals(keys[0].toString(), groups.keys()[0][0].toString())
        assertEquals(2, m.split('k').size())
      }
    }
    def parts = Matrix.builder().data(k: [1d, 1]).build().split('k')
    assertNotNull(parts.get(1d))
    assertNull(parts.get(1))
  }

  private static class OddNumber extends Number {
    final String text
    final double floating
    OddNumber(String text, double floating) { this.text = text; this.floating = floating }
    int intValue() { (int) floating }
    long longValue() { (long) floating }
    float floatValue() { (float) floating }
    double doubleValue() { floating }
    String toString() { text }
  }
}
