package se.alipsa.matrix.datasets

import static org.junit.jupiter.api.Assertions.*

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.parallel.ResourceLock

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.util.LogLevel
import se.alipsa.matrix.core.util.Logger

import java.net.http.HttpTimeoutException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import java.util.logging.SimpleFormatter
import java.util.logging.StreamHandler

/** Public dataset operations and internal transport against a deterministic local server. */
@ResourceLock('datasets-state')
class RdatasetsHttpTest {

  @TempDir
  Path tempDir

  private HttpServer server
  private ExecutorService executor
  private String base
  private final AtomicInteger requests = new AtomicInteger()
  private int nextPath
  private URI originalSource
  private Matrix originalCache
  private Duration originalTimeout
  private Closure<Matrix> originalProbe
  private boolean originalVerified

  @BeforeEach
  void startServer() {
    originalSource = Rdatasets.overviewSource
    originalCache = Rdatasets.cachedOverview
    originalTimeout = Rdatasets.requestTimeout
    originalProbe = CoreCsvCapability.probe
    originalVerified = CoreCsvCapability.verified
    CoreCsvCapability.verified = false
    Rdatasets.cachedOverview = null
    server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
    executor = Executors.newCachedThreadPool()
    server.executor = executor
    server.start()
    base = "http://127.0.0.1:${server.address.port}"
  }

  @AfterEach
  void restoreState() {
    try {
      server?.stop(0)
      executor?.shutdownNow()
    } finally {
      Rdatasets.overviewSource = originalSource
      Rdatasets.cachedOverview = originalCache
      Rdatasets.requestTimeout = originalTimeout
      CoreCsvCapability.probe = originalProbe
      CoreCsvCapability.verified = originalVerified
    }
  }

  private URI serve(String body, Charset encoding = StandardCharsets.UTF_8, String contentType = null) {
    String path = "/resource${nextPath++}.csv"
    server.createContext(path) { HttpExchange exchange ->
      requests.incrementAndGet()
      if (contentType != null) {
        exchange.responseHeaders.add('Content-Type', contentType)
      }
      byte[] bytes = body.getBytes(encoding)
      exchange.sendResponseHeaders(200, bytes.length ?: -1)
      exchange.responseBody.withCloseable { it.write(bytes) }
      exchange.close()
    }
    URI.create(base + path)
  }

  private void index(List<List<String>> rows) {
    String csv = 'Package,Item,Title,CSV,Doc\r\n' + rows.collect { List<String> row ->
      row.collect { String value -> value == null ? 'NA' : '"' + value.replace('"', '""') + '"' }.join(',')
    }.join('\r\n') + '\r\n'
    Rdatasets.overviewSource = serve(csv)
    Rdatasets.refresh()
  }

  private void index(URI csv, URI doc = csv) {
    index([['demo', 'sample', 'Sample title', csv.toString(), doc.toString()]])
  }

  @Test
  void publicUrlLoadingParsesLogicalRecordsAndPreservesExactStrings() {
    URI uri = serve('" name "," value "\r\n"x\r\ny"," padded "\r\n#row,2\r\n\r\n')
    Matrix matrix = Dataset.fromUrl(uri.toString(), ',', '"')
    assertEquals([' name ', ' value '], matrix.columnNames())
    assertEquals(['x\r\ny', ' padded '], matrix.row(0))
    assertEquals(['#row', '2'], matrix.row(1))
    assertEquals([String, String], matrix.types())
    index(uri)
    Matrix selected = Rdatasets.fetchData('demo', 'sample')
    assertEquals('sample', selected.matrixName)
    assertEquals(matrix.rowList(), selected.rowList())
    assertEquals(matrix.columnNames(), selected.columnNames())
  }

  @Test
  void defaultAndNullQuotePathsRemoveStructuralCr() {
    URI uri = serve(' a , b \r\n1,2\r\n\r\n')
    [Dataset.fromUrl(uri.toString()), Dataset.fromUrl(uri.toString(), ',', ''),
     Dataset.fromUrl(uri.toString(), ',', null)].each { Matrix matrix ->
      assertEquals([' a ', ' b '], matrix.columnNames())
      assertEquals(['1', '2'], matrix.row(0))
    }
  }

  @Test
  void charsetsHonorHeadersFallbackAndExplicitOverride() {
    URI latin1 = serve('name\nZürich\n', StandardCharsets.ISO_8859_1, 'text/csv; charset=ISO-8859-1')
    URI utf8 = serve('name\nZürich\n')
    URI conflicting = serve('name\nZürich\n', StandardCharsets.ISO_8859_1, 'text/csv; charset=UTF-8')
    assertEquals('Zürich', Dataset.fromUrl(latin1.toString())[0, 'name'])
    assertEquals('Zürich', Dataset.fromUrl(utf8.toString())[0, 'name'])
    assertEquals('Zürich', Dataset.fromUrl(conflicting.toString(), ',', '', StandardCharsets.ISO_8859_1)[0, 'name'])
    index(latin1)
    assertEquals('Zürich', Rdatasets.fetchData('demo/sample')[0, 'name'])
  }

  @Test
  void filesUseUtf8OrExplicitEncodingAndCloseOwnedResources() {
    Path file = tempDir.resolve('sales + report.csv')
    Files.writeString(file, 'name\nZürich\n')
    Matrix matrix = Dataset.fromUrl(file.toUri().toString())
    assertEquals('sales + report', matrix.matrixName)
    assertEquals('Zürich', matrix[0, 'name'])
    Files.write(file, 'name\nZürich\n'.getBytes(StandardCharsets.ISO_8859_1))
    assertEquals('Zürich', Dataset.fromUrl(file.toUri().toString(), ',', '', StandardCharsets.ISO_8859_1)[0, 'name'])
    Files.delete(file)
  }

  @Test
  void encodedUrlNamingExcludesQueryAndFragment() {
    server.createContext('/sales report+1.csv') { HttpExchange exchange ->
      byte[] body = 'a\n1'.getBytes(StandardCharsets.UTF_8)
      exchange.sendResponseHeaders(200, body.length)
      exchange.responseBody.withCloseable { it.write(body) }
    }
    Matrix matrix = Dataset.fromUrl("${base}/sales%20report%2B1.csv?token=hidden#fragment")
    assertEquals('sales report+1', matrix.matrixName)
  }

  @Test
  void invalidCallerOptionsFailBeforeProbeOrIo() {
    int probes = 0
    CoreCsvCapability.probe = { -> probes++; throw new AssertionError('probe should not run') }
    String url = base + '/unused'
    [null, '', '\n', '\r', 'x\ny'].each { String delimiter ->
      assertThrows(IllegalArgumentException) { Dataset.fromUrl(url, delimiter, '"') }
    }
    [[';', ';'], [';;', ';'], [',"', '"'], [';', ';;'], [',', '\n'], [',', '\r']].each { List<String> options ->
      assertThrows(IllegalArgumentException) { Dataset.fromUrl(url, options[0], options[1]) }
    }
    [null, '', 'relative.csv', base + '/raw space', base + '/bad\ninput', 'http://'].each { String invalid ->
      assertThrows(IllegalArgumentException) { Dataset.fromUrl(invalid) }
    }
    assertThrows(IllegalArgumentException) { Dataset.fromUrl(url, ',', '', (Charset) null) }
    assertEquals(0, probes)
    assertEquals(0, requests.get())
  }

  @Test
  void nonoverlappingMultiCharacterTokensStillWork() {
    assertEquals(['a||b', ' padded '], Dataset.fromUrl(serve('a||b\n@@a||b@@||@@ padded @@').toString(), '||', '@@').row(0))
  }

  @Test
  void headerOnlyAndNullTokenSourcesKeepTheirContract() {
    assertEquals(['a', 'b'], Dataset.fromUrl(serve('a,b\r\n').toString()).columnNames())
    assertEquals(0, Dataset.fromUrl(serve('a,b\r\n').toString()).rowCount())
    Matrix matrix = Dataset.fromUrl(serve('name,value,note\n"b", NA ,""\n').toString(), ',', '"')
    assertNull(matrix[0, 'value'])
    assertEquals('', matrix[0, 'note'])
  }

  @Test
  void emptyAndMalformedContentHaveTheSameClassificationForFilesAndHttp() {
    ['', '  \r\n', 'a,b\n1,2\n3'].each { String body ->
      URI remote = serve(body)
      Path local = tempDir.resolve("empty${nextPath++}.csv")
      Files.writeString(local, body)
      [remote.toString(), local.toUri().toString()].each { String url ->
        IOException failure = assertThrows(IOException) { Dataset.fromUrl(url) }
        if (body.startsWith('a')) {
          assertInstanceOf(IllegalArgumentException, failure.cause)
        } else {
          assertTrue(failure.message.startsWith('Empty response body from '))
        }
      }
    }
  }

  @Test
  void bomIsAnExplicitKnownLimitationIncludingBomOnlyBodies() {
    assertEquals(['\uFEFFname'], Dataset.fromUrl(serve('\uFEFFname\nvalue').toString()).columnNames())
    Matrix bomOnly = Dataset.fromUrl(serve('\uFEFF').toString())
    assertEquals(['\uFEFF'], bomOnly.columnNames())
    assertEquals(0, bomOnly.rowCount())
  }

  @Test
  void searchIsNullSafeSchemaPreservingAndIndependent() {
    URI csv = serve('name\na')
    index([
        ['demo', 'sample', null, csv.toString(), csv.toString()],
        ['demo', null, 'Sample title', csv.toString(), csv.toString()],
        ['demo', 'NULL', 'NA', csv.toString(), csv.toString()]
    ])
    Matrix overview = Rdatasets.overview()
    Matrix matches = Rdatasets.search('SAMPLE')
    assertEquals(2, matches.rowCount())
    Matrix empty = Rdatasets.search('nothing-matches')
    assertEquals(overview.columnNames(), empty.columnNames())
    assertEquals(overview.types(), empty.types())
    assertTrue(empty.column('CSV').isEmpty())
    assertEquals(0, Rdatasets.search('null').rowCount())
    matches[0, 'Title'] = 'changed'
    matches.columnName(matches.columnIndex('Item'), 'renamed')
    matches.drop('Doc')
    assertEquals(overview.columnNames(), Rdatasets.overview().columnNames())
    assertNull(Rdatasets.overview()[0, 'Title'])
    assertEquals(2, Rdatasets.search('sample').rowCount())
  }

  @Test
  void crlfIndexDocUrlAndHtmlConversionUseThePublicPath() {
    URI html = serve('<h1>Title</h1>\n<p>Z&uuml;rich</p>\n<p>Next</p>')
    URI data = serve('a\n1')
    index(data, html)
    assertTrue(Rdatasets.fetchInfo('demo', 'sample').contains('<h1>'))
    assertEquals('Title\nZürich\nNext', Rdatasets.fetchInfo('demo', 'sample', true))
  }

  @Test
  void invalidUpstreamUrlsNameTheDatasetAndField() {
    URI good = serve('a\n1')
    [null, '', '  ', 'NA', 'NULL', 'http://bad host/path', 'not-an-absolute-uri'].each { String invalid ->
      ['CSV', 'Doc'].each { String field ->
        index([['demo', 'sample', 'Title', field == 'CSV' ? invalid : good.toString(), field == 'Doc' ? invalid : good.toString()]])
        Rdatasets.overview()
        int before = requests.get()
        IOException failure = assertThrows(IOException) {
          if (field == 'CSV') {
            Rdatasets.fetchData('demo', 'sample')
          } else {
            Rdatasets.fetchInfo('demo', 'sample')
          }
        }
        assertTrue(failure.message.contains("demo/sample field=${field}"))
        assertEquals(before, requests.get())
        if (invalid == null || invalid.isBlank() || invalid in ['NA', 'NULL']) {
          assertNull(failure.cause)
        } else {
          assertInstanceOf(IllegalArgumentException, failure.cause)
        }
      }
    }
  }

  @Test
  void upstreamResourcesAreHttpOnlyButCallerFileUrlsRemainSupported() {
    Path file = tempDir.resolve('private-data.csv')
    Files.writeString(file, 'secret\nlocal-file-content')
    String fileUrl = file.toUri()
    String jarUrl = "jar:${fileUrl}!/private-data.csv"
    [fileUrl, jarUrl, 'ftp://127.0.0.1:1/private-data.csv'].each { String forbidden ->
      ['CSV', 'Doc'].each { String field ->
        URI good = serve('a\n1')
        index([['demo', 'sample', 'Title', field == 'CSV' ? forbidden : good.toString(), field == 'Doc' ? forbidden : good.toString()]])
        Rdatasets.overview()
        int before = requests.get()
        IOException failure = assertThrows(IOException) {
          if (field == 'CSV') {
            Rdatasets.fetchData('demo', 'sample')
          } else {
            Rdatasets.fetchInfo('demo', 'sample')
          }
        }
        assertEquals("Invalid upstream URL (Rdatasets demo/sample field=${field})", failure.message)
        assertTrue(failure.cause.message.contains('HTTP or HTTPS'))
        assertEquals(before, requests.get())
      }
    }
    assertEquals('local-file-content', Dataset.fromUrl(fileUrl)[0, 'secret'])
    assertEquals(URI.create('HTTPS://example.test/data.csv'), DatasetSources.httpUri('HTTPS://example.test/data.csv'))
  }

  @Test
  void overviewSourceIsAlsoRestrictedToHttpAndHttps() {
    Path file = tempDir.resolve('private-index.csv')
    Files.writeString(file, 'Package,Item,Title,CSV,Doc\ndemo,sample,Title,unused,unused')
    [file.toUri(), URI.create("jar:${file.toUri()}!/index.csv"), URI.create('ftp://127.0.0.1:1/index.csv')].each { URI forbidden ->
      Rdatasets.overviewSource = forbidden
      Rdatasets.refresh()
      UncheckedIOException failure = assertThrows(UncheckedIOException) { Rdatasets.overview() }
      assertEquals('Invalid upstream URL (Rdatasets index)', failure.cause.message)
      assertTrue(failure.cause.cause.message.contains('HTTP or HTTPS'))
      assertEquals(0, requests.get())
    }
  }

  @Test
  void invalidHttpHostsKeepSpecificSafeValidationMessages() {
    int probes = 0
    CoreCsvCapability.probe = { -> probes++; throw new AssertionError('probe should not run') }
    assertEquals('HTTP url must have a host', assertThrows(IllegalArgumentException) {
      Dataset.fromUrl('http:///nohost.csv')
    }.message)
    String message = assertThrows(IllegalArgumentException) {
      Dataset.fromUrl('http://csv_server:8080/private.csv')
    }.message
    assertTrue(message.contains('valid host'))
    assertTrue(message.contains('underscore'))
    assertFalse(message.contains('private.csv'))
    ['host:abc', '-bad-', 'a..b', 'user@', 'a_b@-bad-', 'a_b@host:abc', '1.2.3.4.5', 'ex%41mple.com'].each { String authority ->
      assertEquals('HTTP url must have a valid host and port', assertThrows(IllegalArgumentException) {
        Dataset.fromUrl("http://${authority}/private.csv")
      }.message)
    }
    assertEquals('host.com', DatasetSources.uri('http://user_name@host.com/private.csv').host)
    assertTrue(assertThrows(IllegalArgumentException) {
      DatasetSources.uri('http://user_name@csv_server:8080/private.csv')
    }.message.contains('underscore'))
    assertEquals(0, probes)
    assertEquals(0, requests.get())
  }

  @Test
  void missingLocalFileCausesDoNotExposeNativePaths() {
    Path missing = tempDir.resolve('path-secret.csv')
    IOException failure = assertThrows(FileNotFoundException) { Dataset.fromUrl(missing.toUri().toString()) }
    StringWriter output = new StringWriter()
    failure.printStackTrace(new PrintWriter(output))
    assertFalse(output.toString().contains('path-secret.csv'))
    assertTrue(output.toString().contains(FileNotFoundException.name))
  }

  @Test
  void indexAndSelectedParseFailuresHaveDistinctPublicWrappers() {
    URI malformed = serve('a,b\n1,2\n3')
    Rdatasets.overviewSource = malformed
    assertInstanceOf(IOException, assertThrows(UncheckedIOException) { Rdatasets.overview() }.cause)
    index(malformed)
    IOException failure = assertThrows(IOException) { Rdatasets.fetchData('demo', 'sample') }
    assertTrue(failure.message.contains('demo/sample field=CSV'))
    assertInstanceOf(IllegalArgumentException, failure.cause)
    assertThrows(IllegalArgumentException) { Rdatasets.fetchData('demo', 'missing') }
  }

  @Test
  void probeRunsOutsideTheIndexParseCatchAndCachesOnlySuccess() {
    IOException sentinel = new IOException('sentinel')
    CoreCsvCapability.probe = { -> throw sentinel }
    assertSame(sentinel, assertThrows(IOException) { Rdatasets.overview() })
    IllegalArgumentException invalid = new IllegalArgumentException('probe failed')
    CoreCsvCapability.probe = { -> throw invalid }
    assertSame(invalid, assertThrows(IllegalArgumentException) { Rdatasets.overview() })
    LinkageError linkage = new NoSuchMethodError('sentinel')
    CoreCsvCapability.probe = { -> throw linkage }
    assertSame(linkage, assertThrows(LinkageError) { Rdatasets.overview() })
    CoreCsvCapability.probe = { -> Matrix.builder().csvString('header\nvalue').build() }
    assertThrows(IllegalStateException) { Rdatasets.overview() }
    assertFalse(CoreCsvCapability.verified)
    int probes = 0
    CoreCsvCapability.probe = { -> probes++; originalProbe.call() }
    CoreCsvCapability.requireSupport()
    CoreCsvCapability.requireSupport()
    assertEquals(1, probes)
    assertEquals(0, requests.get())
  }

  @Test
  void transportFailuresKeepContextAndRedactSourcePaths() {
    String secretPath = '/path-api-key'
    server.createContext(secretPath) { HttpExchange exchange ->
      exchange.sendResponseHeaders(404, -1)
      exchange.close()
    }
    URI missing = URI.create(base + secretPath + '?query-secret#fragment-secret')
    assertEquals("HTTP 404 when fetching ${base}", assertThrows(IOException) { DatasetSources.text(missing) }.message)
    URI blank = serve('')
    assertEquals("Empty response body from ${base}", assertThrows(IOException) { DatasetSources.text(blank) }.message)
    [missing, blank].each { URI source ->
      ['CSV', 'Doc'].each { String field ->
        index(source)
        IOException failure = assertThrows(IOException) {
          if (field == 'CSV') {
            Rdatasets.fetchData('demo', 'sample')
          } else {
            Rdatasets.fetchInfo('demo', 'sample')
          }
        }
        assertTrue(failure.message.contains("demo/sample field=${field}"))
        assertFalse(failure.message.contains(secretPath))
      }
    }
  }

  @Test
  void publicFailureLogsOmitUrlSecretsButRetainDatasetContext() {
    def backend = java.util.logging.Logger.getLogger(Rdatasets.name)
    Level oldBackendLevel = backend.level
    boolean oldParents = backend.useParentHandlers
    LogLevel oldMatrixLevel = Logger.level
    ByteArrayOutputStream output = new ByteArrayOutputStream()
    StreamHandler handler = new StreamHandler(output, new SimpleFormatter())
    handler.encoding = StandardCharsets.UTF_8.name()
    handler.level = Level.ALL
    backend.level = Level.ALL
    backend.useParentHandlers = false
    backend.addHandler(handler)
    Logger.level = LogLevel.DEBUG
    try {
      URI secret = URI.create(base.replace('http://', 'http://username:password@') + '/path-api-key?query-secret#fragment-secret')
      index(secret)
      IOException failure = assertThrows(IOException) { Rdatasets.fetchData('demo', 'sample') }
      handler.flush()
      String logs = output.toString(StandardCharsets.UTF_8)
      assertTrue(logs.contains('Fetching data for demo/sample'))
      StringWriter diagnostic = new StringWriter()
      failure.printStackTrace(new PrintWriter(diagnostic))
      ['username', 'password', 'path-api-key', 'query-secret', 'fragment-secret'].each { String token ->
        assertFalse(logs.contains(token))
        assertFalse(diagnostic.toString().contains(token))
      }
      assertTrue(failure.message.contains('demo/sample field=CSV'))
    } finally {
      Logger.level = oldMatrixLevel
      backend.removeHandler(handler)
      handler.close()
      backend.level = oldBackendLevel
      backend.useParentHandlers = oldParents
    }
  }

  @Test
  void headerAndBodyTimeoutsAndInterruptionsAreBounded() {
    ['/slow', '/stall'].each { String path ->
      server.createContext(path) { HttpExchange exchange ->
        requests.incrementAndGet()
        try {
          if (path == '/stall') {
            exchange.sendResponseHeaders(200, 1)
          }
          Thread.sleep(2000)
          if (path != '/stall') {
            exchange.sendResponseHeaders(200, -1)
          }
        } catch (InterruptedException ignored) {
          Thread.currentThread().interrupt()
        } finally {
          exchange.close()
        }
      }
      URI source = URI.create(base + path)
      assertThrows(HttpTimeoutException) { DatasetSources.text(source, null, '', Duration.ofMillis(100)) }
      index(source)
      Rdatasets.overview()
      Rdatasets.requestTimeout = Duration.ofMillis(100)
      ['CSV', 'Doc'].each { String field ->
        HttpTimeoutException failure = assertThrows(HttpTimeoutException) {
          if (field == 'CSV') {
            Rdatasets.fetchData('demo', 'sample')
          } else {
            Rdatasets.fetchInfo('demo', 'sample')
          }
        }
        assertTrue(failure.message.contains("demo/sample field=${field}"))
      }
      Rdatasets.requestTimeout = originalTimeout
    }
    Thread.currentThread().interrupt()
    try {
      assertThrows(IOException) { DatasetSources.text(URI.create(base + '/slow')) }
      assertTrue(Thread.currentThread().isInterrupted())
    } finally {
      Thread.interrupted()
    }
  }
}
