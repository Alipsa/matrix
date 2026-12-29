package se.alipsa.matrix.spreadsheet.fastods

import static se.alipsa.matrix.spreadsheet.fastods.OdsXmlUtil.TABLE_URN

import se.alipsa.matrix.spreadsheet.FileUtil
import se.alipsa.matrix.spreadsheet.SpreadsheetReader
import se.alipsa.matrix.spreadsheet.SpreadsheetUtil
import se.alipsa.matrix.spreadsheet.XmlSecurityUtil
import se.alipsa.matrix.spreadsheet.fastods.reader.OdsDataReader
import se.alipsa.matrix.spreadsheet.fastods.reader.Uncompressor

import javax.xml.stream.XMLStreamReader

/**
 * Extract various information from a Calc (ods) file using fastods streaming.
 */
class FOdsReader implements SpreadsheetReader {

  private static final int NOT_FOUND = -1
  private static final int ROWS_TO_SCAN = SpreadsheetReader.Factory.AUTO_DETECT_ROWS_TO_SCAN
  private final File odsFile
  private final OdsDataReader reader
  private List<String> sheetNamesCache

  FOdsReader(File odsFile) {
    this(odsFile, OdsDataReader.create())
  }

  FOdsReader(File odsFile, OdsDataReader reader) {
    this.odsFile = odsFile
    this.reader = reader
  }

  FOdsReader(String filePath) {
    this(FileUtil.checkFilePath(filePath))
  }

  @Override
  int findRowNum(int sheetNumber, int colNumber, String content) throws IOException {
    Sheet sheet = readSheet(sheetNumber, 1, Integer.MAX_VALUE, colNumber, colNumber)
    return findRowNum(sheet, content)
  }

  @Override
  int findRowNum(int sheetNumber, String colName, String content) throws IOException {
    return findRowNum(sheetNumber, SpreadsheetUtil.asColumnNumber(colName), content)
  }

  @Override
  int findRowNum(String sheetName, String colName, String content) throws IOException {
    return findRowNum(sheetName, SpreadsheetUtil.asColumnNumber(colName), content)
  }

  @Override
  int findRowNum(String sheetName, int colNumber, String content) throws IOException {
    Sheet sheet = readSheet(sheetName, 1, Integer.MAX_VALUE, colNumber, colNumber)
    return findRowNum(sheet, content)
  }

  private static int findRowNum(Sheet sheet, String content) {
    if (sheet == null) {
      return NOT_FOUND
    }
    for (int rowIdx = 0; rowIdx < sheet.size(); rowIdx++) {
      List<?> row = sheet.get(rowIdx)
      Object value = row != null && !row.isEmpty() ? row.get(0) : null
      if (content == asString(value)) {
        return rowIdx + 1
      }
    }
    return NOT_FOUND
  }

  @Override
  int findColNum(int sheetNumber, int rowNumber, String content) throws IOException {
    Sheet sheet = readSheet(sheetNumber, rowNumber, rowNumber, 1, Integer.MAX_VALUE)
    return findColNum(sheet, content)
  }

  @Override
  int findColNum(String sheetName, int rowNumber, String content) throws IOException {
    Sheet sheet = readSheet(sheetName, rowNumber, rowNumber, 1, Integer.MAX_VALUE)
    return findColNum(sheet, content)
  }

  private static int findColNum(Sheet sheet, String content) {
    if (sheet == null || sheet.isEmpty()) {
      return NOT_FOUND
    }
    List<?> row = sheet.get(0)
    if (row == null) {
      return NOT_FOUND
    }
    for (int colIdx = 0; colIdx < row.size(); colIdx++) {
      if (content == asString(row.get(colIdx))) {
        return colIdx + 1
      }
    }
    return NOT_FOUND
  }

  @Override
  int findLastRow(int sheetNum) {
    // Scan all columns: a row with content in any column counts, even if column A is empty
    Sheet sheet = readSheet(sheetNum, 1, Integer.MAX_VALUE, 1, Integer.MAX_VALUE)
    return sheet?.size() ?: 0
  }

  @Override
  int findLastRow(String sheetName) {
    // Scan all columns: a row with content in any column counts, even if column A is empty
    Sheet sheet = readSheet(sheetName, 1, Integer.MAX_VALUE, 1, Integer.MAX_VALUE)
    return sheet?.size() ?: 0
  }

  @Override
  int findLastCol(int sheetNum) {
    Sheet sheet = readSheet(sheetNum, 1, ROWS_TO_SCAN, 1, Integer.MAX_VALUE)
    return findLastCol(sheet)
  }

  @Override
  int findLastCol(String sheetName) {
    Sheet sheet = readSheet(sheetName, 1, ROWS_TO_SCAN, 1, Integer.MAX_VALUE)
    return findLastCol(sheet)
  }

  private static int findLastCol(Sheet sheet) {
    if (sheet == null || sheet.isEmpty()) {
      return 0
    }
    int rowsToScan = Math.min(ROWS_TO_SCAN, sheet.size())
    int maxCol = 0
    for (int rowIdx = 0; rowIdx < rowsToScan; rowIdx++) {
      List<?> row = sheet.get(rowIdx)
      if (row == null || row.isEmpty()) {
        continue
      }
      maxCol = Math.max(maxCol, lastNonNullIndex(row))
    }
    return maxCol
  }

  private static int lastNonNullIndex(List<?> row) {
    for (int colIdx = row.size() - 1; colIdx >= 0; colIdx--) {
      if (row.get(colIdx) != null) {
        return colIdx + 1
      }
    }
    return 0
  }

  @Override
  List<String> getSheetNames() throws IOException {
    if (sheetNamesCache == null) {
      sheetNamesCache = readSheetNames()
    }
    return new ArrayList<>(sheetNamesCache)
  }

  @SuppressWarnings('NestedBlockDepth')
  private List<String> readSheetNames() {
    List<String> names = []
    XMLStreamReader xmlReader = null
    try (InputStream is = new FileInputStream(odsFile); Uncompressor unc = new Uncompressor(is)) {
      String entry = unc.nextFile()
      while (entry != null) {
        if (entry == 'content.xml') {
          xmlReader = XmlSecurityUtil.newSecureInputFactory().createXMLStreamReader(unc.getInputStream())
          while (xmlReader.hasNext()) {
            xmlReader.next()
            if (xmlReader.isStartElement() && xmlReader.localName == 'table') {
              String name = xmlReader.getAttributeValue(TABLE_URN, 'name')
              if (name != null) {
                names.add(name)
              }
            }
          }
          break
        }
        entry = unc.nextFile()
      }
    } finally {
      if (xmlReader != null) {
        xmlReader.close()
      }
    }
    return names
  }

  private Sheet readSheet(Object sheetId, int startRow, int endRow, int startCol, int endCol) {
    try (InputStream is = new FileInputStream(odsFile)) {
      return reader.readOds(is, sheetId, startRow, endRow, startCol, endCol)
    }
  }

  private static String asString(Object value) {
    value == null ? null : String.valueOf(value)
  }

  @Override
  void close() throws IOException {
    sheetNamesCache = null
  }

}
