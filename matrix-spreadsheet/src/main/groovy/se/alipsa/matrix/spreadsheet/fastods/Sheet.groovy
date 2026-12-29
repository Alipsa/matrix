package se.alipsa.matrix.spreadsheet.fastods

/**
 * Represents a single sheet in an ODS workbook as a named list of rows.
 */
class Sheet extends ArrayList<List<?>> {

  String name

  /**
   * The number of columns in the requested selection, or the width derived from the
   * widest row for unbounded column reads. Used by importers to normalize sparse rows.
   */
  int columnCount = -1

  String getName() {
    name
  }

  String getSheetName() {
    name
  }

  void setName(String name) {
    this.name = name
  }

  void setName(Integer name) {
    this.name = String.valueOf(name)
  }

  void setName(Number name) {
    this.name = String.valueOf(name.intValue())
  }

}
