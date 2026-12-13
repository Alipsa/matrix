package se.alipsa.matrix.bigquery

import groovy.transform.PackageScope

/**
 * Prevents failed resumable uploads from being finalized by a normal stream close.
 * The BigQuery channel has no abort API: aborted sessions are abandoned for server expiry.
 * Local JSON cleanup may still write or flush; those bytes are discarded after abort.
 */
@PackageScope
final class AbortableUploadStream extends OutputStream {

  private final OutputStream delegate
  private boolean aborted

  AbortableUploadStream(OutputStream delegate) {
    this.delegate = delegate
  }

  void abort() {
    aborted = true
  }

  @Override
  void write(int value) throws IOException {
    if (!aborted) {
      delegate.write(value)
    }
  }

  @Override
  void write(byte[] bytes, int offset, int length) throws IOException {
    if (!aborted) {
      delegate.write(bytes, offset, length)
    }
  }

  @Override
  void flush() throws IOException {
    if (!aborted) {
      delegate.flush()
    }
  }

  @Override
  void close() throws IOException {
    if (!aborted) {
      delegate.close()
    }
  }
}
