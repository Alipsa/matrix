[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-csv/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-csv)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-csv/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-csv)
# matrix-csv

CSV, TSV, and TAB-delimited read/write support for Matrix.

## At A Glance

- read delimited text from `File`, `Path`, `URL`, `InputStream`, `Reader`, and `String`
- write delimited text to `File`, `Path`, `Writer`, and `String`
- support `.csv`, `.tsv`, and `.tab` through both direct APIs and the generic Matrix SPI
- use `CsvReader` / `CsvWriter` for the direct API
- use `Matrix.read(...)` / `matrix.write(...)` for SPI-based loading and saving
- inspect runtime options with `Matrix.listReadOptions('csv')`, `Matrix.listWriteOptions('csv')`, `CsvReadOptions.describe()`, and `CsvWriteOptions.describe()`

## Getting Started

Versions below are examples. If you use multiple Matrix modules, prefer the Matrix BOM.

```groovy
dependencies {
  implementation platform("se.alipsa.matrix:matrix-bom:2.6.0")
  implementation "se.alipsa.matrix:matrix-core"
  implementation "se.alipsa.matrix:matrix-csv"
}
```

## API Surface

Direct API entry points:

- `CsvReader.read()` for the fluent read API
- `CsvReader.read(source, CsvReadOptions)` and `CsvReader.readString(content, CsvReadOptions)` for typed read options
- `CsvWriter.write(matrix)` for the fluent write API
- `CsvWriter.write(matrix, target, CsvWriteOptions)` and `CsvWriter.writeString(matrix, CsvWriteOptions)` for typed write options
- `CsvReadOptions` and `CsvWriteOptions` for explicit configuration objects

Generic Matrix SPI entry points:

- `Matrix.read(new File('data.csv'))`
- `Matrix.read(new File('data.tsv'))`
- `matrix.write(new File('copy.csv'))`
- `matrix.write([delimiter: ';'], new File('copy.csv'))`
- `Matrix.listReadOptions('csv')`
- `Matrix.listWriteOptions('csv')`
- `CsvReadOptions.describe()`
- `CsvWriteOptions.describe()`

Runtime option discovery:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.csv.CsvReadOptions
import se.alipsa.matrix.csv.CsvWriteOptions

println Matrix.listReadOptions('csv')
println Matrix.listWriteOptions('csv')
println CsvReadOptions.describe()
println CsvWriteOptions.describe()
```

## Default Behavior

Read defaults:

- delimiter defaults to `,`
- quote defaults to `"`
- `trim(true)`, `ignoreEmptyLines(true)`, and `firstRowAsHeader(true)` are enabled by default
- `ignoreSurroundingSpaces(true)` is enabled by default except when the `excel()` preset is applied
- charset defaults to UTF-8 for byte-based sources (`File`, `Path`, `URL`, `InputStream`)
- matching UTF-8, UTF-16LE, UTF-16BE, UTF-32LE, and UTF-32BE byte-order marks are stripped from byte-based sources; plain UTF-16 and UTF-32 retain their BOMs for byte-order detection
- charset has no effect for `Reader` or `String` content because characters are already decoded
- matrix naming precedence is `CsvReadOptions.tableName(...)`, then a source-derived name for `File`/`Path`/`URL`, then the fallback name `matrix` for `InputStream`/`Reader`/`String`
- URL-derived names use the decoded path without query or fragment data and preserve literal `+`; malformed URLs fall back to a best-effort undecoded path
- `.tsv` and `.tab` file names auto-select tab delimiters for typed direct reads and SPI reads unless the delimiter was explicitly configured

Write defaults:

- delimiter defaults to `,`
- quote defaults to `"`
- header output is enabled by default
- charset defaults to UTF-8 for file/path targets
- fluent writes can set file/path encoding with `charset(...)`
- `.tsv` and `.tab` targets auto-select tab delimiters for typed direct writes and SPI writes unless the delimiter was explicitly configured

Preset behavior:

- `excel()` applies Apache Excel semantics: CRLF and `QuoteMode.ALL_NON_NULL` on writes, `allowMissingColumnNames(true)`, `trim(false)` on reads and writes, and read-side `ignoreEmptyLines(false)`, `ignoreSurroundingSpaces(false)`
- `rfc4180()` preserves field whitespace, reports blank records as ragged records when reading, and applies CRLF on writes
- `tsv()` applies `delimiter('\t')`

Presets replace the entire format configuration, so call a preset before overriding individual options.

## Fluent Read API

The fluent API is the primary direct API for CSV reads.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.csv.CsvReader

Matrix fromFile = CsvReader.read().from(new File('data.csv'))

Matrix semicolon = CsvReader.read()
    .delimiter(';')
    .from(new File('sales.csv'))

Matrix noHeader = CsvReader.read()
    .firstRowAsHeader(false)
    .fromString("1,Alice,100.00\n2,Bob,200.00\n")

Matrix typed = CsvReader.read()
    .types(Integer, String, BigDecimal)
    .fromString("id,name,amount\n1,Alice,100.00\n2,Bob,200.00\n")

Matrix explicitColumns = CsvReader.read()
    .columns(id: Integer, name: String, amount: BigDecimal)
    .fromString("1,Alice,100.00\n2,Bob,200.00\n")

Matrix excel = CsvReader.read()
    .excel()
    .from(new File('report.csv'))

Matrix tsv = CsvReader.read()
    .tsv()
    .from(new File('report.tsv'))
```

Useful read-only fluent methods:

- `commentMarker(...)`
- `trim(...)`
- `ignoreEmptyLines(...)`
- `ignoreSurroundingSpaces(...)`
- `firstRowAsHeader(...)`
- `header(...)`
- `charset(...)`
- `matrixName(...)`
- `types(...)`
- `columns(...)`
- `dateTimeFormat(...)`
- `numberFormat(...)`

## Fluent Write API

The fluent API is the primary direct API for CSV writes.

```groovy
import se.alipsa.matrix.csv.CsvWriter

CsvWriter.write(matrix).to(new File('copy.csv'))

String csv = CsvWriter.write(matrix).asString()

CsvWriter.write(matrix)
    .delimiter(';')
    .to(new File('copy.csv'))

CsvWriter.write(matrix)
    .withHeader(false)
    .to(new File('data-no-header.csv'))

CsvWriter.write(matrix)
    .charset('ISO-8859-1')
    .to(new File('latin1.csv'))

CsvWriter.write(matrix)
    .excel()
    .to(new File('report.csv'))

CsvWriter.write(matrix)
    .tsv()
    .to(new File('report.tsv'))
```

Supported write-time fluent configuration is intentionally limited to options with observable write behavior:

- `delimiter(...)`
- `quoteCharacter(...)`
- `escapeCharacter(...)`
- `nullString(...)`
- `recordSeparator(...)`
- `charset(...)`
- `trim(...)` (default: `true`; trims field values and headers)
- `withHeader(...)`
- preset helpers such as `excel()`, `tsv()`, and `rfc4180()`

Fluent, typed, and SPI writes trim field values and headers by default.
Use `trim(false)` (or the SPI option `trim: false`) to preserve whitespace.
The `excel()` and `rfc4180()` presets also disable trimming; a later preset
replaces earlier format settings, while individual overrides affect one setting.
`ignoreEmptyLines` and `ignoreSurroundingSpaces` remain parse-only options.

```groovy
def padded = Matrix.builder().columnNames([' name ']).rows([[' Alice ']]).build()
String preservedLf = CsvWriter.write(padded).trim(false).asString()
String typedLf = CsvWriter.writeString(padded, new CsvWriteOptions().trim(false))
assert preservedLf == typedLf
String preserved = CsvWriter.write(padded).rfc4180().asString()
assert CsvReader.read().rfc4180().fromString(preserved).row(0) == [' Alice ']

// A later preset replaces format settings; an individual override does not.
String trimmedTsv = CsvWriter.write(padded).rfc4180().tsv().asString()
String preservedSemicolon = CsvWriter.write(padded).excel().delimiter(';').asString()
```

## Explicit delimiters on TSV/TAB files

Property assignment, named construction, fluent methods, and option maps all
mark a delimiter as explicit. Null delimiter assignment now fails immediately
with `IllegalArgumentException`. Untouched options still auto-select tab for
`.tsv` and `.tab` files. An explicit comma wins even though it is the default:

```groovy
def options = new CsvWriteOptions(delimiter: ',' as Character)
File file = new File('comma-separated.tsv')
CsvWriter.write(matrix, file, options)
def readOptions = new CsvReadOptions()
readOptions.delimiter = ',' as Character
Matrix restored = CsvReader.read(file, readOptions)
```

## Typed Options API

`CsvReadOptions` and `CsvWriteOptions` are the secondary direct API when you want an explicit config object instead of chaining calls.

### Typed Reads

```groovy
import org.apache.commons.csv.DuplicateHeaderMode
import se.alipsa.matrix.csv.CsvReadOptions
import se.alipsa.matrix.csv.CsvReader

CsvReadOptions readOptions = new CsvReadOptions()
    .delimiter(';')
    .charset('ISO-8859-1')
    .tableName('sales')
    .types([Integer, String, BigDecimal])
    .duplicateHeaderMode(DuplicateHeaderMode.ALLOW_ALL)

def matrix = CsvReader.read(new File('sales.csv'), readOptions)
```

Supported typed read options cover:

- delimiter, quote, escape, comment marker
- explicit header or `firstRowAsHeader(...)`
- charset, table name, types, date/time pattern, and number format
- trim / empty-line / surrounding-space handling
- `nullString(...)` and `duplicateHeaderMode(...)`

Source-specific behavior:

- charset only affects `File`, `Path`, `URL`, and `InputStream`
- charset is ignored for `Reader` and `String`
- `tableName(...)` overrides source-derived names
- read-side `recordSeparator` settings are deprecated, accepted for compatibility, and inert; Commons CSV recognizes CR, LF, and CRLF automatically

Duplicate-header mode names are case-insensitive and ignore surrounding whitespace. In dynamic Groovy, uncast `duplicateHeaderMode(null)` selects the String overload and throws `IllegalArgumentException`; only an explicitly typed `(DuplicateHeaderMode) null` uses the `ALLOW_EMPTY` default.

### Typed Writes

```groovy
import se.alipsa.matrix.csv.CsvWriteOptions
import se.alipsa.matrix.csv.CsvWriter

CsvWriteOptions writeOptions = new CsvWriteOptions()
    .delimiter(';')
    .escape('\\')
    .nullString('NULL')
    .withHeader(true)
    .recordSeparator('\r\n')

CsvWriter.write(matrix, new File('sales.csv'), writeOptions)
String csv = CsvWriter.writeString(matrix, writeOptions)
```

Supported typed write options are:

- `delimiter(...)`
- `quote(...)`
- `escape(...)`
- `trim(...)` (default: `true`; trims field values and headers)
- `withHeader(...)`
- `charset(...)`
- `recordSeparator(...)`
- `nullString(...)`

Parse-only write keys such as `ignoreEmptyLines`, `ignoreSurroundingSpaces`, and `commentMarker` are rejected at the typed/SPI boundary instead of being silently ignored.

### `toMap()` / `fromMap(...)`

Typed options can be normalized at the SPI boundary or persisted in application config:

```groovy
import se.alipsa.matrix.csv.CsvReadOptions
import se.alipsa.matrix.csv.CsvWriteOptions

CsvReadOptions readOptions = CsvReadOptions.fromMap([
    delimiter          : ';',
    charset            : 'ISO-8859-1',
    duplicateHeaderMode: 'ALLOW_ALL'
])

CsvWriteOptions writeOptions = CsvWriteOptions.fromMap([
    delimiter      : ';',
    escape         : '\\',
    nullString     : 'NULL',
    recordSeparator: '\r\n'
])

println readOptions.toMap()
println writeOptions.toMap()
```

`fromMap(...)` normalizes case-insensitive keys and keeps direct typed calls aligned with SPI behavior. The legacy read-side `recordSeparator` key remains accepted but is deprecated and has no effect; `toMap()` omits it so serialization agrees with option discovery.

## Matrix SPI / Map-Based Usage

If `matrix-csv` is on the classpath, the provider is registered automatically for `.csv`, `.tsv`, and `.tab`.

```groovy
import se.alipsa.matrix.core.Matrix

Matrix csv = Matrix.read(new File('data.csv'))
Matrix tsv = Matrix.read(new File('data.tsv'))
Matrix renamed = Matrix.read([tableName: 'sales'], new File('sales.csv'))

csv.write(new File('copy.csv'))
csv.write([delimiter: ';', nullString: 'NULL'], new File('copy.csv'))
csv.write([withHeader: false], new File('copy-no-header.csv'))
```

Named-argument direct reads are also available in Groovy:

```groovy
import se.alipsa.matrix.csv.CsvReader

def matrix = CsvReader.read(
    delimiter: ';',
    trim: true,
    ignoreEmptyLines: true,
    new File('sales.csv')
)
```

## Deprecated Apache `CSVFormat` API

Legacy overloads that accept Apache Commons CSV `CSVFormat` directly still exist for compatibility, but they are deprecated. Prefer the fluent API or typed options API:

```groovy
// Deprecated
// Matrix matrix = CsvReader.read(file, csvFormat)

// Recommended
def matrix = CsvReader.read().delimiter(';').from(file)
```

Deprecated short forms intentionally preserve their published Commons CSV defaults. This differs from the supported fluent and typed defaults:

| Operation | Whitespace | Record separator |
|-----------|------------|------------------|
| Deprecated `CsvReader.read(file)` | Commons CSV default; no trimming | Not applicable |
| Fluent `CsvReader.read().from(file)` | Trims values and surrounding spaces | Not applicable |
| Deprecated `CsvWriter.write(matrix, file)` | Preserves field whitespace | CRLF |
| Fluent `CsvWriter.write(matrix).to(file)` | Trims fields and headers | LF |
| Typed/SPI writes | Trim fields and headers by default; `trim(false)` preserves whitespace | LF by default |
| Fluent `excel()` / `rfc4180()` writes | Preserve field whitespace | CRLF |

Typed options must be non-null. Dynamic Groovy calls such as `CsvReader.read(file, null)` remain ambiguous because the typed-options and deprecated `CSVFormat` overloads have the same arity; use the fluent no-options forms instead.

Fluent and typed readers reject rows whose width differs from the parsed or configured header. The `IllegalArgumentException` identifies the normalized source-record position and includes expected and actual column counts. Deprecated readers already rejected ragged records, but now use the same message format.

File writes validate the Matrix, complete format, and non-null file charset
before creating directories or opening/truncating the target. Validation
failures throw `IllegalArgumentException`. Null and zero-column matrices are
rejected consistently, including deprecated Writer/PrintWriter overloads;
header-only matrices remain valid. An I/O failure during record emission can
still leave a partially written file; exports do not provide atomic replacement.

Open, write, flush, and close failures propagate as raw `IOException`, including
failures previously swallowed by internally used `PrintWriter`s. Existing file-open,
parent-directory creation, and caller-supplied `CSVPrinter` failures retain their
exception types. When closing an internally opened writer after another failure,
the close failure is attached to the original exception as suppressed.
The public write methods retain their existing signatures without checked
`throws IOException` declarations. Groovy callers can catch `IOException`.
Java callers must catch `Exception` and inspect its type:

```java
try {
  CsvWriter.write(matrix).to(file);
} catch (Exception failure) {
  if (failure instanceof IOException) {
    // Handle the I/O failure (including suppressed close exceptions).
  } else {
    throw new RuntimeException(failure);
  }
}
```

A directly supplied `PrintWriter` is checked after flushing. Its error flag is sticky,
so an export also fails if the writer already reported an error before the
export. The exception says the failure may predate this export. The original
underlying exception is unavailable through PrintWriter and is not fabricated.
A `PrintWriter` hidden inside another `Writer`, such as
`new BufferedWriter(new PrintWriter(destination))`, cannot be inspected and may
still swallow failures. Supply the `PrintWriter` directly or use a `Writer` that
propagates exceptions when failure detection is required.

All internally opened file writers preserve the established encoding replacement
policy. Malformed input, such as an unpaired UTF-16 high surrogate, is replaced
when writing UTF-8; a Euro sign written with ISO-8859-1 is also replaced (normally
with `?`). Actual stream I/O failures still propagate. Null and decode-only
charsets (such as `x-JISAutoDetect`) are rejected with `IllegalArgumentException`
for file writes before filesystem side effects; Writer/String destinations
ignore the charset option.

Caller-supplied `Writer` and `PrintWriter` instances are flushed but remain open. A supplied `CSVPrinter` remains entirely caller-owned and is neither closed nor replaced. Because its constructor may emit a configured header before `CsvWriter` is called, construct it with `skipHeaderRecord(true)` when `withHeader` must control all header output:

```groovy
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter
import se.alipsa.matrix.csv.CsvWriter

def format = CSVFormat.Builder.create(CSVFormat.DEFAULT)
    .setSkipHeaderRecord(true)
    .build()
def printer = new CSVPrinter(writer, format)
CsvWriter.write(matrix, printer, true)
printer.flush()
```

## Quick Reference

### Shared fluent methods

| Method | Default | Notes |
|--------|---------|-------|
| `delimiter(...)` | `,` | Read and write |
| `quoteCharacter(...)` | `"` | Read and write |
| `escapeCharacter(...)` | `null` | Read and write |
| `nullString(...)` | `null` | Read and write |

### Read-only fluent methods

| Method | Default | Notes |
|--------|---------|-------|
| `commentMarker(...)` | `null` | Read only |
| `trim(...)` | `true` | Reader and writer setter; RFC4180/Excel presets disable trimming. |
| `ignoreEmptyLines(...)` | `true` | Read only, except `excel()` changes this to `false` |
| `ignoreSurroundingSpaces(...)` | `true` | Read only, except `excel()` changes this to `false` |
| `firstRowAsHeader(...)` | `true` | Read only |
| `header(...)` | `null` | Read only |
| `charset(...)` | `UTF-8` | Only affects byte-based sources |
| `matrixName(...)` | source-derived / `matrix` | Read only |
| `types(...)` | `null` | Read only |
| `columns(...)` | `null` | Read only |
| `dateTimeFormat(...)` | `null` | Read only |
| `numberFormat(...)` | `null` | Read only |

### Write-only fluent methods

| Method | Default | Notes |
|--------|---------|-------|
| `charset(...)` | `UTF-8` | File/Path output only |
| `withHeader(...)` | `true` | Write only |
| `recordSeparator(...)` | `\n` | Write only |

### Presets

| Method | Effect |
|--------|--------|
| `excel()` | Apache Excel semantics, CRLF output, `QuoteMode.ALL_NON_NULL`, missing-header tolerance, and read-side `trim(false)`, `ignoreEmptyLines(false)`, `ignoreSurroundingSpaces(false)` |
| `tsv()` | `delimiter('\t')` |
| `rfc4180()` | RFC 4180 read semantics (preserved whitespace; blank records reported as ragged) and `recordSeparator('\r\n')` on writes |

## Release Version Compatibility Matrix

See the [Matrix BOM](https://mvnrepository.com/artifact/se.alipsa.matrix/matrix-bom) for the recommended combinations of Matrix library versions.
