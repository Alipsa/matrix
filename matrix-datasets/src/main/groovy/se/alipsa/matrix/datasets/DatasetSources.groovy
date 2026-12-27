package se.alipsa.matrix.datasets

import groovy.transform.PackageScope

import se.alipsa.matrix.core.Matrix

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Shared owned-source retrieval and logical-record CSV parsing. */
@PackageScope
class DatasetSources {

  private static final String LF = '\n'
  private static final String CR = '\r'
  private static final String INVALID_URI = 'url must be an encoded absolute URI'
  private static final List<String> HTTP_SCHEMES = ['http', 'https'].asImmutable()

  static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120)
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15)
  private static final int HTTP_OK = 200
  private static final HttpClient CLIENT = HttpClient.newBuilder()
      .connectTimeout(CONNECT_TIMEOUT)
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build()

  private DatasetSources() { }

  static URI uri(String input) {
    if (input == null || input.isBlank()) {
      throw new IllegalArgumentException('url must be a nonblank encoded absolute URI')
    }
    URI result
    try {
      result = new URI(input)
    } catch (URISyntaxException ignored) {
      throw new IllegalArgumentException(INVALID_URI)
    }
    if (!result.absolute) {
      throw new IllegalArgumentException(INVALID_URI)
    }
    if (isHttp(result)) {
      if (result.host == null) {
        if (result.rawAuthority == null || result.rawAuthority.isEmpty()) {
          throw new IllegalArgumentException('HTTP url must have a host')
        }
        String hostAndPort = result.rawAuthority.substring(result.rawAuthority.lastIndexOf('@') + 1)
        String message = hostAndPort.contains('_')
            ? 'HTTP url must have a valid host; underscore hostnames are not supported'
            : 'HTTP url must have a valid host and port'
        throw new IllegalArgumentException(message)
      }
      try {
        HttpRequest.newBuilder(result).GET().build()
      } catch (IllegalArgumentException ignored) {
        throw new IllegalArgumentException('HTTP url is not supported by HttpClient')
      }
    }
    result
  }

  static URI httpUri(String input) {
    URI source = uri(input)
    if (!isHttp(source)) {
      throw new IllegalArgumentException('Rdatasets URLs must use HTTP or HTTPS')
    }
    source
  }

  private static boolean isHttp(URI source) {
    source.scheme.toLowerCase(Locale.ROOT) in HTTP_SCHEMES
  }

  static void validateFormat(String delimiter, String quote) {
    if (delimiter == null || delimiter.isEmpty() || delimiter.contains(LF) || delimiter.contains(CR)) {
      throw new IllegalArgumentException('delimiter must be nonempty and contain no CR or LF')
    }
    if (quote && (quote.contains(LF) || quote.contains(CR) || quote.contains(delimiter) || delimiter.contains(quote))) {
      throw new IllegalArgumentException('quote must contain no CR or LF and must not overlap delimiter')
    }
  }

  static String text(URI uri, Charset charset = null, String context = '', Duration timeout = REQUEST_TIMEOUT) {
    String label = DatasetErrors.label(uri, context)
    String body = isHttp(uri)
        ? httpText(uri, charset, label, timeout)
        : otherText(uri, charset ?: StandardCharsets.UTF_8, label, timeout)
    if (body == null || body.isBlank()) {
      throw new IOException("Empty response body from ${label}")
    }
    body
  }

  static Matrix csv(String body, String name, URI uri, String delimiter, String quote, String context = '') {
    try {
      Matrix.builder().matrixName(name)
          .csvString(body, [delimiter: delimiter, quoteString: quote ?: '', lineComment: '', trim: false])
          .build()
    } catch (IllegalArgumentException failure) {
      throw DatasetErrors.io("Could not parse CSV from ${DatasetErrors.label(uri, context)}", failure, true)
    }
  }

  private static String httpText(URI uri, Charset charset, String label, Duration timeout) {
    HttpRequest request
    try {
      request = HttpRequest.newBuilder(uri).GET().build()
    } catch (IllegalArgumentException ignored) {
      throw new IOException("Invalid HTTP source ${label}")
    }
    HttpResponse.BodyHandler<String> handler = charset == null ? HttpResponse.BodyHandlers.ofString() : HttpResponse.BodyHandlers.ofString(charset)
    CompletableFuture<HttpResponse<String>> future = CLIENT.sendAsync(request, handler)
    HttpResponse<String> response
    try {
      response = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
    } catch (TimeoutException failure) {
      future.cancel(true)
      HttpTimeoutException timeoutFailure = new HttpTimeoutException("Request to ${label} timed out after ${timeout.toMillis()} ms")
      throw DatasetErrors.io(timeoutFailure.message, timeoutFailure, true, uri)
    } catch (InterruptedException failure) {
      future.cancel(true)
      Thread.currentThread().interrupt()
      throw DatasetErrors.io("Interrupted while fetching ${label}", failure, true, uri)
    } catch (ExecutionException failure) {
      throw DatasetErrors.io("Failed to fetch ${label}", failure.cause, true, uri)
    }
    if (response.statusCode() != HTTP_OK) {
      throw new IOException("HTTP ${response.statusCode()} when fetching ${label}")
    }
    response.body()
  }

  private static String otherText(URI uri, Charset charset, String label, Duration timeout) {
    try {
      URLConnection connection = uri.toURL().openConnection()
      connection.connectTimeout = CONNECT_TIMEOUT.toMillis() as int
      connection.readTimeout = timeout.toMillis() as int
      try (InputStream input = connection.inputStream; Reader reader = new InputStreamReader(input, charset)) {
        return reader.text
      }
    } catch (IOException failure) {
      throw DatasetErrors.io("Failed to fetch ${label}", failure, true, uri)
    }
  }
}
