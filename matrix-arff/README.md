[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-arff/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-arff)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-arff/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-arff)
Matrix-arff provides reading and writing of ARFF (Attribute-Relation File Format) files. ARFF is a standard format used by machine learning tools, particularly Weka, making this module essential for ML workflows and data interchange between different ML tools.

## At A Glance

- read ARFF from `File`, `Path`, `URL`, `InputStream`, `Reader`, and `String`
- write ARFF to `File`, `Path`, `OutputStream`, `Writer`, or `String`
- support dense and sparse `@DATA` rows
- control reads with `ArffReadOptions`
- control schema generation with `ArffWriteOptions`
- use the generic Matrix SPI through `Matrix.read(...)`, `matrix.write(...)`, `Matrix.listReadOptions(...)`, and `Matrix.listWriteOptions(...)`

## What is ARFF?

ARFF (Attribute-Relation File Format) is a text-based format developed for the Weka machine learning toolkit. It's widely used in the machine learning community because it:

- Explicitly defines data types for each column
- Supports both numeric and categorical (nominal) data
- Includes metadata about the dataset (relation name, attribute definitions)
- Is human-readable and easy to inspect

An ARFF file consists of three main sections:

1. **Header comments** - Lines starting with `%` containing metadata
2. **Relation and attribute declarations** - `@RELATION` and `@ATTRIBUTE` directives
3. **Data section** - `@DATA` followed by comma-separated values

## Installation

To use the matrix-arff module, add it as a dependency to your project.

### Gradle Configuration

```groovy
implementation 'org.apache.groovy:groovy:6.0.2'
implementation platform("se.alipsa.matrix:matrix-bom:2.6.0")
implementation "se.alipsa.matrix:matrix-core"
implementation "se.alipsa.matrix:matrix-arff"
```

### Maven Configuration

```xml
<project>
  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>se.alipsa.matrix</groupId>
        <artifactId>matrix-bom</artifactId>
        <version>2.5.1</version>
        <type>pom</type>
        <scope>import</scope>
      </dependency>
    </dependencies>
  </dependencyManagement>
<dependencies>
    <dependency>
        <groupId>org.apache.groovy</groupId>
        <artifactId>groovy</artifactId>
        <version>6.0.2</version>
    </dependency>
    <dependency>
        <groupId>se.alipsa.matrix</groupId>
        <artifactId>matrix-core</artifactId>
    </dependency>
    <dependency>
        <groupId>se.alipsa.matrix</groupId>
        <artifactId>matrix-arff</artifactId>
    </dependency>
</dependencies>
</project>
```

## API Surface

Direct API entry points:

- `MatrixArffReader.read(...)` for `File`, `Path`, `URL`, `InputStream`, `Reader`, and `String`
- `MatrixArffWriter.write(...)` for `File`, `Path`, `OutputStream`, and `Writer`
- `MatrixArffWriter.writeString(...)` for in-memory export
- `ArffReadOptions` for fallback naming and validation behavior
- `ArffWriteOptions` for schema generation and date formatting

Generic Matrix SPI entry points:

- `Matrix.read(new File('data.arff'))`
- `matrix.write(new File('data.arff'))`
- `Matrix.listReadOptions('arff')`
- `Matrix.listWriteOptions('arff')`
- `ArffReadOptions.describe()`
- `ArffWriteOptions.describe()`

## Reading ARFF Files

The `MatrixArffReader` class provides several methods to read ARFF files from different sources.

### Options-First Read API

```groovy
import se.alipsa.matrix.arff.ArffReadOptions
import se.alipsa.matrix.arff.ArffDateMode
import se.alipsa.matrix.arff.MatrixArffReader
import se.alipsa.matrix.core.Matrix

ArffReadOptions readOptions = new ArffReadOptions()
    .fallbackMatrixName('fallback-name')
    .instanceWeightColumn('weight')
    .dateMode(ArffDateMode.WEKA)

Matrix iris = MatrixArffReader.read(new File("iris.arff"), readOptions)
Matrix fromPath = MatrixArffReader.read(Path.of("iris.arff"), readOptions)
Matrix fromUrl = MatrixArffReader.read(new URL("https://example.com/iris.arff"), readOptions)
Matrix fromString = MatrixArffReader.readString(arffContent, readOptions)

println "Dataset: ${iris.matrixName}"
println "Rows: ${iris.rowCount()}"
println "Columns: ${iris.columnNames()}"
```

The typed overloads are available for `File`, `Path`, `URL`, `InputStream`, `Reader`, and `String`.

### Convenience Shortcuts

If you do not need typed options, the following convenience overloads are available:

```groovy
Matrix iris = MatrixArffReader.read(new File("iris.arff"))
Matrix fromPath = MatrixArffReader.read(Path.of("iris.arff"))
Matrix fromString = MatrixArffReader.readString(arffContent)
```

Output:
```
Dataset: iris
Rows: 150
Columns: [sepallength, sepalwidth, petallength, petalwidth, class]
```

See [the tutorial](../docs/tutorial/16-matrix-arff.md) for more details.

## Reading Sparse ARFF Rows

`MatrixArffReader` supports sparse data rows in the ARFF `@DATA` section since version 0.2.0.:

```arff
@RELATION sparse_metrics

@ATTRIBUTE score NUMERIC
@ATTRIBUTE note STRING
@ATTRIBUTE status {ok,warning,error}

@DATA
{0 1.5,2 ok}
{1 'late sample',2 warning,0 ?}
{}
```

When sparse rows are read, the ARFF specification applies, exactly as in Weka:

- an attribute that is **omitted** from a sparse row has the value `0`: `0` for NUMERIC/INTEGER, the first declared value
  for nominal attributes and `1970-01-01T00:00:00Z` for DATE
- an omitted STRING attribute takes the first explicit value that appears in that column anywhere in the data (Weka's
  string dictionary index 0); when the column has no explicit value at all the cell is `null` (Weka has no value there
  either) unless `ArffReadOptions.omittedStringFallback` is set — `omittedStringFallback('0')` gives the raw `0` Weka
  holds internally and the `"0"` liac-arff returns
- a value that is **missing** must be written explicitly as `?` (for example `{0 1.5, 2 ?}`) and reads as `null`
- quoted string and nominal values are supported
- duplicate or out-of-range attribute indices are rejected with an `IllegalArgumentException`

An omitted RELATIONAL cell takes the first explicitly supplied relation, with independent copies of
its nested matrices and dates. Mutating a synthesized relation does not change the original or another
row. Explicit `?` remains missing. This also applies recursively to sparse rows inside relations.

```groovy
import se.alipsa.matrix.arff.MatrixArffReader
import se.alipsa.matrix.core.Matrix

Matrix data = MatrixArffReader.readString("""@relation bags
@attribute bag relational
  @attribute value integer
@end bag
@data
'5'
{}
{}
""")
data[1, 'bag'][0, 'value'] = 99
assert data[0, 'bag'][0, 'value'] == 5
assert data[2, 'bag'][0, 'value'] == 5
```

Before version 0.3.0 omitted attributes were read as `null`.

## Weka Compatibility

Since 0.3.0 the dialect written and read by `matrix-arff` follows Weka's `weka.core.Utils` and `ArffLoader`, and every
feature documented in the ARFF specification (`arff_stable.md`) is supported: comments, quoting and escaping,
NUMERIC/INTEGER/REAL, nominal, STRING, DATE and `relational` attributes, comma-, tab-, or space-delimited dense rows,
sparse rows, missing values and instance weights. Subject to the limitations below, files exchanged with Weka keep
their values on a round trip.

Limitations:

- sparse rows are read but always written as dense rows (the values are the same; Weka reads both)
- by default DATE values use UTC, `Locale.ROOT`, a proleptic Gregorian calendar, and whole-value parsing.
  Weka uses the JVM's default time zone and locale, the historical Julian/Gregorian cutover, and ignores trailing
  text. Historical calendar fields and represented instants can therefore differ, in addition to the time-zone
  offset and localized text (`MMM`, `EEE`). Set `dateMode(ArffDateMode.WEKA)` in both options to match Weka on the
  same machine. See the historical-date and migration examples below
- after a DATE format, only one optional numeric attribute weight is accepted; other trailing text is rejected
  (Weka may ignore text after its first format token)
- quoted `\a`, `\b`, `\f`, `\v` and octal escapes are not decoded exactly like Weka's underlying
  `java.io.StreamTokenizer`; all escapes emitted by Weka's writer are supported
- an empty comma field (`1,,3`) reads as missing; Weka rejects it as a premature end of line
- INTEGER attributes are read as `Integer` (Weka stores all numeric types as `double`), so integral values outside the
  `int` range are rejected unless `integerType(Long)` or `integerType(BigDecimal)` is selected
- an omitted STRING cell in a sparse row whose column never has an explicit value reads as `null`; Weka has no value
  there either (the raw cell is `0` and it fails on access) and liac-arff yields the string `"0"`. Set
  `omittedStringFallback('0')` to get that value
- Weka's sparse STRING index-0 rule means an omitted cell may take the first explicit value from a different row. This
  compatibility behavior is the default; producers should put a deliberate dummy value at dictionary index 0 or write
  an explicit `?` when the cell is missing
- omitted STRING values inside relational cells are resolved per nested `Matrix`; Weka appears to share one STRING
  dictionary across all cells of the relational attribute, so files relying on cross-cell dictionary index 0 may differ
- on read, nominal data values are validated against the declaration only in strict mode (Weka always validates);
  on write, declared nominal values are always validated
- instance weights are kept only when `instanceWeightColumn` is set; otherwise they are discarded (Weka keeps them on
  the `Instance`). The name is reserved at every relational depth: a file whose sub-relation declares an attribute with
  that name must be read with another option value, and on writing a nested column with that name becomes the nested
  rows' weight rather than an attribute
- Weka 3.8 attribute weights (`numeric {0.5}`) are parsed and dropped; they are not part of the ARFF specification

### Historical dates and migration

UTC is the default for reading and writing. It uses ISO calendar fields before and after 1582, so `1500-01-01`
and dates within the historical cutover gap retain their `java.time` fields. The default pattern remains
`yyyy-MM-dd'T'HH:mm:ss`, with second precision. A round trip preserves only fields represented by its pattern.
UTC typed DATE output for ISO years 0 and earlier requires an unquoted `G` era field; a literal `'G'` does not count.
An era-less pattern fails before any output instead of silently turning a BCE date into a CE date:

```groovy
import se.alipsa.matrix.arff.*
import se.alipsa.matrix.core.Matrix
import java.time.LocalDate
import java.time.ZoneOffset

Matrix ancient = Matrix.builder('ancient').data(day: [LocalDate.of(-5, 3, 1)]).types(LocalDate).build()
String text = MatrixArffWriter.writeString(ancient, new ArffWriteOptions().dateFormat('G yyyy-MM-dd'))
// DATE text: 'BCE 0006-03-01' (ISO year -5 is BCE year 6)
Matrix restored = MatrixArffReader.readString(text)
assert restored[0, 'day'].toInstant() == LocalDate.of(-5, 3, 1).atStartOfDay(ZoneOffset.UTC).toInstant()
```

Global `dateFormat` defaults to the pattern above; `dateFormatsByColumn([column: pattern])` overrides it per column.
Forced DATE strings must fully parse using the resolved pattern in both modes. Year-zero and negative-year
strings fail under era-less patterns; valid BCE strings with `G` remain supported. In both modes,
`LocalDate`, `LocalDateTime`, and `Instant` must fit into `java.util.Date`, regardless of their format.
Validation covers nested relations and runs before changing a file or writing to a supplied Writer/stream.

WEKA mode preserves its legacy calendar and JVM defaults; switching to it alone does not reproduce an older
UTC-mode file's interpretation. Historical files read with the new UTC calendar may represent different instants.
To preserve instants from an older UTC-mode file, run this conversion in a **separate, single-purpose JVM**,
with the same DATE patterns used by the source file. Do not change global defaults in a concurrent service:

```groovy
import se.alipsa.matrix.arff.*
import se.alipsa.matrix.core.Matrix

TimeZone.setDefault(TimeZone.getTimeZone('UTC'))
Locale.setDefault(Locale.Category.FORMAT, Locale.ROOT)
Matrix legacy = MatrixArffReader.read(new File('legacy.arff'),
    new ArffReadOptions().dateMode(ArffDateMode.WEKA))
MatrixArffWriter.write(legacy, new File('converted.arff'),
    new ArffWriteOptions().dateMode(ArffDateMode.UTC).dateFormat("G yyyy-MM-dd'T'HH:mm:ss.SSS"))
// Read converted.arff with the default UTC mode; the explicit era and milliseconds preserve these fields.
```

WEKA reads trailing text as before, while writer-side forced DATE strings must always match completely.
WEKA era-less patterns can still lose BCE eras; choose an era-bearing pattern when retaining BCE dates.

## Attribute declarations and weights

Type keywords are matched in full: `numeric{0.5}` declares NUMERIC with an ignored weight, while
`numericx{0.5}` is unknown. Unknown types fail with `strict(true)` or
`failOnUnknownAttributeType(true)`; the default lenient mode falls back to STRING. Malformed weights
on a known type, unexpected text after a known type keyword (for example `numeric junk`), and invalid
nominal suffixes fail in every mode, with the header's line and source.

NUMERIC, REAL, INTEGER, STRING, DATE, RELATIONAL, and nominal declarations accept one optional
`{weight}` group, which is parsed and discarded. Its trimmed contents must be accepted by
`BigDecimal`: zero, negatives, decimals, exponent notation, and values beyond double range such as
`1e400` are valid. Non-ASCII decimal digits such as `{١٢}` are also retained for compatibility.
This reader-side attribute-weight rule is separate from the ASCII-only validation of numeric cell
strings on write. `NaN`, infinities, empty/nonnumeric weights, multiple groups, and junk suffixes are
errors. Header weights do not become row instance weights or alter their default of 1.

A DATE format is one quoted token or one unquoted token ending at whitespace. Internal braces belong
to the unquoted format: `date yyyy{MM}` and `date yyyy{MM} {0.5}` both use `yyyy{MM}`. Separate a
weight from an unquoted format with whitespace. A leading unquoted `{` instead denotes a weight
with the default date format; quote a format starting with a brace (`date '{yyyy}-MM'`).
`date {yyyy}-MM` is invalid. The writer always quotes date patterns; use quoted patterns when
exchanging files with Weka, whose tokenizer handles unquoted braces differently.

```groovy
import se.alipsa.matrix.arff.ArffReadOptions
import se.alipsa.matrix.arff.MatrixArffReader
import se.alipsa.matrix.core.Matrix
import java.time.Instant

Matrix data = MatrixArffReader.readString("""@relation calendar
@attribute month date yyyy{MM} {0.5}
@attribute literal date '{yyyy}-MM'
@attribute label {yes,no}{١٢}
@data
'2020{01}','{2020}-01',yes
""", new ArffReadOptions().strict(true))
assert data.type('month') == Date
assert data[0, 'month'] == Date.from(Instant.parse('2020-01-01T00:00:00Z'))
assert data[0, 'literal'] == data[0, 'month']
assert data[0, 'label'] == 'yes'
```

## Default Behavior

Row and unknown-type validation is lenient by default; malformed headers and invalid writes are always rejected:

- matrix name defaults to `@RELATION` when present, otherwise to the fallback name from `ArffReadOptions.fallbackMatrixName(...)`, otherwise to the source name such as the file name or `ArffMatrix`
- ARFF missing values (an unquoted `?`) read as `null`; `null`, `NaN` and infinite values write as `?`. A quoted `'?'` is
  the literal string
- `%` outside a quoted token starts a comment anywhere on a line
- values are quoted and escaped as Weka's `Utils.quote` does (`\n`, `\t`, `\r`, `\'`, `\"`, `\\`, `\%`), plus quoting on
  any control character; the reader decodes every escape Weka's writer emits
- DATE attributes accept quoted formats with escaped quotes (`date 'yyyy-MM-dd\'T\'HH:mm:ss'`) and unquoted single-token
  formats (`date yyyy-MM-dd`); dates are parsed strictly in UTC and trailing text is rejected
- duplicate attribute names and empty nominal declarations (`{}`) are parse errors
- a quote must begin a token: mid-token quotes in dense rows or nominal declarations are parse errors (write an
  apostrophe-containing value such as `it's` as `'it\'s'`); blanks after a closing quote are ignored
- dense rows with missing trailing values are padded with `null`
- dense rows with extra trailing values ignore the extras unless strict row-length validation is enabled
- unknown attribute types fall back to `STRING` unless strict unknown-type validation is enabled
- `String` and `Object` columns are inferred as nominal only when their distinct-value count is at or below `nominalThreshold`, and for datasets with 10 or more rows also at or below 10% of the row count
- Boolean columns are written as nominal `{false,true}` and read back as strings
- DATE output uses `yyyy-MM-dd'T'HH:mm:ss` unless `dateFormat(...)` or `dateFormatsByColumn(...)` overrides it

To inspect the currently available SPI options at runtime:

```groovy
println Matrix.listReadOptions('arff')
println Matrix.listWriteOptions('arff')
println ArffReadOptions.describe()
println ArffWriteOptions.describe()
```

## Reader Validation Modes

`ArffReadOptions` can be used when you want stricter schema validation during import:

```groovy
import se.alipsa.matrix.arff.ArffReadOptions
import se.alipsa.matrix.arff.MatrixArffReader

ArffReadOptions options = new ArffReadOptions()
    .fallbackMatrixName('fallback-name')
    .strict(true)
    .instanceWeightColumn('weight')

Matrix matrix = MatrixArffReader.read(new File('dataset.arff'), options)
```

Useful read options:

- `strict(true)` enables fail-fast validation for unknown attribute types, dense row length mismatches and undeclared
  nominal values; default: `false`
- `failOnUnknownAttributeType(true)` fails on unsupported `@ATTRIBUTE` types instead of falling back to `STRING`
- `failOnRowLengthMismatch(true)` fails when a dense `@DATA` row has more or fewer values than declared attributes
- `failOnUndeclaredNominalValue(true)` fails when a nominal data value is not declared in its attribute; by default it
  follows `strict`
- `fallbackMatrixName(name)` supplies a fallback matrix name when the ARFF file has no `@RELATION`; default: source name
- `omittedStringFallback(value)` supplies an omitted sparse STRING value only when the attribute has no dictionary
  entry; default: `null`
- `instanceWeightColumn(name)` stores `{w}` instance weights in a `BigDecimal` column (using `1` when absent); default:
  `null`, which parses and discards weights
- `dateMode(ArffDateMode.UTC)` uses UTC, `Locale.ROOT`, a proleptic Gregorian calendar and whole-value matching (default);
  `dateMode(ArffDateMode.WEKA)` uses the JVM zone and locale and accepts trailing text like Weka

Default read behavior stays lenient:

- unknown attribute types fall back to `STRING`
- dense rows with too few values are padded with `null`
- dense rows with too many values ignore the trailing values
- malformed quoted rows still fail immediately because they are not valid ARFF syntax

## Options-First Write API

`ArffWriteOptions` can be used to control how the writer declares ARFF attribute types:

```groovy
import se.alipsa.matrix.arff.ArffTypeDecl
import se.alipsa.matrix.arff.ArffDateMode
import se.alipsa.matrix.arff.ArffWriteOptions
import se.alipsa.matrix.arff.MatrixArffWriter

ArffWriteOptions options = new ArffWriteOptions()
    .inferNominals(false)
    .nominalColumns(['severity'])
    .nominalMappings([severity: ['high', 'medium', 'low']])   // explicit order is preserved
    .attributeTypesByColumn([
        createdAt: ArffTypeDecl.DATE,
        notes    : ArffTypeDecl.STRING
    ])
    .dateFormat('yyyy-MM-dd')
    .dateFormatsByColumn([createdAt: 'yyyy/MM/dd HH:mm'])
    .instanceWeightColumn('weight')
    .dateMode(ArffDateMode.WEKA)

MatrixArffWriter.write(matrix, new File('configured.arff'), options)
```

The typed overloads are available for `File`, `Path`, `OutputStream`, `Writer`, and `writeString(...)`.

Convenience shortcuts such as `MatrixArffWriter.write(matrix, file)` and
`MatrixArffWriter.writeString(matrix)` are still available when you want the defaults.

Useful write options:

- `inferNominals(value)` enables String/Object nominal inference; default: `true`
- `nominalThreshold(n)` sets the maximum distinct-value count used by nominal inference; default: `50`
- `nominalColumns(names)` forces selected columns to be written as nominal; default: empty
- `stringColumns(names)` forces selected columns to be written as `STRING`; default: empty
- `attributeTypesByColumn(types)` forces per-column ARFF types: `STRING`, `NOMINAL`, `DATE`, `NUMERIC`, `REAL`, `INTEGER`
  or `RELATIONAL`; default: empty
- `nominalMappings(values)` supplies explicit nominal values and preserves their declared order; default: empty
- `dateFormat(pattern)` sets the global DATE format; default: `yyyy-MM-dd'T'HH:mm:ss`
- `dateFormatsByColumn(patterns)` overrides DATE formats by column; default: empty
- `instanceWeightColumn(name)` writes a numeric column as `{w}` rather than as an attribute; null weights use ARFF's
  implicit weight `1`; default: `null`
- `dateMode(ArffDateMode.UTC)` formats in UTC with `Locale.ROOT` and a proleptic Gregorian calendar (default);
  `dateMode(ArffDateMode.WEKA)` uses the JVM zone and locale

By default, nominal inference only applies when the distinct-value count is at or below `nominalThreshold` and, for datasets with 10 or more rows, the distinct-value count is also at or below 10% of the row count.

## Using Matrix.read() / matrix.write()

If `matrix-arff` is on the classpath, `.arff` files can also be handled through the generic Matrix SPI API:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.arff.ArffReadOptions
import se.alipsa.matrix.arff.ArffWriteOptions

Matrix iris = Matrix.read(new File('iris.arff'))
Matrix fallback = Matrix.read([fallbackMatrixName: 'fallback'], new File('no-relation.arff'))
Matrix strict = Matrix.read([strict: true], new File('dataset.arff'))

iris.write(new File('iris-copy.arff'))
iris.write([nominalMappings: [class: ['Iris-setosa', 'Iris-versicolor', 'Iris-virginica']]], new File('iris-nominal.arff'))

println Matrix.listReadOptions('arff')
println Matrix.listWriteOptions('arff')
println ArffReadOptions.describe()
println ArffWriteOptions.describe()
```

Schema control is available through the generic SPI API as well:

```groovy
matrix.write([
    inferNominals         : false,
    nominalColumns        : ['severity'],
    nominalMappings       : [severity: ['high', 'medium', 'low']],
    attributeTypesByColumn: [
        createdAt: 'DATE',
        notes    : 'STRING'
    ],
    dateFormatsByColumn   : [createdAt: 'yyyy/MM/dd HH:mm']
], new File('configured.arff'))

Matrix validated = Matrix.read([
    strict                 : true,
    failOnUnknownAttributeType: true,
    failOnRowLengthMismatch   : true
], new File('validated.arff'))
```

## Common Patterns

Sparse input with defaults:

```groovy
Matrix sparse = MatrixArffReader.readString("""
@RELATION sparse_metrics
@ATTRIBUTE score NUMERIC
@ATTRIBUTE note STRING
@DATA
{0 1.5}
{1 'late sample'}
{}
""".trim())
```

Strict import for validation:

```groovy
Matrix validated = MatrixArffReader.read(
    new File('incoming.arff'),
    new ArffReadOptions().strict(true)
)
```

Explicit schema control on write:

```groovy
MatrixArffWriter.write(
    matrix,
    new File('configured.arff'),
    new ArffWriteOptions()
        .inferNominals(false)
        .attributeTypesByColumn([category: ArffTypeDecl.STRING])
        .dateFormatsByColumn([created: 'yyyy-MM-dd'])
)
```

Generic Matrix SPI round-trip:

```groovy
Matrix matrix = Matrix.read([fallbackMatrixName: 'fallback'], new File('input.arff'))
matrix.write([inferNominals: false], new File('output.arff'))
```

### Charset and INTEGER compatibility

| Option | Applies to | Default | Accepted values |
|--------|------------|---------|-----------------|
| `charset` | Read/write File, Path, URL input and byte streams | UTF-8 | A `Charset` (encoding-capable for writes), or its name in SPI maps; null resets to UTF-8 |
| `integerType` | Read INTEGER attributes, including nested and sparse values | `Integer` | `Integer`, `Long`, `BigDecimal`; SPI also accepts case-insensitive simple or fully-qualified names; null resets to `Integer` |

Byte input is decoded strictly. Select the source encoding explicitly when it is not UTF-8; malformed bytes produce
an error mentioning `charset`. A caller-supplied Reader/Writer or String entry point owns its encoding and skips the
byte-encoding checks. Files and streams validate every emitted declaration and relevant cell before writing bytes.
A genuine I/O error during printing (for example a full disk) can still leave a partial file and is reported to the
caller. A supplied `PrintWriter` is flushed and checked before and after writing; an existing error state is rejected.

To exchange a Latin-1 file with large INTEGER values, create the Matrix, write it, and read it with matching options:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.arff.ArffReadOptions
import se.alipsa.matrix.arff.ArffWriteOptions
import se.alipsa.matrix.arff.ArffTypeDecl
import se.alipsa.matrix.arff.MatrixArffReader
import se.alipsa.matrix.arff.MatrixArffWriter
import java.nio.charset.StandardCharsets

Matrix data = Matrix.builder('cities')
    .data(id: [3000000000L], city: ['Malmö'])
    .types(Long, String).build()
File file = new File('cities.arff')
MatrixArffWriter.write(data, file, new ArffWriteOptions()
    .charset(StandardCharsets.ISO_8859_1)
    .attributeTypesByColumn([id: ArffTypeDecl.INTEGER]))
Matrix restored = MatrixArffReader.read(file, new ArffReadOptions()
    .charset(StandardCharsets.ISO_8859_1).integerType(Long))
assert restored[0, 'id'] == 3000000000L
assert restored[0, 'city'] == 'Malmö'

// The same options through the Matrix SPI (map first):
Matrix fromSpi = Matrix.read([charset: 'ISO-8859-1', integerType: 'Long'], file)
data.write([charset: 'ISO-8859-1', attributeTypesByColumn: [id: 'INTEGER']], file)
```

`integerType(BigDecimal)` also accepts fractional INTEGER input. With the default `Integer`, values outside the
`int` range or with a fractional part fail; values written outside that range require `Long` or `BigDecimal` to read
back. NaN and infinite numeric cells continue to write as `?`.

### Validation and compatibility changes in 0.4.0

- Header matching is locale-independent. An initial BOM is ignored. Missing `@DATA`, unknown header keywords and
  stray pre-data lines fail even in lenient mode; empty/comment-only input still yields an empty Matrix.
  Keywords accept whitespace, quotes or `{` as boundaries, so `@relationship` is rejected.
- Nominal declarations split on whitespace and commas: `{a b}` declares two values, `{a,b,}` declares two,
  `{'',a}` preserves an empty value, and `{a,a}` fails with line context. `@attribute c{a,b}` is accepted.
- Writer validation rejects duplicate column names, out-of-mapping nominal cells, invalid numeric cells, fractional
  INTEGER cells and DATE strings that do not fully match the selected format, including WEKA mode. Parseable numeric
  and date strings are still accepted. Numeric strings must use ASCII without surrounding whitespace: `''`, blank
  strings, `'?'`, `' 1 '` and non-ASCII digits are errors. Use `null` for missing numeric values.
- Boolean columns default to nominal `{false,true}` and read back as `'false'`/`'true'`; explicit type and
  `stringColumns` overrides still apply. Explicit Boolean nominal columns need no mappings.
- Lenient dense row mismatches still pad/drop values and now produce one warning per read, including nested rows.
  Set `failOnRowLengthMismatch(true)` to fail instead.
- File validation failures preserve existing contents; I/O errors propagate. Encoding validation includes nested names,
  declarations of all-null DATE columns, and nested cell values. Unpaired surrogates are rejected on byte output.
- Path overloads support NIO providers such as zip filesystems and null output paths fail with `IllegalArgumentException`.
