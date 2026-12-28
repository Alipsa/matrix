package se.alipsa.matrix.gsheets

import static se.alipsa.matrix.gsheets.GsAuthenticator.authenticate
import static se.alipsa.matrix.gsheets.GsAuthenticator.getSCOPES

import groovy.transform.PackageScope

import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.client.util.Data
import com.google.api.services.sheets.v4.Sheets
import com.google.api.services.sheets.v4.model.BatchUpdateSpreadsheetRequest
import com.google.api.services.sheets.v4.model.CellData
import com.google.api.services.sheets.v4.model.CellFormat
import com.google.api.services.sheets.v4.model.GridRange
import com.google.api.services.sheets.v4.model.NumberFormat
import com.google.api.services.sheets.v4.model.RepeatCellRequest
import com.google.api.services.sheets.v4.model.Request
import com.google.api.services.sheets.v4.model.Sheet
import com.google.api.services.sheets.v4.model.SheetProperties
import com.google.api.services.sheets.v4.model.Spreadsheet
import com.google.api.services.sheets.v4.model.SpreadsheetProperties
import com.google.api.services.sheets.v4.model.UpdateValuesResponse
import com.google.api.services.sheets.v4.model.ValueRange
import com.google.auth.http.HttpCredentialsAdapter
import com.google.auth.oauth2.GoogleCredentials

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row

import java.nio.charset.StandardCharsets
import java.time.LocalDateTime

/**
 * Writes Matrix data to Google Sheets spreadsheets.
 *
 * <p>This class creates new Google Spreadsheets from Matrix objects. The created spreadsheet
 * will have a single sheet containing the matrix data with column names as the first row.
 *
 * <h3>Authentication</h3>
 * If no credentials are provided, the writer will attempt to use Application Default Credentials (ADC).
 * For local interactive authentication, use {@link GsAuthenticator#authenticateInteractively()}.
 *
 * <h3>Setup Requirements</h3>
 * Before using the writer, ensure your Google Cloud project has the required APIs enabled:
 * <pre>
 * # Set your project ID
 * PROJECT_ID=$(gcloud config get-value project 2&gt; /dev/null)
 *
 * # Set quota project for ADC
 * gcloud auth application-default set-quota-project $PROJECT_ID
 *
 * # Enable required APIs
 * gcloud services enable sheets.googleapis.com drive.googleapis.com --project=$PROJECT_ID
 *
 * # Verify APIs are enabled
 * gcloud services list --enabled --project=$PROJECT_ID | grep -E 'sheets|drive'
 * </pre>
 *
 * <h3>Usage Examples</h3>
 * <pre>{@code
 * // Create a matrix
 * Matrix employees = Matrix.builder('Employee Data')
 *     .data(
 *         emp_id: [1, 2, 3],
 *         name: ['Alice', 'Bob', 'Charlie'],
 *         salary: [50000, 60000, 70000]
 *     )
 *     .types([Integer, String, BigDecimal])
 *     .build()
 *
 * // Write to Google Sheets
 * String spreadsheetId = GsheetsWriter.write(employees)
 * println "View at: ${GsheetsWriter.spreadsheetUrl(spreadsheetId)}"
 *
 * // Write with date conversion
 * Matrix withDates = Matrix.builder('Sales Data')
 *     .data(date: [LocalDate.now()], amount: [1000])
 *     .types([LocalDate, BigDecimal])
 *     .build()
 *
 * String id = GsheetsWriter.write(
 *     withDates,
 *     null,   // use default credentials
 *     true,   // convert nulls to empty strings
 *     true    // convert dates to serial numbers
 * )
 * }</pre>
 *
 * <h3>Data Conversion</h3>
 * <ul>
 * <li><strong>Nulls:</strong> Converted to empty strings if convertNullsToEmptyString=true</li>
 * <li><strong>Dates:</strong> Stored as ISO strings unless convertDatesToSerial=true</li>
 * <li><strong>Numbers/Booleans:</strong> Written as-is</li>
 * <li><strong>Other types:</strong> Converted to strings via String.valueOf()</li>
 * </ul>
 *
 * @see GsheetsReader
 * @see GsConverter
 */
class GsheetsWriter {

  private static final String MATRIX_NULL_ERROR = 'matrix must not be null'
  private static final String MATRIX_NO_COLUMNS_ERROR = 'matrix must have at least one column'
  private static final String MATRIX_NO_ROWS_ERROR = 'matrix must have at least one row'
  private static final String APP_NAME = 'Matrix GSheets'
  private static final String ROWS_DIMENSION = 'ROWS'
  private static final String RAW_INPUT = 'RAW'
  private static final String ZERO_DIGIT = '0'
  private static final String SINGLE_QUOTE = "'"
  private static final String RESOLVE_FORMATS_ERROR = 'resolve number formats (values already written)'
  private static final String APPLY_FORMATS_ERROR = 'apply number formats (values already written)'
  private static final int FORMAT_BATCH_REQUESTS = 500
  private static final int FORMAT_BATCH_BYTES = 1 << 20

  /**
   * Creates a new Google Spreadsheet and writes the Matrix data to it.
   *
   * <p>The spreadsheet title and sheet name are derived from the Matrix name. If the matrix
   * has no name, a timestamp-based name is generated. Sheet names are sanitized to remove
   * invalid characters (: \ / ? * [ ]) and truncated to 100 characters if needed.
   *
   * <p><strong>Example:</strong>
   * <pre>{@code
   * Matrix data = Matrix.builder('Q1 Sales')
   *     .data(
   *         month: ['Jan', 'Feb', 'Mar'],
   *         revenue: [10000, 12000, 15000]
   *     )
   *     .build()
   *
   * String id = GsheetsWriter.write(data)
   * // Creates spreadsheet titled 'Q1 Sales' with sheet 'Q1 Sales'
   * }</pre>
   *
   * @param matrix The Matrix to write (must not be null, must have at least one column and one row)
   * @param credentials Google Cloud credentials, or null to use Application Default Credentials
   * @param convertNullsToEmptyString If true, null values become empty strings; if false, remain null
   * @param convertDatesToSerial If true, date/time types are converted to Google Sheets serial numbers;
   *                             if false, they are written as ISO-8601 strings
   * @return The spreadsheet ID of the created spreadsheet (open with {@link #spreadsheetUrl(String)})
   * @throws IllegalArgumentException if matrix is null, has no columns, or has no rows
   * @throws SheetOperationException if spreadsheet creation or data writing fails
   * @see GsConverter#asSerial(java.time.LocalDate)
   * @see GsConverter#asSerial(java.time.LocalDateTime)
   */
  static String write(Matrix matrix, boolean convertNullsToEmptyString = true, boolean convertDatesToSerial = false) {
    write(matrix, null, convertNullsToEmptyString, convertDatesToSerial)
  }

  /**
   * Creates a spreadsheet using caller-selected credentials, scoped only when required.
   * @param matrix nonempty matrix to write
   * @param credentials credentials, or null for existing ADC
   * @param convertNullsToEmptyString convert null data cells to empty strings (default true);
   *        null headers always become empty strings
   * @param convertDatesToSerial convert date/time objects to numeric serials (default false)
   * @return the created spreadsheet ID
   * @throws IllegalArgumentException for invalid cells or an empty matrix, before any API call
   * @throws SheetOperationException for API failures, potentially after creation/data writing
   */
  static String write(Matrix matrix, GoogleCredentials credentials, boolean convertNullsToEmptyString = true, boolean convertDatesToSerial = false) {
    if (matrix == null) {
      throw new IllegalArgumentException(MATRIX_NULL_ERROR)
    }
    if (matrix.columnCount() == 0) {
      throw new IllegalArgumentException(MATRIX_NO_COLUMNS_ERROR)
    }
    if (matrix.rowCount() == 0) {
      throw new IllegalArgumentException(MATRIX_NO_ROWS_ERROR)
    }

    String titleBase = matrix.matrixName ?: "Matrix ${LocalDateTime.now().toString().replace('T', '_')}"
    String sheetName = GsUtil.sanitizeSheetName(titleBase)
    String spreadsheetTitle = titleBase
    // Sheet names containing spaces or special characters must be quoted in A1 notation
    // (e.g. 'Employee Data'!A1); quoting is always valid, so it's applied unconditionally.
    String quotedRange = "${GsUtil.quoteSheetName(sheetName)}!A1"

    // Build the data before creating the spreadsheet so local validation errors cannot
    // leave an empty spreadsheet orphaned in Drive.
    List<List<Object>> values = buildValues(matrix, convertNullsToEmptyString, convertDatesToSerial)

    Sheets sheets = buildSheetsService(credentials)

    // 1) Create an empty spreadsheet with one sheet named after the matrix
    Spreadsheet requestBody = new Spreadsheet()
        .setProperties(new SpreadsheetProperties().setTitle(spreadsheetTitle))
        .setSheets([
            new Sheet().setProperties(new SheetProperties().setTitle(sheetName))
        ])

    Spreadsheet created
    try {
      created = sheets.spreadsheets()
          .create(requestBody)
          .setFields('spreadsheetId,sheets.properties.sheetId') // we only need the ids here
          .execute()
    } catch (IOException e) {
      throw new SheetOperationException("create spreadsheet '${spreadsheetTitle}'", null, e)
    }

    String spreadsheetId = created.getSpreadsheetId()
    int sheetId = created.getSheets().get(0).getProperties().getSheetId()

    // 3) Write all values starting at A1
    ValueRange vr = new ValueRange()
        .setRange(quotedRange)
        .setMajorDimension(ROWS_DIMENSION)
        .setValues(values)

    try {
      sheets.spreadsheets().values()
          .update(spreadsheetId, quotedRange, vr)
          .setValueInputOption(RAW_INPUT) // don't coerce; write exact values/strings
          .execute()
    } catch (IOException e) {
      throw new SheetOperationException('write data', spreadsheetId, e)
    }

    // 4) Force explicit decimal places on BigDecimal cells: Sheets' default automatic
    // number format drops trailing zeros (e.g. 729.0 displays as "729"), which would
    // otherwise lose scale information whenever the formatted value is read back.
    // Row offset 1 accounts for the header row; column offset 0 since we always start at A1.
    applyNumberFormats(sheets, spreadsheetId, buildNumberFormatRequests(matrix, sheetId, 1, 0, false, convertNullsToEmptyString))

    spreadsheetId
  }

  /**
   * Builds one {@code RepeatCellRequest} per maximal run of consecutive rows in a column
   * that share a formatting action. Bounded decimal patterns preserve significant digits;
   * opt-in resets clear other numeric cells to automatic. Text cells are left untouched.
   *
   * @param rowOffset sheet row (0-based) where the matrix's data rows begin (i.e. after
   *        any header row and after the target range's own starting row)
   * @param colOffset sheet column (0-based) where the matrix's first column begins
   */
  private static List<Request> buildNumberFormatRequests(Matrix matrix, int sheetId, int rowOffset, int colOffset, boolean resetNumberFormats, boolean convertNullsToEmptyString) {
    List<Request> requests = []
    int ncol = matrix.columnCount()
    int nrow = matrix.rowCount()
    for (int c = 0; c < ncol; c++) {
      List column = matrix.column(c)
      Integer runStart = null
      Integer runScale = null
      for (int r = 0; r <= nrow; r++) {
        Object val = r < nrow ? column.get(r) : null
        if (r < nrow && val == null && convertNullsToEmptyString && runStart != null) {
          continue
        }
        Integer scale = val instanceof Number ? numberFormatScale((Number) val, resetNumberFormats) : null
        if (runStart != null && scale == runScale) {
          continue
        }
        if (runStart != null) {
          requests << numberFormatRequest(sheetId, colOffset + c, rowOffset + runStart, rowOffset + r, runScale)
        }
        runStart = scale != null ? r : null
        runScale = scale
      }
    }
    requests
  }

  private static Integer numberFormatScale(Number value, boolean resetNumberFormats) {
    int scale = value instanceof BigDecimal ? GsNumberFormats.displayScale((BigDecimal) value) : 0
    scale != 0 || resetNumberFormats ? scale : null
  }

  private static boolean needsNumberFormats(Matrix matrix, boolean resetNumberFormats) {
    matrix.columns().any { column -> column.any { value -> value instanceof Number && numberFormatScale(value, resetNumberFormats) != null } }
  }

  private static List<List<Object>> buildValues(Matrix matrix, boolean convertNullsToEmptyString, boolean convertDatesToSerial) {
    List<String> headers = (List<String>) matrix.columnNames()
    List<List<Object>> values = [headers.collect { it == null ? '' : it } as List<Object>]
    matrix.each { Row it ->
      values << it.collect { cell ->
        Object value = GsUtil.toCell(cell, convertNullsToEmptyString, convertDatesToSerial)
        // Plain null array elements are omitted by Google's JsonGenerator, shifting cells.
        value == null ? Data.NULL_STRING : value
      }
    }
    values
  }

  private static Request numberFormatRequest(int sheetId, int col, int startRow, int endRow, int scale) {
    NumberFormat format = switch (scale) {
      case GsNumberFormats.SCIENTIFIC_SCALE -> new NumberFormat().setType('SCIENTIFIC').setPattern(GsNumberFormats.SCIENTIFIC_PATTERN)
      case 0 -> (NumberFormat) null
      default -> new NumberFormat().setType('NUMBER').setPattern(ZERO_DIGIT + '.' + (ZERO_DIGIT * scale))
    }
    new Request().setRepeatCell(
        new RepeatCellRequest()
            .setRange(new GridRange()
                .setSheetId(sheetId)
                .setStartRowIndex(startRow)
                .setEndRowIndex(endRow)
                .setStartColumnIndex(col)
                .setEndColumnIndex(col + 1))
            .setCell(new CellData().setUserEnteredFormat(
                new CellFormat().setNumberFormat(
                    format)))
            .setFields('userEnteredFormat.numberFormat')
    )
  }

  /** Partitions formatting requests using their actual JSON byte counts and a count budget. */
  @PackageScope
  static List<List<Request>> formatBatches(List<Request> requests, int requestLimit = FORMAT_BATCH_REQUESTS,
                                           int byteLimit = FORMAT_BATCH_BYTES) {
    def factory = GsonFactory.getDefaultInstance()
    int overhead = factory.toString(new BatchUpdateSpreadsheetRequest().setRequests([])).getBytes(StandardCharsets.UTF_8).length
    List<List<Request>> batches = []
    List<Request> batch = []
    int bytes = overhead
    requests.each { Request request ->
      int size = factory.toString(request).getBytes(StandardCharsets.UTF_8).length
      if (size + overhead > byteLimit) {
        throw new IllegalArgumentException('A formatting request exceeds the batch byte budget')
      }
      if (batch && (batch.size() >= requestLimit || bytes + size + 1 > byteLimit)) {
        batches << batch
        batch = []
        bytes = overhead
      }
      bytes += size + (batch ? 1 : 0)
      batch << request
    }
    if (batch) {
      batches << batch
    }
    batches
  }

  private static void applyNumberFormats(Sheets sheets, String spreadsheetId, List<Request> requests) {
    int completed = 0
    List<List<Request>> batches
    try {
      batches = formatBatches(requests)
    } catch (IllegalArgumentException e) {
      throw new SheetOperationException(APPLY_FORMATS_ERROR, spreadsheetId, e)
    }
    batches.each { List<Request> batch ->
      try {
        sheets.spreadsheets().batchUpdate(spreadsheetId,
            new BatchUpdateSpreadsheetRequest().setRequests(batch)).execute()
      } catch (IOException e) {
        throw new SheetOperationException("${APPLY_FORMATS_ERROR}; ${completed} formatting batches completed", spreadsheetId, e)
      }
      completed++
    }
  }

  /**
   * Returns the Google Sheets edit URL for a spreadsheet ID.
   *
   * @param spreadsheetId The spreadsheet ID
   * @return The full URL to open the spreadsheet in a browser
   */
  static String spreadsheetUrl(String spreadsheetId) {
    "https://docs.google.com/spreadsheets/d/${spreadsheetId}/edit"
  }

  /**
   * Updates an existing Google Spreadsheet with Matrix data.
   *
   * <p>Row-only ranges such as {@code Sheet1!1:5} are accepted (the Sheets API writes
   * starting at the first column); a bare sheet name such as {@code Sheet1} is accepted by the
   * Sheets API but unsupported by this writer. Numeric formatting is anchored to the API's
   * actual updated range, including row-only and
   * column-only inputs. By default only scaled BigDecimal cells receive fixed/scientific
   * formats. Other numeric formats (including dates, currency and percent) are preserved.
   * Set {@code resetNumberFormats=true} to clear other numeric formats to automatic.
   * A resolution/formatting failure can follow a successful values write; completed formatting
   * batches are retained. Inspect the sheet and retry the same update after resolving the cause.
   *
   * @param spreadsheetId The ID of the existing spreadsheet
   * @param range The target range in A1 notation (e.g., 'Sheet1!A1')
   * @param matrix The Matrix to write
   * @param credentials Google Cloud credentials, default null to use existing ADC
   * @param convertNullsToEmptyString If true (default), null data cells become empty strings; null headers always do
   * @param convertDatesToSerial If true, date/time types become serial numbers (default false)
   * @param resetNumberFormats clear other numeric formats to automatic (default false);
   *        may replace existing date, currency and percent formats
   * @return The spreadsheetId
   * @throws IllegalArgumentException if required input is invalid, before any write occurs
   * @throws SheetOperationException if the update fails
   */
  static String update(String spreadsheetId, String range, Matrix matrix,
                       GoogleCredentials credentials = null,
                       boolean convertNullsToEmptyString = true,
                       boolean convertDatesToSerial = false,
                       boolean resetNumberFormats = false) {
    // Validate all cell values before requiring credentials or changing the spreadsheet.
    validateUpdateInputs(spreadsheetId, range, matrix)
    List<List<Object>> values = buildValues(matrix, convertNullsToEmptyString, convertDatesToSerial)
    Sheets sheets = buildSheetsService(credentials)
    updateValues(spreadsheetId, range, matrix, sheets, values, resetNumberFormats, convertNullsToEmptyString)
  }

  /**
   * Updates a spreadsheet using a caller-provided Sheets service. Local input validation
   * precedes writes. By default only scaled BigDecimal cells receive fixed/scientific formats;
   * other numeric formats are preserved unless {@code resetNumberFormats=true}.
   * Number formats follow the API's actual target. A formatting/resolution
   * exception can follow a successful values write and earlier successful formatting batches.
   *
   * @param spreadsheetId the existing spreadsheet ID
   * @param range target range in A1 notation
   * @param matrix the matrix to write
   * @param sheetsService caller-managed Sheets service
   * @param convertNullsToEmptyString true (default) writes null data as empty strings; headers always do
   * @param convertDatesToSerial true writes date/time serial numbers (default false)
   * @param resetNumberFormats clear other numeric formats to automatic (default false);
   *        may replace existing date, currency and percent formats
   * @return the spreadsheet ID
   * @throws IllegalArgumentException if input is invalid, before any write occurs
   * @throws SheetOperationException if an API operation fails
   */
  static String updateWithService(String spreadsheetId, String range, Matrix matrix, Sheets sheetsService,
                                  boolean convertNullsToEmptyString = true, boolean convertDatesToSerial = false,
                                  boolean resetNumberFormats = false) {
    validateUpdateInputs(spreadsheetId, range, matrix)
    if (sheetsService == null) {
      throw new IllegalArgumentException('sheetsService must not be null')
    }

    // Build data: header row + data rows
    List<List<Object>> values = buildValues(matrix, convertNullsToEmptyString, convertDatesToSerial)
    updateValues(spreadsheetId, range, matrix, sheetsService, values, resetNumberFormats, convertNullsToEmptyString)
  }

  private static String updateValues(String spreadsheetId, String range, Matrix matrix,
                                     Sheets sheetsService, List<List<Object>> values,
                                     boolean resetNumberFormats, boolean convertNullsToEmptyString) {
    ValueRange vr = new ValueRange()
        .setRange(range)
        .setMajorDimension(ROWS_DIMENSION)
        .setValues(values)

    UpdateValuesResponse response
    try {
      response = sheetsService.spreadsheets().values()
          .update(spreadsheetId, range, vr)
          .setValueInputOption(RAW_INPUT)
          .execute()
    } catch (IOException e) {
      throw new SheetOperationException('update data', spreadsheetId, e)
    }

    if (needsNumberFormats(matrix, resetNumberFormats)) {
      int[] startCell
      int sheetId
      try {
        String updatedRange = response?.getUpdatedRange()
        if (!updatedRange || extractSheetName(updatedRange) == null) {
          throw new IllegalArgumentException('API response must identify an explicit target sheet and starting cell')
        }
        startCell = parseStartCell(updatedRange)
        sheetId = resolveSheetId(sheetsService, spreadsheetId, updatedRange)
      } catch (IOException | IllegalArgumentException e) {
        throw new SheetOperationException(RESOLVE_FORMATS_ERROR, spreadsheetId, e)
      }
      applyNumberFormats(sheetsService, spreadsheetId,
          buildNumberFormatRequests(matrix, sheetId, startCell[0] + 1, startCell[1], resetNumberFormats, convertNullsToEmptyString))
    }

    spreadsheetId
  }

  private static void validateUpdateInputs(String spreadsheetId, String range, Matrix matrix) {
    GsUtil.validateSheetId(spreadsheetId)
    GsUtil.validateWriteRange(range)
    if (matrix == null) {
      throw new IllegalArgumentException(MATRIX_NULL_ERROR)
    }
    if (matrix.columnCount() == 0) {
      throw new IllegalArgumentException(MATRIX_NO_COLUMNS_ERROR)
    }
    if (matrix.rowCount() == 0) {
      throw new IllegalArgumentException(MATRIX_NO_ROWS_ERROR)
    }
  }

  /**
   * Resolves the numeric sheetId for the sheet targeted by an A1 range (e.g. {@code
   * 'My Sheet'!C5:E10}) returned by the values update. Never guesses a sheet for an
   * unqualified input range: the API selects the first visible sheet, not necessarily index 0.
   */
  private static int resolveSheetId(Sheets sheets, String spreadsheetId, String range) {
    String sheetName = extractSheetName(range)
    Spreadsheet meta
    try {
      meta = sheets.spreadsheets().get(spreadsheetId).setFields('sheets.properties(sheetId,title)').execute()
    } catch (IOException e) {
      throw new SheetOperationException('resolve sheet (values already written)', spreadsheetId, e)
    }
    List<Sheet> sheetList = meta?.getSheets() ?: []
    for (Sheet s : sheetList) {
      if (s.getProperties()?.getTitle() == sheetName && s.getProperties().getSheetId() != null) {
        return s.getProperties().getSheetId()
      }
    }
    throw new IllegalArgumentException("Sheet '${sheetName}' not found in spreadsheet ${spreadsheetId}")
  }

  /**
   * Extracts and unquotes the sheet-name prefix from an A1 range, or null if the range
   * has no {@code !} prefix.
   */
  static String extractSheetName(String range) {
    String name = GsUtil.splitSheetAndCells(range)[0]
    if (name == null) {
      return null
    }
    if (name != SINGLE_QUOTE && name.startsWith(SINGLE_QUOTE) && name.endsWith(SINGLE_QUOTE)) {
      name = name.substring(1, name.length() - 1).replace(SINGLE_QUOTE + SINGLE_QUOTE, SINGLE_QUOTE)
    }
    name
  }

  /**
   * Parses the 0-based [row, col] of the starting cell of an A1 range, e.g. {@code
   * 'My Sheet'!C5:E10} -&gt; [4, 2].
   */
  private static int[] parseStartCell(String range) {
    String cellPart = GsUtil.splitSheetAndCells(range)[1]
    String startCell = cellPart.split(':')[0]
    def m = startCell.toUpperCase(Locale.ROOT) =~ /^([A-Z]+)\d+$/
    if (!m.matches()) {
      throw new IllegalArgumentException("API returned an invalid starting cell in '${range}'")
    }
    String colLetters = m.group(1)
    String rowDigits = startCell.substring(colLetters.length())
    int col = GsUtil.asColumnNumber(colLetters) - 1
    int row = Integer.parseInt(rowDigits) - 1
    if (row < 0) {
      throw new IllegalArgumentException('API returned an invalid starting row')
    }
    [row, col] as int[]
  }

  private static Sheets buildSheetsService(GoogleCredentials credentials) {
    def creds = credentials ?: authenticate(SCOPES)
    new Sheets.Builder(
        GoogleNetHttpTransport.newTrustedTransport(),
        GsonFactory.getDefaultInstance(),
        new HttpCredentialsAdapter(GsAuthUtils.scopeIfRequired(creds, SCOPES)))
        .setApplicationName(APP_NAME)
        .build()
  }

}
