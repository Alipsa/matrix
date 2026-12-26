# Matrix-arff release history

## v0.4.0, (unreleased)

- Use a proleptic Gregorian calendar for UTC DATE reading and writing, preserving historical ISO fields
  **(changed)**. Pre-cutover UTC instants may differ from earlier releases; WEKA retains its legacy calendar.
- Require an unquoted `G` era field for UTC output of ISO years 0 and earlier, failing before output if absent
  **(changed)**. Era-bearing BCE round trips remain supported.
- Validate LocalDate/LocalDateTime/Instant conversion range before writing in both modes, preventing partial output
  for values outside java.util.Date's range **(changed)**.
- Parse nominal declarations and trailing attribute weights separately. Malformed known-type weights, unexpected
  text after known type keywords, and nominal suffixes are errors in every mode; unknown type prefixes containing
  braces no longer bypass strict validation **(changed)**. All supported types retain ignored BigDecimal attribute
  weights, including negative, non-ASCII, and out-of-double-range values.
- Read braces within unquoted DATE format tokens as part of the format instead of nominal declarations **(changed)**.
  Separate a following weight with whitespace; quote formats beginning with `{`. Malformed unquoted leading-brace
  DATE declarations now fail with a contextual header error **(changed)**.
- Fix omitted sparse relational values sharing nested matrices or dates with other rows; modifying one
  synthesized relation no longer changes another row **(changed)**.
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- Fix headers being ignored under locales with special casing rules, such as Turkish.
- Validate the full write schema, cells and target encoding before opening a file; invalid options or contents leave
  existing files untouched. Writer I/O errors now reach the caller instead of being silently swallowed **(changed)**.
- Reject duplicate Matrix column names on write, including in relational values **(changed)**.
- Missing `@DATA`, unknown header keywords and stray content before `@DATA` are errors in every mode **(changed)**.
  Empty/comment-only input remains supported. Keywords require whitespace, a quote or `{` after the keyword
  (`@relationship` is no longer treated as `@relation`) **(changed)**. Ignore an initial UTF-8 BOM.
- Validate cells against declared types: reject values outside nominal mappings, non-numeric NUMERIC/REAL/INTEGER
  cells, fractional INTEGER values, and DATE strings that do not completely match the column format (including in
  WEKA mode). Numeric strings such as `'1.5'` and matching DATE strings remain supported **(changed)**.
- Numeric strings must contain only ASCII characters without surrounding whitespace. Empty/blank strings and `'?'`
  are rejected; use `null` to write a missing numeric value (`?`) **(changed)**.
- Add `ArffReadOptions.integerType`: `Integer` (default), `Long` for large integral values, or `BigDecimal` to also
  accept fractions. Sparse defaults use the selected type; SPI accepts Class values or case-insensitive type names.
- Add read/write `charset` options (UTF-8 by default); decoder-only charsets are rejected when setting write options.
  Malformed input bytes now fail instead of being replaced with U+FFFD; unencodable output and unpaired UTF-16
  surrogates are rejected before writing bytes **(changed)**.
- Nominal declarations accept whitespace as well as commas between values; quote values containing spaces.
  Trailing/doubled commas no longer declare an empty value (use `''`); duplicate values are errors **(changed)**.
  Accept `@attribute c{a,b}` without a separating space **(changed)**.
- Warn once per read about dense row-length mismatches in lenient mode, including nested relational rows.
- Write Boolean columns as `{false,true}` nominal attributes, including explicit nominal columns without mappings;
  read-back values are strings **(changed)**.
- Stop nominal inference as soon as the threshold is exceeded; avoid match-list allocations for single scanner lookups.
- Use NIO streams for Path inputs/outputs, including zip filesystems, and reject null output paths explicitly.

## v0.3.0, 2026-09-22
Weka compatibility release. Files written by matrix-arff now interoperate with Weka across the documented supported
behavior and limitations.
Behaviour changes are marked **(changed)**.
- Add `ArffEscapes` and align writer quoting with Weka's `Utils.quote`: tabs, newlines, carriage returns, `"`, `\` and
  `%` anywhere in a value or identifier are now escaped (`\t`, `\n`, `\r`, `\"`, `\\`, `\%`) and quoted **(changed:**
  such values were previously written raw, producing files Weka could not read**)**
- Reader decodes Weka escapes inside quoted tokens: `\n`, `\t`, `\r` become the control character and `\"`, `\%`, `\\`,
  `\'` the literal character, in relation names, attribute names, nominal declarations, dense and sparse values
  **(changed:** `\n` previously decoded to the letter `n`**)**
- `%` outside a quoted token starts a comment anywhere on a line, as in Weka **(changed:** previously only a `%` at the
  start of a line was a comment; an unquoted value such as `50%` now reads as `50`. Since 0.3.0 the writer quotes and
  escapes every value containing `%` (before, only nominal values *starting* with `%` were quoted)**)**
- Sparse rows follow the ARFF specification as implemented by Weka: an omitted attribute is `0` (NUMERIC/INTEGER `0`,
  first declared nominal value, epoch DATE, and for STRING the first explicit value in that column — Weka's dictionary
  index 0 — or `null` when there is none); only an explicit `?` is missing **(changed:** omitted attributes were
  previously `null`**)**
- Read `relational` attributes (`@attribute bag relational … @end bag`, nested declarations allowed): each cell becomes a
  nested `Matrix` (column type `Matrix`) whose rows may be dense or sparse **(changed:** `relational` was an unknown
  type read as STRING**)**
- Dense `@DATA` rows may be comma-, tab-, or space-delimited, as the ARFF specification allows; a run of delimiters
  and blanks is one separator as in Weka, except that each extra comma still reads as an empty (missing) field
  **(changed:** an unquoted tab or space inside a value now separates values, as it does in Weka; matrix-arff has
  quoted values containing spaces since 0.2.x and values containing tabs since the escaping change in this release**)**
- Reject single or double quotes that begin in the middle of an unquoted dense-row or nominal-declaration token
  **(changed:** values such as `it's` were previously accepted unquoted; write them as `'it\'s'`**)**. Blanks after a
  closing quote are syntax and are no longer appended to the value
- Fix `@RELATION '` (lone quote) throwing `StringIndexOutOfBoundsException`; it is now an `IllegalArgumentException`
  with line context
- Fix DATE attribute formats containing escaped quotes (`date 'yyyy-MM-dd\'T\'HH:mm:ss'`, the form Weka and this
  module write for the default pattern) failing to parse; a Date column written with default options now round-trips
- Accept unquoted DATE formats (`date yyyy-MM-dd`) as Weka does; trailing text after the format is now a parse error
- `DATETIME` and other types merely starting with `date` are no longer treated as DATE
- Add `ArffReadOptions.omittedStringFallback(value)`: the value of a sparse-omitted STRING cell whose column has no
  explicit value (`'0'` reproduces Weka's raw value and liac-arff's string)
- Fix `LocalDate` and `LocalDateTime` values being shifted by the JVM's zone offset when written (regression from the
  UTC formatter introduced in 0.2.1)
- Write `NaN` and infinite `Double`/`Float` values as `?` (missing) instead of literals Weka and the reader reject
- Reject DATE values with trailing text (`'2026-03-18garbage'`); `SimpleDateFormat.parse` silently ignored it
- Reject duplicate `@ATTRIBUTE` names and empty nominal declarations (`{}`) with a parse error, as Weka does
- INTEGER attributes accept integral decimals such as `35.0` (Weka treats `integer` as numeric); non-integral or
  out-of-range values are still rejected
- Support ARFF instance weights: `ArffReadOptions.instanceWeightColumn(name)` reads a trailing `{w}` into a NUMERIC column
  (1 when absent) and `ArffWriteOptions.instanceWeightColumn(name)` writes that column as `,{w}`; without the option
  weights are parsed and discarded instead of being treated as an extra row value
- Weka 3.8 attribute weights (`@attribute x numeric {0.5}`) are recognised and ignored instead of being read as a nominal
  declaration
- Write `Matrix`-typed columns (or columns forced with `attributeTypesByColumn: [col: RELATIONAL]`) as `relational`
  attributes; the sub-relation schema is derived from all nested matrices in the column (identical columns and types
  required), nested relational columns are supported, and a nested `instanceWeightColumn` is written as `{w}`
- `strict(true)` (or the new `failOnUndeclaredNominalValue(true)`) rejects nominal data values that are not in the
  attribute declaration, as Weka does; the lenient default still accepts them
- Add `dateMode` to `ArffReadOptions` and `ArffWriteOptions`: `ArffDateMode.UTC` (default, unchanged: UTC, `Locale.ROOT`,
  whole value must match) or `ArffDateMode.WEKA` (the JVM's default time zone and locale, text after the date ignored)
  to get exactly the `Date` instants Weka computes on the same machine
- Create one date formatter per DATE attribute instead of one per cell when reading and writing; add
  `ArffDateFormats.DEFAULT_PATTERN`
- `ArffWriteOptions.toMap()` returns immutable collections instead of the option object's internal state

## v0.2.1 - 2026-04-30
- Fix nominal sentinel values (`?`, empty string, `%`-prefixed) being written unquoted, causing lossy ARFF round-trips
- Add `ArffDateFormats` utility to share strict (`lenient=false`), UTC, `Locale.ROOT` date formatter creation between reader and writer
- Fix date parsing to reject invalid dates (e.g. `2026-02-31`) instead of silently normalizing them
- Fix published SCM URL in POM (`matrix-arff/tree/master` → `tree/main/matrix-arff`)
- Apply module-wide `@CompileStatic` via `compileStatic.groovy` build configuration
- Add regression tests for nominal sentinel round-trips, invalid date rejection, and UTC date output
- Fixed all codenarc warnings and change the build to fail on any new warnings.

## v0.2.0 - 2026-03-18
- add sparse ARFF data row read support with validation for duplicate and out-of-range attribute indices
- add `ArffFormatProvider` and service registration so `.arff` files work with the generic `Matrix.read(...)` / `matrix.write(...)` SPI API
- expand `ArffReadOptions` with `fallbackMatrixName` support, strict validation toggles, and richer parser error messages with line context
- expand `ArffWriteOptions` with configurable schema generation, including nominal inference controls, forced per-column ARFF types, and global/per-column DATE formats
- add typed options-first direct API overloads for ARFF reads and writes, and align the SPI provider with those typed paths
- refactor `MatrixArffWriter` so direct API and SPI writes share one typed schema-resolution path
- document the current ARFF API surface and defaults in the README and tutorial, including sparse input, strict mode, explicit schema control, and SPI round-tripping examples

## v0.1.0 - 2026-01-30
Initial release
Support for reading arff files into a matrix and writing a matrix to an arff file
