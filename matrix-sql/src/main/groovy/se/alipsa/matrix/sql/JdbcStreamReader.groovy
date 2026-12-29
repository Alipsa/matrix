package se.alipsa.matrix.sql

import java.sql.SQLException

/**
 * Non-closing helpers for reading caller-owned {@link InputStream}s and {@link Reader}s
 * for JDBC stream updaters. Bounded reads consume exactly the requested prefix (never
 * reading past it) and unbounded reads consume to end-of-stream; neither variant ever
 * closes the supplied stream or reader.
 */
final class JdbcStreamReader {

  private static final int BUFFER_SIZE = 8192
  private static final int EOF = -1
  private static final long MAX_BUFFER_SIZE = Integer.MAX_VALUE - 8L

  private JdbcStreamReader() {
  }

  /**
   * Reads exactly {@code length} bytes from {@code input} without closing it.
   *
   * @param input the caller-owned stream to read from (must not be null)
   * @param length the non-negative number of bytes to read
   * @return a byte array of exactly {@code length} bytes
   * @throws SQLException if length is negative, input ends before length bytes are read,
   *         the buffered total exceeds the maximum supported array size, or an I/O error occurs
   */
  static byte[] readBytes(InputStream input, long length) throws SQLException {
    readBytesInternal(input, length, true)
  }

  /**
   * Reads all remaining bytes from {@code input} until end-of-stream without closing it.
   *
   * @param input the caller-owned stream to read from (must not be null)
   * @return all bytes read up to end-of-stream
   * @throws SQLException if the buffered total exceeds the maximum supported array size or an I/O error occurs
   */
  static byte[] readAllBytes(InputStream input) throws SQLException {
    readBytesInternal(input, 0L, false)
  }

  /**
   * Reads exactly {@code length} characters from {@code reader} without closing it.
   *
   * @param reader the caller-owned reader to read from (must not be null)
   * @param length the non-negative number of characters to read
   * @return a string of exactly {@code length} characters
   * @throws SQLException if length is negative, input ends before length characters are read,
   *         the buffered total exceeds the maximum supported string size, or an I/O error occurs
   */
  static String readChars(Reader reader, long length) throws SQLException {
    readCharsInternal(reader, length, true)
  }

  /**
   * Reads all remaining characters from {@code reader} until end-of-stream without closing it.
   *
   * @param reader the caller-owned reader to read from (must not be null)
   * @return a string of all characters read up to end-of-stream
   * @throws SQLException if the buffered total exceeds the maximum supported string size or an I/O error occurs
   */
  static String readAllChars(Reader reader) throws SQLException {
    readCharsInternal(reader, 0L, false)
  }

  private static byte[] readBytesInternal(InputStream input, long length, boolean bounded) throws SQLException {
    if (bounded && length < 0L) {
      throw new SQLException("Stream length must not be negative: $length")
    }
    if (bounded && length == 0L) {
      return new byte[0]
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream()
    byte[] buffer = new byte[(int) (bounded ? Math.min(length, BUFFER_SIZE) : BUFFER_SIZE)]
    long total = 0L
    try {
      while (!bounded || total < length) {
        int chunk = bounded ? (int) Math.min(length - total, BUFFER_SIZE) : BUFFER_SIZE
        int count = input.read(buffer, 0, chunk)
        if (count == 0) {
          int single = input.read()
          if (single < 0) {
            count = EOF
          } else {
            checkCapacity(total, 1L)
            out.write(single)
            total++
          }
        }
        if (count > 0) {
          checkCapacity(total, (long) count)
          out.write(buffer, 0, count)
          total += count
        } else if (count < 0) {
          break
        }
      }
    } catch (IOException e) {
      throw new SQLException('Failed to read from input stream', e)
    }
    if (bounded && total < length) {
      throw new SQLException("Premature end of input stream: expected $length bytes but read $total")
    }
    out.toByteArray()
  }

  private static String readCharsInternal(Reader reader, long length, boolean bounded) throws SQLException {
    if (bounded && length < 0L) {
      throw new SQLException("Reader length must not be negative: $length")
    }
    if (bounded && length == 0L) {
      return ''
    }
    StringBuilder sb = new StringBuilder()
    char[] buffer = new char[(int) (bounded ? Math.min(length, BUFFER_SIZE) : BUFFER_SIZE)]
    long total = 0L
    try {
      while (!bounded || total < length) {
        int chunk = bounded ? (int) Math.min(length - total, BUFFER_SIZE) : BUFFER_SIZE
        int count = reader.read(buffer, 0, chunk)
        if (count == 0) {
          int single = reader.read()
          if (single < 0) {
            count = EOF
          } else {
            checkCapacity(total, 1L)
            sb.append((char) single)
            total++
          }
        }
        if (count > 0) {
          checkCapacity(total, (long) count)
          sb.append(buffer, 0, count)
          total += count
        } else if (count < 0) {
          break
        }
      }
    } catch (IOException e) {
      throw new SQLException('Failed to read from character reader', e)
    }
    if (bounded && total < length) {
      throw new SQLException("Premature end of reader: expected $length characters but read $total")
    }
    sb.toString()
  }

  private static void checkCapacity(long total, long increment) throws SQLException {
    if (total > MAX_BUFFER_SIZE - increment) {
      throw new SQLException("Stream data exceeds maximum supported buffered size: ${total + increment}")
    }
  }
}
