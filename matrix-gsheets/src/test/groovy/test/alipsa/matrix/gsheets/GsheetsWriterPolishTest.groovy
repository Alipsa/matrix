package test.alipsa.matrix.gsheets

import static org.junit.jupiter.api.Assertions.*
import static org.mockito.ArgumentMatchers.*
import static org.mockito.Mockito.*

import com.google.api.services.sheets.v4.Sheets
import com.google.api.services.sheets.v4.model.*
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsheetsWriter
import se.alipsa.matrix.gsheets.SheetOperationException

/** Regressions for actual-target formatting and partial-success updates. */
class GsheetsWriterPolishTest {
  @Test
  void usesReturnedVisibleTargetAndMatrixExtent() {
    [[], [sheet('Hidden', 1, true)], [sheet('Hidden', 1, true), sheet('Hidden2', 3, true)]].each { hidden ->
      def f = new Fixture("'Visible'!B2:C2", hidden + [sheet('Visible', 7, false)])
      Matrix m = Matrix.builder().columnNames(['a', 'b']).rows([[1.50, null], [null, 2]]).build()
      GsheetsWriter.updateWithService('id', 'B2:C10', m, f.service, false, false, true)
      assertEquals([7, 7], f.requests()*.repeatCell*.range*.sheetId)
      def ranges = f.requests()*.repeatCell*.range
      assertEquals([2, 3], ranges*.startRowIndex)
      assertEquals([1, 2], ranges*.startColumnIndex)
      assertEquals([3, 4], ranges*.endRowIndex)
    }
  }

  @Test
  void acceptsOpenEndedAndRowOnlyRangesForAllNumericUpdates() {
    ['Sheet1!1:5', 'Sheet1!A:D', 'Sheet1!A1:D', 'sheet1!b2', 'Sheet1!2:3'].each { range ->
      [1, 1.50].each { amount ->
        def f = new Fixture("'Sheet1'!B2:B3")
        GsheetsWriter.updateWithService('id', range, Matrix.builder().data(amount: [amount]).build(), f.service, true, false, true)
        assertEquals(1, f.requests().size())
        assertEquals(2, f.requests()[0].repeatCell.range.startRowIndex)
        assertEquals(1, f.requests()[0].repeatCell.range.startColumnIndex)
      }
    }
  }

  @Test
  void handlesQuotedNamesAndNullHeadersWithoutMutatingMatrix() {
    ["It's!here", 'My Sheet', 'Sheet1'].each { name ->
      [true, false].each { nulls ->
        def quoted = "'${name.replace("'", "''")}'"
        def f = new Fixture("${quoted}!A1:B2", [sheet(name, 9, false)])
        [[null, 'b'], [null, null]].each { headers ->
          Matrix m = Matrix.builder().columnNames(headers).rows([[null, 1.50]]).build()
          headers.eachWithIndex { header, index -> m.column(index).name = header }
          GsheetsWriter.updateWithService('id', "${quoted}!A1", m, f.service, nulls)
          assertEquals(headers.collect { it ?: '' }, f.writes.last().values[0])
          assertEquals(headers, m.columnNames())
          assertEquals(1, f.requests().last().repeatCell.range.startColumnIndex)
          assertEquals(1, f.requests().last().repeatCell.range.startRowIndex)
        }
      }
    }
  }

  @Test
  void skippedNullDataRetainsItsWirePosition() {
    def f = new Fixture()
    Matrix m = Matrix.builder().columnNames(['a', 'b', 'c']).rows([[null, 7, null]]).build()
    GsheetsWriter.updateWithService('id', 'A1', m, f.service, false)
    String json = com.google.api.client.json.gson.GsonFactory.defaultInstance.toString(f.writes[0])
    assertTrue(json.contains('[null,7,null]'))
    assertEquals(7, f.writes[0].values[1][1])
  }

  @Test
  void resetsNumericFormatsAndPreservesNonnumericCells() {
    def values = [1.50, 7, new BigDecimal('7'), 1.5d, new BigDecimal('1E2'), null, 'text', java.time.LocalDate.now(), new BigDecimal('1E-20')]
    def f = new Fixture()
    GsheetsWriter.updateWithService('id', 'Sheet1!A1', Matrix.builder().data(amount: values).types(Object).build(), f.service, false, false, true)
    def requests = f.requests()
    assertEquals([1, 2, 9], requests*.repeatCell*.range*.startRowIndex)
    assertEquals([2, 6, 10], requests*.repeatCell*.range*.endRowIndex)
    assertEquals('0.00', requests[0].repeatCell.cell.userEnteredFormat.numberFormat.pattern)
    assertNull(requests[1].repeatCell.cell.userEnteredFormat.numberFormat)
    assertEquals('SCIENTIFIC', requests[2].repeatCell.cell.userEnteredFormat.numberFormat.type)
    assertTrue(requests.every { it.repeatCell.fields == 'userEnteredFormat.numberFormat' })
  }

  @Test
  void ordinaryNumericUpdatesPreserveTemplateFormatsWithoutExtraCalls() {
    Matrix matrix = Matrix.builder().data(dateSerial: [46384d], currency: [12.5d],
        percent: [0.5d], count: [7L], whole: [new BigDecimal('7')]).types([Object] * 5).build()
    def f = new Fixture()
    GsheetsWriter.updateWithService('id', 'A1', matrix, f.service)
    verify(f.update).execute()
    verify(f.spreadsheets, never()).get(anyString())
    verify(f.spreadsheets, never()).batchUpdate(anyString(), any(BatchUpdateSpreadsheetRequest))
    assertTrue(f.batches.isEmpty())
  }

  @Test
  void sparseClearedCellsCoalesceWhileSkippedCellsAndTextBreakRuns() {
    def sparse = (0..<100_000).collect { it % 2 == 0 ? 1 : null }
    def f = new Fixture()
    GsheetsWriter.updateWithService('id', 'A1', Matrix.builder().data(n: sparse).build(), f.service, true, false, true)
    assertEquals(1, f.requests().size())
    assertEquals(1, f.requests()[0].repeatCell.range.startRowIndex)
    assertEquals(100_001, f.requests()[0].repeatCell.range.endRowIndex)

    [true, false].each { clearNulls ->
      def fixture = new Fixture()
      Matrix matrix = Matrix.builder().data(n: [1.50, null, 2.50, 'text', 3.50, null]).types(Object).build()
      GsheetsWriter.updateWithService('id', 'A1', matrix, fixture.service, clearNulls)
      assertEquals(clearNulls ? [1, 5] : [1, 3, 5], fixture.requests()*.repeatCell*.range*.startRowIndex)
      assertEquals(clearNulls ? [4, 7] : [2, 4, 6], fixture.requests()*.repeatCell*.range*.endRowIndex)
    }
  }

  @Test
  void fractionalSqlDecimalsRetainOutgoingValueTypeAndScale() {
    [123.450000000000000000, 0.5000000000000000,
     123.45.setScale(38)].each { value ->
      def f = new Fixture()
      Matrix matrix = Matrix.builder().data(amount: [value]).types(BigDecimal).build()
      GsheetsWriter.updateWithService('id', 'A1', matrix, f.service)
      assertSame(value, f.writes[0].values[1][0])
      assertEquals(value.scale(), f.writes[0].values[1][0].scale())
      assertEquals('0.' + '0' * 15, f.requests()[0].repeatCell.cell.userEnteredFormat.numberFormat.pattern)
    }
  }

  @Test
  void textOnlyUpdatesDoNotResolveFormats() {
    def f = new Fixture()
    GsheetsWriter.updateWithService('id', 'Sheet1!1:5', Matrix.builder().data(text: ['a']).build(), f.service)
    verify(f.spreadsheets, never()).get(anyString())
    assertTrue(f.batches.isEmpty())
  }

  @Test
  void missingOrInvalidResponseAndMetadataReportSuccessfulValuesWrite() {
    [null, '', 'A1:B2', 'Sheet1!A0'].each { returned ->
      def f = new Fixture(returned)
      def ex = assertThrows(SheetOperationException) {
        GsheetsWriter.updateWithService('id', 'A1', Matrix.builder().data(n: [1.50]).build(), f.service)
      }
      assertEquals('id', ex.spreadsheetId)
      assertTrue(ex.message.contains('values already written'))
      verify(f.update).execute()
    }
    def f = new Fixture("'Missing'!A1:A2")
    def ex = assertThrows(SheetOperationException) {
      GsheetsWriter.updateWithService('id', 'A1', Matrix.builder().data(n: [1.50]).build(), f.service)
    }
    assertTrue(ex.message.contains('values already written'))
    assertEquals('id', ex.spreadsheetId)
  }

  @Test
  void failuresAfterValuesStopFormattingAndPreserveCause() {
    def f = new Fixture()
    when(f.get.execute()).thenThrow(new IOException('metadata unavailable'))
    def ex = assertThrows(SheetOperationException) {
      GsheetsWriter.updateWithService('id', 'A1', Matrix.builder().data(n: [1.50]).build(), f.service)
    }
    assertTrue(ex.message.contains('values already written'))
    assertEquals('metadata unavailable', ex.cause.message)
    [0, 1].each { successful ->
      def fixture = new Fixture()
      int calls = 0
      when(fixture.batch.execute()).thenAnswer {
        if (calls++ == successful) { throw new IOException('format unavailable') }
        new BatchUpdateSpreadsheetResponse()
      }
      def data = (0..<1200).collect { it % 2 == 0 ? 1 : null }
      def failure = assertThrows(SheetOperationException) {
        GsheetsWriter.updateWithService('id', 'A1', Matrix.builder().data(n: data).build(), fixture.service, false, false, true)
      }
      assertTrue(failure.message.contains("${successful} formatting batches completed"))
      assertEquals(successful + 1, calls)
      assertEquals('format unavailable', failure.cause.message)
      verify(fixture.update).execute()
    }
  }

  @Test
  void invalidValuesAndRangesFailWithoutApiInteractions() {
    ['A1:', 'garbage', null].each { range ->
      Sheets service = mock(Sheets)
      assertThrows(IllegalArgumentException) {
        GsheetsWriter.updateWithService('id', range, Matrix.builder().data(n: [1.50]).build(), service)
      }
      verifyNoInteractions(service)
    }
    [Double.NaN, Double.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, BigDecimal.ONE.setScale(100_000),
     1E-400, -1E-400, 1.23456789012345E-310, -1.23456789012345E-310, 1.23456789012345678].each { value ->
      Sheets service = mock(Sheets)
      Matrix matrix = Matrix.builder().data(n: [value]).types(Object).build()
      assertThrows(IllegalArgumentException) { GsheetsWriter.updateWithService('id', 'A1', matrix, service) }
      assertThrows(IllegalArgumentException) { GsheetsWriter.write(matrix) }
      assertThrows(IllegalArgumentException) { GsheetsWriter.update('id', 'A1', matrix) }
      verifyNoInteractions(service)
    }
  }

  private static Sheet sheet(String title, int id, boolean hidden) {
    new Sheet().setProperties(new SheetProperties().setTitle(title).setSheetId(id).setHidden(hidden))
  }

  static class Fixture {
    final Sheets service = mock(Sheets)
    final Sheets.Spreadsheets spreadsheets = mock(Sheets.Spreadsheets)
    final Sheets.Spreadsheets.Values values = mock(Sheets.Spreadsheets.Values)
    final Sheets.Spreadsheets.Values.Update update = mock(Sheets.Spreadsheets.Values.Update)
    final Sheets.Spreadsheets.Get get = mock(Sheets.Spreadsheets.Get)
    final Sheets.Spreadsheets.BatchUpdate batch = mock(Sheets.Spreadsheets.BatchUpdate)
    final List<BatchUpdateSpreadsheetRequest> batches = []
    final List<ValueRange> writes = []

    Fixture(String returned = "'Sheet1'!A1:A2", List<Sheet> sheets = [sheet('Sheet1', 7, false)]) {
      when(service.spreadsheets()).thenReturn(spreadsheets)
      when(spreadsheets.values()).thenReturn(values)
      when(values.update(anyString(), anyString(), any(ValueRange))).thenAnswer { invocation ->
        writes << invocation.arguments[2]
        update
      }
      when(update.setValueInputOption('RAW')).thenReturn(update)
      when(update.execute()).thenReturn(new UpdateValuesResponse().setUpdatedRange(returned))
      when(spreadsheets.get('id')).thenReturn(get)
      when(get.setFields('sheets.properties(sheetId,title)')).thenReturn(get)
      when(get.execute()).thenReturn(new Spreadsheet().setSheets(sheets))
      when(spreadsheets.batchUpdate(eq('id'), any(BatchUpdateSpreadsheetRequest))).thenAnswer { invocation ->
        batches << invocation.arguments[1]
        batch
      }
      when(batch.execute()).thenReturn(new BatchUpdateSpreadsheetResponse())
    }

    List<Request> requests() { batches.collectMany { it.requests } }
  }
}
