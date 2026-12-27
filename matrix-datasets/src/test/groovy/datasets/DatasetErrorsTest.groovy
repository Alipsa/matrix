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

  @Test
  void safeTransportCausesRetainIdentityAndUsefulMessages() {
    URI source = URI.create('https://example.test/data.csv')
    [new ConnectException('Connection refused'), new UnknownHostException('example.test')].each { IOException original ->
      IOException result = DatasetErrors.io('Failed to fetch https://example.test', original, true, source)
      assertSame(original, result.cause)
      assertTrue(render(result).contains(original.message))
    }
  }

  @Test
  void sourceBearingTransportCausesRemainRedacted() {
    URI source = URI.create('https://user:password@example.test/path-secret?query-secret#fragment-secret')
    IOException original = new IOException('Connection failed for /path-secret')
    original.addSuppressed(new IOException('https://example.test/other-secret'))
    IOException result = DatasetErrors.io('Failed to fetch https://example.test', original, true, source)
    assertNotSame(original, result.cause)
    assertFalse(render(result).contains('path-secret'))
    assertFalse(render(result).contains('other-secret'))
    assertFalse(render(DatasetErrors.io('Failed to fetch https://example.test',
        new IOException('Authentication rejected password'), true, source)).contains('password'))
    URI file = URI.create('file:/path-secret/missing.jar')
    URI jar = URI.create("jar:${file}!/data.csv")
    [file, jar].each { URI location ->
      assertFalse(render(DatasetErrors.io('Failed to fetch file:<source>',
          new FileNotFoundException('/path-secret/missing.jar'), true, location)).contains('path-secret'))
    }
    [URI.create('file:relative-secret.jar'), URI.create('jar:file:relative-secret.jar!/data.csv')].each { URI location ->
      assertFalse(render(DatasetErrors.io('Failed to fetch file:<source>',
          new FileNotFoundException('relative-secret.jar'), true, location)).contains('relative-secret.jar'))
    }
  }

  @Test
  void partialSourceComponentsAreRedactedWithoutDiscardingUnrelatedDiagnostics() {
    URI source = URI.create('https://example.test/private-segment/data%20file.csv?token=s3cret&encoded=hidden%20value')
    ['GET data file.csv failed', 'GET data%20file.csv failed', 'private-segment unavailable',
     'Rejected s3cret', 'Rejected hidden value', 'Rejected hidden%20value'].each { String message ->
      IOException original = new IOException(message)
      IOException result = DatasetErrors.io('Failed to fetch https://example.test', original, true, source)
      assertNotSame(original, result.cause)
      assertFalse(render(result).contains(message))
    }
    IOException safe = new IOException('Connection refused')
    assertSame(safe, DatasetErrors.safeCause(safe, source))
    // Short standalone fragments are deliberately ignored to avoid discarding unrelated messages.
    assertSame(safe, DatasetErrors.safeCause(safe, URI.create('https://example.test/ref?token=ref')))
  }

  @Test
  void exceptionClassNamesDoNotCountAsPrivateSourceFragments() {
    [URI.create('https://example.test/java/data.csv'), URI.create('file:/opt/java/data.csv')].each { URI source ->
      [new ConnectException('Connection refused'), new java.nio.channels.ClosedChannelException()].each { IOException original ->
        assertSame(original, DatasetErrors.safeCause(original, source))
        assertSame(original, DatasetErrors.io('Failed to fetch source', original, true, source).cause)
      }
      IOException unsafe = new IOException('Cannot read java')
      assertNotSame(unsafe, DatasetErrors.safeCause(unsafe, source))
    }
  }

  @Test
  void causeOnlyWrappersDoNotRecheckInheritedClassNamesAsSourceFragments() {
    URI source = URI.create('https://example.test/java/data.csv')
    IOException connection = new ConnectException('Connection refused')
    IOException checked = new IOException(connection)
    UncheckedIOException unchecked = new UncheckedIOException(connection)
    [checked, unchecked, new IOException(unchecked), new UncheckedIOException(checked)].each { Throwable wrapper ->
      assertSame(wrapper, DatasetErrors.safeCause(wrapper, source))
      assertSame(wrapper, DatasetErrors.io('Failed to fetch source', wrapper, true, source).cause)
    }
    IOException unsafe = new IOException('Cannot read java')
    [new IOException(unsafe), new UncheckedIOException(unsafe)].each { Throwable wrapper ->
      assertNotSame(wrapper, DatasetErrors.safeCause(wrapper, source))
      assertFalse(render(DatasetErrors.safeCause(wrapper, source)).contains('Cannot read java'))
    }
  }

  @Test
  void localizedAndOverriddenRenderedMessagesAreRedactedThroughoutTheCauseTree() {
    URI source = URI.create('file:/secret/path.csv')
    IOException localized = new IOException('safe') {
      @Override
      @SuppressWarnings('GetterMethodCouldBeProperty')
      String getLocalizedMessage() { '/secret/path.csv' }
    }
    IOException rendered = new IOException('safe') {
      @Override
      String toString() { '/secret/path.csv' }
    }
    IOException prefixed = new IOException('safe') {
      @Override
      String toString() { "${getClass().name}: /secret/path.csv" }
    }
    [localized, rendered, prefixed].each { IOException unsafe ->
      [unsafe, new IOException('safe outer', unsafe), new IOException(unsafe), new UncheckedIOException(unsafe)].each { Throwable original ->
        assertNotSame(original, DatasetErrors.safeCause(original, source))
        assertFalse(render(DatasetErrors.safeCause(original, source)).contains('/secret/path.csv'))
      }
      IOException suppressed = new IOException('safe outer')
      suppressed.addSuppressed(unsafe)
      assertFalse(render(DatasetErrors.safeCause(suppressed, source)).contains('/secret/path.csv'))
    }
  }

  private static String render(Throwable failure) {
    StringWriter output = new StringWriter()
    failure.printStackTrace(new PrintWriter(output))
    output.toString()
  }
}
