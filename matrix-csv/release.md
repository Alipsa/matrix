# Release history

## v3.0.0 (unreleased)
- Propagate raw `IOException` for export write, flush, and close failures instead of
  swallowing them in PrintWriter. Retain existing exception types for file-open,
  parent-directory, and supplied-printer failures and existing Java signatures
  without checked throws declarations; Java callers may catch `Exception`.
- Check directly supplied PrintWriter error flags, including sticky flags from earlier
  operations. PrintWriter instances wrapped inside another Writer cannot be
  checked and may still swallow errors. Caller-owned writers stay open; owned writers use try-with-resources
  and retain suppressed close failures. Keep encoding replacement behavior for
  malformed or unmappable characters.
- Validate export formats and file charsets before filesystem side effects.
  Reject decode-only charsets with `IllegalArgumentException` before directory
  creation or file truncation.
  Deprecated Writer/PrintWriter overloads now reject null/zero-column matrices
  with `IllegalArgumentException`; null file charsets fail before parent creation.
- Preserve padded headers and values in RFC4180 and Excel exports. Ordinary
  fluent/typed/SPI writes retain trimming by default; `trim(false)` disables it. Correct the README's whitespace contract and preset-ordering examples.
- Track explicit delimiters supplied through Groovy properties and named
  construction so they override TSV/TAB auto-detection and survive option-map
  round trips. Null property delimiters now fail immediately instead of later.
- Publish Commons Codec 1.23.0 as a direct runtime dependency. Verify compile/runtime
  selection for Gradle metadata, POM-only, and Maven consumers.
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.

## v2.5.0, 2026-09-22
- Derive URL and file matrix names through matrix-core's shared `SourceNameUtil`; behavior is
  unchanged except leading-dot filenames now retain their name.
- make `rfc4180()` preserve field whitespace and no longer ignore blank records on read, matching Commons CSV RFC4180
- reject ragged CSV records instead of silently padding or truncating header metadata, with normalized record positions and expected/actual column counts
- strip matching UTF-8, UTF-16LE, UTF-16BE, UTF-32LE, and UTF-32BE byte-order marks from byte-based reads
- preserve and flush caller-owned writers while preventing duplicate configured headers
- consistently use UTF-8 for deprecated file writes, independent of the JVM default charset
- improve URL-derived matrix names, duplicate-header mode normalization, and fallback matrix naming
- deprecate the inert read-side record-separator options while retaining compatibility
- retain the published whitespace and CRLF behavior of deprecated short-form methods; fluent builders remain the supported no-options API
- reject null `CsvReadOptions` and `CsvWriteOptions` arguments instead of silently applying defaults

## v2.4.0, 2026-06-18
- preserve column names when reading header-only CSV files through the fluent API and SPI
- use the default matrix name `matrix` for fluent string, reader, and stream reads unless explicitly overridden
- add fluent file/path charset support for `CsvWriter.write(matrix).charset(...).to(...)`
- refresh deprecated `CsvImporter` and `CsvExporter` migration guidance for the current `CsvReader` / `CsvWriter` APIs

## v2.3.0, 2026-03-26
- clean up deprecated `CsvImporter` dead code and suppress legacy enum naming violations without breaking backward compatibility
- fix remaining CodeNarc priority 2 issues across `matrix-csv`, including builder field naming and deprecated Reader charset documentation
- make the typed options API first-class through `CsvReadOptions` / `CsvWriteOptions` direct overloads, SPI normalization via `fromMap(...)`, and parity between direct and SPI usage
- correct the CSV format model so Excel and RFC4180 are no longer treated as the same preset
- make the write options contract explicit by supporting only observable write-time options and rejecting parse-only write settings at the typed/SPI boundary
- align Excel behavior with Apache Commons CSV semantics, including `QuoteMode.ALL_NON_NULL`, CRLF output, and missing-header support
- refresh the README, cookbook, and tutorial around `CsvReader`, `CsvWriter`, typed options, default behavior, and runtime option discovery

## v2.2.2, 2026-01-31
- deprecate CsvImporter and CsvExporter in favor of CsvReader and CsvWriter
- upgrade commons-csv from 1.14.0 to 1.14.1
- fix bug: empty CSV files now handled correctly (no more IndexOutOfBoundsException)
- fix typos in error messages ("extected" → "expected")
- add comprehensive test coverage for edge cases (empty CSV, header-only, single row/column, mismatched columns)
- add null validation to CsvExporter methods
- add GroovyDoc documentation to CsvImporter and CsvExporter classes and methods

## v2.2.1, 2025-07-10
- Add default value for CSV importer when importing from a file to make the api mirror the exporter.

## v2.2.0, 2025-06-03
- add CsvImporter.importCsv method from a url string
- add CsvImporter.importCsv method from a Path
- add CsvImporter.importCsv method from a Reader
- add release java version to pom

Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-csv/2.2.0/matrix-csv-2.2.0.jar)

## v2.1.0, 2025-04-01
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-csv/2.1.0/matrix-csv-2.1.0.jar)

- change package name from `se.alipsa.matrix.matrixcsv` to `se.alipsa.matrix.csv`
- upgrade commons-csv from 1.13.0 to 1.14.0

## v2.0.0, 2025-03-12
- Require JDK 21

## v1.1.0, 2025-01-08
- adapt to matrix-core 2.2.0

## v1.0.1, 2024-10-31
- adapt to matrix-core 2.0.0

## v1.0.0, 2023-05-18
- initial release
