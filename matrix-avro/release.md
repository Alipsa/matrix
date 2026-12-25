# Matrix-avro release history

## v0.4.0 (unreleased)
- Report explicit record-name conflicts with distinct nested record (`a.b`), array (`a[]`), and map (`a{}`) locations and the actual top-level Matrix column. Rejected schemas no longer create missing parent directories.
- Generate collision-safe Avro record names, including unnamed records inside explicit declarations. Reuse equal explicitly named declarations and reject conflicting explicit names before opening output. Generated names change only when needed to prevent collisions; downstream fixed schemas and registries may need matching names.
- Read 16-byte fixed UUIDs as canonical UUID strings. Existing string UUID reads retain their spelling. UUID writes now require the full 8-4-4-4-12 hexadecimal form (either case) and reject malformed strings with column and zero-based row context.
- Reject dates, timestamps, and local timestamps outside their Avro storage ranges with `AvroSchemaException`, retaining the arithmetic cause, column, and zero-based row. Local timestamp writes remain microsecond precision, with submicrosecond digits truncated. File/Path writes stage output in a sibling temporary file and atomically replace the destination after successful close, preserving existing contents on failure. Read-only destinations are rejected, symbolic link chains (including dangling destinations and aliased parent directories) are followed with cycle protection, new files respect umask, and staging retains existing POSIX permissions for other users while adding owner read/write access; exact destination bits are restored for atomic replacement. Copy fallbacks retain staging owner access and leave destination permissions unchanged. Staging owner access is explicitly restored after creation, even when the umask removes it; new output files retain their umask-derived final permissions. The destination POSIX group is assigned before writing staged data; assignment failure uses direct writes. Staged data is synced before replacement. Special files, writable files in non-writable directories, and files owned by another user use direct writes; denied replacements of existing writable regular files fall back to copying validated staged content; these and caller-owned streams may contain partial output on failure. Atomic replacement detaches hard links and does not copy the file owner, ACLs, or extended attributes.
- Forward OutputStream exports in bulk while leaving caller-owned streams open. Preserve the primary write failure and suppress cleanup failures. Always release writer-owned file streams, including when container creation or Avro's final flush fails.
- Align published runtime dependencies for Maven and Gradle consumers: Jackson 2 BOM/core/databind 2.22.1 -> 2.23.1, Commons IO 2.20.0 -> 2.22.0, Commons Lang 3.18.0 -> 3.22.0, Commons Codec 1.19.0 -> 1.23.0, and SLF4J API 2.0.18 -> 2.0.20. Retain Avro 1.12.2 and Commons Compress 1.28.0; no logging provider is added.
- Make scalar class-map typing explicit for Groovy 6.0.1 static checking.
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- Preserve interpolated and other non-String map keys through normalized lookup in record validation and writing. Reject null keys and normalized-key collisions in records and maps with column, row, and nested path diagnostics.
- Read columns with schema-derived converted Java types instead of always Object, including empty/all-null columns. This changes `matrix.type(column)` and type comparisons. Read-then-write FLOAT and small-valued LONG schemas now remain FLOAT and LONG instead of DOUBLE and INT; downstream consumers with fixed reader schemas should account for the change. Original enum/fixed schemas are not preserved by converted Java types.
- Write declared Byte/Short (and primitive byte/short) columns as INT, including nested values. Reads widen these values to Integer.


## v0.3.1, 2026-09-22
- Decimal schema inference now uses the shared column profile from matrix-core 3.9.0; matrix-core 3.9.0 or later is required.
- Legal multi-branch unions are now decoded through Avro's branch resolver. Conversion errors retain the full public target label, such as `UNION[NULL, INT, STRING]`.
- `BigInteger` is now lossless `bytes` `decimal(precision, 0)`, marked with `se.alipsa.matrix.javaType: java.math.BigInteger`; it is no longer narrowed to `long`. Generic consumers should read this as a standard decimal, and Matrix reader schemas that omit the marker read it as `BigDecimal`.
- Decimal writes accept mixed finite integral, `BigInteger`, `BigDecimal`, `Double`, and `Float` values. A `BigInteger` forces lossless decimal storage even when decimal inference is disabled; nested BigDecimal positions use decimal inference when enabled. Declared decimal schemas round only `Double` and `Float` values to their declared scale using `HALF_UP`; `BigDecimal`, integral, and `BigInteger` values must already fit that scale.
- Non-finite `Double` and `Float` values (`NaN`, positive infinity, and negative infinity) are retained in inferred Avro `double` positions, including untyped scalar, list, and map values. They are rejected with column and row context only when written to a decimal, `int`, or `long` schema.
- `AvroSchemaDecl.bigInteger(precision)` is available for explicit lossless scale-zero decimal declarations. Existing `type(BigInteger)`, `arrayOf(BigInteger)`, and `mapOf(BigInteger)` calls remain supported and use the default precision of 19, covering the range previously supported by Avro `long`.
- SPI `inferPrecisionAndScale` now parses Booleans and trimmed case-insensitive `true`/`false` strings strictly; strings such as `false` no longer use Groovy truthiness.
- Write-time `AvroSchemaException`s (for example a non-finite value reaching a declared decimal or long column) now carry the 0-based row number, available through `getRowNumber()`, alongside the column name.
- The writer reads raw column values, so declared `int`/`long` columns accept losslessly convertible numeric values (for example `5L` or `2.0d` in an `Integer` column) and reject lossy conversions (fractional, out-of-range, or non-finite values) with column and row context instead of silently narrowing them.
- Dependency upgrades
  - org.apache.avro:avro 1.12.1 -> 1.12.2

## v0.3.0 2026-05-01
- matrix-avro now compiles Groovy statically by default via config/groovy/compileStatic.groovy; explicit @CompileStatic annotations were removed.
- CodeNarc is now enforced for the module with ignoreFailures = false, and warnings were fixed.
- Schema inference was hardened/refactored through ColumnProfile, especially for mutable/object-typed columns, decimal metadata, lists, maps, and record-like maps.
- fixed pre-epoch `local-timestamp-millis` reads by using floor modulo for nanosecond remainders
- made explicit `timestamp-millis` writes of `LocalDateTime` timezone-stable by interpreting them at UTC
- aligned stream ownership with the public docs
  - `InputStream` read/schema overloads leave caller-owned streams open
  - `OutputStream` write overloads leave caller-owned streams open
- removed the writer schema cache so mutated matrices cannot reuse stale schemas
- added public schema inspection APIs through `MatrixAvroReader.schema(...)`
- added convenience factories and shortcuts
  - `AvroReadOptions.defaults()` and `AvroReadOptions.named(...)`
  - `AvroWriteOptions.defaults()` and `AvroWriteOptions.exactDecimals()`
  - `MatrixAvroWriter.writeExactDecimals(...)` and `writeExactDecimalBytes(...)`
  - `AvroSchemaDecl.decimalColumn(...)`, `arrayOf(...)`, and `mapOf(...)`
- tightened public validation for schema building and null options
- refreshed README, tutorial, and cookbook examples for schema inspection and decimal-safe writes

## v0.2.0 2026-03-19

- clarified reader option semantics and naming precedence
  - `AvroReadOptions.matrixName(...)` wins first
  - otherwise the Avro record name is used
  - otherwise a source-derived fallback such as the file name or `AvroMatrix` is used
- aligned the supported read option surface with the implementation
  - `readerSchema(...)` remains the schema-evolution entry point
  - non-functional read options were removed from the public contract
- aligned writer defaults and validation
  - schema naming now prefers `schemaName(...)`, then `matrix.matrixName`, then `MatrixSchema`
  - invalid `compressionLevel` and `syncInterval` values now fail fast
- added explicit per-column schema control for writes
  - fixed decimal precision and scale with `AvroSchemaDecl.decimal(...)`
  - explicit array element, map value, scalar, and record declarations with `AvroSchemaDecl`
  - SPI support through `columnSchemas`
- refreshed the README, tutorial, and cookbook around the typed options-first APIs
- corrected Maven publication metadata for the Avro module
  - POM name, description, license URL, and SCM URLs now point at the Avro module on the `main` branch
  - the release script now uses the module-local Gradle wrapper and the final `0.2.0` module version

## v0.1.0 2026-01-30
initial release
Support for reading an avro file into a matrix and writing a matrix to an avro file
