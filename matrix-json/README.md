[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-json/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-json)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-json/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-json)
# matrix-json
JSON import and export functionality to and from a Matrix.

## Setup
This development version (3.0.0-SNAPSHOT) requires Groovy 6 and JDK 21 or higher.
The minimum matrix-core version is 3.9.0, verified using the normally built matrix-json jar on Groovy 6.
The snapshot is not a published Maven Central release. From this repository root, publish it locally first:

```sh
./gradlew :matrix-json:publishToMavenLocal
```

Then use explicit versions as below. Maven automatically searches its local repository;
Gradle needs `mavenLocal()` before `mavenCentral()`. These development coordinates do not
change the runtime requirements of older released versions.
For Gradle:

```groovy
repositories { mavenLocal(); mavenCentral() }

implementation 'org.apache.groovy:groovy:6.0.2'
implementation 'se.alipsa.matrix:matrix-core:3.9.0'
implementation 'se.alipsa.matrix:matrix-json:3.0.0-SNAPSHOT'
```
...and the following for Maven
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
      <artifactId>matrix-json</artifactId>
      <version>3.0.0-SNAPSHOT</version>
  </dependency>
</dependencies>
```

The JVM should be JDK 21 or higher.

Note: `groovy-json` is no longer required as a dependency. Since v2.2.0, matrix-json uses
Jackson for both reading and writing JSON.

## Using Matrix.read() / matrix.write()

If `matrix-json` is on the classpath, `.json` files can be handled through the generic Matrix API:

```groovy
import se.alipsa.matrix.core.Matrix

// Read JSON from a file
Matrix data = Matrix.read(new File('data.json'))

// Read with options
Matrix utf16 = Matrix.read([charset: 'UTF-16'], new File('data.json'))

// Read with type conversion
Matrix typed = Matrix.read([types: [Integer, String, LocalDate], dateTimeFormat: 'yyyy-MM-dd'], new File('data.json'))

// Write JSON to a file
data.write([indent: true], new File('pretty.json'))
data.write([dateFormat: 'yyyy/MM/dd'], new File('custom.json'))
data.write([dateTimeFormat: 'yyyy/MM/dd HH:mm'], new File('custom-date-time.json'))

// Discover available options
println Matrix.listReadOptions('json')
println Matrix.listWriteOptions('json')
```

Note: from `matrix-json` 2.1.3 onward, JSON floating-point values are read as `BigDecimal` instead
of `Double` so decimal values preserve their exact text precision when imported through
`JsonReader` / `Matrix.read(...)`.

## Writing JSON with JsonWriter

The recommended way to write JSON is via the fluent `WriteBuilder` API:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonWriter
import java.time.LocalDate
import static se.alipsa.matrix.core.ListConverter.toLocalDates

def empData = Matrix.builder().data(
        emp_id: 1..3,
        emp_name: ["Rick","Dan","Michelle"],
        salary: [623.3,515.2,611.0],
        start_date: toLocalDates("2012-01-01", "2013-09-23", "2014-11-15"))
    .types(int, String, Number, LocalDate)
    .build()

// Write to a file with pretty-printing
JsonWriter.write(empData).indent().to(new File('employees.json'))

// Write to a string
String json = JsonWriter.write(empData).indent().asString()
println json
```
will output
```json
[
    {
        "emp_id": 1,
        "emp_name": "Rick",
        "salary": 623.3,
        "start_date": "2012-01-01"
    },
    {
        "emp_id": 2,
        "emp_name": "Dan",
        "salary": 515.2,
        "start_date": "2013-09-23"
    },
    {
        "emp_id": 3,
        "emp_name": "Michelle",
        "salary": 611.0,
        "start_date": "2014-11-15"
    }
]
```

### Custom formatting

You can apply column formatters and date format patterns via the builder:

```groovy
import se.alipsa.matrix.json.JsonWriter
import java.time.format.DateTimeFormatter

// Custom date format
String json = JsonWriter.write(empData)
    .dateFormat('yy/dd/MM')
    .indent()
    .asString()

// Column formatters
String formattedJson = JsonWriter.write(empData)
    .formatter('salary') { it * 10 + ' kr' }
    .formatter('start_date') { DateTimeFormatter.ofPattern('yy/dd/MM').format(it) }
    .indent()
    .asString()
```

`dateFormat` applies only to `LocalDate` values. `dateTimeFormat` applies only to
`LocalDateTime` values and defaults to `null`, which writes ISO-8601 output. `LocalTime`,
`Instant`, `ZonedDateTime`, `OffsetDateTime`, `OffsetTime`, `YearMonth`, `Year`, and `MonthDay`
use ISO-8601 through `toString()`; other `TemporalAccessor` implementations, including `Month`,
`DayOfWeek`, and `JapaneseDate`, use their `toString()` value. `java.util.Date` and
`java.sql.Timestamp` are written as ISO-8601 instants, while
`java.sql.Date` and `java.sql.Time` use `toString()`.

Non-finite `Double` and `Float` values (`NaN` and infinities) are written as JSON `null`.

### Write targets

The builder supports multiple output targets:

```groovy
JsonWriter.write(matrix).to(new File('out.json'))         // File
JsonWriter.write(matrix).to(Path.of('out.json'))          // Path
JsonWriter.write(matrix).to('/path/to/out.json')          // String path
JsonWriter.write(matrix).to(writer)                       // Writer (flushed, left open)
String json = JsonWriter.write(matrix).asString()         // String
```

`to(Writer)` flushes the writer but leaves it open; the caller is responsible for closing it.

### Write options

| Option | Type | Default | Description |
|---|---|---|---|
| `indent` | Boolean | `false` | Pretty-print output. |
| `dateFormat` | String | `yyyy-MM-dd` | Pattern for `LocalDate` values. |
| `dateTimeFormat` | String | `null` | Pattern for `LocalDateTime` values; `null` uses ISO-8601. |
| `columnFormatters` | Map<String, Closure> | empty | Per-column value formatters. |

## Reading JSON with JsonReader

`JsonReader` parses one row at a time without retaining the entire JSON document. Memory grows
with the resulting Matrix and the largest parsed/flattened row:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonReader
import java.time.LocalDate

// Read from a string
Matrix table = JsonReader.read('''[
    {"emp_id": 1, "emp_name": "Rick", "salary": 623.3, "start_date": "2012-01-01"},
    {"emp_id": 2, "emp_name": "Dan", "salary": 515.2, "start_date": "2013-09-23"},
    {"emp_id": 3, "emp_name": "Michelle", "salary": 611.0, "start_date": "2014-11-15"}
]''')

// Convert columns to specific types
Matrix typed = table.convert([int, String, Number, LocalDate])
```

Every JSON array element must be an object. `null`, scalar, and nested-array elements are
rejected with `IllegalArgumentException`, as is any non-whitespace content after the closing array.

### Reading from various sources

```groovy
Matrix m = JsonReader.read(new File('data.json'))                              // File
Matrix m = JsonReader.read(Path.of('data.json'))                               // Path
Matrix m = JsonReader.readFile('/path/to/data.json')                           // String file path
Matrix m = JsonReader.read(new URL('https://api.example.com/data.json'))       // URL
Matrix m = JsonReader.readUrl('https://api.example.com/data.json')             // String URL
Matrix m = JsonReader.read(inputStream)                                        // InputStream
Matrix m = JsonReader.read(reader)                                             // Reader
Matrix m = JsonReader.readString('[{"id":1}]')                                 // Alias for read(String)
```

When reading from a `File` or `URL`, the matrix name is automatically derived from the filename
(e.g., `employees.json` produces a matrix named `"employees"`).

### Nested JSON

Nested objects are automatically flattened to dot-notation keys. Arrays use bracket notation:

```groovy
// {"person": {"name": "Alice"}, "scores": [90, 95]}
// becomes columns: person.name, scores[0], scores[1]

Matrix m = JsonReader.read('[{"person": {"name": "Alice"}, "scores": [90, 95]}]')
println m.columnNames()  // [person.name, scores[0], scores[1]]
```

# Release version compatibility

Published `matrix-bom` releases manage a released set of Matrix modules; an older BOM
such as 2.6.0 does not select this unreleased JSON snapshot. Use the explicit Groovy 6,
core 3.9.0, and locally published JSON snapshot dependencies in Setup for development.

For reference, the following table shows the version compatibility of matrix-json and matrix-core:

| Matrix json |    Matrix core | 
|------------:|---------------:|
|       1.0.0 | 2.0.0 -> 2.1.1 |
|       1.1.0 | 2.2.0 -> 2.2.1 |
|       2.0.0 |          3.0.0 |
|       2.1.0 | 3.1.0 -> 3.3.0 |
|       2.1.1 |          3.5.0 |
|       2.1.2 |          3.6.0 |
|       2.2.0 |          3.7.1 |
|       2.3.0 |          3.8.0 |
|       2.3.1 |          3.8.0 |
|       2.3.2 |          3.9.0 |

| 3.0.0-SNAPSHOT | 3.9.0 minimum (Groovy 6 runtime) |

## Input validation and stream ownership

Byte inputs default to UTF-8. An explicit `charset` is always honored, with no
Jackson byte-encoding autodetection. Malformed **or unmappable** bytes (including, for
example, undefined windows-1252 bytes) raise `IllegalArgumentException` naming the
charset and source, with the original decoding failure retained in the cause chain.
This applies inside and after the JSON array. URL labels preserve raw path escaping and omit user-info, query, and
fragment. Unencoded/non-RFC URL labels retain their path; jar labels name only
the entry path after the first `!/` (matching JarURLConnection), omitting the outer
archive location, credentials, query, and fragment. Nested-jar entry paths retain
intermediate components such as `BOOT-INF/lib/x.jar!/data.json`. Labels are computed only for decoding errors, so jar/classpath
resource URLs remain readable. Null charsets are rejected before sources are opened. Reader-originated decoding failures identify `Reader` and an unknown charset.
Caller-supplied Readers and InputStreams are closed on success and failure.

One decoded `U+FEFF` at absolute offset zero is removed for byte, Reader, and String
inputs. This accepts matching UTF-8/UTF-16LE/BE/UTF-32LE/BE BOMs. Generic UTF-16/32
first follow their decoder's signature rules; a consumed signature does not count
as a decoded character removed by this policy. A second decoded leading BOM, a BOM
after whitespace, and UTF-8 BOM bytes decoded as ISO-8859-1 remain invalid JSON.
BOM-only input becomes empty input and raises `Expected JSON array, got null`. BOM
characters inside string values are preserved.

Duplicate property names within one object, including escaped equivalent names, raise
Jackson `StreamReadException` by default. Names may repeat in different rows/objects.
For trusted large inputs, set `allowDuplicateProperties` to `true` (default `false`)
to skip duplicate detection and keep the last value. Option maps accept a Boolean
or case-insensitive `true`/`false` text; null retains the default and other values fail.
Strict charset decoding, array validation, trailing-content checks, and flattened-path
collision detection remain active. Parser configuration is isolated between reads.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonReader
import se.alipsa.matrix.json.JsonReadOptions
import java.nio.charset.StandardCharsets

String json = '[{"a":1,"a":2}]'
Matrix trusted = JsonReader.read(json, true)
assert trusted[0, 'a'] == 2
// Byte sources take the charset before the optional boolean (UTF-8 remains the default).
File input = new File('trusted.json')
input.setText(json, 'UTF-8')
Matrix data = JsonReader.read(input, StandardCharsets.UTF_8, true)
Matrix viaSpi = Matrix.read(new JsonReadOptions().allowDuplicateProperties(true).toMap(),
    input)
```

String/readString/Reader overloads take the optional boolean as their second argument;
File/Path/URL/InputStream/readFile/readUrl take it after the charset. The default is
`false` everywhere. The option is also listed by `Matrix.listReadOptions('json')`. Distinct
keys colliding after flattening still raise `IllegalArgumentException`.
Empty-key object segments are preserved: `{"":{"a":1}}` produces `.a`, while
`{"a":{"":1}}` produces `a.`. A root `""` scalar column remains supported and
round-trips, including null values. `{"":[1,2]}` produces `[0]` and `[1]`.
Empty containers still produce no leaf columns while retaining their row counts.

## File replacement and in-place output

File, Path (including non-default filesystem providers), String path, and SPI
`matrix.write(file)` outputs validate/apply column formatters once before creating
parents or output files. They then write a UTF-8 temporary sibling of the resolved
target and replace it only after successful serialization/close. Existing files survive
preparation/serialization failures, including custom cell exceptions/errors. A failed
write after parent creation can leave those parent directories; temporary files are
removed when cleanup is permitted, and cleanup failures are suppressed on the original
failure. File encoding retains replacement of lone UTF-16 surrogates with `?`.

The target must be writable and its parent directory must permit creating/replacing
files. Existing symlinks are followed and retained; dangling symlinks are rejected.
For existing POSIX targets the temporary file is created atomically with private
0600 permissions, preventing another user from opening a permissive temporary file
before it is tightened. Original ownership and group are restored where the writing
process has permission (including privileged writers). A failed owner/group restoration
refuses the export and preserves the original. Final permissions are applied before
serialization. New output parents are resolved through the filesystem, preserving
symlink/`..` traversal rather than lexically normalizing it. Successful replacements retain POSIX owner/group/mode. New output
files use normal creation permissions and the process umask. ACLs/extended attributes
may change, and replacement breaks hard-link sharing. Windows open handles that deny
delete/rename sharing cause failure with the original target retained.

Atomic replacement is attempted with a non-atomic fallback when unsupported. A failure
during the non-atomic move may leave provider-dependent target state. Neither path
guarantees power-loss durability. Column formatters clone the Matrix and add memory
proportional to its data size.

If ownership/group checks refuse a write, inspect access with the owner/administrator.
SPI File writes always use replacement and have no in-place bypass option. To choose
legacy in-place output explicitly, use JsonWriter with a caller-owned Writer:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.json.JsonWriter

Matrix data = Matrix.builder().data(name: ['Alice'], count: [1]).build()
File output = new File('data.json')
output.withWriter('UTF-8') { Writer writer ->
  JsonWriter.write(data).to(writer)
}
Matrix restored = Matrix.read(output)
assert restored[0, 'name'] == 'Alice'
```

Opening this Writer truncates the file in place, retains its inode metadata, and gives
up failure-preserving replacement. JsonWriter flushes and leaves caller Writers open;
`withWriter` closes this example's Writer.
