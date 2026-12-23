[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-avro/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-avro)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-avro/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-avro)
# matrix-avro

[Avro](https://avro.apache.org/) read/write support for [Matrix](https://github.com/Alipsa/matrix).
This module reads and writes Avro Object Container Files (`.avro`) with support for logical types, schema evolution, and nested arrays, maps, and record-like values.

## At A Glance

- read Avro from `File`, `Path`, `URL`, `InputStream`, and byte arrays
- inspect Avro schemas from `File`, `Path`, `URL`, `InputStream`, and byte arrays without reading all rows
- write Avro to `File`, `Path`, `OutputStream`, and byte arrays
- control reads with `AvroReadOptions`
- control writes with `AvroWriteOptions`
- override nested schema inference explicitly with `AvroSchemaDecl`
- use the generic Matrix SPI through `Matrix.read(...)`, `matrix.write(...)`, `Matrix.listReadOptions(...)`, and `Matrix.listWriteOptions(...)`

## Getting Started

Add the module to your build. Versions below are examples; prefer the Matrix BOM when you use multiple modules.

```groovy
dependencies {
  implementation platform("se.alipsa.matrix:matrix-bom:<version>")
  implementation "se.alipsa.matrix:matrix-core"
  implementation "se.alipsa.matrix:matrix-avro"
}
```

## API Surface

Direct API entry points:

- `MatrixAvroReader.read(...)` for `File`, `Path`, `URL`, `InputStream`, and `byte[]`
- `MatrixAvroReader.schema(...)` for inspecting the writer schema, or the effective reader schema when `readerSchema(...)` is set
- `MatrixAvroWriter.write(...)` for `File`, `Path`, and `OutputStream`
- `MatrixAvroWriter.writeBytes(...)` for in-memory export
- `MatrixAvroWriter.writeExactDecimals(...)` and `writeExactDecimalBytes(...)` for decimal-safe write shortcuts
- `AvroReadOptions` for naming and schema evolution
- `AvroWriteOptions` for schema naming, decimal behavior, compression, and explicit nested schema control
- `AvroSchemaDecl` for per-column decimal, array, map, record, and scalar overrides

Generic Matrix SPI entry points:

- `Matrix.read(new File('data.avro'))`
- `matrix.write(new File('data.avro'))`
- `Matrix.listReadOptions('avro')`
- `Matrix.listWriteOptions('avro')`
- `AvroReadOptions.describe()`
- `AvroWriteOptions.describe()`

Runtime option discovery:

```groovy
println Matrix.listReadOptions('avro')
println Matrix.listWriteOptions('avro')
println AvroReadOptions.describe()
println AvroWriteOptions.describe()
```

## Options-First Read API

Use `AvroReadOptions` as the primary read surface when you want explicit control over naming or schema evolution:

```groovy
import org.apache.avro.Schema
import se.alipsa.matrix.avro.AvroReadOptions
import se.alipsa.matrix.avro.MatrixAvroReader
import se.alipsa.matrix.core.Matrix

Schema projection = new Schema.Parser().parse("""
{
  "type": "record",
  "name": "UserProjection",
  "fields": [
    {"name":"id", "type":"int"},
    {"name":"name", "type":["null","string"], "default": null}
  ]
}
""")

AvroReadOptions readOptions = new AvroReadOptions()
    .matrixName('Users')
    .readerSchema(projection)

Matrix users = MatrixAvroReader.read(new File('users.avro'), readOptions)

Schema writerSchema = MatrixAvroReader.schema(new File('users.avro'))
Schema effectiveSchema = MatrixAvroReader.schema(new File('users.avro'), readOptions)
```

Useful read options:

- `matrixName(...)` overrides the resulting Matrix name
- `readerSchema(...)` supplies an Avro reader schema for schema evolution or projection
- `AvroReadOptions.defaults()` and `AvroReadOptions.named(...)` are available when a factory reads better at the call site

### Convenience Shortcuts

Convenience overloads remain available for compatibility, but the typed `AvroReadOptions` API is the primary path:

```groovy
Matrix fromFile = MatrixAvroReader.read(new File('users.avro'))
Matrix fromPath = MatrixAvroReader.read(Path.of('users.avro'))
Matrix fromUrl = MatrixAvroReader.read(new URL('file:users.avro'))
Matrix fromBytes = MatrixAvroReader.read(avroBytes)
```

## Options-First Write API

Use `AvroWriteOptions` as the primary write surface when you want explicit schema behavior:

```groovy
import se.alipsa.matrix.avro.AvroWriteOptions
import se.alipsa.matrix.avro.MatrixAvroWriter
import se.alipsa.matrix.core.Matrix

Matrix orders = Matrix.builder('Orders')
    .columns(
        id: [1, 2],
        amount: [new BigDecimal('12.34'), new BigDecimal('56.78')]
    )
    .types(Integer, BigDecimal)
    .build()

AvroWriteOptions writeOptions = new AvroWriteOptions()
    .inferPrecisionAndScale(true)
    .namespace('com.example.avro')
    .compression(AvroWriteOptions.Compression.DEFLATE)
    .compressionLevel(6)
    .syncInterval(64000)

MatrixAvroWriter.write(orders, new File('orders.avro'), writeOptions)
```

Useful write options:

- `inferPrecisionAndScale(...)` stores `BigDecimal` columns as Avro decimal logical types instead of falling back to `double`; SPI values accept Boolean values or trimmed, case-insensitive `true`/`false` strings
- `namespace(...)` controls the generated Avro namespace
- `schemaName(...)` overrides the generated record name
- `compression(...)`, `compressionLevel(...)`, and `syncInterval(...)` tune the container file
- `columnSchema(...)` and `columnSchemas(...)` override nested schema inference per column
- `AvroWriteOptions.defaults()` and `AvroWriteOptions.exactDecimals()` are available as typed factories

### Convenience Shortcuts

Convenience overloads still exist for default behavior:

```groovy
MatrixAvroWriter.write(matrix, new File('data.avro'))
MatrixAvroWriter.write(matrix, new File('data.avro'), true)
MatrixAvroWriter.writeExactDecimals(matrix, new File('decimal-data.avro'))
byte[] bytes = MatrixAvroWriter.writeBytes(matrix)
```

They are shortcuts over the typed API, not the primary configuration surface.

## Explicit Schema Control

Use `AvroSchemaDecl` when nested sampling heuristics are not enough:

```groovy
import se.alipsa.matrix.avro.AvroSchemaDecl
import se.alipsa.matrix.avro.AvroWriteOptions

AvroWriteOptions options = new AvroWriteOptions()
    .columnSchema('amount', AvroSchemaDecl.decimalColumn(12, 2))
    .columnSchema('tags', AvroSchemaDecl.arrayOf(Long))
    .columnSchema('props', AvroSchemaDecl.mapOf(Integer))
    .columnSchema('person', AvroSchemaDecl.record('PersonRecord', [
        name: AvroSchemaDecl.type(String),
        age : AvroSchemaDecl.type(Integer)
    ]))
```

Supported declaration kinds:

- `decimal(precision, scale)` for fixed decimal metadata
- `decimalColumn(precision, scale)` as a column-oriented alias for fixed decimal metadata
- `bigInteger(precision)` for a lossless scale-zero decimal; use `array(bigInteger(precision))` or
  `map(bigInteger(precision))` for an explicit nested precision. Class-only `type(BigInteger)`,
  `arrayOf(BigInteger)`, and `mapOf(BigInteger)` remain supported and use precision `19`, which
  covers the range previously supported by Avro `long`
- `array(...)` for explicit array element types
- `arrayOf(Class<?>)` and `arrayOf(AvroScalarTypeDecl)` as scalar array shortcuts
- `map(...)` for explicit map value types
- `mapOf(Class<?>)` and `mapOf(AvroScalarTypeDecl)` as scalar map shortcuts
- `record(...)` for explicit nested record fields
- `type(...)` or `scalar(...)` for direct scalar overrides

## Using Matrix.read() / matrix.write()

If `matrix-avro` is on the classpath, `.avro` files are also available through the generic Matrix SPI API:

```groovy
import se.alipsa.matrix.avro.AvroReadOptions
import se.alipsa.matrix.avro.AvroWriteOptions
import se.alipsa.matrix.core.Matrix

Matrix data = Matrix.read(new File('users.avro'))
Matrix renamed = Matrix.read([matrixName: 'Users'], new File('users.avro'))

data.write([
    inferPrecisionAndScale: true,
    schemaName            : 'Users'
], new File('users-copy.avro'))

data.write([
    columnSchemas: [
        amount: [kind: 'decimal', precision: 12, scale: 2],
        props : [kind: 'map', valueType: 'INT'],
        person: [
            kind      : 'record',
            recordName: 'PersonRecord',
            fields    : [name: 'STRING', age: 'INT']
        ]
    ]
], new File('users-explicit.avro'))
```

`BigInteger` values are always lossless Avro `bytes` decimals with scale `0`, including when
`inferPrecisionAndScale` is false. For an explicit schema, provide the required precision:

```groovy
data.write([
    columnSchemas: [identifier: [kind: 'bigInteger', precision: 30]]
], new File('users.avro'))
```

The inner `bytes` schema carries `se.alipsa.matrix.javaType: "java.math.BigInteger"`.
Matrix restores `BigInteger` only for that marked bytes/decimal scale-zero schema; an unmarked
schema remains interoperable and reads as `BigDecimal`.

SPI round-tripping is available for both read and write options through `toMap()` / `fromMap(...)`.
Configuration-backed Boolean options accept a Boolean or a trimmed, case-insensitive `true` or `false` string;
other values, including `1` and `yes`, are rejected.

### Decimal-safe mixed numbers

With `inferPrecisionAndScale(true)`, each all-numeric scalar, list-element, map-value, or record-field
position is profiled across every non-null value. `Byte`, `Short`, `Integer`, `Long`, `BigInteger`,
`BigDecimal`, and finite `Double`/`Float` values share one decimal schema. `BigInteger` always keeps a
lossless decimal schema, even when inference is disabled; ordinary decimal/floating positions retain the
`double` fallback when it is disabled.

```groovy
Matrix data = Matrix.builder('amounts')
    .columns(amount: [1, new BigInteger('9223372036854775808'), 2.25d])
    .types(Object)
    .build()
MatrixAvroWriter.write(data, new File('amounts.avro'), true)
```

For a declared `decimal(precision, scale)`, `Double` and `Float` values are rounded to the declared scale using
`HALF_UP`. `BigDecimal`, integral, and `BigInteger` values must already fit the declared scale, so writing one
that would lose fractional precision fails instead of silently rounding it.

`NaN` and positive or negative infinity round-trip in positions inferred as Avro `double`, including untyped
scalar, list-element, and map-value positions. They cannot be encoded by decimal, `int`, or `long` schemas.

## Default Behavior

Read defaults:

- Matrix naming precedence is `AvroReadOptions.matrixName(...)`, then the Avro record name, then a source-derived fallback such as the file name or `AvroMatrix`
- Avro `uuid` values are read as `String`, not `UUID`
- logical types such as `date`, `time-millis`, `timestamp-millis`, `local-timestamp-micros`, and `decimal` are converted to Java values during import
- nested arrays read as `List<?>`, maps as `Map<String, ?>`, and records as `Map<String, Object>`
- `InputStream` read and schema-inspection overloads leave the caller-owned stream open

Write defaults:

- schema naming precedence is `AvroWriteOptions.schemaName(...)`, then `matrix.matrixName`, then `MatrixSchema`
- `inferPrecisionAndScale` defaults to `false`, so ordinary `BigDecimal`, `Double`, and `Float` positions fall back to Avro `double`; a position containing `BigInteger` remains a lossless decimal
- `namespace` defaults to `se.alipsa.matrix.avro`
- `compression` defaults to `NULL`, `compressionLevel` to `-1`, and `syncInterval` to `0`
- `OutputStream` write overloads leave the caller-owned stream open

Nested-type heuristics:

- list element and map value types retain the first non-null type for mixed positions; all-numeric positions
  are profiled across every non-null value to select a safe numeric schema and decimal metadata
- maps are encoded as records only when all non-null rows share the same key set
- mixed numeric `Object` columns promote to `int`, `long`, or `double` based on observed values; positions containing `BigInteger` use decimal, and mixed fractional values read back as `BigDecimal` at the schema scale
- `columnSchemas` takes precedence over all of the above when present

## Common Patterns

### Schema Evolution with a Reader Schema

```groovy
Schema projection = new Schema.Parser().parse("""
{
  "type": "record",
  "name": "ProjectedOrders",
  "fields": [
    {"name":"id", "type":"int"},
    {"name":"amount", "type":["null","bytes"], "default": null,
     "logicalType":"decimal", "precision":12, "scale":2}
  ]
}
""")

Matrix projected = MatrixAvroReader.read(
    new File('orders.avro'),
    new AvroReadOptions().readerSchema(projection)
)
```

### Decimal-Safe Writes

```groovy
MatrixAvroWriter.write(
    orders,
    new File('orders.avro'),
    AvroWriteOptions.exactDecimals()
)
```

`MatrixAvroWriter.writeExactDecimals(...)` and `writeExactDecimalBytes(...)` are equivalent shortcuts.

### Custom Schema Naming

```groovy
MatrixAvroWriter.write(
    orders,
    new File('orders.avro'),
    new AvroWriteOptions()
        .schemaName('OrderRecord')
        .namespace('com.example.orders')
)
```

### Force Map vs Record Behavior

```groovy
AvroWriteOptions options = new AvroWriteOptions()
    .columnSchema('props', AvroSchemaDecl.map(AvroSchemaDecl.type(Integer)))
    .columnSchema('person', AvroSchemaDecl.record('PersonRecord', [
        name: AvroSchemaDecl.type(String),
        age : AvroSchemaDecl.type(Integer)
    ]))
```

## Troubleshooting

- Unexpected `String` for a UUID column on read: this is expected; Avro `uuid` is imported as `String`
- `BigDecimal` round-trips as `Double`: enable `inferPrecisionAndScale(true)` or use `columnSchema('col', AvroSchemaDecl.decimal(...))`
- A map column becomes an Avro record: that happens when the non-null rows all share the same key set; force map encoding with `AvroSchemaDecl.map(...)`
- A list or map uses the wrong nested type: mixed positions retain their first non-null type; use `columnSchemas` when values intentionally have different types
- Invalid `compressionLevel` or `syncInterval`: option validation is fail-fast and happens both in fluent configuration and `fromMap(...)`

## Type Mapping

| Matrix / Java type           | Avro physical type | Avro logical type           | Notes                                              |
|------------------------------|-------------------:|-----------------------------|----------------------------------------------------|
| `String`                     |           `string` | —                           |                                                    |
| `Boolean`                    |          `boolean` | —                           |                                                    |
| `Integer`                    |              `int` | —                           | exact integral values only                          |
| `Long`                       |             `long` | —                           | exact integral values only                          |
| `BigInteger`                 |            `bytes` | `decimal(precision, 0)`     | marked with `se.alipsa.matrix.javaType`             |
| `Float`                      |            `float` | —                           |                                                    |
| `Double`                     |           `double` | —                           |                                                    |
| `BigDecimal` (infer=false)   |           `double` | —                           | fallback                                           |
| `BigDecimal` (infer=true)    |            `bytes` | `decimal(precision, scale)` | inferred or explicit                               |
| `byte[]`                     |            `bytes` | —                           |                                                    |
| `LocalDate`, `java.sql.Date` |              `int` | `date`                      | days since epoch                                   |
| `LocalTime`, `java.sql.Time` |              `int` | `time-millis`               | ms since midnight                                  |
| `Instant`, `java.util.Date`  |             `long` | `timestamp-millis`          | epoch millis                                       |
| `LocalDateTime`              |             `long` | `local-timestamp-micros`    | zone-less                                          |
| `UUID`                       |           `string` | `uuid`                      | reads back as `String`                             |
| `List<T>`                    |            `array` | —                           | elements are nullable                              |
| `Map<String,V>`              |  `map` or `record` | —                           | values/fields are nullable                         |

## Examples & Tests

See `src/test/groovy/test/alipsa/matrix/avro/`:

- `MatrixAvroReaderTest` for the read entry points and naming precedence
- `MatrixAvroWriterTest` for schema generation and option validation
- `MatrixAvroRoundTripTest` for logical types, decimals, and nested collections
- `AvroFormatProviderTest` for SPI option parsing and round-tripping

The map-key benchmark also covers scalar lists and lists of records:

```sh
./gradlew :matrix-avro:avroMapKeyBenchmark -Prows=30000 -Pwarmups=5 -Pruns=7
```

`rows` defaults to 30000 cells per workload, `warmups` to 5 unmeasured writes, and `runs`
to 7 measured writes (`runs` must be at least 1). The task uses a 512 MiB heap and reports median, average, minimum,
and maximum write times; timings do not determine test success.

## Type and map-key behavior in 0.4.0

Imported columns carry the Java types returned by the reader, including empty and all-null
columns. `matrix.type(column)` and comparisons with `Object` therefore change. Nullable
unions use their non-null converted class; unions whose branches convert to different
classes use `Object`. UUID and enum values become `String`, bytes and fixed become `byte[]`,
arrays become `List`, and maps and records become `Map`. Timestamps become `Instant`
(or `LocalDateTime` for local timestamps). Marked scale-zero bytes decimals become
`BigInteger`; other decimals become `BigDecimal`.

Read-then-write pipelines retain `FLOAT` and small-valued `LONG` columns rather than
inferring `DOUBLE` and `INT`. This changes generated schemas for downstream consumers
using fixed reader schemas. It does not preserve every original schema: enum and fixed,
for example, are exported using their converted Java representations. Declared `Byte`
and `Short` columns, including primitive variants, now write as Avro `INT` and read as
`Integer`; the original narrow Java type is not preserved.

Map keys are converted to text consistently for records and maps. Null keys and distinct
keys with the same text are rejected with `AvroSchemaException` carrying column, row
(zero-based), and nested path context. A literal `"null"` key remains valid.

```groovy
import se.alipsa.matrix.avro.*
import se.alipsa.matrix.core.Matrix

String field = 'name'
def input = Matrix.builder('People').columns([person: [[("${field}"): 'Alice']]])
    .types(Map).build()
byte[] bytes = MatrixAvroWriter.writeBytes(input) // default write options
Matrix output = MatrixAvroReader.read(bytes)     // default read options
assert output[0, 'person'].name == 'Alice'
assert output.type('person') == Map
```

No new options are required. Existing read and write option defaults remain in effect.

## Schema names, UUIDs, and temporal bounds in 0.4.0

The existing write defaults remain: the root name comes from `schemaName`, then
`matrix.matrixName`, then `MatrixSchema`; `namespace` defaults to
`se.alipsa.matrix.avro`. Each schema build reserves the root and explicit record
fullnames before allocating generated names. Colliding generated names receive
stable suffixes (`_2`, `_3`, ...); ordinary names remain unchanged. Unnamed
`record(fields)` declarations and unnamed children of explicit records also have
generated names. Equal declarations with the same explicit fullname reuse their
first schema, including unnamed children. Incompatible explicit names, including
an explicit name equal to the root fullname, fail before output is opened or missing parent directories are created. Conflict
diagnostics retain the actual Matrix column and distinguish record (`a.b`),
array (`a[]`), and map (`a{}`) locations from generated schema names.

This example previously produced an unreadable file because the root and the
inferred child shared a fullname. It now round-trips safely:

```groovy
import se.alipsa.matrix.avro.*
import se.alipsa.matrix.core.Matrix

Matrix people = Matrix.builder('person_record')
    .columns(person: [[name: 'Alice']]).types(Map).build()
byte[] bytes = MatrixAvroWriter.writeBytes(people)
assert MatrixAvroReader.read(bytes)[0, 'person'] == [name: 'Alice']
assert MatrixAvroReader.schema(bytes).getField('person').schema().types[1].name == 'person_record_2'

// Pin a distinct explicit name when downstream schemas require predictable names.
AvroWriteOptions options = new AvroWriteOptions().columnSchema('person',
    AvroSchemaDecl.record('PersonDetails', [name: AvroSchemaDecl.type(String)]))
assert MatrixAvroReader.read(MatrixAvroWriter.writeBytes(people, options))[0, 'person'].name == 'Alice'
```

Downstream fixed reader schemas or registries must account for names that change
on collision. Rename conflicting explicit declarations or use unnamed records
when automatic naming is desired. Record names compare by their full namespace.
No new options are required.

Avro UUID strings remain Java strings with their stored spelling on read,
including uppercase values. Avro `fixed(16)` UUID values now decode to canonical
lowercase strings. This creates a complete fixed UUID input file and imports it:

```groovy
import org.apache.avro.Conversions
import org.apache.avro.LogicalTypes
import org.apache.avro.Schema
import org.apache.avro.file.DataFileWriter
import org.apache.avro.generic.GenericData
import org.apache.avro.generic.GenericDatumWriter
import se.alipsa.matrix.avro.MatrixAvroReader

UUID id = UUID.fromString('00112233-4455-6677-8899-aabbccddeeff')
Schema fixed = LogicalTypes.uuid().addToSchema(Schema.createFixed('Id', null, null, 16))
Schema root = Schema.createRecord('Identifiers', null, null, false)
root.setFields([new Schema.Field('id', fixed)])
def record = new GenericData.Record(root)
record.put('id', new Conversions.UUIDConversion().toFixed(id, fixed, fixed.logicalType))
def output = new ByteArrayOutputStream()
try (def writer = new DataFileWriter(new GenericDatumWriter(root))) {
  writer.create(root, output)
  writer.append(record)
}
def imported = MatrixAvroReader.read(output.toByteArray())
assert imported[0, 'id'] == id.toString()
assert imported.type('id') == String
```

Exporting that imported Matrix uses its converted String type; it does not
preserve the original fixed schema. Use `AvroSchemaDecl.type(UUID)` to explicitly
write a UUID string schema. Such writes accept UUID objects and complete
36-character `8-4-4-4-12` hexadecimal strings in either case, preserving valid
string spelling. Shortened forms such as `1-1-1-1-1`, braces, whitespace, and
non-hexadecimal characters are rejected with `AvroSchemaException`, including
column and zero-based row context. Historical string reads are unchanged.

Avro dates store signed 32-bit epoch days (`Integer.MIN_VALUE` through
`Integer.MAX_VALUE`). Local timestamp writes store signed 64-bit epoch
microseconds, interpreted at UTC with submicrosecond digits truncated. The
writer exposes no local-timestamp-millis declaration; millis conversion remains
internal. Out-of-range values fail with `AvroSchemaException` whose cause is the
arithmetic overflow. Instant/timestamp-millis overflow receives the same contextual exception.
Temporal mappings retain their documented precision.

```groovy
import se.alipsa.matrix.avro.*
import se.alipsa.matrix.avro.exceptions.AvroSchemaException
import se.alipsa.matrix.core.Matrix
import java.time.LocalDate
import java.time.LocalDateTime

Matrix dates = Matrix.builder('Dates')
    .columns(date: [LocalDate.ofEpochDay(Integer.MAX_VALUE)])
    .types(LocalDate).build()
assert MatrixAvroReader.read(MatrixAvroWriter.writeBytes(dates))[0, 'date'] == dates[0, 'date']

// Use null for an unbounded sentinel when that suits the application's semantics.
LocalDate sentinel = LocalDate.MAX
Matrix optional = Matrix.builder('Dates')
    .columns(date: [sentinel == LocalDate.MAX ? null : sentinel]).types(LocalDate).build()
assert MatrixAvroReader.read(MatrixAvroWriter.writeBytes(optional))[0, 'date'] == null

Matrix tooFar = Matrix.builder('Dates')
    .columns(when: [LocalDateTime.of(300000, 1, 1, 0, 0)])
    .types(LocalDateTime).build()
try {
  MatrixAvroWriter.writeBytes(tooFar)
  assert false: 'Expected microsecond overflow'
} catch (AvroSchemaException failure) {
  assert failure.columnName == 'when'
  assert failure.rowNumber == 0
  assert failure.cause instanceof ArithmeticException
}
```

Year 300000 fits millisecond storage but not the public writer's microsecond
storage. `LocalDate.MIN` and `LocalDate.MAX` similarly exceed Avro's date range.
File/Path writes to regular files in writable directories use a temporary file
in the destination directory and atomically replace the destination only after
writing, closing, and syncing the staged file succeed. Failures preserve an
existing destination and remove the temporary file. Read-only destinations are
rejected. Symbolic links are resolved first, preserving the link and replacing
its real destination, including when a link chain ends at a file not yet created.
Relative link targets resolve against the real parent directory, including
when the parent is itself reached through a symlink. Link chains longer than 40
links are rejected to guard against cycles. New files use ordinary permissions
filtered by the process umask; staged rewrites use the existing POSIX permission bits plus owner read
and write access so the writer can produce and copy staged data. Only the owner
gains these staging permissions. They are explicitly applied after file creation
so a restrictive umask cannot prevent staging. New files retain the permissions
produced by the umask when moved into place. The exact destination bits are restored before
atomic replacement; a denied replacement restores owner access for the copy
fallback, which leaves the existing destination permissions unchanged. The
staged file is assigned the destination POSIX group before data is written. If that group cannot
be assigned, the writer uses a direct write to the destination instead.

Atomic replacement changes the file's identity: other hard links keep the old
contents, and file owner, ACLs, and extended attributes are not copied. The
existing POSIX group is preserved as described above. Syncing
the staged file does not guarantee that the rename survives power loss; directory
sync and filesystem guarantees also matter. Filesystems without atomic move
support reject staged writes without replacing the destination.

Existing special files (such as devices and FIFOs), and writable files in
non-writable directories, use direct writes for compatibility. Existing files
owned by a different user also use direct writes after staging. If replacement
raises `AccessDeniedException` for an existing writable regular file, the writer
falls back to copying the validated staged content directly into that file. This
allows writes in sticky shared directories where replacement is forbidden.
These writes and
caller-owned streams may contain partial output after an I/O or value validation
failure; they do not have the staged replacement guarantee.
Schema-name conflicts are checked before output begins.

OutputStream writes forward bulk arrays, flush output, and leave the caller's
stream open on success and failure. File/Path writes close streams they open,
even if Avro's final flush fails. When writing and cleanup both fail, the original
failure is primary and cleanup failures are suppressed. Only the staged replacement cases described above provide atomic file
replacement; no throughput guarantee is made.

## License

Same license as the parent Matrix project (MIT). See the repository [LICENSE file](../LICENSE).
