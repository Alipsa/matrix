package se.alipsa.matrix.gsheets

import static org.junit.jupiter.api.Assertions.*
import static org.mockito.ArgumentMatchers.*
import static org.mockito.Mockito.*

import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.sheets.v4.model.*
import com.google.auth.http.HttpCredentialsAdapter
import com.google.auth.oauth2.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix

import java.lang.reflect.Modifier
import java.nio.file.Path
import java.time.*
import java.util.concurrent.atomic.*
import java.util.function.Supplier

/** Offline coverage of ADC, numeric validation, formatting budgets and scoped services. */
class GsheetsInternalsTest {
  @TempDir
  Path temporary

  @Test
  void pathResolutionIsLazyAndPersistenceReturnsItsOnlyResolvedTarget() {
    File first = temporary.resolve('日本 é/adc.json').toFile()
    int resolutions = 0
    Supplier<String> resolver = { ++resolutions == 1 ? first.path : temporary.resolve('wrong.json').toString() } as Supplier<String>
    File written = GsAuthUtils.persistDefaultAdc('{"client_id":"synthetic"}', resolver)
    assertEquals(1, resolutions)
    assertEquals(first, written)
    assertEquals('{"client_id":"synthetic"}', written.getText('UTF-8'))
    assertEquals(1, resolutions)
    assertFalse(Modifier.isPublic(GsAuthUtils.getDeclaredMethod('persistDefaultAdc', String).modifiers))
    Supplier<String> unavailable = { throw new IllegalStateException('missing APPDATA') } as Supplier<String>
    def failure = assertThrows(SheetOperationException) { GsAuthUtils.persistDefaultAdc('{}', unavailable) }
    assertEquals('persist default ADC', failure.operation)
    assertTrue(failure.message.contains('missing APPDATA'))
    assertEquals(new File(GoogleAuthUtils.getWellKnownCredentialsPath()), GsAuthenticator.defaultAdcFile('test'))
    GoogleCredentials credentials = mock(GoogleCredentials)
    assertSame(credentials, GsAuthUtils.scopeIfRequired(credentials, [GsAuthenticator.SCOPE_SHEETS]))
  }

  @Test
  void hostPathMatchesUpstreamAndQuotaUsesSelectedCredentials() {
    assertEquals(new File(GoogleAuthUtils.getWellKnownCredentialsPath()), GsAuthenticator.defaultAdcFile('test'))
    def credentials = GoogleCredentials.newBuilder().setQuotaProjectId('selected-source').build()
    assertEquals('selected-source', GsAuthenticator.applyQuotaProject(credentials, [:]).quotaProjectId)
    assertEquals('project', GsAuthenticator.applyQuotaProject(credentials, [GOOGLE_CLOUD_PROJECT: 'project']).quotaProjectId)
    assertEquals('quota', GsAuthenticator.applyQuotaProject(credentials,
        [GOOGLE_CLOUD_PROJECT: 'project', GOOGLE_CLOUD_QUOTA_PROJECT: 'quota']).quotaProjectId)
  }

  @Test
  void explicitServicesScopeOnlyWhenRequiredAndDoNotRequestMetadata() {
    GoogleCredentials source = mock(GoogleCredentials)
    GoogleCredentials scoped = mock(GoogleCredentials)
    when(source.createScopedRequired()).thenReturn(true)
    when(source.createScoped(anyCollection())).thenReturn(scoped)
    [GsheetsReader, GsheetsWriter].each { owner ->
      def factory = owner.getDeclaredMethod('buildSheetsService', GoogleCredentials)
      factory.accessible = true
      def service = factory.invoke(null, source)
      def initializerField = com.google.api.client.googleapis.services.AbstractGoogleClient.getDeclaredField('httpRequestInitializer')
      initializerField.accessible = true
      assertSame(scoped, ((HttpCredentialsAdapter) initializerField.get(service)).credentials)
    }
    verify(source).createScoped([GsAuthenticator.SCOPE_SHEETS_READONLY])
    verify(source).createScoped([GsAuthenticator.SCOPE_SHEETS])
    verify(scoped, never()).getRequestMetadata(any(URI))
    assertSame(scoped, GsAuthUtils.scopeIfRequired(scoped, [GsAuthenticator.SCOPE_SHEETS]))
  }

  @Test
  void sheetNameDiscoveryScopesProvidedCredentialsWithoutTokenRequests() {
    def source = mock(GoogleCredentials)
    def scoped = mock(GoogleCredentials)
    when(source.createScopedRequired()).thenReturn(true)
    when(source.createScoped(anyCollection())).thenReturn(scoped)
    def sheets = mock(com.google.api.services.sheets.v4.Sheets)
    def spreadsheets = mock(com.google.api.services.sheets.v4.Sheets.Spreadsheets)
    def get = mock(com.google.api.services.sheets.v4.Sheets.Spreadsheets.Get)
    when(sheets.spreadsheets()).thenReturn(spreadsheets)
    when(spreadsheets.get('id')).thenReturn(get)
    when(get.execute()).thenReturn(new Spreadsheet().setSheets([
        new Sheet().setProperties(new SheetProperties().setTitle('Names'))]))
    def construction = mockConstruction(com.google.api.services.sheets.v4.Sheets.Builder, { builder, context ->
      assertSame(scoped, ((HttpCredentialsAdapter) context.arguments()[2]).credentials)
      when(builder.setApplicationName(anyString())).thenReturn(builder)
      when(builder.build()).thenReturn(sheets)
    } as org.mockito.MockedConstruction.MockInitializer)
    try {
      assertEquals(['Names'], GsUtil.getSheetNames('id', source))
      verify(source).createScoped([GsAuthenticator.SCOPE_SHEETS_READONLY])
      verify(scoped, never()).getRequestMetadata(any(URI))
    } finally {
      construction.close()
    }
  }

  @Test
  void realServiceAccountKeepsDelegationAndQuotaWhileGainingScopes() {
    def generator = java.security.KeyPairGenerator.getInstance('RSA')
    generator.initialize(2048)
    def source = ServiceAccountCredentials.newBuilder().setClientId('synthetic')
        .setClientEmail('synthetic@example.iam.gserviceaccount.com')
        .setPrivateKey(generator.generateKeyPair().private).setPrivateKeyId('synthetic')
        .setServiceAccountUser('delegate@example.com').setQuotaProjectId('quota').build()
    assertTrue(source.createScopedRequired())
    def scoped = GsAuthUtils.scopeIfRequired(source, [GsAuthenticator.SCOPE_SHEETS_READONLY])
    assertEquals([GsAuthenticator.SCOPE_SHEETS_READONLY] as Set, scoped.scopes as Set)
    assertEquals('delegate@example.com', scoped.serviceAccountUser)
    assertEquals('quota', scoped.quotaProjectId)
    assertTrue(source.scopes.isEmpty())
    assertSame(scoped, GsAuthUtils.scopeIfRequired(scoped, [GsAuthenticator.SCOPE_SHEETS]))
  }

  @Test
  void allNumericRepresentationsAreValidatedAndSnapshotted() {
    [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
     Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY].each { bad ->
      assertThrows(IllegalArgumentException) { GsUtil.toCell(bad, true, false) }
      DoubleAdder adder = new DoubleAdder()
      adder.add(bad.doubleValue())
      assertThrows(IllegalArgumentException) { GsUtil.toCell(adder, true, false) }
      def accumulator = new DoubleAccumulator({ a, b -> a + b }, 0d)
      accumulator.accumulate(bad.doubleValue())
      assertThrows(IllegalArgumentException) { GsUtil.toCell(accumulator, true, false) }
      assertThrows(IllegalArgumentException) { GsUtil.toCell(new MutableNumber(bad.doubleValue()), true, false) }
    }
    [7 as Byte, 7 as Short, 7, 7L, 7G, 7.0, 7f, 7d].each { number ->
      def actual = GsUtil.toCell(number, true, false)
      assertEquals(number.class, actual.class)
      assertEquals(number, actual)
    }
    AtomicInteger integer = new AtomicInteger(7)
    def snapshot = GsUtil.toCell(integer, true, false)
    integer.set(8)
    assertEquals(Integer, snapshot.class)
    assertEquals(7, snapshot)
    MutableNumber changing = new MutableNumber(1.25d)
    def cell = GsUtil.toCell(changing, true, false)
    changing.value = Double.NaN
    assertEquals(Double, cell.class)
    assertEquals(1.25d, cell)
    assertEquals('7', GsonFactory.defaultInstance.toString(GsUtil.toCell(7, true, false)))
    assertEquals('NaN', GsUtil.toCell('NaN', true, false))
    [-0.0d, -0.0f, Double.MAX_VALUE, Float.MAX_VALUE].each { finite ->
      assertNotNull(GsonFactory.defaultInstance.toString(GsUtil.toCell(finite, true, false)))
    }
  }

  @Test
  void longBackedAccumulatorsAreGuardedAndReturnedFromOneSnapshot() {
    def changing = new AtomicLong(7) {
      int calls
      @Override
      long longValue() { ++calls == 1 ? 7L : Long.MAX_VALUE }
    }
    assertEquals(7L, GsUtil.toCell(changing, true, false))
    assertEquals(1, changing.calls)
  }

  @Test
  void displayPolicyPreservesSqlValuesAndNeverForcesTinyNumbersToZero() {
    int cap = GsNumberFormats.DISPLAY_DECIMALS
    [18, 38, cap - 1, cap, cap + 1, GsNumberFormats.MAX_INPUT_SCALE - 1, GsNumberFormats.MAX_INPUT_SCALE].each { scale ->
      BigDecimal value = BigDecimal.ONE.setScale(scale)
      assertSame(value, GsUtil.toCell(value, true, false))
      assertEquals(Math.min(scale, cap), GsNumberFormats.displayScale(value))
    }
    [new BigDecimal('1E-20'), BigDecimal.ONE.scaleByPowerOfTen(-cap - 1), -BigDecimal.ONE.scaleByPowerOfTen(-cap - 1), new BigDecimal('-1E-38')].each { value ->
      assertSame(value, GsUtil.toCell(value, true, false))
      assertEquals(GsNumberFormats.SCIENTIFIC_SCALE, GsNumberFormats.displayScale(value))
    }
    [BigDecimal.ONE, BigDecimal.ZERO].each { value ->
      assertThrows(IllegalArgumentException) { GsUtil.toCell(value.setScale(GsNumberFormats.MAX_INPUT_SCALE + 1), true, false) }
      assertThrows(IllegalArgumentException) { GsUtil.toCell(value.setScale(100_000), true, false) }
    }
    assertEquals(0, GsNumberFormats.displayScale(new BigDecimal('1E2')))
  }

  @Test
  void displayPolicyPreservesSmallSignificantDigitsAndKeepsOrdinaryDecimalsFixed() {
    [0.3333333333333333, 0.7071067811865476, 1.2345678901234567,
     BigDecimal.valueOf(1d / 3d)].each { value ->
      [value, -value].each { signed ->
        assertSame(signed, GsUtil.toCell(signed, true, false))
        assertEquals(15, GsNumberFormats.displayScale(signed))
      }
    }
    [1E-15, -1E-15, 2.5E-14, -2.5E-14].each { value ->
      assertEquals(15, GsNumberFormats.displayScale(value))
    }
    [1E-16, 9E-16, 1E-20, 1E-38, 1.1E-15, 1.23456789E-12,
     1.23456789E-15, 9.87654321E-16, 0.0333333333333333].each { value ->
      [value, -value].each { signed ->
        assertSame(signed, GsUtil.toCell(signed, true, false))
        assertEquals(GsNumberFormats.SCIENTIFIC_SCALE, GsNumberFormats.displayScale(signed))
      }
    }
    assertEquals(14, GsNumberFormats.displayScale(3.4567E-10))
    assertEquals(14, GsNumberFormats.displayScale(-3.4567E-10))
    assertEquals(15, GsNumberFormats.displayScale((2.5E-14).setScale(38)))
    assertEquals(1, GsNumberFormats.displayScale(0.1))
    assertEquals(15, GsNumberFormats.displayScale(BigDecimal.ZERO.setScale(38)))
  }

  @Test
  void batchingHonorsExactJsonByteBudgetAndCount() {
    List<Request> requests = (0..<501).collect {
      new Request().setRepeatCell(new RepeatCellRequest().setFields('userEnteredFormat.numberFormat'))
    }
    assertEquals([500, 1], GsheetsWriter.formatBatches(requests)*.size())
    int bytes = GsonFactory.defaultInstance.toString(new BatchUpdateSpreadsheetRequest().setRequests(requests.take(2))).getBytes('UTF-8').length
    def batches = GsheetsWriter.formatBatches(requests.take(5), 500, bytes)
    assertEquals([2, 2, 1], batches*.size())
    batches.each { batch ->
      assertTrue(GsonFactory.defaultInstance.toString(new BatchUpdateSpreadsheetRequest().setRequests(batch)).getBytes('UTF-8').length <= bytes)
    }
    assertThrows(IllegalArgumentException) { GsheetsWriter.formatBatches(requests.take(1), 500, 1) }
  }

  @Test
  void oversizedFormattingBatchReportsApplyRatherThanResolveFailure() {
    def service = mock(com.google.api.services.sheets.v4.Sheets)
    def method = GsheetsWriter.getDeclaredMethod('applyNumberFormats', com.google.api.services.sheets.v4.Sheets, String, List)
    method.accessible = true
    def requests = [new Request().setRepeatCell(new RepeatCellRequest().setFields('x' * (1 << 20)))]
    def invocation = assertThrows(java.lang.reflect.InvocationTargetException) {
      method.invoke(null, service, 'id', requests)
    }
    assertTrue(invocation.cause instanceof SheetOperationException)
    assertEquals('apply number formats (values already written)', invocation.cause.operation)
    assertTrue(invocation.cause.cause.message.contains('batch byte budget'))
    verifyNoInteractions(service)
  }

  @Test
  void creationOnlyFormatsScaledDecimalsAndNegativeDatesConvertThroughWriter() {
    def method = GsheetsWriter.getDeclaredMethod('buildNumberFormatRequests', Matrix, Integer.TYPE, Integer.TYPE, Integer.TYPE, Boolean.TYPE, Boolean.TYPE)
    method.accessible = true
    assertTrue(method.invoke(null, Matrix.builder().data(n: [7, 1.5d]).build(), 1, 1, 0, false, false).isEmpty())
    def tiny = method.invoke(null, Matrix.builder().data(n: [new BigDecimal('1E-20')]).build(), 1, 1, 0, false, false)
    assertEquals('SCIENTIFIC', tiny[0].repeatCell.cell.userEnteredFormat.numberFormat.type)
    assertEquals(GsNumberFormats.SCIENTIFIC_PATTERN, tiny[0].repeatCell.cell.userEnteredFormat.numberFormat.pattern)
    def valuesBuilder = GsheetsWriter.getDeclaredMethod('buildValues', Matrix, Boolean.TYPE, Boolean.TYPE)
    valuesBuilder.accessible = true
    List<BigDecimal> decimals = [14, 15, 16, 18, 38].collect { 123.45.setScale(it) }
    decimals.addAll([0.3333333333333333, 0.7071067811865476, 1.2345678901234567,
                     BigDecimal.valueOf(1d / 3d), -0.3333333333333333, -1.2345678901234567])
    decimals.each { BigDecimal sql ->
      int scale = sql.scale()
      Matrix matrix = Matrix.builder().data(n: [sql]).types(BigDecimal).build()
      def values = valuesBuilder.invoke(null, matrix, true, false)
      assertSame(sql, values[1][0])
      assertEquals(BigDecimal, values[1][0].class)
      assertEquals(scale, values[1][0].scale())
      [false, true].each { updating ->
        def requests = method.invoke(null, matrix, 1, 1, 0, updating, false)
        String pattern = '0.' + '0' * Math.min(scale, GsNumberFormats.DISPLAY_DECIMALS)
        assertEquals('NUMBER', requests[0].repeatCell.cell.userEnteredFormat.numberFormat.type)
        assertEquals(pattern, requests[0].repeatCell.cell.userEnteredFormat.numberFormat.pattern)
      }
    }
    def expected = LocalDateTime.of(1899, 12, 29, 12, 0)
    assertEquals(-0.5, GsUtil.toCell(expected, true, true))
  }

  static class MutableNumber extends Number {
    double value
    MutableNumber(double value) { this.value = value }
    @Override int intValue() { (int) value }
    @Override long longValue() { (long) value }
    @Override float floatValue() { (float) value }
    @Override double doubleValue() { value }
  }
}
