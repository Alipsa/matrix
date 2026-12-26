package se.alipsa.matrix.csv

import groovy.transform.CompileStatic

/** Writer fixture that exposes the exact failures seen by CSV output callers. */
@CompileStatic
class CsvFailureWriter extends Writer {
  IOException writeFailure
  IOException flushFailure
  IOException closeFailure
  boolean closed

  @Override
  void write(char[] chars, int offset, int length) throws IOException {
    if (writeFailure != null) {
      throw writeFailure
    }
  }

  @Override
  void flush() throws IOException {
    if (flushFailure != null) {
      throw flushFailure
    }
  }

  @Override
  void close() throws IOException {
    closed = true
    if (closeFailure != null) {
      throw closeFailure
    }
  }
}
