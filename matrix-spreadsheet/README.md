[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-spreadsheet/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-spreadsheet)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-spreadsheet/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-spreadsheet)
# Matrix Spreadsheet
Spreadsheet import to a Matrix and Matrix export to a spreadsheet. 

This Groovy library enables you to import and export Excel and Libre/Open Office Calc spreadsheets.
It is heavily inspired by the [Spreadsheets](https://github.com/Alipsa/spreadsheets) library 
for [Renjin R](https://github.com/bedatadriven/renjin).

To use the latest released versions, add the following to your gradle build script:
```groovy
implementation 'org.apache.groovy:groovy:6.0.2'
implementation 'se.alipsa.matrix:matrix-core:3.9.0'
implementation 'se.alipsa.matrix:matrix-spreadsheet:2.5.0'
```
or if you use maven:
```xml
<dependencies>
  <dependency>
      <groupId>org.apache.groovy</groupId>
      <artifactId>groovy</artifactId>
      <version>6.0.2</version>
  </dependency>
  <dependency>
      <groupId>se.alipsa.matrix</groupId>
      <artifactId>matrix-core</artifactId>
      <version>3.9.0</version>
  </dependency>
  <dependency>
    <groupId>se.alipsa.matrix</groupId>
    <artifactId>matrix-spreadsheet</artifactId>
    <version>2.5.0</version>
  </dependency>
</dependencies>
```

### Development snapshots
The current development version is `3.0.0-SNAPSHOT` (built against `matrix-core 4.0.0-SNAPSHOT`, requiring Groovy 6).
It is not on Maven Central; to use it, publish both modules to your local Maven repository and add `mavenLocal()`:
```groovy
// from the matrix repository root, with JDK 21:
// ./gradlew :matrix-core:publishToMavenLocal :matrix-spreadsheet:publishToMavenLocal
implementation 'org.apache.groovy:groovy:6.0.2'
implementation 'se.alipsa.matrix:matrix-core:4.0.0-SNAPSHOT'
implementation 'se.alipsa.matrix:matrix-spreadsheet:3.0.0-SNAPSHOT'
```

## Import a spreadsheet
```groovy
import se.alipsa.matrix.spreadsheet.*
import se.alipsa.matrix.core.Matrix

Matrix table = SpreadsheetImporter.importSpreadsheet(file: "Book1.xlsx", endRow: 11, endCol: 4)
println(table.head(10))
```
The SpreadsheetImporter.importSpreadsheet method takes the following parameters:
- _file_ the filePath or the file object pointing to the Excel file
- _sheetName_ the name of the sheet to import, default is 'Sheet1'
- _startRow_ the starting row for the import (as you would see the row number in Excel), defaults to 1
- _endRow_ the last row to import
- _startCol_ the starting column name (A, B etc.) or column number (1, 2 etc.)
- _endCol_ the end column name (K, L etc) or column number (11, 12 etc.)
- _firstRowAsColNames_ whether the first row should be used for the names of each column, if false the column names will be c1, c2 etc. Defaults to true

Note: there are several overloaded versions of the importSpreadsheet method e.g taking a sheet index instead of a sheet name,
using column index instead of column name etc.

Header normalization: blank, missing or duplicate header cells never break the import. Blank headers get generated
names (`c1`, `c2`, ...) numbered relative to the selected range (a blank header at column C in a `B..D` selection is
named `c2`), and duplicates get unique suffixes so every column stays addressable by name. Explicit non-blank header
names are never renamed: generated names and duplicate suffixes skip names a real header already uses, so
`[x, x, x1]` becomes `x`, `x2`, `x1`.
Rows shorter than the requested column range are padded with nulls, and data after large blank gaps is retained.

Bounded reads: when an explicit `endRow` is given, reading stops as soon as the requested end row has been passed.
For ODS, blank rows inside the requested range are returned as null rows only when they lie between two populated
rows in that range (populated is judged within the selected columns); blank rows after the last populated row in
range — trailing padding or a gap before rows beyond `endRow` — are omitted. XLSX instead materializes blank rows
up to the last physical row within `endRow`: a row that has content only outside the selected columns still counts
as a physical row in XLSX and can produce trailing null rows there, while ODS ignores rows that have no values in
the selected columns. ODS returns an empty result for ranges starting after the last populated row in range; XLSX
does so only when no physical row exists in the range. When an ODS selection returns 0 rows, the matrix still has
`endColumn - startColumn + 1` columns named `c1`, `c2`, … (the same names XLSX uses for a 0-row result).

Whole-sheet imports auto-detect the last column from the first 10 rows. Pass an explicit `endCol` when a wider
row occurs later; blank rows within the imported range are preserved as rows of null values.

## Using Matrix.read() / matrix.write()

If `matrix-spreadsheet` is on the classpath, `.xlsx` and `.ods` files can be handled through the generic Matrix SPI:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetReadOptions
import se.alipsa.matrix.spreadsheet.SpreadsheetWriteOptions

Matrix auto = Matrix.read(new File('Book1.xlsx'))
Matrix subset = Matrix.read([sheetName: 'Sheet2', startRow: 6, endRow: 10, startColumn: 'AC', endColumn: 'BH'], new File('Book2.xlsx'))

auto.write(new File('copy.xlsx'))
auto.write([sheetName: 'Metrics', startPosition: 'B3'], new File('copy.xlsx'))

println Matrix.listReadOptions('xlsx')
println Matrix.listWriteOptions('ods')
println SpreadsheetReadOptions.describe()
println SpreadsheetWriteOptions.describe()
```

For offset exports such as `startPosition: 'B3'`, pass explicit `endRow` / `endColumn` values on read if you want just
that embedded table rather than the full used area of the sheet.

See [the Matrix package](https://github.com/Alipsa/matrix) for more information on what you can do with a Matrix.

If you need to import from a stream you must use the importer specific to the type of spreadsheet you are reading
(FExcelImporter or FOdsImporter respectively) e.g.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.fastexcel.FExcelImporter
import se.alipsa.matrix.spreadsheet.fastods.FOdsImporter

// Importing an excel spreadsheet
try (InputStream is = this.getClass().getResourceAsStream("/Book1.xlsx")) {
  Matrix table = FExcelImporter.create().importSpreadsheet(
      is, 'Sheet1', 1, 12, 'A', 'D', true
  )
  assert 3.0 == table[2, 0]
}

// importing an open document spreadsheet
try (InputStream is = this.getClass().getResourceAsStream("/Book1.ods")) {
  Matrix table = FOdsImporter.create().importSpreadsheet(
      is, 'Sheet1', 1, 12, 'A', 'D', true
  )
  assert "3.0" == table[2, 0]
}
```

## Export a spreadsheet

```groovy
import static se.alipsa.matrix.core.ListConverter.*
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetWriter
import java.time.format.DateTimeFormatter

def dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
def table = Matrix.builder().data(
        id: [null,2,3,4,-5],
        name: ['foo', 'bar', 'baz', 'bla', null],
        start: toLocalDates('2021-01-04', null, '2023-03-13', '2024-04-15', '2025-05-20'),
        end: toLocalDateTimes(dateFormat, '2021-02-04 12:01:22', '2022-03-12 13:14:15', '2023-04-13 15:16:17', null, '2025-06-20 17:18:19'),
        measure: [12.45, null, 14.11, 15.23, 10.99],
        active: [true, false, null, true, false]
    )
    .types(int, String, LocalDate, LocalDateTime, BigDecimal, Boolean)
    .build()
def file = File.createTempFile("matrix", ".xlsx")

// Export the Matrix to an excel file
SpreadsheetWriter.write(table, file)

// Export the Matrix starting at a specific cell
SpreadsheetWriter.write(table, file, "Metrics", "B3")
```

Mixed-value exports: `Object` columns (for example data imported from another workbook) are classified per cell on
export, so numbers, booleans and dates keep their cell representation instead of becoming text; numeric-looking
strings such as `'0012'` remain text. Explicitly typed columns keep their declared conversion.

Sheet names: significant whitespace is preserved exactly (`' Metrics '` stays `' Metrics '` and remains distinct
from `'Metrics'`), and XML-forbidden characters — control characters other than tab/newline/carriage return,
U+FFFE/U+FFFF and unpaired surrogate halves — are dropped from cell text, header text and sheet names for both
formats; complete surrogate pairs (emoji) are kept. Importer methods close the `InputStream` they are given.

## Export to multiple sheets

```groovy
import se.alipsa.matrix.spreadsheet.*

// get data from somewhere
Matrix revenuePerYearMonth = getRevenue() 
Matrix details = getSalesDetails()

SpreadsheetWriter.writeSheets(
    // The file extension (.xlsx or .ods) determines the type (Excel or Calc)
  file: new File("/some/path/sales.ods"),
  data: [revenuePerYearMonth, details],
  sheetNames: ['monthly', 'details']
)

// Export with per-sheet start positions (LinkedHashMap preserves order)
SpreadsheetWriter.writeSheets(
  data: [revenuePerYearMonth, details],
  file: new File("/some/path/sales.xlsx"),
  sheetNamesAndPositions: ['monthly': 'B2', 'details': 'D4']
)
```

## Inquire about spreadsheet content
The SpreadsheetReader is an autocloseable class that can help you find various information about the
content e.g. where certain rows and columns are located. Here's an example:
```groovy
import se.alipsa.matrix.spreadsheet.*

File spreadsheet = new File("/some/path/to/excel_or_ods_file")
try (SpreadsheetReader reader = SpreadsheetReader.Factory.create(spreadsheet)) {
  lastRow = reader.findLastRow(1)
  endCol = reader.findLastCol(1)
  // search For the first cell with the value 'Name' in sheet 1 in the A column:
  firstRow = reader.findRowNum(1, 'A', 'Name') 
}
```

See [the tests](https://github.com/Alipsa/matrix/tree/main/matrix-spreadsheet/src/test/groovy/spreadsheet) for more usage examples!

# Handling large files
Matrix-spreadsheet uses FastExcel for .xlsx import/export and FastOds (streaming) for .ods import/reading/export by default to keep memory usage low. If you have Excel sheets with more than 150,000 rows you might still encounter out of memory errors; if increasing RAM is not an option, consider exporting the content to CSV and use matrix-csv to import the data instead. Note that the FastExcel backend only supports .xlsx (not legacy .xls). Appending/replacing sheets in existing .xlsx files is supported via SpreadsheetWriter/FExcelAppender, and appending/replacing sheets in existing .ods files is supported via SpreadsheetWriter/FOdsAppender.

When appending or replacing, the requested sheet names are cleaned first (XML-forbidden characters are dropped, invalid characters replaced with a space, empty results fall back to `empty`, then truncated to 31 code units) and matched case-insensitively against the stored sheet names, retaining the stored spelling. Cleaning happens before matching, so e.g. a request for `'a' + U+0000 + 'b'` cleans to `ab` and replaces an existing `AB` sheet, while a request whose cleaned name matches nothing adds a new sheet and leaves all existing sheets untouched.

# Performance

Version 2.3.0 introduced significant ODS performance optimizations:

**ODS Read Performance (v2.3.0)**
- Medium files (50k rows × 12 columns): **1.43s** (70% faster than v2.2.0)
- Large files (900k+ rows Crime_Data): **53s** (80% faster than v2.2.0)

**Key Optimizations**
1. **Aalto StAX Parser**: Switched from JDK default to high-performance Aalto XML parser (10-30% faster)
2. **Type-aware Cell Parsing**: Optimized extractValue with switch dispatch and separate methods per type
3. **Adaptive Capacity**: Dynamic ArrayList sizing based on learned row width
4. **Null Object Pattern**: Eliminated profiling branch overhead for production use

**Benchmarking**

Run performance benchmarks:
```bash
./gradlew :matrix-spreadsheet:spreadsheetBenchmark --rerun-tasks
```

Enable ODS profiling (detailed timing breakdown):
```bash
./gradlew :matrix-spreadsheet:spreadsheetBenchmark -Dmatrix.spreadsheet.ods.profile=true
```

For more details on the optimizations, see `docs/fastexcel-analysis.md` and `docs/ods-optimization-opportunities.md`.

# Release version compatibility matrix
The following table illustrates the version compatibility of the matrix-spreadsheet and matrix-core

| Matrix spreadsheet |    Matrix core |
|-------------------:|---------------:|
|     3.0.0-SNAPSHOT | 4.0.0-SNAPSHOT |
|              2.5.0 |          3.9.0 |
|              2.4.0 |          3.7.1 |
|              2.3.0 |          3.4.1 |
|              2.2.0 | 3.2.0 -> 3.3.0 |
|              2.1.0 |          3.1.0 |
|              2.0.0 |          3.0.0 |
|     1.2.0 -> 1.2.1 |          2.3.0 |
|              1.1.0 |          2.2.0 |
|              1.0.3 | 2.0.0 -> 2.1.1 |
|              1.0.2 |          1.2.4 |
|              1.0.1 | 1.2.1 -> 1.2.3 |


# Third party libraries used
Note: only direct dependencies are listed below.

### Groovy
The environment this library is for. Note that there is no inclusion of Groovy in the jar leaving you free to use
any (modern) version of Groovy you prefer.
- URL: https://groovy-lang.org/
- License: Apache 2.0

### FastExcel
Used to handle Excel (.xlsx) import and export
- URL: https://github.com/dhatim/fastexcel
- License: Apache 2.0

### FastOds
Internal streaming ODS implementation bundled with matrix-spreadsheet (not an external dependency).
- URL: https://github.com/Alipsa/matrix (matrix-spreadsheet fastods package)
- License: MIT

### Matrix-core
Used to define the data format i.e. the result from an import or the data to export
- URL: https://github.com/Alipsa/matrix
- License: MIT

### matrix-core Logger
Uses the lightweight JDK System.Logger facade via matrix-core; no direct logging framework dependency.
