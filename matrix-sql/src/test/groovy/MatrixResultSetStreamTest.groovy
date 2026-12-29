import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.sql.MatrixResultSet

import java.nio.charset.StandardCharsets
import java.sql.ResultSet
import java.sql.SQLException

class MatrixResultSetStreamTest {

  private static ResultSet positionedRs(Matrix matrix) {
    ResultSet rs = new MatrixResultSet(matrix)
    assertTrue(rs.next())
    rs
  }

  private static Matrix objectMatrix(List<String> names, List types, Object... rowValues) {
    Matrix.builder('streamTest')
        .columnNames(names)
        .rows([rowValues as List])
        .types(types)
        .build()
  }

  private static String restOfReader(Reader reader) {
    StringBuilder sb = new StringBuilder()
    int c
    while ((c = reader.read()) != -1) {
      sb.append((char) c)
    }
    sb.toString()
  }

  private static byte[] restOfStream(InputStream input) {
    ByteArrayOutputStream out = new ByteArrayOutputStream()
    int b
    while ((b = input.read()) != -1) {
      out.write(b)
    }
    out.toByteArray()
  }

  @Test
  void testBoundedCharacterStreamHonorsLengthIndexAndLabel() {
    Matrix m = objectMatrix(['name', 'other'], [String, String], 'initial', 'keep')
    ResultSet rs = positionedRs(m)

    TrackingReader r1 = new TrackingReader('abcdef')
    rs.updateCharacterStream(1, r1, 3)
    assertEquals('abc', rs.getObject(1))
    assertEquals('def', restOfReader(r1))
    assertFalse(r1.closed)
    assertEquals(3, r1.maxRequestedLen, 'Must never ask the reader for more than remaining length')

    TrackingReader r2 = new TrackingReader('abcdef')
    rs.updateCharacterStream('name', r2, 4L)
    assertEquals('abcd', rs.getObject('name'))
    assertEquals('ef', restOfReader(r2))
    assertFalse(r2.closed)

    TrackingReader r3 = new TrackingReader('abcdef')
    rs.updateCharacterStream(1, r3, 2L)
    assertEquals('ab', rs.getObject(1))
    assertEquals('cdef', restOfReader(r3))
    assertFalse(r3.closed)

    TrackingReader r4 = new TrackingReader('abcdef')
    rs.updateCharacterStream('NAME', r4, 5)
    assertEquals('abcde', rs.getObject(1))
    assertEquals('f', restOfReader(r4))
    assertFalse(r4.closed)
    assertEquals('keep', rs.getObject(2))
  }

  @Test
  void testBoundedBinaryAndAsciiStreamsHonorLength() {
    Matrix m = objectMatrix(['bin', 'asc'], [byte[], String], null, null)
    ResultSet rs = positionedRs(m)

    TrackingInputStream b1 = new TrackingInputStream(([1, 2, 3, 4] as byte[]))
    rs.updateBinaryStream(1, b1, 2)
    assertArrayEquals(([1, 2] as byte[]), rs.getObject(1) as byte[])
    assertArrayEquals(([3, 4] as byte[]), restOfStream(b1))
    assertFalse(b1.closed)
    assertEquals(2, b1.maxRequestedLen)

    TrackingInputStream b2 = new TrackingInputStream(([10, 11, 12, 13] as byte[]))
    rs.updateBinaryStream('bin', b2, 3L)
    assertArrayEquals(([10, 11, 12] as byte[]), rs.getObject(1) as byte[])
    assertArrayEquals(([13] as byte[]), restOfStream(b2))
    assertFalse(b2.closed)

    TrackingInputStream b3 = new TrackingInputStream('hello world'.getBytes(StandardCharsets.US_ASCII))
    rs.updateBinaryStream(1, b3, 5L)
    assertArrayEquals('hello'.getBytes(StandardCharsets.US_ASCII), rs.getObject(1) as byte[])
    assertEquals(' world', new String(restOfStream(b3), StandardCharsets.US_ASCII))

    TrackingInputStream a1 = new TrackingInputStream('ascii-data'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream(2, a1, 5)
    assertEquals('ascii', rs.getObject(2))
    assertEquals('-data', new String(restOfStream(a1), StandardCharsets.US_ASCII))
    assertFalse(a1.closed)

    TrackingInputStream a2 = new TrackingInputStream('label-len'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream('asc', a2, 5L)
    assertEquals('label', rs.getObject(2))
    assertEquals('-len', new String(restOfStream(a2), StandardCharsets.US_ASCII))

    TrackingInputStream a3 = new TrackingInputStream('0123456789'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream('ASC', a3, 4L)
    assertEquals('0123', rs.getObject(2))
    assertEquals('456789', new String(restOfStream(a3), StandardCharsets.US_ASCII))

    TrackingInputStream a4 = new TrackingInputStream('unbounded?'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream(2, a4, 4)
    assertEquals('unbo', rs.getObject(2))
  }

  @Test
  void testAsciiStreamUsesExplicitUsAsciiEncoding() {
    byte[] utf8Bytes = 'é'.getBytes(StandardCharsets.UTF_8)
    byte[] inputBytes = new byte[3]
    inputBytes[0] = (byte) 'A'
    inputBytes[1] = utf8Bytes[0]
    inputBytes[2] = utf8Bytes[1]

    Matrix m = objectMatrix(['a1', 'a2'], [String, String], null, null)
    ResultSet rs = positionedRs(m)

    TrackingInputStream bounded = new TrackingInputStream(inputBytes)
    rs.updateAsciiStream(1, bounded, 3)
    assertEquals(new String(inputBytes, StandardCharsets.US_ASCII), rs.getObject(1))
    assertNotEquals('Aé', rs.getObject(1), 'Multi-byte UTF-8 must not decode as UTF-8 or default charset')

    TrackingInputStream unbounded = new TrackingInputStream(inputBytes)
    rs.updateAsciiStream('A2', unbounded)
    assertEquals(new String(inputBytes, StandardCharsets.US_ASCII), rs.getObject(2))
    assertFalse(bounded.closed)
    assertFalse(unbounded.closed)
  }

  @Test
  void testUnboundedStreamsReadToEofAndStayOpen() {
    Matrix m = objectMatrix(['s', 't', 'u', 'v'], [Object, Object, Object, Object], null, null, null, null)
    ResultSet rs = positionedRs(m)

    TrackingInputStream ascii = new TrackingInputStream('abc123'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream(1, ascii)
    assertEquals('abc123', rs.getObject(1))
    assertFalse(ascii.closed)

    TrackingInputStream asciiLabel = new TrackingInputStream('label-ascii'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream('S', asciiLabel)
    assertEquals('label-ascii', rs.getObject(1))
    assertFalse(asciiLabel.closed)

    byte[] raw = [0, 1, -1, 127] as byte[]
    TrackingInputStream binary = new TrackingInputStream(raw)
    rs.updateBinaryStream('T', binary)
    assertArrayEquals(raw, rs.getObject(2) as byte[])
    assertFalse(binary.closed)

    TrackingInputStream binaryIdx = new TrackingInputStream(raw)
    rs.updateBinaryStream(2, binaryIdx)
    assertArrayEquals(raw, rs.getObject(2) as byte[])
    assertFalse(binaryIdx.closed)

    TrackingReader chars = new TrackingReader('héllo chars')
    rs.updateCharacterStream('U', chars)
    assertEquals('héllo chars', rs.getObject(3))
    assertFalse(chars.closed)

    TrackingReader charsIdx = new TrackingReader('index chars')
    rs.updateCharacterStream(3, charsIdx)
    assertEquals('index chars', rs.getObject(3))
    assertFalse(charsIdx.closed)

    TrackingReader nchars = new TrackingReader('nchars label')
    rs.updateNCharacterStream('V', nchars)
    assertEquals('nchars label', rs.getObject(4))
    assertFalse(nchars.closed)

    TrackingReader ncharsIdx = new TrackingReader('nchars idx')
    rs.updateNCharacterStream(4, ncharsIdx)
    assertEquals('nchars idx', rs.getObject(4))
    assertFalse(ncharsIdx.closed)
  }

  @Test
  void testNullStreamInputSetsSqlNullWithoutConsumingOrClosing() {
    Matrix m = objectMatrix(['c1', 'c2', 'c3'], [Object, Object, Object], 'old1', 'old2', 'old3')
    ResultSet rs = positionedRs(m)

    TrackingInputStream in1 = new TrackingInputStream('abc'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream(1, null, 2)
    assertNull(rs.getObject(1))

    TrackingInputStream in2 = new TrackingInputStream('abc'.getBytes(StandardCharsets.US_ASCII))
    rs.updateBinaryStream('c2', null, 2L)
    assertNull(rs.getObject(2))

    TrackingReader r1 = new TrackingReader('xyz')
    rs.updateCharacterStream(3, null, 0)
    assertNull(rs.getObject(3))

    TrackingReader r2 = new TrackingReader('xyz')
    rs.updateNCharacterStream('c1', null)
    assertNull(rs.getObject(1))

    rs.updateCharacterStream('c2', (Reader) null, 5L)
    assertNull(rs.getObject(2))

    rs.updateObject(3, (Object) null)
    assertNull(rs.getObject(3))
    assertEquals(0, in1.pos)
    assertEquals(0, r1.pos)
    assertFalse(in1.closed)
    assertFalse(r1.closed)
  }

  @Test
  void testZeroLengthConsumesNothingAndStoresEmptyValues() {
    Matrix m = objectMatrix(['b', 's', 'c', 'n'], [Object, Object, Object, Object], 'b0', 's0', 'c0', 'n0')
    ResultSet rs = positionedRs(m)

    TrackingInputStream b = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    rs.updateBinaryStream(1, b, 0)
    assertArrayEquals(new byte[0], rs.getObject(1) as byte[])
    assertEquals(0, b.readCalls)

    TrackingInputStream s = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream('s', s, 0L)
    assertEquals('', rs.getObject(2))
    assertEquals(0, s.readCalls)

    TrackingReader c = new TrackingReader('abcd')
    rs.updateCharacterStream(3, c, 0)
    assertEquals('', rs.getObject(3))
    assertEquals(0, c.readCalls)

    TrackingReader n = new TrackingReader('abcd')
    rs.updateNCharacterStream('n', n, 0L)
    assertEquals('', rs.getObject(4))
    assertEquals(0, n.readCalls)
    assertFalse(b.closed)
    assertFalse(c.closed)
  }

  @Test
  void testNegativeLengthThrowsBeforeConsumingAndLeavesCellUnchanged() {
    Matrix m = objectMatrix(['b', 's', 'c', 'n'], [Object, Object, Object, Object], 'b0', 's0', 'c0', 'n0')
    ResultSet rs = positionedRs(m)

    TrackingInputStream b1 = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { rs.updateBinaryStream(1, b1, -1) }
    assertThrows(SQLException) { rs.updateBinaryStream('b', b1, -5L) }

    TrackingInputStream s1 = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { rs.updateAsciiStream(2, s1, -1L) }
    assertThrows(SQLException) { rs.updateAsciiStream('s', s1, -3) }

    TrackingReader c1 = new TrackingReader('abcd')
    assertThrows(SQLException) { rs.updateCharacterStream(3, c1, -1) }
    assertThrows(SQLException) { rs.updateCharacterStream('c', c1, -2L) }

    TrackingReader n1 = new TrackingReader('abcd')
    assertThrows(SQLException) { rs.updateNCharacterStream(4, n1, -1L) }
    assertThrows(SQLException) { rs.updateNCharacterStream('n', n1, -4L) }

    assertEquals('b0', rs.getObject(1))
    assertEquals('s0', rs.getObject(2))
    assertEquals('c0', rs.getObject(3))
    assertEquals('n0', rs.getObject(4))
    assertEquals(0, b1.pos)
    assertEquals(0, b1.readCalls)
    assertEquals(0, s1.pos)
    assertEquals(0, c1.pos)
    assertEquals(0, n1.pos)
    assertFalse(b1.closed)
    assertFalse(c1.closed)
  }

  @Test
  void testPrematureEofThrowsSqlExceptionAndLeavesCellUnchanged() {
    Matrix m = objectMatrix(['b', 's', 'c', 'n'], [Object, Object, Object, Object], 'b-sentinel', 's-sentinel', 'c-sentinel', 'n-sentinel')
    ResultSet rs = positionedRs(m)

    TrackingInputStream b = new TrackingInputStream('ab'.getBytes(StandardCharsets.US_ASCII))
    SQLException be = assertThrows(SQLException) { rs.updateBinaryStream(1, b, 10) }
    assertTrue(be.message.contains('Premature end'))
    assertEquals('b-sentinel', rs.getObject(1))
    assertFalse(b.closed)

    TrackingInputStream s = new TrackingInputStream('ab'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { rs.updateAsciiStream('s', s, 5L) }
    assertEquals('s-sentinel', rs.getObject(2))
    assertFalse(s.closed)

    TrackingReader c = new TrackingReader('xy')
    assertThrows(SQLException) { rs.updateCharacterStream(3, c, 5) }
    assertEquals('c-sentinel', rs.getObject(3))
    assertFalse(c.closed)

    TrackingReader n = new TrackingReader('xy')
    assertThrows(SQLException) { rs.updateNCharacterStream('n', n, 5L) }
    assertEquals('n-sentinel', rs.getObject(4))
    assertFalse(n.closed)
  }

  @Test
  void testLongLengthDoesNotNarrowOrAllocateHugeBuffer() {
    Matrix m = objectMatrix(['b', 'c'], [Object, Object], 'b-keep', 'c-keep')
    ResultSet rs = positionedRs(m)

    TrackingInputStream hugeBin = new TrackingInputStream('tiny'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { rs.updateBinaryStream(1, hugeBin, Long.MAX_VALUE) }
    assertEquals('b-keep', rs.getObject(1))
    assertFalse(hugeBin.closed)
    assertTrue(hugeBin.maxRequestedLen <= 8192)

    TrackingReader hugeChars = new TrackingReader('tiny')
    assertThrows(SQLException) { rs.updateCharacterStream(2, hugeChars, Long.MAX_VALUE) }
    assertEquals('c-keep', rs.getObject(2))
    assertFalse(hugeChars.closed)
    assertTrue(hugeChars.maxRequestedLen <= 8192)

    TrackingInputStream intMaxBin = new TrackingInputStream('tiny'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { rs.updateBinaryStream(1, intMaxBin, Integer.MAX_VALUE) }
    assertEquals('b-keep', rs.getObject(1))

    byte[] bigPayload = new byte[25000]
    for (int i = 0; i < bigPayload.length; i++) {
      bigPayload[i] = (byte) (i % 64)
    }
    TrackingInputStream bigStream = new TrackingInputStream(bigPayload)
    rs.updateBinaryStream(1, bigStream, 20000L)
    byte[] stored = rs.getObject(1) as byte[]
    assertEquals(20000, stored.length)
    assertArrayEquals(bigPayload, bigStreamBytes(bigStream, stored))
  }

  private static byte[] bigStreamBytes(TrackingInputStream stream, byte[] prefix) {
    byte[] rest = restOfStream(stream)
    byte[] combined = new byte[prefix.length + rest.length]
    System.arraycopy(prefix, 0, combined, 0, prefix.length)
    System.arraycopy(rest, 0, combined, prefix.length, rest.length)
    return combined
  }

  @Test
  void testPartialReadsAndZeroReturnReadsDoNotSpinOrLoseData() {
    Matrix m = objectMatrix(['c1', 'c2', 'c3', 'c4'], [Object, Object, Object, Object], null, null, null, null)
    ResultSet rs = positionedRs(m)

    TrackingInputStream partial = new TrackingInputStream('abcdef'.getBytes(StandardCharsets.US_ASCII), [maxPerRead: 1])
    rs.updateBinaryStream(1, partial, 4)
    assertArrayEquals('abcd'.getBytes(StandardCharsets.US_ASCII), rs.getObject(1) as byte[])
    assertEquals('ef', new String(restOfStream(partial), StandardCharsets.US_ASCII))

    TrackingInputStream zeroOnce = new TrackingInputStream('abcdef'.getBytes(StandardCharsets.US_ASCII), [zeroReadsRemaining: 2])
    rs.updateBinaryStream(2, zeroOnce)
    assertArrayEquals('abcdef'.getBytes(StandardCharsets.US_ASCII), rs.getObject(2) as byte[])

    TrackingReader partialReader = new TrackingReader('abcdef', [maxPerRead: 1])
    rs.updateCharacterStream(3, partialReader, 4)
    assertEquals('abcd', rs.getObject(3))
    assertEquals('ef', restOfReader(partialReader))

    TrackingReader zeroOnceReader = new TrackingReader('abcdef', [zeroReadsRemaining: 2])
    rs.updateCharacterStream(4, zeroOnceReader)
    assertEquals('abcdef', rs.getObject(4))

    TrackingInputStream alwaysZero = new TrackingInputStream('abcdef'.getBytes(StandardCharsets.US_ASCII), [alwaysZeroBulk: true])
    rs.updateBinaryStream(1, alwaysZero, 3)
    assertArrayEquals('abc'.getBytes(StandardCharsets.US_ASCII), rs.getObject(1) as byte[])
    assertEquals('def', new String(restOfStream(alwaysZero), StandardCharsets.US_ASCII))

    TrackingReader alwaysZeroReader = new TrackingReader('abcdef', [alwaysZeroBulk: true])
    rs.updateCharacterStream(3, alwaysZeroReader, 3)
    assertEquals('abc', rs.getObject(3))
    assertEquals('def', restOfReader(alwaysZeroReader))
  }

  @Test
  void testIoFailureWrapsInSqlExceptionWithCauseAndLeavesCellUnchanged() {
    Matrix m = objectMatrix(['b', 'c'], [Object, Object], 'keep-b', 'keep-c')
    ResultSet rs = positionedRs(m)

    TrackingInputStream failingIn = new TrackingInputStream('abcdef'.getBytes(StandardCharsets.US_ASCII), [failAfter: 2])
    SQLException inEx = assertThrows(SQLException) { rs.updateBinaryStream(1, failingIn, 5) }
    assertInstanceOf(IOException, inEx.cause)
    assertEquals('keep-b', rs.getObject(1))
    assertFalse(failingIn.closed)

    TrackingInputStream failingUnbounded = new TrackingInputStream('abcdef'.getBytes(StandardCharsets.US_ASCII), [failAfter: 1])
    SQLException unboundedEx = assertThrows(SQLException) { rs.updateAsciiStream('b', failingUnbounded) }
    assertInstanceOf(IOException, unboundedEx.cause)
    assertEquals('keep-b', rs.getObject(1))

    TrackingReader failingReader = new TrackingReader('abcdef', [failAfter: 2])
    SQLException rEx = assertThrows(SQLException) { rs.updateCharacterStream('c', failingReader, 5L) }
    assertInstanceOf(IOException, rEx.cause)
    assertEquals('keep-c', rs.getObject(2))
    assertFalse(failingReader.closed)
  }

  @Test
  void testClosedAndInvalidCursorOrColumnStateDoNotTouchStream() {
    Matrix m = objectMatrix(['name'], [Object], 'initial')

    ResultSet beforeFirst = new MatrixResultSet(m)
    TrackingInputStream inBefore = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { beforeFirst.updateBinaryStream(1, inBefore, 2) }
    assertThrows(SQLException) { beforeFirst.updateBinaryStream('name', inBefore) }
    assertThrows(SQLException) { beforeFirst.updateObject(1, inBefore, 2) }
    assertEquals(0, inBefore.pos)
    assertEquals(0, inBefore.readCalls)
    assertFalse(inBefore.closed)

    ResultSet afterLast = positionedRs(m)
    assertFalse(afterLast.next())
    TrackingReader rAfter = new TrackingReader('abcd')
    assertThrows(SQLException) { afterLast.updateCharacterStream(1, rAfter, 2L) }
    assertThrows(SQLException) { afterLast.updateCharacterStream('name', rAfter) }
    assertEquals(0, rAfter.pos)
    assertFalse(rAfter.closed)

    ResultSet invalidCol = positionedRs(m)
    TrackingInputStream inCol = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { invalidCol.updateBinaryStream(0, inCol, 2) }
    assertThrows(SQLException) { invalidCol.updateBinaryStream(5, inCol, 2) }
    assertThrows(SQLException) { invalidCol.updateBinaryStream('missing', inCol, 2) }
    assertThrows(SQLException) { invalidCol.updateBinaryStream((String) null, inCol, 2) }
    assertThrows(SQLException) { invalidCol.updateBinaryStream(1, (InputStream) null, -1) }
    assertEquals(0, inCol.pos)
    assertEquals('initial', invalidCol.getObject(1))

    ResultSet closed = positionedRs(m)
    closed.close()
    TrackingInputStream inClosed = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { closed.updateBinaryStream(1, inClosed, 2) }
    assertThrows(SQLException) { closed.updateAsciiStream('name', inClosed) }
    assertEquals(0, inClosed.pos)
    assertFalse(inClosed.closed)
  }

  @Test
  void testUpdateObjectWithStreamsReadersAndBigDecimalScale() {
    Matrix m = objectMatrix(['obj', 'dec'], [Object, BigDecimal], 'sentinel', 1250.0)
    ResultSet rs = positionedRs(m)

    TrackingInputStream bin = new TrackingInputStream(([1, 2, 3, 4] as byte[]))
    rs.updateObject(1, bin, 2)
    assertArrayEquals(([1, 2] as byte[]), rs.getObject(1) as byte[])
    assertArrayEquals(([3, 4] as byte[]), restOfStream(bin))
    assertFalse(bin.closed)

    TrackingReader chars = new TrackingReader('abcdef')
    rs.updateObject('obj', chars, 3)
    assertEquals('abc', rs.getObject(1))
    assertEquals('def', restOfReader(chars))
    assertFalse(chars.closed)

    TrackingInputStream objBin = new TrackingInputStream('objbytes'.getBytes(StandardCharsets.US_ASCII))
    rs.updateObject(1, objBin)
    assertArrayEquals('objbytes'.getBytes(StandardCharsets.US_ASCII), rs.getObject(1) as byte[])
    assertFalse(objBin.closed)

    TrackingReader objReader = new TrackingReader('objchars')
    rs.updateObject('obj', objReader)
    assertEquals('objchars', rs.getObject(1))
    assertFalse(objReader.closed)

    TrackingInputStream negBin = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    assertThrows(SQLException) { rs.updateObject(1, negBin, -1) }
    assertEquals('objchars', rs.getObject(1))
    assertEquals(0, negBin.pos)
    assertFalse(negBin.closed)

    TrackingReader negChars = new TrackingReader('abcdef')
    assertThrows(SQLException) { rs.updateObject('obj', negChars, -2) }
    assertEquals(0, negChars.pos)
    assertFalse(negChars.closed)

    TrackingReader eofReader = new TrackingReader('ab')
    assertThrows(SQLException) { rs.updateObject(1, eofReader, 10) }
    assertEquals('objchars', rs.getObject(1))

    TrackingInputStream zeroBin = new TrackingInputStream('abcd'.getBytes(StandardCharsets.US_ASCII))
    rs.updateObject('OBJ', zeroBin, 0)
    assertArrayEquals(new byte[0], rs.getObject(1) as byte[])
    assertEquals(0, zeroBin.readCalls)

    rs.updateObject(2, 1250.0, -2)
    assert rs.getBigDecimal(2) == 1300
    rs.updateObject('dec', 1234.567, 2)
    assertEquals(2, rs.getBigDecimal(2).scale())
  }

  @Test
  void testUpdateNCharacterStreamIntLengthWidensToLong() {
    Matrix m = objectMatrix(['nc'], [Object], (Object) null)
    ResultSet rs = positionedRs(m)
    TrackingReader reader = new TrackingReader('national chars')
    rs.updateNCharacterStream(1, reader, 8)
    assertEquals('national', rs.getObject(1))
    assertEquals(' chars', restOfReader(reader))
    assertFalse(reader.closed)
  }

  @Test
  void testCaseInsensitiveLabelResolutionForGettersUpdatersAndFindColumn() {
    Matrix m = objectMatrix(['name', 'Age', 'Amount'], [String, Integer, BigDecimal], 'Alice', 30, 12.5g)
    ResultSet rs = positionedRs(m)

    assertEquals(1, rs.findColumn('name'))
    assertEquals(1, rs.findColumn('NAME'))
    assertEquals(2, rs.findColumn('aGe'))
    assertEquals(3, rs.findColumn('AMOUNT'))
    assertEquals('Alice', rs.getString('NAME'))
    assertEquals('Alice', rs.getObject('nAmE'))
    assertEquals('Alice', rs.getObject('NAME', String))
    assertEquals(30, rs.getInt('AGE'))
    assertEquals(12.5g, rs.getBigDecimal('amount'))

    rs.updateString('NAME', 'Bob')
    assertEquals('Bob', rs.getString('name'))
    assertEquals('Bob', rs.getString(1))

    TrackingReader reader = new TrackingReader('updated text')
    rs.updateCharacterStream('name', reader, 7)
    assertEquals('updated', rs.getString('NAME'))

    TrackingInputStream asciiIn = new TrackingInputStream('label ascii'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream('name', asciiIn)
    assertEquals('label ascii', rs.getString('NAME'))

    rs.updateObject('NAME', 'viaObject')
    assertEquals('viaObject', rs.getObject('name'))
    rs.updateObject('nAmE', 'viaObjLen', 3)
    assertEquals('viaObjLen', rs.getObject('NAME'))

    assertEquals('name', m.columnNames()[0])
    assertEquals(-1, m.columnIndex('NAME'), 'Matrix own columnIndex must stay exact-case')
    assertEquals(0, m.columnIndex('name'))

    assertThrows(SQLException) { rs.findColumn('missing') }
    assertThrows(SQLException) { rs.getString('missing') }
    assertThrows(SQLException) { rs.updateString('missing', 'x') }
    assertThrows(SQLException) { rs.findColumn((String) null) }
    assertThrows(SQLException) { rs.getString((String) null) }
    assertThrows(SQLException) { rs.updateString((String) null, 'x') }
    assertThrows(SQLException) { rs.getObject((String) null) }

    SQLException nullLabelEx = assertThrows(SQLException) { rs.findColumn(null) }
    assertEquals('Column not found: null', nullLabelEx.message)

    // Label routing on unsupported label updaters still validates the label via resolver
    SQLException unsupportedLabelEx = assertThrows(SQLException) { rs.updateRef('missing', null) }
    assertEquals('Column not found: missing', unsupportedLabelEx.message)
    SQLException sqlXmlLabelEx = assertThrows(SQLException) { rs.updateSQLXML('MISSING', null) }
    assertEquals('Column not found: MISSING', sqlXmlLabelEx.message)

    rs.close()
    assertThrows(SQLException) { rs.findColumn('name') }
    assertThrows(SQLException) { rs.getString('NAME') }
    assertThrows(SQLException) { rs.updateString('name', 'x') }
    assertThrows(SQLException) { rs.findColumn(null) }
  }

  @Test
  void testCaseCollidingNamesReturnFirstMatchInColumnOrderEvenIfLaterExactMatch() {
    Matrix m = Matrix.builder('collide')
        .columnNames(['a', 'A', 'b'])
        .rows([['first', 'second', 'third']])
        .types(String, String, String)
        .build()
    assertEquals(['a', 'A', 'b'], m.columnNames())

    ResultSet rs = positionedRs(m)
    assertEquals(1, rs.findColumn('a'))
    assertEquals(1, rs.findColumn('A'), 'First column must win even when later column matches exact case')
    assertEquals('first', rs.getString('A'))
    assertEquals('first', rs.getObject('A'))

    rs.updateString('A', 'updatedFirst')
    assertEquals('updatedFirst', rs.getString(1))
    assertEquals('second', rs.getString(2), 'Second column must remain untouched')

    TrackingInputStream in = new TrackingInputStream('abc'.getBytes(StandardCharsets.US_ASCII))
    rs.updateAsciiStream('A', in)
    assertEquals('abc', rs.getString(1))
    assertEquals('second', rs.getString(2))

    assertEquals('first', m.getAt(0, 0))
    assertEquals('second', m.getAt(0, 1), 'Underlying input matrix is not modified by detached ResultSet')
    assertEquals(1, m.columnIndex('A'))
    assertEquals(0, m.columnIndex('a'))
  }
}

class TrackingInputStream extends InputStream {

  final byte[] data
  int pos = 0
  boolean closed = false
  int zeroReadsRemaining = 0
  boolean alwaysZeroBulk = false
  int maxPerRead = Integer.MAX_VALUE
  int failAfter = Integer.MAX_VALUE
  int bytesReadTotal = 0
  int readCalls = 0
  int maxRequestedLen = 0

  TrackingInputStream(byte[] data) {
    this.data = data
  }

  TrackingInputStream(byte[] data, Map options) {
    this(data)
    options.each { String key, val -> this[key] = val }
  }

  @Override
  int read(byte[] b, int off, int len) throws IOException {
    readCalls++
    maxRequestedLen = Math.max(maxRequestedLen, len)
    checkReadable()
    if (alwaysZeroBulk || zeroReadsRemaining > 0) {
      if (zeroReadsRemaining > 0) {
        zeroReadsRemaining--
      }
      return 0
    }
    if (pos >= data.length) {
      return -1
    }
    int n = Math.min(len, Math.min(maxPerRead, Math.min(data.length - pos, failAfter - bytesReadTotal)))
    System.arraycopy(data, pos, b, off, n)
    pos += n
    bytesReadTotal += n
    return n
  }

  @Override
  int read() throws IOException {
    readCalls++
    checkReadable()
    if (pos >= data.length) {
      return -1
    }
    int value = data[pos] & 0xFF
    pos++
    bytesReadTotal++
    return value
  }

  private void checkReadable() throws IOException {
    if (closed) {
      throw new IOException('Stream is closed')
    }
    if (bytesReadTotal >= failAfter) {
      throw new IOException('Injected stream read failure')
    }
  }

  @Override
  void close() {
    closed = true
  }
}

class TrackingReader extends Reader {

  final char[] data
  int pos = 0
  boolean closed = false
  int zeroReadsRemaining = 0
  boolean alwaysZeroBulk = false
  int maxPerRead = Integer.MAX_VALUE
  int failAfter = Integer.MAX_VALUE
  int charsReadTotal = 0
  int readCalls = 0
  int maxRequestedLen = 0

  TrackingReader(String text) {
    this.data = text.toCharArray()
  }

  TrackingReader(String text, Map options) {
    this(text)
    options.each { String key, val -> this[key] = val }
  }

  @Override
  int read(char[] cbuf, int off, int len) throws IOException {
    readCalls++
    maxRequestedLen = Math.max(maxRequestedLen, len)
    checkReadable()
    if (alwaysZeroBulk || zeroReadsRemaining > 0) {
      if (zeroReadsRemaining > 0) {
        zeroReadsRemaining--
      }
      return 0
    }
    if (pos >= data.length) {
      return -1
    }
    int n = Math.min(len, Math.min(maxPerRead, Math.min(data.length - pos, failAfter - charsReadTotal)))
    System.arraycopy(data, pos, cbuf, off, n)
    pos += n
    charsReadTotal += n
    return n
  }

  @Override
  int read() throws IOException {
    readCalls++
    checkReadable()
    if (pos >= data.length) {
      return -1
    }
    int value = data[pos] as int
    pos++
    charsReadTotal++
    return value
  }

  private void checkReadable() throws IOException {
    if (closed) {
      throw new IOException('Reader is closed')
    }
    if (charsReadTotal >= failAfter) {
      throw new IOException('Injected reader read failure')
    }
  }

  @Override
  void close() {
    closed = true
  }
}
