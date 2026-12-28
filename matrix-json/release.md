# Matrix-Json Release history

## v3.0.0 (unreleased)
- Preserve jar/classpath URL reads; build decode-error labels lazily, retain raw path escaping without double encoding, and retain paths for unencoded/non-RFC URLs and name the entry path after the first !/ for jar URLs, omitting the outer archive location and credentials; !/ in entry queries cannot replace the entry label. Reject null charsets before opening byte sources.
- Create temporary files for existing POSIX targets atomically with mode 0600 before owner/group/mode restoration. Resolve new output parents through the filesystem to preserve symlink/.. semantics.
- Add `allowDuplicateProperties` (default false) to direct readers and typed/SPI options. Trusted callers can opt out of strict duplicate detection for last-value-wins parsing; other validation and concurrent strict reads remain unaffected.
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- Upgrade dependencies:
  - tools.jackson:jackson-bom 3.2.2 -> 3.3.1

- Require matrix-core 3.9.0 or later; the normal jar built against development core 4.0.0 was verified at runtime with released core 3.9.0 and Groovy 6. No core 4.0.0 release-order dependency is required.
- Serialize file output to a temporary sibling before replacement, preserving existing contents on preparation/serialization failures, including custom cell errors. Formatter validation/application now happens before directory/file creation and runs once per value.
- File replacement requires a writable parent as well as a writable target. Preserve POSIX owner/group/mode; attempt to restore ownership/group (including privileged writers), refusing only when preservation fails. New files retain normal creation permissions/umask. ACLs/extended attributes may change and hard-link sharing is broken. Existing symlinks are followed; dangling symlinks are rejected. Windows handles denying delete/rename sharing prevent replacement. Parent directories created before a later failure can remain. Cleanup failures are suppressed on the primary failure.
- Support Path outputs on other filesystem providers. Attempt atomic replacement, falling back only when unsupported; failed non-atomic moves have provider-dependent target state. Neither path promises crash durability. UTF-8 file output keeps replacement encoding for lone surrogates.
- SPI File writes use the same replacement policy and have no bypass option. Callers requiring legacy in-place output can explicitly use JsonWriter.to(Writer), accepting opening/truncation risks and caller ownership (see README example).
- Reject malformed/unmappable encoded input for all byte read entry points, including explicit legacy charsets. Errors identify the configured charset/source and retain decoding causes; URL labels omit user-info/query/fragment. Caller Reader decoding errors identify an unknown charset. Caller-supplied streams/readers are closed on success/failure.
- Accept one leading decoded U+FEFF for String/Reader and configured-charset inputs, including UTF-8/UTF-16LE/BE/UTF-32LE/BE BOMs. Generic decoders first consume their own signatures. Repeated decoded BOMs and BOMs after whitespace remain invalid; BOM-only input becomes empty input. String parsing remains direct.
- Reject duplicate JSON property names by default (including escaped equivalents) with StreamReadException before values can be overwritten; allowDuplicateProperties=true opts out; flattened-path collisions remain IllegalArgumentException.
- Preserve empty-key object segments in flattened paths (for example {"":{"a":1}} produces .a); root empty scalar column names continue round-tripping, and empty-key arrays retain [0]/[1] names.
- Correct Groovy/setup compatibility, published versus development dependency examples, and memory guidance in README/tutorial/GroovyDoc: incremental reading still retains the complete Matrix plus the largest parsed row; column formatting clones the Matrix.

## v2.3.2, 2026-09-22
- Upgrade dependencies:
  - com.fasterxml.jackson:jackson-bom 2.22.1 -> tools.jackson:jackson-bom 3.2.2
  - com.fasterxml.jackson.core:jackson-core 2.22.1 -> tools.jackson.core:jackson-core 3.2.2
  - com.fasterxml.jackson.core:jackson-databind 2.22.1 -> tools.jackson.core:jackson-databind 3.2.2
- Migrate matrix-json internals from Jackson 2 (`com.fasterxml.jackson.*`) to Jackson 3 (`tools.jackson.*`).
  Production API (`JsonReader`/`JsonWriter`) is unchanged.
- `JsonWriter.to(Writer)` now flushes but leaves caller-owned writers open. `LocalDateTime` and
  other temporal values are serialized losslessly, with a new `dateTimeFormat` option for
  `LocalDateTime`; Java SQL date/time types and legacy `Date` values have explicit stable output.
- Reject invalid date patterns and invalid column formatter/type options at configuration time.
  Supplying `dateFormat: null` now raises `IllegalArgumentException` instead of retaining the
  default date format.
- Reject null, scalar, and nested-array JSON array elements, as well as content after a JSON array,
  with `IllegalArgumentException`.
- Write non-finite floating-point values as JSON `null`.
- Derive file and URL matrix names through matrix-core's `SourceNameUtil`, including decoded URL
  paths. Requires matrix-core 3.9.0 or later.

## v2.3.1, 2026-07-09
- Dependency update: com.fasterxml.jackson:jackson-bom 2.21.2 -> 2.22.0
- fix `indent` write option being silently inverted when passed as a String (Groovy's truthy `as boolean` coercion treated `indent: "false"` as `true`); now validates Boolean/String values strictly and throws `IllegalArgumentException` unless the trimmed, case-insensitive value is `true` or `false`
- fix `JsonReader` silently dropping rows when a JSON array's objects all flatten to zero key/value pairs (e.g. `[{}, {}, {}]` reported 0 rows instead of 3); row count is now preserved on the resulting zero-column `Matrix`
- fix `JsonWriter` dropping rows when writing a zero-column `Matrix` that has a non-zero row count (the round-trip counterpart of the `JsonReader` fix above); it now writes one empty object per row instead of an empty array

## v2.3.0, 2026-06-21
- Breaking: remove deprecated `JsonImporter` and `JsonExporter` classes (deprecated since v2.1.2). These were source- and binary-incompatible removals; replace `JsonImporter.parse(...)` calls with `JsonReader.read(...)` and `new JsonExporter(matrix).toJson(...)` calls with `JsonWriter.write(matrix)...asString()`/`.to(...)`. The static `JsonExporter.toJson(matrix, ...)` becomes `JsonWriter.write(matrix).asString()` (add `.indent()` for pretty-printing), and the static `JsonExporter.toJsonFile(matrix, file, ...)` becomes `JsonWriter.write(matrix).to(file)` (again with `.indent()` as needed). The `new JsonExporter(Grid, List<String>)` constructor has no direct equivalent: build a `Matrix` first (`Matrix.builder().data(grid).columnNames(columnNames).build()`), then call `JsonWriter.write(matrix)`
- migrate all internal tests and the `matrix-bom` integration test from `JsonImporter`/`JsonExporter` to `JsonReader`/`JsonWriter`

## v2.2.0, 2026-04-29
- add service registration (`JsonFormatProvider`) so `Matrix.read(file)` / `matrix.write(matrix, file)` auto-detect `.json` files via `ServiceLoader`
- add fluent `WriteBuilder` API for `JsonWriter`: `JsonWriter.write(matrix).indent().to(file)`
- add matrix name derivation from file/URL in `JsonReader`
- add `matrixName` option to `JsonReadOptions` to override file-derived name
- add type-conversion support (`types`, `dateTimeFormat`) to `JsonReadOptions` / `JsonFormatProvider`
- add `readString(String)` convenience method to `JsonReader`
- add missing `Path` and `String` write overloads for the formatter variant of `JsonWriter`
- switch `JsonWriter` from Groovy's `groovy.json.*` to Jackson streaming API (O(columns) peak memory)
- remove `groovy-json` build dependency (Jackson used for both reading and writing)
- enable build-level `@CompileStatic` for all production code
- add module-level CodeNarc configuration with `ignoreFailures = false`
- fix NPE risk in `writeString` when `columnFormatters` is null
- fix resource leak in `JsonReader.read(File, Charset)` (nested `withCloseable`)
- fix missing directory/parent-dir guards in formatter `write(File, ...)` overload
- deprecate all existing static methods on `JsonWriter` in favor of fluent API
- change JSON float parsing to deserialize floating-point numbers as `BigDecimal` instead of `Double` so imported decimal values keep their exact textual precision
- upgrade dependencies
  - com.fasterxml.jackson.core:jackson-core 2.21.0 -> 2.21.2 
  - com.fasterxml.jackson.core:jackson-databind 2.21.0 -> 2.21.2

## v2.1.2, 2026-01-31
- deprecate JsonImporter and JsonExporter in favor of JsonReader and JsonWriter
- change implementation to use Jackson streaming API instead of JsonSlurper for improved memory efficiency (O(1) memory regardless of JSON size)
- add duplicate key detection in flatten() to prevent silent data loss
- add URL and Path support to JsonImporter (matching matrix-csv API)
- add static export methods to JsonExporter for API consistency
- add comprehensive test coverage for edge cases (empty arrays, single rows, null handling)
- add input validation to prevent writing empty or null matrices
- fix JsonImporter mutation and iteration assumptions
- fix TOCTOU race condition in JsonWriter file creation
- replace broad exception catches with specific exception types
- upgrade dependencies
  - com.fasterxml.jackson.core:jackson-core [2.20.0 -> 2.20.1]
  - com.fasterxml.jackson.core:jackson-databind [2.20.0 -> 2.20.1]
  
## v2.1.1, 2025-09-06
- Upgrade dependencies
  - com.fasterxml.jackson.core:jackson-core [2.18.3 -> 2.20.0]
  - com.fasterxml.jackson.core:jackson-databind [2.18.3 -> 2.20.0]
  - org.jsoup:jsoup [1.21.1 -> 1.21.2]
  
## v2.1.0, 2025-04-01
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-json/2.1.0/matrix-json-2.1.0.jar)
- rename package from se.alipsa.matrix.matrixjson to se.alipsa.matrix.json

## v2.0.0, 2025-03-12
- require JDK 21

## v1.1.0, 2025-01-08
- adapt to matrix core 2.2.0

## v1.0.0, 2024-10-31
- initial version
