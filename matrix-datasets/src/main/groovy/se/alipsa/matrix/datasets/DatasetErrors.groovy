package se.alipsa.matrix.datasets

import groovy.transform.PackageScope

import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpTimeoutException
import java.nio.file.Paths
import java.util.regex.Pattern

/** Internal source descriptions and bounded diagnostic copies of unsafe failures. */
@PackageScope
class DatasetErrors {

  private static final Pattern URL_TEXT = Pattern.compile('(?i)[a-z][a-z0-9+.-]*:/{1,2}')
  private static final String SLASH = '/'
  private static final int MAX_CAUSES = 32
  private static final int MIN_PRIVATE_FRAGMENT_LENGTH = 4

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

  static IOException io(String message, Throwable failure = null, boolean keepSafeCause = false, URI source = null) {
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
      result.initCause(keepSafeCause ? safeCause(failure, source) : copyDiagnostic(failure, Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>()), new int[1]))
    }
    result
  }

  static Throwable safeCause(Throwable failure, URI source = null) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>())
    if (safeTree(failure, visited, new int[1], sourceParts(source))) {
      return failure
    }
    copyDiagnostic(failure, Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>()), new int[1])
  }

  private static List<String> sourceParts(URI source) {
    if (source == null) {
      return []
    }
    List<URI> sources = [source]
    if (source.scheme.equalsIgnoreCase('jar')) {
      int separator = source.rawSchemeSpecificPart.indexOf('!')
      if (separator > 0) {
        try {
          sources.add(new URI(source.rawSchemeSpecificPart.substring(0, separator)))
        } catch (URISyntaxException ignored) {
          // URL-bearing messages are still removed by URL_TEXT.
        }
      }
    }
    List<String> parts = sources.collectMany { URI uri ->
      List<String> components = [uri.rawUserInfo, uri.userInfo, uri.rawPath, uri.path,
                                uri.rawQuery, uri.query, uri.rawFragment, uri.fragment]
      [uri.rawUserInfo, uri.userInfo].findAll { String info -> info != null }.each { String info ->
        components.addAll(info.split(':', 2).toList())
      }
      [uri.rawPath, uri.path].findAll { String path -> path != null }.each { String path ->
        components.addAll(path.split(SLASH).findAll { String segment -> segment.length() >= MIN_PRIVATE_FRAGMENT_LENGTH })
      }
      components.addAll(queryValues(uri))
      if (uri.scheme.equalsIgnoreCase('file')) {
        components.addAll([uri.rawSchemeSpecificPart, uri.schemeSpecificPart])
        try {
          components.add(Paths.get(uri).toString())
        } catch (IllegalArgumentException ignored) {
          // Keep URI components when the file URI cannot be mapped to a native path.
        }
      }
      components
    }
    parts.findAll { String part -> part != null && !part.isEmpty() && part != SLASH }.unique()
  }

  private static List<String> queryValues(URI uri) {
    if (uri.rawQuery == null) {
      return []
    }
    uri.rawQuery.split('&').collectMany { String parameter ->
      int equals = parameter.indexOf('=')
      if (equals < 0) {
        return Collections.<String>emptyList()
      }
      String value = parameter.substring(equals + 1)
      [value, URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8)].findAll { String token ->
        token.length() >= MIN_PRIVATE_FRAGMENT_LENGTH
      }
    }
  }

  private static boolean safeTree(Throwable failure, Set<Throwable> visited, int[] count, List<String> privateParts) {
    if (failure == null) {
      return true
    }
    if (count[0]++ >= MAX_CAUSES) {
      return false
    }
    if (visited.contains(failure)) {
      return true
    }
    String rendered = String.valueOf(failure)
    String className = failure.class.name
    String prefix = className + ': '
    if (rendered == className) {
      rendered = ''
    } else if (rendered.startsWith(prefix)) {
      rendered = rendered.substring(prefix.length())
    }
    // Throwable(cause) copies cause.toString(); assess that text at the cause level.
    boolean inheritedMessage = failure.cause != null && failure.message == String.valueOf(failure.cause)
    List<String> diagnostics = [failure.message ?: '', failure.localizedMessage ?: '', rendered]
        .findAll { String text -> !inheritedMessage || text != failure.message }
    if (diagnostics.any { String text ->
      URL_TEXT.matcher(text).find() || privateParts.any { String part -> text.contains(part) }
    }) {
      return false
    }
    visited.add(failure)
    safeTree(failure.cause, visited, count, privateParts) && failure.suppressed.every { Throwable suppressed -> safeTree(suppressed, visited, count, privateParts) }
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
