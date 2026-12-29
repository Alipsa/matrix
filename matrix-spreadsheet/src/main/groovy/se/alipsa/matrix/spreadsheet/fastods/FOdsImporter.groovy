package se.alipsa.matrix.spreadsheet.fastods

import se.alipsa.matrix.core.ListConverter
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.ValueConverter
import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.spreadsheet.FileUtil
import se.alipsa.matrix.spreadsheet.Importer
import se.alipsa.matrix.spreadsheet.SpreadsheetUtil
import se.alipsa.matrix.spreadsheet.fastods.reader.OdsDataReader

import java.text.NumberFormat

/**
 * Import Calc (ods file)
 */
class FOdsImporter implements Importer {

  private static final Logger log = Logger.getLogger(FOdsImporter)
  private static final String KEY_PARAM = 'key'
  OdsDataReader odsDataReader

  static FOdsImporter create(OdsDataReader odsDataReader = OdsDataReader.create()) {
    new FOdsImporter(odsDataReader)
  }

  FOdsImporter(OdsDataReader reader) {
    odsDataReader = reader
  }

  @Override
  Matrix importSpreadsheet(String file, int sheetNumber,
                          int startRow = 1, int endRow,
                          String startCol = 'A', String endCol,
                          boolean firstRowAsColNames = true) {
    importSpreadsheet(
        file,
        sheetNumber as int,
        startRow as int,
        endRow as int,
        SpreadsheetUtil.asColumnNumber(startCol) as int,
        SpreadsheetUtil.asColumnNumber(endCol) as int,
        firstRowAsColNames as boolean
    )
  }

  @Override
  Matrix importSpreadsheet(String file, int sheetNumber,
                           int startRow = 1, int endRow,
                           int startCol = 1, int endCol,
                          boolean firstRowAsColNames = true) {
    File odsFile = FileUtil.checkFilePath(file)
    Sheet sheet
    try (FileInputStream fis = new FileInputStream(odsFile)) {
      sheet = odsDataReader.readOds(fis,
          sheetNumber, startRow, endRow, startCol, endCol)
    }
    buildMatrix(sheet, firstRowAsColNames)
  }

  @Override
  Matrix importSpreadsheet(String file, String sheetName = 'Sheet1',
                          int startRow = 1, int endRow,
                          int startCol = 1, int endCol,
                          boolean firstRowAsColNames = true) {
    File odsFile = FileUtil.checkFilePath(file)
    Sheet sheet
    try (FileInputStream fis = new FileInputStream(odsFile)) {
      sheet = odsDataReader.readOds(fis,
          sheetName, startRow, endRow, startCol, endCol)
    }
    buildMatrix(sheet, firstRowAsColNames)
  }

  @Override
  Matrix importSpreadsheet(String file, String sheetName, int startRow, int endRow, String startCol, String endCol, boolean firstRowAsColNames) {
    importSpreadsheet(file,
        sheetName,
        startRow,
        endRow,
        SpreadsheetUtil.asColumnNumber(startCol),
        SpreadsheetUtil.asColumnNumber(endCol),
        firstRowAsColNames)
  }

  @Override
  Matrix importSpreadsheet(InputStream is, String sheetName = 'Sheet1',
                          int startRow = 1, int endRow,
                          String startCol = 'A', String endCol,
                          boolean firstRowAsColNames = true) {

    importSpreadsheet(
        is,
        sheetName,
        startRow as int,
        endRow as int,
        SpreadsheetUtil.asColumnNumber(startCol) as int,
        SpreadsheetUtil.asColumnNumber(endCol) as int,
        firstRowAsColNames as boolean
    )
  }

  @Override
  Matrix importSpreadsheet(InputStream is, String sheetName,
                           int startRow = 1, int endRow,
                           int startCol = 1, int endCol,
                          boolean firstRowAsColNames = true) {
    def sheet = odsDataReader.readOds(is, sheetName, startRow, endRow, startCol, endCol)
    buildMatrix(sheet, firstRowAsColNames)
  }

  @Override
  Matrix importSpreadsheet(InputStream is, int sheetNum,
                           int startRow = 1, int endRow,
                           int startCol = 1, int endCol,
                          boolean firstRowAsColNames = true) {
    def sheet = odsDataReader.readOds(is, sheetNum, startRow, endRow, startCol, endCol)
    buildMatrix(sheet, firstRowAsColNames)
  }

  @Override
  Matrix importSpreadsheet(URL url, String sheetName = 'Sheet1',
                          int startRow = 1, int endRow,
                          String startCol = 'A', String endCol,
                          boolean firstRowAsColNames = true) {
    try(InputStream is = url.openStream()) {
      importSpreadsheet(is, sheetName, startRow, endRow, startCol, endCol, firstRowAsColNames)
    }
  }

  @Override
  Matrix importSpreadsheet(URL url, int sheetNum,
                           int startRow = 1, int endRow,
                          String startCol = 'A', String endCol,
                          boolean firstRowAsColNames = true) {
    try(InputStream is = url.openStream()) {
      int startColNum = SpreadsheetUtil.asColumnNumber(startCol)
      int endColNum = SpreadsheetUtil.asColumnNumber(endCol)
      def sheet = odsDataReader.readOds(is, sheetNum, startRow, endRow, startColNum, endColNum)
      buildMatrix(sheet, firstRowAsColNames)
    }
  }

  @Override
  Matrix importSpreadsheet(URL url, String sheetName, int startRow = 1, int endRow, int startCol = 1, int endCol, boolean firstRowAsColNames = true) {
    try (InputStream is = url.openStream()) {
      importSpreadsheet(is, sheetName, startRow, endRow, startCol, endCol, firstRowAsColNames)
    }
  }

  Matrix importSpreadsheet(InputStream is, Map params, NumberFormat... formatOpt) {
    def sheet = params.sheetName
    if (sheet == null) {
      sheet = params.sheetNumber
    }
    if (sheet == null) {
      throw new IllegalArgumentException('Sheet name or number must be provided but was null')
    }
    Integer startRow = params.startRow as Integer
    Integer endRow = params.endRow as Integer
    Integer startCol
    if (ValueConverter.isNumeric(params.startCol, formatOpt)) {
      startCol = ValueConverter.asInteger(params.startCol)
    } else {
      startCol = SpreadsheetUtil.asColumnNumber(params.startCol as String)
    }
    Integer endCol
    if (ValueConverter.isNumeric(params.endCol, formatOpt)) {
      endCol = ValueConverter.asInteger(params.endCol)
    } else {
      endCol = SpreadsheetUtil.asColumnNumber(params.endCol as String)
    }

    Boolean firstRowAsColNames = params.containsKey('firstRowAsColNames') ? params.firstRowAsColNames as Boolean : true
    Sheet ss = odsDataReader.readOds(is, sheet, startRow, endRow, startCol, endCol)

    Matrix matrix = buildMatrix(ss, firstRowAsColNames)
    def key = params[KEY_PARAM] ?: sheet
    matrix.setMatrixName(String.valueOf(key))
    matrix
  }

  @Override
  Matrix importSpreadsheet(URL url, int sheetNumber, int startRow, int endRow, int startCol, int endCol, boolean firstRowAsColNames) {
    try (InputStream is = url.openStream()) {
      importSpreadsheet(is, sheetNumber, startRow, endRow, startCol, endCol, firstRowAsColNames)
    }
  }

  @Override
  Map<Object, Matrix> importSpreadsheets(InputStream is, List<Map> sheetParams, NumberFormat... formatOpt) {
    byte[] bytes
    try (InputStream src = is) {
      bytes = src.bytes
    }
    Map<Object, Matrix> result = [:]
    sheetParams.each {
      try (InputStream is2 = new ByteArrayInputStream(bytes)) {
        Matrix matrix = importSpreadsheet(is2, it, formatOpt)
        def sheet = it.sheetName ?: it.sheetNumber
        def key = it[KEY_PARAM] ?: sheet
        result.put(key, matrix)
      }
    }
    result
  }

  @Override
  Map<Object, Matrix> importSpreadsheets(URL url, List<Map> sheetParams, NumberFormat... formatOpt) {
    try (InputStream is = url.openStream()) {
      importSpreadsheets(is, sheetParams, formatOpt)
    }
  }

  @Override
  Map<Object, Matrix> importSpreadsheets(String fileName, List<Map> sheetParams, NumberFormat... formatOpt) {
    File file = FileUtil.checkFilePath(fileName)
    importSpreadsheets(file.toURI().toURL(), sheetParams, formatOpt)
  }

  static Matrix buildMatrix(Sheet sheet, boolean firstRowAsColNames) {
    if (sheet == null) {
      throw new IllegalArgumentException('sheet is null, impossible to build a Matrix from that')
    }
    if (sheet.size() == 0) {
      log.debug("Sheet '${sheet?.sheetName}' is empty, returning empty Matrix")
      int emptyWidth = sheet.columnCount > 0 ? sheet.columnCount : 0
      return Matrix.builder()
          .matrixName(sheet.sheetName)
          .columnNames(SpreadsheetUtil.createColumnNames(emptyWidth))
          .rows([])
          .build()
    }
    int width = sheet.columnCount > 0 ? sheet.columnCount : maxRowWidth(sheet)
    List<String> header = buildHeaderRow(sheet, firstRowAsColNames, width)
    List<List> rows = new ArrayList<>(sheet.size())
    for (List<?> row : sheet) {
      rows.add(normalizeRow(row, width))
    }
    Matrix.builder()
    .matrixName(sheet.sheetName)
    .columnNames(header)
    .rows(rows)
    .build()
  }

  private static int maxRowWidth(Sheet sheet) {
    int width = 0
    for (List<?> row : sheet) {
      width = Math.max(width, row?.size() ?: 0)
    }
    width
  }

  private static List<Object> normalizeRow(List<?> row, int width) {
    List<Object> normalized = new ArrayList<>(width)
    if (row != null) {
      normalized.addAll(row.subList(0, Math.min(width, row.size())))
    }
    while (normalized.size() < width) {
      normalized.add(null)
    }
    normalized
  }

  private static List<String> buildHeaderRow(Sheet sheet, boolean firstRowHasColumnNames, int width) {
    if (firstRowHasColumnNames) {
      return SpreadsheetUtil.normalizeHeaderNames(ListConverter.toStrings(sheet.remove(0)), width)
    }
    SpreadsheetUtil.createColumnNames(width)
  }

}
