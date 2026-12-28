package test.alipsa.matrix.gsheets

import static org.junit.jupiter.api.Assertions.*

import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.util.Data
import com.google.api.services.sheets.v4.Sheets
import com.google.api.services.sheets.v4.model.*
import com.google.auth.http.HttpCredentialsAdapter
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.*
import se.alipsa.matrix.gsheets.preflight.ExternalAuthRequirements

/** Live regressions; every created spreadsheet is deleted in finally. */
@Tag('external')
class GsheetsPolishExternalTest {
  static Sheets service

  @BeforeAll
  static void authenticate() {
    def credentials = GsAuthenticator.authenticate(ExternalAuthRequirements.scopes())
    service = new Sheets.Builder(GoogleNetHttpTransport.newTrustedTransport(), GsonFactory.defaultInstance,
        new HttpCredentialsAdapter(credentials)).setApplicationName('Matrix GSheets regression tests').build()
  }

  @Test
  void hiddenFirstTabsAndNullHeaderKeepFormatsOnVisibleTarget() {
    String id = createSpreadsheet([
        sheet('Hidden', 1, false), sheet('Hidden2', 2, false), sheet('Visible', 3, false)
    ])
    try {
      service.spreadsheets().batchUpdate(id, new BatchUpdateSpreadsheetRequest().setRequests([1, 2].collect { hiddenId ->
        new Request().setUpdateSheetProperties(new UpdateSheetPropertiesRequest()
            .setProperties(new SheetProperties().setSheetId(hiddenId).setHidden(true)).setFields('hidden'))
      })).execute()
      service.spreadsheets().values().update(id, 'Hidden!A1', new ValueRange().setValues([['untouched']]))
          .setValueInputOption('RAW').execute()
      Matrix matrix = Matrix.builder().columnNames([null, 'b']).rows([[null, 1.50], [null, 2]]).build()
      matrix.column(0).name = null
      def response = service.spreadsheets().values().update(id, 'A1',
          new ValueRange().setValues([['', 'b'], [Data.NULL_STRING, 1.50], [Data.NULL_STRING, 2]])).setValueInputOption('RAW').execute()
      assertTrue(response.updatedRange.contains('Visible'))
      assertTrue(response.updatedRange.contains('A1'))
      println "Hidden-tab/null-header updatedRange: ${response.updatedRange}"
      GsheetsWriter.updateWithService(id, 'A1', matrix, service, false)
      assertEquals('1.50', formatted(id, 'Visible!B2')[0][0])
      assertEquals('2', formatted(id, 'Visible!B3')[0][0])
      assertNull(service.spreadsheets().values().get(id, 'Visible!A2:A3').execute().values)
      assertEquals('untouched', formatted(id, 'Hidden!A1')[0][0])
      assertNull(grid(id, 'Hidden!A1')[0].values[0].userEnteredFormat?.numberFormat)
      def cells = grid(id, 'Visible!B2:B3')
      assertEquals('0.00', cells[0].values[0].effectiveFormat.numberFormat.pattern)
      assertEquals([null, 'b'], matrix.columnNames())
    } finally {
      GsUtil.deleteSheet(id)
    }
  }

  @Test
  void repeatedUpdatesResetScaleAndPreserveBackground() {
    String id = GsheetsWriter.write(Matrix.builder('Scale').data(amount: [1.50]).build())
    try {
      useTestLocale(id)
      int sheetId = service.spreadsheets().get(id).execute().sheets[0].properties.sheetId
      def range = new GridRange().setSheetId(sheetId).setStartRowIndex(1).setEndRowIndex(2)
          .setStartColumnIndex(0).setEndColumnIndex(1)
      service.spreadsheets().batchUpdate(id, new BatchUpdateSpreadsheetRequest().setRequests([
          new Request().setRepeatCell(new RepeatCellRequest().setRange(range)
              .setCell(new CellData().setUserEnteredFormat(new CellFormat().setBackgroundColor(new Color().setRed(1f))))
              .setFields('userEnteredFormat.backgroundColor'))
      ])).execute()
      [7, 1.50, 1.5].each { value ->
        GsheetsWriter.updateWithService(id, 'Scale!A:A', Matrix.builder().data(amount: [value]).build(), service, true, false, true)
        assertEquals(value.toString(), formatted(id, 'Scale!A2')[0][0])
        def cell = grid(id, 'Scale!A2')[0].values[0]
        if (value instanceof BigDecimal) {
          String pattern = value.scale() == 2 ? '0.00' : '0.0'
          assertEquals(pattern, cell.effectiveFormat.numberFormat.pattern)
        } else {
          assertNull(cell.userEnteredFormat?.numberFormat)
        }
      }
      assertEquals(1f, grid(id, 'Scale!A2')[0].values[0].effectiveFormat.backgroundColor.red)
    } finally {
      GsUtil.deleteSheet(id)
    }
  }

  @Test
  void readUpdateRoundTripPreservesDateCurrencyAndPercentFormats() {
    String id = GsheetsWriter.write(Matrix.builder('Template')
        .data(date: [46384d], currency: [12d], percent: [1d]).types([Double] * 3).build())
    try {
      useTestLocale(id)
      int sheetId = service.spreadsheets().get(id).execute().sheets[0].properties.sheetId
      def formats = [new NumberFormat().setType('DATE').setPattern('yyyy-mm-dd'),
                     new NumberFormat().setType('CURRENCY').setPattern('$0.00'),
                     new NumberFormat().setType('PERCENT').setPattern('0.00%')]
      service.spreadsheets().batchUpdate(id, new BatchUpdateSpreadsheetRequest().setRequests(
          formats.withIndex().collect { format, index ->
            new Request().setRepeatCell(new RepeatCellRequest()
                .setRange(new GridRange().setSheetId(sheetId).setStartRowIndex(1).setEndRowIndex(2)
                    .setStartColumnIndex(index).setEndColumnIndex(index + 1))
                .setCell(new CellData().setUserEnteredFormat(new CellFormat().setNumberFormat(format)))
                .setFields('userEnteredFormat.numberFormat'))
          })).execute()
      def before = formatted(id, 'Template!A2:C2')
      Matrix readBack = GsheetsReader.readAsObject(id, 'Template!A1:C2', true)
      GsheetsWriter.update(id, 'Template!A1', readBack)
      assertEquals(before, formatted(id, 'Template!A2:C2'))
      assertEquals(formats, grid(id, 'Template!A2:C2')[0].values*.userEnteredFormat*.numberFormat)
      Matrix fractional = Matrix.builder().data(date: [46384d], currency: [12.5d], percent: [0.5d])
          .types([Double] * 3).build()
      GsheetsWriter.update(id, 'Template!A1', fractional)
      assertEquals([['2026-12-28', '$12.50', '50.00%']], formatted(id, 'Template!A2:C2'))
      GsheetsWriter.update(id, 'Template!A1', fractional, null, true, false, true)
      assertTrue(grid(id, 'Template!A2:C2')[0].values.every { it.userEnteredFormat?.numberFormat == null })
    } finally {
      GsUtil.deleteSheet(id)
    }
  }

  @Test
  void fractionalSqlScalesAreAcceptedOnCreationAndUpdate() {
    def values = [123.450000000000000000, 0.5000000000000000,
                  123.45.setScale(38)]
    Matrix matrix = Matrix.builder('SqlDecimals').data(amount: values).types(BigDecimal).build()
    String id = GsheetsWriter.write(matrix)
    try {
      useTestLocale(id)
      [false, true].each { updating ->
        if (updating) {
          GsheetsWriter.update(id, 'SqlDecimals!A1', matrix)
        }
        def raw = service.spreadsheets().values().get(id, 'SqlDecimals!A2:A4')
            .setValueRenderOption('UNFORMATTED_VALUE').execute().values
        values.eachWithIndex { value, index -> assertEquals(value, raw[index][0]) }
        assertEquals(['123.450000000000000', '0.500000000000000', '123.450000000000000'],
            formatted(id, 'SqlDecimals!A2:A4').collect { it[0] })
      }
    } finally {
      GsUtil.deleteSheet(id)
    }
  }

  @Test
  void confirmsDisplayBoundarySqlScalesAndScientificTinyNumbers() {
    def data = [BigDecimal.ONE.setScale(15), BigDecimal.ONE.setScale(16), BigDecimal.ONE.setScale(18),
                BigDecimal.ONE.setScale(38), new BigDecimal('1E-20'), new BigDecimal('-1E-20'), new BigDecimal('1E-38'), 1.23456789012345E-20]
    String id = GsheetsWriter.write(Matrix.builder('Boundary').data(amount: data).build())
    try {
      useTestLocale(id)
      def shown = formatted(id, "Boundary!A2:A${data.size() + 1}").collect { it[0] }
      assertEquals('1.' + '0' * 15, shown[0])
      assertEquals(shown.take(4).unique().size(), 1)
      shown.drop(4).each { value -> assertTrue(new BigDecimal(value.toString()).signum() != 0) }
      def raw = service.spreadsheets().values().get(id, "Boundary!A2:A${data.size() + 1}").setValueRenderOption('UNFORMATTED_VALUE').execute().values
      assertEquals(1.0d, (raw[0][0] as Number).doubleValue())
      data.eachWithIndex { value, index ->
        assertEquals(value.doubleValue(), (raw[index][0] as Number).doubleValue())
      }
      assertEquals(1.23456789012345E-20, new BigDecimal(shown[7].toString()))
      GsheetsWriter.updateWithService(id, 'Boundary!1:20', Matrix.builder().data(amount: data.reverse()).build(), service)
      def updated = formatted(id, 'Boundary!A2:A5').collect { it[0] }
      updated.eachWithIndex { value, index ->
        assertEquals(data.reverse()[index], new BigDecimal(value.toString()))
      }
      grid(id, 'Boundary!A2:A5').each { row ->
        assertEquals('SCIENTIFIC', row.values[0].effectiveFormat.numberFormat.type)
        assertEquals('0.##############E+00', row.values[0].effectiveFormat.numberFormat.pattern)
      }
      println "Scientific tiny-number display: ${updated}"
    } finally {
      GsUtil.deleteSheet(id)
    }
  }

  @Test
  void ordinaryHighPrecisionDecimalsUseFixedDisplayOnCreationAndUpdate() {
    def values = [0.3333333333333333, 0.7071067811865476, 1.2345678901234567,
                  -0.3333333333333333, -0.7071067811865476, -1.2345678901234567]
    def expected = ['0.333333333333333', '0.707106781186548', '1.234567890123460',
                    '-0.333333333333333', '-0.707106781186548', '-1.234567890123460']
    verifyDecimalDisplays(values, expected, ['NUMBER'] * values.size(), ['0.' + '0' * 15] * values.size())
  }

  @Test
  void smallDecimalsPreserveSignificantDigitsOnCreationAndUpdate() {
    def values = [1.23456789E-12, 2.5E-14, 1.23456789E-15, 9.87654321E-16,
                  3.4567E-10, 0.0333333333333333]
    def expected = ['1.23456789E-12', '0.000000000000025', '1.23456789E-15',
                    '9.87654321E-16', '0.00000000034567', '3.33333333333333E-02']
    def types = ['SCIENTIFIC', 'NUMBER', 'SCIENTIFIC', 'SCIENTIFIC', 'NUMBER', 'SCIENTIFIC']
    def patterns = types.withIndex().collect { type, index ->
      type == 'SCIENTIFIC' ? '0.##############E+00' : '0.' + '0' * Math.min(values[index].scale(), 15)
    }
    verifyDecimalDisplays(values + values.collect { -it }, expected + expected.collect { "-${it}" },
        types + types, patterns + patterns)
  }

  private static void verifyDecimalDisplays(List<BigDecimal> values, List<String> expected,
                                           List<String> types, List<String> patterns) {
    Matrix matrix = Matrix.builder('OrdinaryDecimals').data(amount: values).types(BigDecimal).build()
    String id = GsheetsWriter.write(matrix)
    try {
      useTestLocale(id)
      int sheetId = service.spreadsheets().get(id).execute().sheets[0].properties.sheetId
      [false, true].each { updating ->
        if (updating) {
          service.spreadsheets().batchUpdate(id, new BatchUpdateSpreadsheetRequest().setRequests([
              new Request().setRepeatCell(new RepeatCellRequest()
                  .setRange(new GridRange().setSheetId(sheetId).setStartRowIndex(1).setEndRowIndex(values.size() + 1)
                      .setStartColumnIndex(0).setEndColumnIndex(1))
                  .setCell(new CellData().setUserEnteredFormat(new CellFormat().setNumberFormat(
                      new NumberFormat().setType('SCIENTIFIC').setPattern('0.##############E+00'))))
                  .setFields('userEnteredFormat.numberFormat'))
          ])).execute()
          GsheetsWriter.update(id, 'OrdinaryDecimals!A1', matrix)
        }
        Matrix displayed = GsheetsReader.read(id, "OrdinaryDecimals!A1:A${values.size() + 1}", true)
        grid(id, "OrdinaryDecimals!A2:A${values.size() + 1}").eachWithIndex { row, index ->
          assertEquals(types[index], row.values[0].effectiveFormat.numberFormat.type)
          assertEquals(patterns[index], row.values[0].effectiveFormat.numberFormat.pattern)
        }
        def raw = service.spreadsheets().values().get(id, "OrdinaryDecimals!A2:A${values.size() + 1}")
            .setValueRenderOption('UNFORMATTED_VALUE').execute().values
        println "Decimal displays: ${(0..<values.size()).collect { displayed[it, 'amount'] }}; raw: ${raw}"
        values.eachWithIndex { value, index ->
          assertEquals(value.doubleValue(), (raw[index][0] as Number).doubleValue())
        }
        expected.eachWithIndex { text, index -> assertEquals(text, displayed[index, 'amount']) }
      }
    } finally {
      GsUtil.deleteSheet(id)
    }
  }

  @Test
  void negativeSerialHasExpectedSheetsCalendarInterpretation() {
    String id = createSpreadsheet([sheet('Dates', 5, false)])
    try {
      service.spreadsheets().values().update(id, 'Dates!A1', new ValueRange().setValues([[-0.5]]))
          .setValueInputOption('RAW').execute()
      service.spreadsheets().batchUpdate(id, new BatchUpdateSpreadsheetRequest().setRequests([
          new Request().setRepeatCell(new RepeatCellRequest()
              .setRange(new GridRange().setSheetId(5).setStartRowIndex(0).setEndRowIndex(1)
                  .setStartColumnIndex(0).setEndColumnIndex(1))
              .setCell(new CellData().setUserEnteredFormat(new CellFormat().setNumberFormat(
                  new NumberFormat().setType('DATE_TIME').setPattern('yyyy-mm-dd hh:mm'))))
              .setFields('userEnteredFormat.numberFormat'))
      ])).execute()
      assertEquals('1899-12-29 12:00', formatted(id, 'Dates!A1')[0][0])
      assertEquals(-0.5d, (service.spreadsheets().values().get(id, 'Dates!A1')
          .setValueRenderOption('UNFORMATTED_VALUE').execute().values[0][0] as Number).doubleValue())
    } finally {
      GsUtil.deleteSheet(id)
    }
  }

  private static void useTestLocale(String id) {
    service.spreadsheets().batchUpdate(id, new BatchUpdateSpreadsheetRequest().setRequests([
        new Request().setUpdateSpreadsheetProperties(new UpdateSpreadsheetPropertiesRequest()
            .setProperties(new SpreadsheetProperties().setLocale('en_US').setTimeZone('UTC'))
            .setFields('locale,timeZone'))
    ])).execute()
  }

  private static String createSpreadsheet(List<Sheet> sheets) {
    service.spreadsheets().create(new Spreadsheet().setProperties(new SpreadsheetProperties()
        .setTitle('matrix-gsheets disposable regression').setLocale('en_US').setTimeZone('UTC'))
        .setSheets(sheets)).execute().spreadsheetId
  }

  private static Sheet sheet(String title, int id, boolean hidden) {
    new Sheet().setProperties(new SheetProperties().setTitle(title).setSheetId(id).setHidden(hidden))
  }

  private static List<List<Object>> formatted(String id, String range) {
    service.spreadsheets().values().get(id, range).setValueRenderOption('FORMATTED_VALUE').execute().values
  }

  private static List<RowData> grid(String id, String range) {
    service.spreadsheets().get(id).setRanges([range]).setIncludeGridData(true).execute().sheets.find { it.data }?.data?.get(0)?.rowData
  }
}
