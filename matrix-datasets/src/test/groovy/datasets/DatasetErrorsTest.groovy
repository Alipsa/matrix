package se.alipsa.matrix.datasets

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import java.net.http.HttpTimeoutException

class DatasetErrorsTest {

  @Test
  void sourceDescriptionsOmitEveryPotentialSecretComponent() {
    URI source = URI.create('https://user:password@example.test:8443/path-secret/data.csv?query-secret#fragment-secret')
    assertEquals('https://example.test:8443', DatasetErrors.source(source))
    assertEquals('file:<source>', DatasetErrors.source(URI.create('file:/path-secret/file.csv')))
    String message = assertThrows(IllegalArgumentException) {
      DatasetSources.uri('https://user:password@example.test/path secret?token-secret')
    }.message
    assertFalse(message.contains('password'))
    assertFalse(message.contains('secret'))
  }

  @Test
  void safeParserCausesRetainIdentity() {
    IllegalArgumentException parser = new IllegalArgumentException('Row 1 has 3 elements but expected 2')
    assertSame(parser, DatasetErrors.safeCause(parser))
    assertSame(parser, DatasetErrors.io('Could not parse CSV from file:<source>', parser, true).cause)
  }

  @Test
  void unsafeCausesAndSuppressedExceptionsAreBoundedAndRedacted() {
    IOException outer = new IOException('https://user:password@example.test/path-secret?query-secret#fragment-secret')
    IOException inner = new IOException('file:/another-secret')
    outer.initCause(inner)
    inner.initCause(outer)
    outer.addSuppressed(new IllegalArgumentException('https://example.test/suppressed-secret'))
    Throwable sanitized = DatasetErrors.safeCause(outer)
    assertNotSame(outer, sanitized)
    StringWriter output = new StringWriter()
    sanitized.printStackTrace(new PrintWriter(output))
    String diagnostic = output
    ['password', 'path-secret', 'query-secret', 'fragment-secret', 'another-secret', 'suppressed-secret'].each { String secret ->
      assertFalse(diagnostic.contains(secret))
    }
    assertTrue(diagnostic.contains('java.io.IOException'))
    assertTrue(diagnostic.contains('cycle or size limit'))
    Throwable longChain = new IOException('https://example.test/secret')
    100.times { longChain = new IOException('message', longChain) }
    assertTrue(render(DatasetErrors.safeCause(longChain)).contains('size limit'))
    IOException repeated = new IOException('https://host/secret')
    IOException child = new IOException('file:/secret')
    1000.times { repeated.addSuppressed(child) }
    assertTrue(DatasetErrors.safeCause(repeated).suppressed.length <= 31)
  }

  @Test
  void transportCopiesRetainTimeoutAndFileNotFoundClassification() {
    [new HttpTimeoutException('https://host/path-secret'), new FileNotFoundException('/path-secret')].each { IOException original ->
      IOException result = DatasetErrors.io('Failed to fetch https://host', original)
      assertEquals(original.class, result.class)
      assertTrue(render(result).contains(original.class.name))
      assertFalse(render(result).contains('path-secret'))
    }
  }

  private static String render(Throwable failure) {
    StringWriter output = new StringWriter()
    failure.printStackTrace(new PrintWriter(output))
    output.toString()
  }
}
