package se.alipsa.matrix.bigquery

import groovy.transform.PackageScope

/** Marks a failed upload for which channel finalization was never attempted, so no load job can exist. */
@PackageScope
final class UploadAbandonedException extends BqException {

  UploadAbandonedException(String message, Throwable cause) {
    super(message, cause)
  }
}
