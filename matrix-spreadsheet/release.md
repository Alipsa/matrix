# Release history

## v3.0.0 (unreleased)
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- fix ODS import of sparse rows: rows shorter than the requested column range are now padded with nulls instead of shrinking the schema or failing with `IllegalArgumentException`; an empty ODS selection now returns a matrix with the requested number of columns (generated `c1`, `c2`, … names) and 0 rows instead of 0 columns; blank or duplicate ODS headers are normalized the same way as XLSX (generated `c1`, `c2`, ... names for blank headers, relative to the selected range, and unique suffixes for duplicates)
- fix ODS reads after large blank-row gaps: data following more than 1000 repeated empty rows is no longer lost. Empty rows are tracked as a pending logical count; blank rows between two populated rows (within the selected columns) inside the requested range are materialized positionally as null rows, while blank rows after the last populated row in range (trailing padding, or gaps before rows beyond `endRow`) are omitted — for bounded and unbounded ODS reads alike, regardless of whether the file carries an explicit trailing blank-row element. Repeated blocks are clipped arithmetically and bounded ODS reads terminate as soon as the requested end row has been passed, without scanning later rows. (XLSX keeps its pre-existing behavior of materializing up to the last physical row within `endRow`, which can differ when later rows have content only outside the selected columns.) `findLastRow` uses a counting-only scan that checks all regular columns without materializing rows, so its memory stays bounded on wide sheets; `OdsDataReader` provides a default `processLastRow` implementation so existing custom `OdsDataReader` subclasses keep working without changes
- fix XLSX export of `Object` columns: values are now classified per cell (shared with the appender via `SpreadsheetWriteUtil`), so importing a workbook and writing it to a new file, an appended sheet, or a replacement sheet preserves numeric, Boolean and date cell types instead of turning everything into text; mixed columns get per-cell date styles so numeric values are not date-formatted; numeric-looking strings such as `'0012'` remain text. `FExcelExporter` is now statically compiled except for the FastExcel style calls that require dynamic dispatch
- one XML-forbidden-character policy across XLSX and ODS, for creation, append and replacement: every XML 1.0-forbidden character (control characters other than tab/newline/carriage return, U+FFFE/U+FFFF, and unpaired UTF-16 surrogates — lone surrogate halves that are not valid XML characters) is now dropped from cell text, header text and sheet names instead of corrupting the file; complete surrogate pairs (supplementary characters such as emoji) are kept. ODS no longer rejects such content with a raw `XMLStreamException`, and XLSX replacement no longer writes unreadable workbooks. Sheet names: cleaning happens before the `empty` fallback, truncation (31 code units, surrogate-safe) and the apostrophe boundary rule; U+0000 and U+0003 in sheet names are dropped instead of replaced with spaces, which changes returned names, duplicate-name suffixes and which existing sheet an append/replace request targets — cleaned and deduplicated requested names drive case-insensitive matching, so `'a' + U+0000 + 'b'` now targets `ab` (not `a b`) and `'x' + U+0001 + 'y'` targets `xy`. Whitespace-only names remain significant for this library's write/read round trip; Excel/LibreOffice acceptance of such names is unverified. Literal Excel escape-like text such as `_x0041_` is preserved as-is for the write/read round trip; Excel display interpretation is unchanged and outside this fix
- read ODS attribute-backed strings: cells with `office:value-type="string"` now return the stored `office:string-value` attribute (ODF 1.3 §19.911) when present, taking precedence over displayed paragraph text; paragraph/heading text remains the fallback when the attribute is absent
- read ODS sheet names exactly: significant whitespace in stored ODS sheet names is no longer trimmed away by the reader, enumerator or appender, so `' Metrics '` and `'Metrics'` remain distinct identities throughout the write/read round trip; importing by name or by numeric sheet position sets the matrix name to the exact stored name; replacing a spaced ODS sheet updates the existing table in place instead of adding a duplicate, and case-insensitive matching retains the stored spelling. ODS missing-sheet errors remain `FastOdsException` and XLSX missing-sheet errors remain `NoSuchElementException`. Whitespace-only sheet names round trip through this library for both formats; Excel/LibreOffice acceptance of such names is unverified
- normalize ODS headers like XLSX: duplicate ODS headers now get unique suffixes, and blank, null or whitespace ODS headers get generated names (`c1`, `c2`, ...) relative to the selected range instead of failing or hiding values; XLSX blank-header fallback names are now also relative to the selected range (a blank header at column C in a `B..D` selection is `c2`, previously `c3`). Explicit non-blank header names are never renamed: generated names and duplicate suffixes skip names that a real header already uses (`[x, x, x1]` becomes `x`, `x2`, `x1`). Callers that selected duplicate ODS headers by name or used absolute XLSX blank-header names in a subrange must use the new unique/relative names
- bounded imports stop at the requested end row: XLSX imports terminate row streaming once the requested range has been read (closing the parser and the input stream) instead of filtering a full-sheet stream (keeping XLSX's existing rule of materializing up to the last physical row within `endRow`). ODS imports terminate sheet processing as soon as the requested end row has been passed — later rows are never parsed or converted — and materialize blank rows inside the range only between populated rows in that range, omitting blank rows after the last populated in-range row. For ODS, ranges starting after the last populated row in range return an empty matrix with the requested columns and 0 rows; XLSX does so only when no physical row lies in the range. All importer methods that accept an `InputStream` close it before returning, for both formats

### Dependency updates
- org.dhatim:fastexcel / fastexcel-reader 0.20.2 -> 0.20.4
- org.codehaus.woodstox:stax2-api 4.3.0 -> 4.3.2
- commons-codec:commons-codec 1.19.0 -> 1.23.0
- commons-io:commons-io 2.20.0 -> 2.22.0
- org.apache.commons:commons-lang3 3.18.0 -> 3.22.0
- retained at current versions: com.fasterxml:aalto-xml 1.4.0, org.apache.commons:commons-compress 1.28.0

The stax2-api and Commons artifacts are now declared as direct runtime dependencies (not just catalog aliases) so the intended versions are carried by both the Gradle module metadata and the published Maven POM; fastexcel 0.20.4 alone would still resolve the old transitive versions. Verified with the module test suite plus an isolated consumer that resolves the locally published `3.0.0-SNAPSHOT` against `matrix-core 4.0.0-SNAPSHOT` and Groovy 6.0.2 through Gradle metadata, POM-only metadata and plain Maven, and runs an XLSX/ODS read/write/append smoke flow (see `src/test/consumer/verify.sh`). No security fix is claimed: no applicable advisory was identified for the updated dependency paths.

### Test Coverage
- 229 tests passing in the ordinary suite, 232 with `-PrunSlowTests=true` (includes the three large-file tests), plus the isolated published-consumer verification

## v2.5.0, 2026-09-22

### Bug Fixes
- fix XLSX import of blank or missing header cells; generated column names are used and blank rows inside the imported range are preserved
- fix XLSX last-row detection and sparse cell access, including row lookup on sheets with blank rows
- normalize Date, SQL Date/Time, ZonedDateTime, and OffsetDateTime writes across XLSX and ODS; ODS now accepts offset date-values
- append/replace now matches existing XLSX and ODS sheet names case-insensitively and returns the existing spelling
- fix XLSX append for namespace-prefixed workbook XML, absolute relationship targets, non-numeric relationship ids, and stale calcChain entries
- fix ODS import merging cell annotations into cell values and robustly read short mimetype streams
- report empty sheets clearly through the spreadsheet SPI instead of producing invalid auto-detected bounds
- fix ODS append nesting new sheets inside an existing sheet that carries table-local named expressions (LibreOffice-written files); new tables are only inserted before document-level named expressions
- document the 10-row auto-detection limit and make omitted firstRowAsColNames default to true for multi-sheet imports
- XLSX date styles are applied per column and time-format detection recognizes single-letter hour and seconds markers
- preserve XLSX midnight dates for locale-prefixed and color-prefixed date formats
- fix XLSX date-format detection for quoted literals: a numeric cell formatted with quoted text (e.g. `yyyy-mm-dd "status"`) is now imported as a date instead of a raw serial number
- generated header names are uniquified and null sheet-position maps use matrix names
- preserve ODS heading text (`text:h`) and accept offset-only ODS date values
- parse cached XLSX formula numbers exactly using their locale-invariant OOXML representation; locale- or grouping-formatted values such as `1234,5` and `1,234.5` are retained as text
- SPI `firstRowAsColNames` parsing is now strict: `false` is false and non-Boolean/non-`true`/`false` values are rejected.

### Test Coverage
- 170 tests passing (173 with `-PrunSlowTests=true`)

## v2.4.1, 2026-07-07

### Bug Fixes
- fix XLSX append/replace of date values in existing workbooks by writing numeric Excel date serials with date styles instead of unsupported `t="d"` cells
- fix XLSX append/replace for Excel-generated workbooks whose copied worksheet formatting uses vendor-namespaced attributes such as `x14ac:dyDescent`
- fix `ValueExtractor.getInt()` and `getLong()` for spreadsheet numeric cells returned as `BigDecimal` values such as `42.00`
- fix `ValueExtractor.getInt()`/`getLong()` precision loss for numbers beyond double precision; out-of-range values now throw `ArithmeticException` instead of returning a truncated result

### Dependency updates
- com.fasterxml:aalto-xml 1.3.4 -> 1.4.0
- org.dhatim:fastexcel / fastexcel-reader 0.20.0 -> 0.20.2
- com.github.javaparser:javaparser-core 3.28.0 -> 3.28.2

### Test Coverage
- add regression tests for appended XLSX date cells and `BigDecimal` integer/long extraction (136 tests passing)

## v2.4.0, 2026-05-05
**Refactoring, code quality, and usability improvements**

### Breaking Changes
- rename `ValueExtractor.getDouble()` to `getBigDecimal()` and update all subclasses (`FExcelValueExtractor`) accordingly

### New Features
- add whole-sheet convenience imports with auto-detected dimensions: `SpreadsheetImporter.importSpreadsheet(file, sheetNumber)` and `importSpreadsheet(file, sheetName)`
- add `File`-accepting overloads to `SpreadsheetImporter` matching `SpreadsheetWriter`'s API shape

### Bug Fixes
- remove dead I/O and wasted workbook allocation in `FExcelExporter.exportExcel` when target file already exists
- replace undeclared `commons-io` transitive dependency in `FOdsImporter` with Groovy's native `is.bytes`
- improve error messages when a named sheet does not exist (names the missing sheet instead of generic "No value present")
- standardise rounding mode in `TableUtil.round` to `HALF_EVEN` (banker's rounding) across all numeric column types

### Code Quality
- add class-level GroovyDoc and fix `@param` mismatches in `SpreadsheetImporter`
- add GroovyDoc to `SpreadsheetWriter.writeSheets(Map)`
- fix stale/misleading GroovyDoc on `FExcelExporter.exportExcel` overloads
- make `SpreadsheetImporter.validateNotNull` private
- add `@CompileStatic` to `ValueExtractor`
- replace generic `Exception` throws in `FileUtil` with `SpreadsheetImportException`
- document why `FExcelExporter` cannot use `@CompileStatic` (fastexcel internal `GenericStyleSetter` access)

### Test Coverage
- 135 tests passing (up from 105 in v2.3.0)

## v2.3.0, 2026-01-31
**Major architectural refactoring with significant performance improvements**

### Breaking Changes
- removed POI and SODS implementations - FastExcel is now the single XLSX backend, FastOds is the single ODS backend
- removed ExcelImplementation and OdsImplementation enums - no implementation selection needed
- explicitly reject legacy .xls files (XLSX only)
- deprecated SpreadsheetExporter in favor of SpreadsheetWriter

### New Features
- add append/replace support for existing XLSX and ODS files (preserves sheets and metadata)
- add flexible start position support when writing data (e.g., write to cell B5)
- add map-based multi-sheet API: `writeSheets(Map<String, Position>)`
- add new ODS streaming writer/appender with table attributes/column reuse for styling
- add profiling support for ODS operations via `-Dmatrix.spreadsheet.ods.profile=true`
- XLSX append now inherits sheetFormatPr, column widths, page margins, and fixes relId collisions
- add comprehensive sheet name sanitization with automatic de-duplication

### Performance Improvements
- ODS read performance: 65-80% faster (medium files: 4.86s → 1.43s, large files: 262s → 53s)
- switched to Aalto StAX parser for 64% speedup
- adaptive row capacity sizing to minimize ArrayList resizing
- type-aware value extraction with switch dispatch
- optimized trailing empty row detection
- Null Object pattern for profiling eliminates branching overhead (~14% improvement)

### Bug Fixes
- fix missing return statement in ValueExtractor.getDouble() (percentage parsing)
- fix 1-based sheet indexing consistency across all importers
- fix sheet name collision prevention (sanitization could cause silent data loss)
- fix invalid sheet number handling in URL imports
- fix null row guards in FExcelReader
- fix percentage parsing to be locale-independent
- fix race condition in SpreadsheetExporter static field sharing

### Code Quality
- add column count validation to all write methods
- add robust cleanup for temp files and XML stream resources
- add XXE protection with hardened XML parsing
- replace 15+ println statements with proper logging
- remove ~500 lines of dead code (POI, SODS implementations)
- extract duplicate header building logic (DRY improvements)
- comprehensive test coverage: 79.74% (105 tests passing)
- add benchmarking suite for performance validation

### Dependencies
- remove org.apache.poi:poi and org.apache.poi:poi-ooxml
- remove com.github.miachm.sods:SODS
- remove org.apache.logging.log4j:log4j-api (migrated to matrix-core Logger)
- add com.fasterxml:aalto-xml 1.3.4 (high-performance StAX parser)
- upgrade com.github.javaparser:javaparser-core [3.26.4 -> 3.27.0]
- migrate from log4j to matrix-core Logger (supports slf4j if present, otherwise System.out/err)

## v2.2.1, 2025-07-19
- Upgrade dependencies
    - com.github.javaparser:javaparser-core [3.26.4 -> 3.27.0]
    - org.apache.logging.log4j:log4j-api [2.24.3 -> 2.25.1]
- Remove log4j impl and just use log4j api (it's a library should not have logging implementations).

Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-spreadsheet/2.2.1/matrix-spreadsheet-2.2.1.jar)

## v2.2.0, 2025-05-29
- upgrade poi 5.4.0 -> 5.4.1
- getOrDefault() behaves oddly so switched to get() and elvis operator
- overload additional import options to SpreadsheetImporter to allow for more flexible import
- add importOds and importExcel method to SpreadsheetImporter to handle import from a URL
- upgrade SODS 1.6.7 -> 1.6.8
- Upgrade fastExcel 0.18.4 -> 0.19.0
- Fix groovydoc generation by using the groovydoc ant task to generate the docs (to be able to set javaVersion).
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-spreadsheet/2.2.0/matrix-spreadsheet-2.2.0.jar)

## v2.1.0, 2025-03-26
- Add several new import options (for file, input streams and URL)
- Add alternative excel implementation based on fastexcel to be able to handle very large Excel files
- Add home-brewed fast ods import option to be able to handle very large ods files
- Change methods from static to instance methods iand introduce a new Importer interface for consistency

## v2.0.0, 2025-03-12
- Require JDK 21

## v1.2.1, 2025-01-17
- Fix ODS import for Percentage and Currency columns by converting them to Doubles
- ExcelImporter now returns a LocalDate if no time info was specified to align with OdsImporter behavior 

## v1.2.0, 2025-01-16
- Default to 1:st sheet instead of 'Sheet1' if no sheet is given
- Change check for sheet param to detect Number instead of integer
- Breaking change: Change importOds to fetch as object instead of as string
- Upgrade POI 5.3.0 -> 5.4.0

## v1.1.0, 2025-01-08
- clarify which sheet we are on when trying to read outside boundaries
- change base package name to se.alipsa.matrix.spreadsheet
- adopt to matrix-core 2.2.0

## v1.0.3, 2024-10-31
- Add import ODS and XLSX from an InputStream
- Add import multiple sheets from an InputStream for both ods and xlsx
- fix bug when firstRowAsColumnNames is false (was off by one)
- adapt to matrix-core 2.0.0

## v1.0.2, 2024-07-07
- Consistently use index starting with 1 in the user api

## v1.0.1, 2023-11-21
- Change index of the SpreadsheetImporter to start with 1
- Name the imported Matrix after the sheet name

## v1.0.0, 2023-05-18
- initial version
