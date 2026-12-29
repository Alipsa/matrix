package se.alipsa.matrix.spreadsheet.fastexcel

import groovy.transform.CompileDynamic

import org.dhatim.fastexcel.Workbook
import org.dhatim.fastexcel.Worksheet

import se.alipsa.matrix.core.Column
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.ValueConverter
import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.spreadsheet.SpreadsheetUtil
import se.alipsa.matrix.spreadsheet.SpreadsheetWriteUtil

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime

// The fastexcel style calls (sheet.style(row, col).format(...).set() and
// sheet.range(...).style().format(...).set()) are compiled dynamically: when compiled
// statically, Groovy generates direct bytecode for those calls which triggers an
// IllegalAccessError at runtime because GenericStyleSetter is package-private inside
// org.dhatim.fastexcel. Dynamic dispatch uses reflection/metaclass invocation which
// bypasses this restriction. Re-evaluate if fastexcel ever makes GenericStyleSetter public.
/**
 * Exports Matrix data to Excel (.xlsx) files using the FastExcel library.
 */
class FExcelExporter {

  private static final Logger log = Logger.getLogger(FExcelExporter)
  private static final String DEFAULT_START = 'A1'
  private static final String DATE_FORMAT = 'yyyy-MM-dd'
  private static final String DATETIME_FORMAT = 'yyyy-MM-dd HH:mm:ss.SSS'
  private static final String APPEND_NOT_SUPPORTED = 'Appending to an existing Excel file is not supported by FExcelExporter. Use FExcelAppender or SpreadsheetWriter for append/replace operations.'
  static final String APP_NAME = 'matrix-spreadsheet'
  static final String VERSION = '02.1000' // must be in the format XX.YYYY

  /**
   * Export a Matrix to a new Excel file.
   *
   * <p>If the file already exists and is not empty, an {@link IllegalArgumentException}
   * is thrown. Use {@link FExcelAppender} or {@link SpreadsheetWriter} for append/replace
   * operations.</p>
   *
   * @param filePath the path to the file to export
   * @param data the Matrix data to export
   * @return the actual name of the sheet created (illegal characters replaced by space)
   */
  static String exportExcel(String filePath, Matrix data) {
    File file = new File(filePath)
    exportExcel(file, data)
  }

  /**
   * Export a Matrix to a new Excel file.
   *
   * <p>If the file already exists and is not empty, an {@link IllegalArgumentException}
   * is thrown. Use {@link FExcelAppender} or {@link SpreadsheetWriter} for append/replace
   * operations.</p>
   *
   * @param file the file to export
   * @param data the Matrix data to export
   * @return the actual name of the sheet created (illegal characters replaced by space)
   */
  static String exportExcel(File file, Matrix data) {
    SpreadsheetUtil.rejectLegacyXls(file)
    String sheetName = SpreadsheetUtil.createValidSheetName(data.matrixName)
    exportExcel(file, data, sheetName, DEFAULT_START)
    sheetName
  }

  /**
   * Export a Matrix to a new Excel file with a specific sheet name.
   *
   * <p>If the file already exists and is not empty, an {@link IllegalArgumentException}
   * is thrown. Use {@link FExcelAppender} or {@link SpreadsheetWriter} for append/replace
   * operations.</p>
   *
   * @param file the file to export
   * @param data the Matrix data to export
   * @param sheetName the name of the sheet to export to
   * @return the actual name of the sheet created (illegal characters replaced by space)
   */
  static String exportExcel(File file, Matrix data, String sheetName) {
    exportExcel(file, data, sheetName, DEFAULT_START)
  }

  /**
   * Export a Matrix to a new Excel file with a specific start position.
   *
   * <p>If the file already exists and is not empty, an {@link IllegalArgumentException}
   * is thrown. Use {@link FExcelAppender} or {@link SpreadsheetWriter} for append/replace
   * operations.</p>
   *
   * @param file the file to export
   * @param data the Matrix data to export
   * @param sheetName the name of the sheet to export to
   * @param startPosition the top-left cell for the header row (e.g. "B3")
   * @return the actual name of the sheet created (illegal characters replaced by space)
   */
  static String exportExcel(File file, Matrix data, String sheetName, String startPosition) {
    SpreadsheetUtil.rejectLegacyXls(file)
    String validSheetName = SpreadsheetUtil.createValidSheetName(sheetName)
    SpreadsheetUtil.CellPosition position = SpreadsheetUtil.parseCellPosition(startPosition)
    if (file.exists() && file.length() > 0) {
      throw new IllegalArgumentException(APPEND_NOT_SUPPORTED)
    }
    try (FileOutputStream fos = new FileOutputStream(file); Workbook workbook = new Workbook(fos, APP_NAME, VERSION)) {
      Worksheet sheet = workbook.newWorksheet(validSheetName)
      buildSheet(data, sheet, position)
      workbook.finish()
    }
    validSheetName
  }

  static List<String> exportExcelSheets(String filePath, List<Matrix> data, List<String> sheetNames) {
    exportExcelSheets(new File(filePath), data, sheetNames)
  }

  static List<String> exportExcelSheets(File file, List<Matrix> data) {
    exportExcelSheets(file, data, data*.matrixName)
  }

  static List<String> exportExcelSheets(File file, List<Matrix> data, List<String> sheetNames, boolean overwrite = false) throws IOException {
    return exportExcelSheets(file, data, sheetNames, null, overwrite)
  }

  static List<String> exportExcelSheets(File file, List<Matrix> data, List<String> sheetNames, List<String> startPositions, boolean overwrite = false) throws IOException {
    SpreadsheetUtil.rejectLegacyXls(file)
    if (file.exists() && !overwrite && file.length() > 0) {
      throw new IllegalArgumentException(APPEND_NOT_SUPPORTED)
    }
    if (data.size() != sheetNames.size()) {
      throw new IllegalArgumentException('Matrices and sheet names lists must have the same size')
    }
    List<String> positions = startPositions ?: Collections.nCopies(data.size(), DEFAULT_START)
    if (data.size() != positions.size()) {
      throw new IllegalArgumentException('Matrices and start positions lists must have the same size')
    }
    List<String> uniqueSheetNames = SpreadsheetUtil.createUniqueSheetNames(sheetNames)

    try (FileOutputStream fos = new FileOutputStream(file); Workbook workbook = new Workbook(fos, APP_NAME, VERSION)) {
      for (int i = 0; i < data.size(); i++) {
        Matrix dataFrame = data.get(i)
        String sheetName = uniqueSheetNames.get(i)
        SpreadsheetUtil.CellPosition position = SpreadsheetUtil.parseCellPosition(positions.get(i))
        buildSheet(dataFrame, workbook.newWorksheet(sheetName), position)
      }
      uniqueSheetNames
    } catch (IOException e) {
      log.error("Failed to create excel file ${file.absolutePath}", e)
      throw new IOException("Failed to create excel file ${file}", e)
    }
  }

  private static void buildSheet(Matrix data, Worksheet sheet, SpreadsheetUtil.CellPosition startPosition) {
    int rowOffset = startPosition.row - 1
    int colOffset = startPosition.column - 1
    def names = data.columnNames()
    for (int i = 0; i < names.size(); i++) {
      sheet.value(rowOffset, colOffset + i, SpreadsheetUtil.dropForbiddenXmlChars(names[i]))
    }

    data.columns().eachWithIndex { Column column, int c ->
      Class type = column.type
      int col = colOffset + c
      boolean concreteType = SpreadsheetWriteUtil.isConcreteCellType(type)
      column.eachWithIndex { Object entry, int r ->
        int row = rowOffset + r + 1
        if (entry == null) {
          // do nothing
          return
        }
        if (!concreteType) {
          // Object/mixed column: classify the actual value so numbers, booleans and
          // dates keep their cell representation instead of becoming text
          SpreadsheetWriteUtil.ValueClassification classification = SpreadsheetWriteUtil.classifyValue(entry)
          writeClassifiedValue(sheet, row, col, entry, classification)
          String cellFormat = SpreadsheetWriteUtil.formatFor(classification, DATE_FORMAT, DATETIME_FORMAT)
          if (cellFormat != null) {
            // per-cell date style: numeric and text cells in the same column stay unformatted
            applyCellFormat(sheet, row, col, cellFormat)
          }
        } else if (Number.isAssignableFrom(type)) {
          sheet.value(row, col, ValueConverter.asNumber(entry))
        } else if (type in [byte, Byte]) {
          sheet.value(row, col, ValueConverter.asByte(entry))
        } else if (boolean == type || Boolean == type) {
          sheet.value(row, col, ValueConverter.asBoolean(entry))
        } else if (LocalDate.isAssignableFrom(type)) {
          sheet.value(row, col, ValueConverter.asLocalDate(entry))
        } else if (LocalDateTime.isAssignableFrom(type)) {
          sheet.value(row, col, ValueConverter.asLocalDateTime(entry))
        } else if (ZonedDateTime.isAssignableFrom(type)) {
          sheet.value(row, col, (entry as ZonedDateTime).toLocalDateTime())
        } else if (OffsetDateTime.isAssignableFrom(type)) {
          sheet.value(row, col, (entry as OffsetDateTime).toLocalDateTime())
        } else if (Date.isAssignableFrom(type)) {
          sheet.value(row, col, SpreadsheetUtil.toLocalDateTime(entry as Date))
        } else {
          sheet.value(row, col, SpreadsheetUtil.dropForbiddenXmlChars(String.valueOf(entry)))
        }
      }
      String format = columnFormat(type)
      if (format != null && data.rowCount() > 0) {
        applyColumnFormat(sheet, rowOffset + 1, col, rowOffset + data.rowCount(), col, format)
      }
    }
  }

  private static void writeClassifiedValue(Worksheet sheet, int row, int col, Object entry,
                                           SpreadsheetWriteUtil.ValueClassification classification) {
    switch (classification) {
      case SpreadsheetWriteUtil.ValueClassification.NUMBER ->
          sheet.value(row, col, ValueConverter.asNumber(entry))
      case SpreadsheetWriteUtil.ValueClassification.BOOLEAN ->
          sheet.value(row, col, ValueConverter.asBoolean(entry))
      case SpreadsheetWriteUtil.ValueClassification.DATE ->
          sheet.value(row, col, ValueConverter.asLocalDate(entry))
      case SpreadsheetWriteUtil.ValueClassification.DATETIME ->
          sheet.value(row, col, SpreadsheetWriteUtil.toLocalDateTime(entry))
      default -> sheet.value(row, col, SpreadsheetUtil.dropForbiddenXmlChars(String.valueOf(entry)))
    }
  }

  // Dynamic dispatch is required for the chained style call, see class-level comment
  @CompileDynamic
  private static void applyCellFormat(Worksheet sheet, int row, int col, String format) {
    sheet.style(row, col).format(format).set()
  }

  // Dynamic dispatch is required for the chained style call, see class-level comment
  @CompileDynamic
  private static void applyColumnFormat(Worksheet sheet, int r1, int c1, int r2, int c2, String format) {
    sheet.range(r1, c1, r2, c2).style().format(format).set()
  }

  private static String columnFormat(Class type) {
    if (LocalDate.isAssignableFrom(type)) {
      return DATE_FORMAT
    }
    if (LocalDateTime.isAssignableFrom(type) || OffsetDateTime.isAssignableFrom(type)
        || ZonedDateTime.isAssignableFrom(type) || Date.isAssignableFrom(type)) {
      return DATETIME_FORMAT
    }
    null
  }

}
