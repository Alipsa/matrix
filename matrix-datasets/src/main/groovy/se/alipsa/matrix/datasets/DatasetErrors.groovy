package se.alipsa.matrix.datasets

import groovy.transform.PackageScope

import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpTimeoutException
import java.util.regex.Pattern

/** Internal source descriptions and bounded diagnostic copies of unsafe failures. */
@PackageScope
class DatasetErrors {

  private static final Pattern URL_TEXT = Pattern.compile('(?i)[a-z][a-z0-9+.-]*:/{1,2}')
  private static final int MAX_CAUSES = 32

  private DatasetErrors() { }

  static String source(URI uri) {
    if (uri.host != null) {
      String port = uri.port < 0 ? '' : ":${uri.port}"
      return "${uri.scheme}://${uri.host}${port}"
    }
    "${uri.scheme}:<source>"
  }

  static String label(URI uri, String context) {
    String description = source(uri)
    context ? "${description} (${context})" : description
  }

  static IOException io(String message, Throwable failure = null, boolean keepSafeCause = false) {
    IOException result
    if (failure instanceof HttpConnectTimeoutException) {
      result = new HttpConnectTimeoutException(message)
    } else if (failure instanceof HttpTimeoutException) {
      result = new HttpTimeoutException(message)
    } else if (failure instanceof SocketTimeoutException) {
      result = new SocketTimeoutException(message)
    } else if (failure instanceof FileNotFoundException) {
      result = new FileNotFoundException(message)
    } else if (failure instanceof InterruptedIOException) {
      result = new InterruptedIOException(message)
    } else {
      result = new IOException(message)
    }
    if (failure != null) {
      result.initCause(keepSafeCause ? safeCause(failure) : copyDiagnostic(failure, Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>()), new int[1]))
    }
    result
  }

  static Throwable safeCause(Throwable failure) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>())
    if (safeTree(failure, visited, new int[1])) {
      return failure
    }
    copyDiagnostic(failure, Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>()), new int[1])
  }

  private static boolean safeTree(Throwable failure, Set<Throwable> visited, int[] count) {
    if (failure == null) {
      return true
    }
    if (count[0]++ >= MAX_CAUSES) {
      return false
    }
    if (visited.contains(failure)) {
      return true
    }
    if (URL_TEXT.matcher(failure.message ?: '').find()) {
      return false
    }
    visited.add(failure)
    safeTree(failure.cause, visited, count) && failure.suppressed.every { Throwable suppressed -> safeTree(suppressed, visited, count) }
  }

  private static Throwable copyDiagnostic(Throwable failure, Set<Throwable> visited, int[] count) {
    if (count[0]++ >= MAX_CAUSES || !visited.add(failure)) {
      return new IOException('Diagnostic chain omitted (cycle or size limit)')
    }
    IOException copy = new IOException("${failure.class.name}: diagnostic message omitted")
    copy.stackTrace = failure.stackTrace
    if (failure.cause != null) {
      copy.initCause(copyDiagnostic(failure.cause, visited, count))
    }
    failure.suppressed.each { Throwable suppressed ->
      if (count[0] < MAX_CAUSES) {
        copy.addSuppressed(copyDiagnostic(suppressed, visited, count))
      }
    }
    copy
  }
}
