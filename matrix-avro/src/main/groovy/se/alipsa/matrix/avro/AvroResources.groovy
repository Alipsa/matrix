package se.alipsa.matrix.avro

import groovy.transform.PackageScope

/** Closes each resource once, preserving primary failures even if an exception is reused. */
@PackageScope
final class AvroResources {

  private AvroResources() {
  }

  /** Runs an action and closes its resource once, suppressing cleanup on an earlier failure. */
  static void withResource(Closeable resource, Closure<?> action) {
    Throwable failure = null
    try {
      action.call()
    } catch (Throwable e) {
      failure = e
    }
    try {
      resource.close()
    } catch (Throwable cleanup) {
      if (failure == null) {
        failure = cleanup
      } else if (!failure.is(cleanup)) {
        failure.addSuppressed(cleanup)
      }
    }
    if (failure != null) {
      throw failure
    }
  }
}
