# Matrix Core Release History


## 4.0.0-SNAPSHOT (development)
- Add Boolean-only `MatrixBuilder.csvString(..., [trim: false])` to preserve decoded header/value whitespace; default true retains previous trimming. Null tokens still match trimmed text. Explicit non-String/Object `#types:` conversions receive trimmed text; String/Object values retain whitespace. Index directives retain exact matching and do not index padded headers.
- Remove structural CRLF across quoted, unquoted, and recovery record splitting without trimming field data. LF (default or explicit) and CRLF separators work with exact final-header/value preservation. A lone CR at EOF remains data when trimming is disabled, unlike matrix-csv's automatic CR record detection; automatic CR-only detection is not added.
- Update Groovy 6.0.1 -> 6.0.2. Preserve normal scalar property assignment and List-valued column
  assignment with compatible metaclass delegation.
- Update the shared JaCoCo agent to 0.8.16.
- `putAt` append now adds a complete row, padding other columns with null. For example, on a two-row matrix `m[2, 'a'] = 9` creates row 2 in every column. Appends into non-rectangular matrices and fractional indices throw `IllegalArgumentException`; existing in-range cell writes remain supported.
- Fix `toCsvString` → `csvString` round trips (`csvString` uses the `quoteString` option, default `'"'`) for quoted embedded row delimiters (including CRLF), escaped quotes and comment-prefixed first-column values. CSV comments containing quotes no longer consume subsequent records. Quotes open only at field start after optional whitespace; a mid-field quote such as `5"pipe` remains literal, while `"ab"c` reads as `abc`. This quote rule also applies to the delimited `data(File/Path/URL/InputStream)` reader paths when `stringQuote` is supplied (default: empty/disabled). Those readers still process physical lines and do not support multiline quoted cells or comment directives. All reader paths trim cells by default and map configured NA/null literals to null even when quoted. A stray field-start quote closed on a later line can still merge records; an unclosed quote at EOF warns and recovers physical lines.
- `Row.move` validates only the affected positions against raw declared types before writing; unrelated invalid cells do not block a move. Cross-type moves throw atomically, including Integer into BigDecimal; null and Object declarations remain allowed. `Matrix.moveValue` delegates to this guard. `Row.set` retains raw assignment semantics: call `validate(true)` to detect incompatible values.
- Default means, selected-column means and variances use DECIMAL128 division (up to 34 significant digits), preserving small magnitudes such as `Stat.mean([1e-20, 2e-20]) == 1.5e-20`. Summary, Markdown and CSV may display longer means. Explicit `mean(values, scale)` keeps fixed decimal places with HALF_UP, and `meanBy(..., scale=9)` still rounds its output; standard deviation retains DECIMAL64 square-root precision.
- Min/max, quartiles and built-in rolling numeric operations skip NaN/infinities. Numeric rolling `minPeriods` counts the finite population. Custom `RollingMatrix.apply` still counts raw rows; custom `RollingColumn.apply` counts non-null values.
- `meanBy` keeps groups without numeric values and returns a null mean. `frequency` merges numeric families and decimal scales with input-order-independent plain numeric labels (`100`, not `1E+2`); numeric `1`, string `'1'`, null and string `'null'` are distinct buckets. Colliding display labels use `Number` for numeric keys and the runtime type otherwise (for example `1 [String]` and `1 [Number]`); remaining collisions receive numeric suffixes. Quartiles retain sorted index `round((n-1)*p)` for p=0.25/0.75; `[1,2,3,4]` gives `[2,3]`, differing from type-7 interpolation, which remains a possible future major-version change.
- Numeric `asLocalDateTime` uses the system zone's offset at the converted epoch second. Numeric `asCharacter` requires an integral value in the character range; fractional, overflowing and non-finite inputs return `valueIfNull` (default null). Integral decimal values such as `65.00G` still convert to `'A'`.
- **Breaking:** default Row integer accessors reject overflow rather than wrapping/saturating, for Byte/Short/Integer/Long (and primitives); BigInteger has no finite range limit. Fractions truncate toward zero before range checking, so `2147483647.5G` converts to Integer.MAX_VALUE. NaN/infinity return null in default and typed Row reads, including BigInteger (whose typed Row path previously threw). Typed Row BigInteger numeric reads and floating Long reads share the new guard, avoiding decimal-text rounding at Long boundaries; the direct ValueConverter APIs retain their existing conversion rules. Unboxing a null result (`int x = row[0]`) now fails instead of producing a fabricated zero. Malformed strings still throw in default reads. Other Number subclasses inherit the typed converter's potentially lossy floating fallback and null results; direct ValueConverter APIs are unchanged apart from the character/epoch fixes above.
- Fix `row['a', 'b']` selection and common-supertype resolution for unrelated interfaces. Public Row construction validates content width. Remove shaded ANTLR nullability annotations from core APIs.
- Decimal precision/scale profiles ignore non-finite values instead of failing in SQL/Avro profiling. `ListConverter.toDoubleArray` rejects null elements with `IllegalArgumentException` naming the first index, including clustering inputs in matrix-stats KMeans.
- Logger varargs use `String.format` syntax (not `{}` substitution); invalid formats, including literal percent text with arguments, fall back to the raw message and arguments without propagating format exceptions.
- All column rename paths preserve indexes by original column position without rebuilding an existing index. `rename(Map)` resolves names simultaneously, supports swaps and rejects an unknown name before changing anything. Duplicate original names resolve to the first occurrence; stale indexed names fail clearly.
- `clone()` preserves metadata, recursively copying acyclic standard mutable List/Map/Set graphs to ArrayList/LinkedHashMap/LinkedHashSet with encounter order and repeated references preserved. Cyclic graphs, specialized collections (including Range, Column and Row), immutable wrappers, Date, arrays and other values remain shared. Copied sorted collections do not retain their comparators. Select/subset/lookup/empty-matrix copy paths keep omitting source metadata.
- Compare raw cell values in `diff`, so invalid declared types do not throw during diagnosis. Fix asymmetric forced `diff` column bounds, copy clipboard options before adding defaults, and right-align primitive numeric declarations consistently in HTML/Markdown. Correct CSV and printer option documentation.
- Fix format registry describe line breaks and dotfile extensions; use Locale.ROOT for format/directive normalization, including Turkish-locale uppercase `#INDEX:` input. `OptionMaps.normalizeKeys` documents last-wins collisions and null-key → `'null'` behavior.
- **Breaking:** remove `MapList.setData` and `ml.data = replacement`. `getData()`/`ml.data` return an unmodifiable live map view; map mutation throws, while list values remain live and mutable (`ml.data['a'] << value`). Java getter reads remain supported.
- Unknown columns in the two-argument Summary accessor return null. Clipboard read failures are wrapped with context. Grid constructors diagnose missing dimensions; `Grid.convert(grid, (Integer) null, type)` returns null. Grid fill constructors share the same cell instance: use immutable values.
- Normalize GStrings to String text in shared keys: `def c = 'SE'; Stat.frequency(['SE', "${c}"])` returns one row with frequency 2 and percent 100.00. Grouping, grouped lookups, `split`/`*By`, duplicate detection and `info()` unique counts merge interpolated and literal text in either input order; displayed group keys retain the first raw value.
- `groupBy` and `split`/`countBy`/`sumBy`/`meanBy`/`medianBy` merge mathematically equal numeric keys, including decimal scales and signed zero in homogeneous Double/Float columns. Display keys retain the first-seen raw value. `grouped.get(1)` finds a group represented by `1.0d`; `split` still returns a plain map, so use its raw representative key (`parts.get(1.0d)`, not `parts.get(1)`). Numeric normalization can increase grouping time and allocation, especially with mixed types or multiple keys; see the [grouping benchmark results](benchmarks/README.md) for measured tradeoffs.
- Indexed `lookup`/`lookupIndices` match GString cells and arguments by their String text, for both partial and full keys (for example `m.lookupIndices("${country}", 'Q1')`). Indexed lookups and `info()` unique counts normalize finite numeric keys across types, decimal scales and signed zero, matching grouping. Integer index arguments and already correctly typed Row values use fast paths. Matrix column sums return BigDecimal totals without narrowing to the declared column type; for example, summing two Integer cells of `2_000_000_000` gives `4000000000`. Explicitly typed `Stat.sum(values, Integer)` still rejects overflow, with integer totals displayed without a trailing decimal zero. Grouping, indexes and `info()` share a verified homogeneous numeric key fast path; cross-type lookup probes must convert exactly.
- Reset stale zero-column row counts when replacing builder columns through fluent methods or the `columns` property, and when adding nonempty rows. Default-package test migration is deferred to a separate PR after 4.0.0.

- Preserve nested list typing and Row backing-list behavior under Groovy 6.0.1 static checking.

- Built with Groovy 6.0.2. A Groovy 6 runtime is now required: on Groovy 5, loading `Matrix` fails with `IllegalStateException`, and code paths that do not load `Matrix` first (e.g. `Stat.frequency(List)`) may fail with `NoSuchMethodError`.
- Fix Row sublist assignment bounds and atomicity, and enforce Grid declared types through all row views.
- Preserve unmatched outer-join keys across value families (e.g. integer 1 vs string '01'); only lossless numeric-to-numeric conversion is permitted.
- Grid minima now support Comparable strings/dates by default. All list/grid/Matrix min/max paths reject Number/non-Number pairs, including one-character String/Number pairs. Other pairs retain Groovy comparison, including String/GString, Date/Timestamp, and constants of one enum; pass ignoreNonNumerics=true to retain numeric-only behavior (`Stat.min([[1], ['NA'], [3]], [0], true)` returns `[1]`).
- Selected-column means skip NaN/infinity, retain numeric-only filtering (`Stat.means([['5'], [3]], [0]) == [3]`).
- Rows retain snapshot reads and write-through assignments; tracked positional mutations now reject old attached writes with ConcurrentModificationException. Direct exposed Column structural mutations remain untracked. Fetch fresh Rows after structural edits; detach keeps old snapshots editable.
- Share metadata snapshots within rows() batches. **Migration:** Row.columnNames()/types() now return unmodifiable lists; editing throws UnsupportedOperationException. Use `new ArrayList<>(row.columnNames())` / `new ArrayList<>(row.types())` for editable metadata copies. `row as List` returns a shallow copy instead of exposing cached content. Mutable cells remain shared.
- Renames/type-only changes permit retained Row writes by old name-to-position mapping. After swapping names, an old `row.a` can write into the column now named b. Fetch fresh Rows after renaming to use current names. Example:

```groovy
def matrix = Matrix.builder().data(a: [1]).types(Integer).build()
def kept = matrix.row(0)
matrix[0, 'a'] = 2
assert kept['a'] == 1
assert matrix.row(0)['a'] == 2
matrix.rename('a', 'b')
kept['a'] = 3
assert matrix[0, 'b'] == 3
// kept['b'] = 3 throws IllegalArgumentException: its snapshot has no b.
matrix.row(0)['b'] = 4
```

- Add explicit JoinCardinality validation for shared or paired keys; existing joins remain MANY_TO_MANY. Duplicate-key errors show the first raw input key (e.g. `[10]`, not normalized `[1E+1]`). Orders/customers example: `orders.merge(customers, 'customerId', JoinType.LEFT, JoinCardinality.MANY_TO_ONE)` rejects duplicate customer keys anywhere in the right input.
- Add `validate(checkTypes=false)` immutable ordered structural/name diagnostics, optionally raw assignability diagnostics; e.g. `matrix.validate(true)` reports a String '5' stored in an Integer column.
- Add nonmutating null cleanup (`data.withoutNullRows(['price']).fillNulls([country: 'Unknown'])`) with schema/index preservation. Numeric fills first convert losslessly to the declared numeric type: `fillNulls([amount: 0])` preserves a BigDecimal declaration and stores BigDecimal zero. Lossy fills retain their raw replacement and widen types. Only null counts as missing.
- Add duplicate masks and nonmutating first-occurrence selection (`events.duplicated(['source', 'eventId'])`, `events.withoutDuplicateRows(['source', 'eventId'])`) using normalized numeric keys, null and nonfinite categories.
- Align core/BOM to 3.10.0-SNAPSHOT; Smile 0.3.0-SNAPSHOT requires core 3.10.0 and publishes it transitively. See [cookbook](../docs/cookbook/matrix-core.md#matrix-core-3100-checked-snapshots-and-data-cleanup) for complete API defaults, examples, and migration details.

## 3.9.0, 2026-09-22

### Utilities
- Added `SourceNameUtil` for consistent Matrix-name derivation from files and decoded URL paths.
  `MatrixBuilder.data(URL)` now percent-decodes the final URL path segment, excludes query and
  fragment components, and preserves leading-dot filenames (for example, `.hidden`).

### New Matrix methods
- `toHtml(attr: [caption: '…'])` writes an escaped `<caption>` as the first child of the table. The `caption` key is consumed rather than emitted as a table attribute.
- `content(int rows, boolean fromHead)` renders a titled, header-bearing text table using the requested number of rows from the head or tail.

### SPI
- Added `OptionMaps.booleanValueOrNull`, which accepts nullable Boolean values and trimmed, case-insensitive `true`/`false` strings while rejecting truthy non-Boolean inputs.

### New Column methods
- `Column.getAt(IntRange)` — `column[1..3]` now returns a `Column` (name and type preserved) instead of a plain `ArrayList`, so element-wise arithmetic and the rest of the Column API survive slicing. It is equivalent to `Column.subList(IntRange)`; both follow Groovy list-slicing semantics (negative indices count from the end, reverse ranges return values in reverse order) and both return a detached copy.
- Empty exclusive slices such as `column[1..<1]` also return a detached empty `Column` with the original name and type.

### Fixes
- Matrix construction from empty data, including an empty `ResultSet`, preserves every declared header and type without mutating the caller-supplied column list.
- `Matrix.anonymousHeader(int)` returns an empty list for zero or negative column counts, and transposing a zero-row Matrix no longer creates a spurious anonymous column.
- `Matrix.apply(int, Closure, Closure)` validates the column index and throws `IndexOutOfBoundsException` for negative or out-of-range indices.
- `Matrix.dropExcept(int...)` resets or invalidates active index metadata when columns are removed, preventing stale indexed lookups.
- Matrix row mutations now validate before changing data: `addRow(int, List)`, `moveRow`, and `moveColumn` check their bounds; `addRows` and `removeRows` reject invalid input atomically; and `removeRows` removes duplicate indices only once.
- `Matrix.toHtml` HTML-escapes table attribute values, restricts per-column alignment values to `left`, `right`, `center`, or `justify`, and escapes alignments at output.
- `Matrix.toHtml` and `Matrix.toMarkdown` reject syntactically invalid attribute names and names beginning with `on` except `once`, `only`, and `online`; Markdown attribute values are HTML-escaped.
- Markdown output escapes backslashes and pipes in headers and cells and converts CR/LF line breaks in cells to `<br>`.
- Full and right joins widen a result key-column type only when an unmatched right-side key cannot be converted losslessly to the left key type, including key columns without a declared type, ensuring emitted values satisfy the result schema without sacrificing schema precision.
- Grouped `Stat.frequency(Matrix, String, String)` builds a shared category set across all groups, fills absent group/category combinations with zero, and orders categories by descending overall frequency then ascending value, matching the single-column overloads.
- Empty categorical summaries report zero unique values and `no values` instead of attempting to describe a null most-frequent row.
- Typed `Grid` indexed assignment now validates the assigned value type, and `Grid.replaceColumn` rejects indices outside an established grid width.
- `ValueConverter.asTimestamp`, `asSqlDate`, and `asLocalDateTime` support `java.util.Date`; `asLocalDateTime` also handles subclasses such as `java.sql.Time`.
- `ValueConverter.asInteger`, `asByte`, and `asShort` return null for malformed numeric text instead of throwing. Byte and short conversion also handles booleans consistently with `asInteger` and returns the supplied fallback for unparseable input without treating a legitimate zero as missing.
- `ValueConverter.convert` now supports `Boolean`/`boolean`, `Float`/`float`, and `Character`/`char`. Numeric character inputs are interpreted as Unicode code points, while invalid character input returns null.
- `ValueConverter.fixNegationFormat` accepts custom `NumberFormat` implementations that are not `DecimalFormat`, leaving the input unchanged instead of throwing `ClassCastException`.
- `Stat.means(Matrix, List<String>)` now returns non-null results at the same default scale of 16 as `Stat.mean(List)`.
- `ValueConverter.isNumeric(CharSequence)` now parses with `Locale.ROOT` instead of the default locale: `'1,234.5'` is numeric and locale-specific grouping such as `'1 234'` (non-breaking space) is not. Pass an explicit `NumberFormat` to parse with other locale conventions.
- `MatrixBuilder.csvString` handles comment-only input explicitly: without a header row, a `#types:` directive establishes an empty schema and generated column names; with `firstRowAsHeader: true`, a clear missing-header exception is thrown. Missing indexed columns and completely empty CSV input also produce specific validation errors.
- Added `DecimalColumnProfile` as the shared precision/scale inference rule for decimal-valued columns. It profiles iterables via `profile(...)`, streams values incrementally via `include(Number)` without materializing the column, and combines partial profiles via `merge(...)`.
- `Matrix.hashCode()` now normalizes numerically equivalent cell values so matrices equal under the default comparison have the same hash code.
- Preserved Java source compatibility for map-based APIs accepting `Map<String, List>` in `MatrixBuilder.columns`, `MatrixBuilder.data`, `Matrix.and`, and `Matrix.builder(Map, List<Class>, String)`, while continuing to accept typed list maps.
- Restored the Java-convenience helper shapes of `Columns` and `CollectionUtils.m(...)` so existing raw-map assignments and entry iteration continue to compile.
- Added Java compilation regression coverage for the builder APIs and Java-convenience helpers.

### Breaking Changes
- `ValueConverter.asInteger`, `asLong`, `asShort` and `asByte` (and therefore `convert(o, Integer|Long|Short|Byte)`,
  `ListConverter.toIntegers/toShorts/toBytes` and `Matrix.convert`) now throw
  `IllegalArgumentException("Value <v> is out of range for <Type> (<min>..<max>)")` for a number or numeric
  string whose integral part does not fit the target type, instead of silently wrapping
  (`asInteger(3_000_000_000L)` used to return `-1294967296`, `asShort(70000)` returned `4464`).
  `NaN` and infinite doubles/floats now return `valueIfNull` (previously `0` and `MAX_VALUE`), matching
  `asBigDecimal(Number)`. Fractions are still truncated toward zero.
- `ValueConverter.asIntegerRound` now applies the same policy: it throws
  `IllegalArgumentException` for a value that rounds outside the `Integer` range (it used to wrap
  silently, so `asIntegerRound(3_000_000_000L)` returned `-1294967296`) and returns `valueIfNull`
  for `NaN`/infinities instead of throwing `NumberFormatException`. Unparseable or blank text now
  also returns `valueIfNull` (previously `null` or a `NumberFormatException`), and the
  out-of-range message names the original input rather than the rounded value.
- `Columns` and `CollectionUtils.m(...)` intentionally use the pre-3.8.0 raw `List` shapes again, in order to preserve compatibility with the established raw-map API used before 3.8.0. Java code written against the 3.8.0 `List<?>` return or inheritance types must change `Map<String, List<?>>` and `LinkedHashMap<String, List<?>>` declarations back to the raw `List` form:

  ```java
  // 3.8.0
  Map<String, List<?>> columns = new Columns();
  LinkedHashMap<String, List<?>> created = CollectionUtils.m("name", values);

  // 3.9.0
  Map<String, List> columns = new Columns();
  LinkedHashMap<String, List> created = CollectionUtils.m("name", values);
  ```

  These intentionally raw `List` declarations may produce `rawtypes` warnings with `javac -Xlint:rawtypes`; suppress that warning or avoid `-Werror` for this migration.

- Matrix default equality is now exact for numeric values; use `MatrixAssertions` or the tolerance-based equals overload for approximate comparisons.
- Numeric cell values now compare equal to their equivalent single-character String cells in both directions. Previously the Number-first direction reported a difference.
- `Row` now has content-based `equals()` and `hashCode()` behavior consistent with Groovy value comparison, including numerically equivalent values and nested collections. Rows are mutable views, so do not use a Row as a key in a hash-based collection while mutating its values.
- Unknown column names in name-based lookup, mutation, movement, conversion, and rename paths now raise clear `IllegalArgumentException`s instead of exposing a `-1` index or silently targeting the last column.
- `Row.subList(int, int)` remains a live checked view with write-through value replacement; structural row mutations and row sorting are rejected. The other subList overloads return copies.
- Grid row writers enforce a rectangular width. List-based Grid constructors snapshot the supplied outer list and rows. The public `data` property is a read-only outer view with checked live rows: indexed value writes remain supported, while structural row/outer-list mutations and direct reassignment are rejected.
- `Grid.leftShift(List)` now returns the Grid itself for safe operator chaining; its erased return type changes from `Object` to `Grid`.
- Matrix constructors and the `MatrixBuilder.data(Map)`/`columns(Map)` paths reject ragged columns. Adding or replacing columns also validates established width on zero-row schema matrices; this applies to `addColumn`, `upsertColumn`, `m['a'] = [...]`, `m[0] = [...]`, `m.a = [...]`, and the two-pass, order-independent null-list handling in `and(Map)`.
- Numeric summary results now exclude null and non-numeric values from median and quartile calculations. `quartiles([])` returns `[null, null]` and `iqr([])` returns `null`.
- Rolling mean output now follows a 16-significant-digit precision contract instead of always using scale 16.
- ResultSet imports use JDBC column labels, so aliases can change the resulting Matrix column names from the physical names.
- `Matrix.getProperty` now throws `MissingPropertyException` for unknown property names instead of returning null. Column names still resolve to their Column; only the unknown-name fallback changed.
- Joiner key semantics follow SQL-style null semantics: null, NaN, and infinite key values never match (previously null matched null). Finite numeric keys now match across numeric runtime types (e.g. Integer 1 matches Double 1.0); String keys do not match numeric keys.
- Column list arithmetic (`+`, `-`, `*`, `/`, `**`) requires an operand with exactly the same size as the column and throws `IllegalArgumentException` otherwise; previously longer operands were truncated and shorter operands were null-padded.
- `Column.subList(IntRange)` returns a Column copy instead of a live `ArrayList` view, and `column[range]` now returns a `Column` rather than an `ArrayList`. Code that declared the slice as `ArrayList`, or that relied on `column[range] * 2` performing Groovy list repetition, must change: `Column.multiply` is element-wise.
- `Column(String, Collection)` now declares its type as `Object` instead of leaving it null. Callers that used a null type to trigger inference should treat `Object` as an unspecified heterogeneous type as well.
- `Matrix.toHtml` and `Matrix.toMarkdown` throw `IllegalArgumentException` for syntactically invalid attribute names and names beginning with `on`, except `once`, `only`, and `online`.
- `Matrix.toHtml` throws `IllegalArgumentException` for alignment values other than `left`, `right`, `center`, or `justify`.
- `Matrix.orderBy(String, Boolean)` is now tie-stable (ties previously kept no stable order) and a null direction sorts ascending.
- `Stat.sum`, `mean`, `median`, `variance`, and `sd` skip NaN and infinite values (and nulls) instead of throwing.
- `MatrixBuilder.csvString`'s `rowDelimiter` option is now a literal string, not a regex.
- `MatrixAssertions.assertContentNotEquals` now uses `CONTENT_TOLERANCE` and `ignoreTypes = false`, making it the exact complement of `assertContentEquals`.

### Dependency updates
- com.h2database:h2 2.4.240 -> 2.5.250

## 3.8.0, 2026-05-22

### New Matrix methods
- `top(Number n = 5)` — return first n rows as a new Matrix (unlike `head()` which returns a formatted String)
- `bottom(Number n = 5)` — return last n rows as a new Matrix (unlike `tail()` which returns a formatted String)
- `info()` — return a metadata Matrix with columns: column, type, nonNullCount, nullCount, unique
- `sample(int n, Random random = new Random())` — random sample of n rows without replacement; uses rejection sampling for small n, Fisher–Yates shuffle otherwise
- `sample(Number n, Random random = new Random())` — same as above but accepts any Number (truncated to int, with overflow protection)
- `sampleFraction(Number fraction, Random random = new Random())` — random sample by fraction of total rows (0 < fraction <= 1.0), minimum 1 row

### New Matrix methods (continued)
- `merge(Matrix y, String by, JoinType joinType = JoinType.INNER)` — instance method for joining on a single same-name column, delegating to `Joiner.merge`
- `merge(Matrix y, Map<String, Object> by, JoinType joinType = JoinType.INNER)` — instance method for joining with a key map (single or composite keys)
- `merge(Matrix y, List<String> by, JoinType joinType)` — instance method for multi-column same-name joins
- `crossJoin(Matrix y)` — instance method for Cartesian product, delegating to `Joiner.crossJoin`
- `rename(Map<String, String> nameMapping)` — bulk rename of columns in a single call

### New Column methods
- `hasNulls()` — returns true if the column contains at least one null value
- `countNulls()` — returns the count of null elements in the column

### Column improvements
- Arithmetic operators (`+`, `-`, `*`, `/`, `**`) now return `Column` instead of `List`, preserving `name` and `type` from the source column. This enables fluent chaining such as `(column + 1) - 2` without losing the Column identity.
- `removeNulls()` now preserves the column's `name` and `type` on the returned copy.

### Joiner rewrite
- Added `JoinType` enum with `INNER`, `LEFT`, `RIGHT`, `FULL`, `CROSS`, `SEMI`, `ANTI`
- `Joiner.merge()` now supports all key-based SQL join types via `JoinType` parameter
- `Joiner.crossJoin(x, y)` — Cartesian product of two matrices (every x row paired with every y row, no key column needed)
- Semi join (`JoinType.SEMI`) — returns x rows where the key exists in y (no y columns appended, no duplicate rows)
- Anti join (`JoinType.ANTI`) — returns x rows where the key does *not* exist in y
- Self join — documented as a usage pattern: `merge(m, m, [x: 'managerId', y: 'id'], JoinType.INNER)`
- Multi-column (composite) join keys: `merge(x, y, [x: ['dept', 'id'], y: ['department', 'empId']], JoinType.INNER)`
- Same-name multi-key shorthand: `merge(x, y, ['dept', 'empId'], JoinType.INNER)`
- One-to-many joins: multiple y matches per key now produce separate result rows (previously only the first match was kept)
- Type preservation: result Matrix now carries column types from both source matrices
- Duplicate non-key column names are automatically suffixed `_x` / `_y`
- Duplicate y non-key column names are also suffixed when they conflict with x key columns, preserving unique result column names for self joins
- Null join keys match other null join keys, following common data-analysis merge behavior rather than SQL `NULL` semantics
- Right join and full outer join key values are preserved from y for unmatched rows
- `merge(..., JoinType.CROSS)` now delegates to `crossJoin(x, y)`
- Joiner is now fully `@CompileStatic` (removed `@CompileDynamic` workaround)
- Backward compatible: existing `merge(x, y, by, boolean)` signatures continue to work

### Performance
- `Matrix.apply(int, List<Integer>, Closure)` and `Matrix.apply(int, Closure<Boolean>, Closure)` now mutate the target column in place instead of rebuilding the entire column (or transposing all rows). This is significantly more efficient when applying to a small subset of rows. **Note:** code that holds a direct reference to a column object before calling `apply` will now observe the mutation in place, whereas the old implementation created fresh `Column` objects via `Grid.transpose()`.

### Fixes
- `Column.unique()` now preserves the column's `name` and `type` on the returned copy (previously both were lost).
- `Column.removeNulls()` now correctly returns `Column` instead of `List`.
- `Matrix.diff()` and `Matrix.equals()` / `Matrix.checkValues()` now use `BigDecimal` arithmetic for numeric tolerance comparisons, eliminating `double`/`Double.NaN` imprecision. The `allowedDiff` parameter type changed from `double`/`Double` to `BigDecimal` — Groovy call sites are unaffected; Java callers that pass a `double` literal need a cast or `BigDecimal` literal.
- `Matrix.equals()` — a `null` value in the compared matrix is now correctly reported as differing from a numeric value (was silently masked by `NaN` comparison semantics).
- `Matrix.equals()` now checks row counts before comparing values, so matrices with matching prefixes but different numbers of rows no longer compare equal.
- `Matrix.equals(..., ignoreTypes: true)` preserves numeric/string comparison behavior after the row-count fix.
- Matrix's Groovy version guard now accepts qualified version strings such as `6.0.0-alpha-1` instead of failing during class initialization.
- `Stat.sd(Matrix, List<String>)` was incorrectly collecting `Double` values via `.doubleValue()`; it now delegates to the existing `sd(List<?>, boolean)` overload, giving consistent BigDecimal-precision results.
- `Stat.medians(List<List<?>>, List<Integer>)` now returns `null` for columns with no numeric values instead of throwing a null pointer exception.
- `Stat.median`, `Stat.quartiles`, `Stat.iqr`, and numeric summaries now ignore null and non-numeric values consistently. Empty or all-non-numeric quartiles return `[null, null]`, and `iqr` returns `null`.
- `Stat.mean()` no longer applies `setScale` to every summand before adding; scale is applied only at the final divide, producing more accurate intermediate sums.
- Rolling means now use a 16-significant-digit `MathContext` instead of forcing every result to scale 16.
- `MatrixBuilder.csvString(String, Map)` now reports `Empty CSV content` for direct empty input and handles comment-only metadata consistently; `clipboard(Map)` retains its clipboard-specific empty-content message.
- `MatrixBuilder.data(ResultSet)` now uses JDBC column labels, so SQL aliases are preserved as Matrix column names.
- `Stat.min(Matrix, List<String>)`, `Stat.max(Matrix, List<String>)`, and `Stat.max(Matrix, String)` now use direct columnar access instead of building a full row list, matching the columnar-access pattern used elsewhere in `Stat`.
- `ValueConverter.convert(..., LocalDate, ..., Locale)` now honors the supplied locale for patterned date parsing.
- `ValueConverter.asLong(String)` now avoids `Double` conversion so large integer strings do not lose precision.
- Typed `Grid` mutators now reject values that do not match the grid element type, matching typed constructor validation.
- `MatrixAssertions` tolerance constants changed from `double` to `BigDecimal` to match the updated `equals()` signature.

### API changes
- `withColumn(String, Closure)` and `withColumn(int, Closure)` now return `Column` instead of `List`, preserving the source column's name and type. This enables fluent chaining with Column's arithmetic and cumulative methods.
- `withColumns(List<String>, Closure)` and index-based `withColumns` variants now return `Column` instead of `List`. Because the operation spans multiple source columns, the returned Column has no name or type set (unlike `withColumn` which preserves the single source column's identity).
- Added `select(String...)`, `select(List<String>)`, and `select(IntRange)` as shorter aliases for `selectColumns(...)`. The `selectColumns` methods are now deprecated in favor of `select`.
- Added `dropExcept(List<String>)` overload so callers with a `List<String>` variable no longer need to cast to `String[]`.
- `toHtml()` now escapes HTML special characters (`<`, `>`, `&`, `'`, `"`) in column names and cell values, preventing malformed or injectable HTML output. Escaped names are also used in CSS class attributes; browsers parse these back to the original form, so CSS selectors should match the unescaped column name.
- `diff()` now returns an empty string when two matrices are equal, matching its GroovyDoc contract (previously returned `'No differences between the two matrices detected!'`).
- Removed redundant `@CompileStatic` annotation from `Matrix.groovy` (static compilation is already enabled globally via compiler config).

### Removed deprecated methods
The following methods deprecated since 3.7.0 have been removed:
- `Matrix.dropColumnsExcept(String...)` — use `dropExcept(String...)`
- `Matrix.dropColumnsExcept(int...)` — use `dropExcept(int...)`
- `Matrix.dropColumns(String...)` — use `drop(String...)`
- `Matrix.dropColumns(IntRange)` — use `drop(IntRange)`
- `Matrix.dropColumns(List<Integer>)` — use `drop(List<Integer>)`
- `Matrix.dropColumns(int...)` — use `drop(int...)`
- `Matrix.removeEmptyColumns()` — use `dropEmptyColumns()`
- `ValueConverter.asSqlTIme(Object, Time)` — use `asSqlTime(Object, Time)` (typo fix)

### Build changes
- Removed redundant `CodeNarc` and `repositories` blocks from matrix-core `build.gradle` (now handled by root project)
- Removed deprecated `afterSuite` closure from test configuration (replaced by `addTestListener` in root project)
- Additional CodeNarc `@SuppressWarnings` for `DuplicateNumberLiteral` and `MethodCount` in `Matrix.groovy`
- MatrixBuilder
  - rows(...) now rejects ragged row data instead of silently losing values during transpose().
  - addRow(...) now enforces a stable row width. If column names exist and no rows have been added yet, their count is used as the initial width.
  - columns(Map) / data(Map) now replace pending builder data consistently.
  - csvString(...) now treats delimiters literally and respects quoted delimiters, including round-tripping values like "C,k".

### 3.7.1, 2026-04-22
- Preserve row count for zero-column matrices created from empty-row input so
  downstream consumers can retain observation alignment even when a design
  matrix contains no predictor columns.
- Added missing PackageScope import to Matrix.groovy
- CodeNarc cleanup across ~25 main source files (mostly style, but includes making the metaData field final)

### 3.7.0, 2026-03-23
- enforcing Groovy 5 or greater. Groovy 5 has been used for quite some time to build the matrix library. While Groovy 4 works most of the time, there are several cases where it does not. Since groovy 6 is on the way and groovy 5 is already stable, it makes sense to enforce Groovy 5 as the minimum version for matrix-core.
- New native CSV serialization format in Matrix
  - Added toCsvString() overloads with options 
  - Supports comment headers for:
    - matrix name (#name:),
    - types (#types:),
    - metadata (#metadata.<key>:)
  - Added CSV escaping/typing helpers.

- New CSV deserialization API in MatrixBuilder (round-trip capable)
 - Added csvString(...)
 - Parses #name, #types, #metadata.* and restores typed values 
 - Added type-name resolution and metadata type parsing 
 - Builder now carries metadata into built Matrix

- Clipboard convenience support
  - Added Matrix.toClipboard(...)
  - Added MatrixBuilder.clipboard(...)

- Time-series and rolling-window operations
  - Added `Matrix.rolling(...)` and `Column.rolling(...)`
  - Built-in rolling aggregations: `mean()`, `sum()`, `min()`, `max()`, `sd()`
  - Added custom rolling `apply {}` support
  - Matrix rolling supports `by:` ordering while restoring original row order

- Cumulative and shift-style column operations
  - Added `cumsum()`, `cumprod()`, `cummin()`, `cummax()` on `Column`
  - Added matching `Matrix` convenience wrappers that apply per column
  - Added `diff()`, `shift()`, `lag()`, and `lead()` on `Column` and `Matrix`

- Filtering and pipeline convenience
  - Added `Matrix.filter(Closure)` as an alias for `subset(Closure)`
  - Added `pipe(Closure)` to `Matrix`, `Column`, and `GroupedMatrix`
  - Added Groovy `|` pipe operator support via extension methods

- Database-style indexing and grouped results
  - Added `createIndex(...)`, `resetIndex()`, `hasIndex()`, `indexedColumns()`
  - Added `lookup(...)` and `lookupIndices(...)` with lazy index rebuilds after mutation
  - CSV round-trip now preserves active indexes via `#index:` metadata
  - Added `GroupedMatrix` as the structured result type for `Stat.groupBy(...)`
  - Added `Matrix.groupBy(...)` convenience overloads
  - `GroupedMatrix` provides `get(...)`, `keys()`, `level(...)`, `each(...)`, `agg(...)`, `toMap()`, and `toStringKeyMap()`

- API alignment and cleanup
  - *Breaking change:* `Matrix <<` now appends rows and `Matrix &` appends columns
  - *Breaking change:* `Stat.groupBy(...)` now returns `GroupedMatrix` instead of `Map<String, Matrix>`
  - Removed deprecated `renameColumn(...)` overloads in favor of `rename(...)`
  - Strengthened `Grid` validation to reject mixed element types in typed list-of-lists construction
  - Moved `RowExtension` and `ColumnExtension` to `se.alipsa.matrix.core.ext`
  - Internal helper methods such as `createObjectTypes`, `containsValues`, and `handleError` are no longer public API

### 3.6.0, 2026-01-30
- Matrix.getAt() now returns Column instead of List (Column extends ArrayList)
- deprecate renameColumn and dropColumns in favor of rename and drop
- add Matrix.drop(), dropExcept(), rename(), replaceAll(), splitInto(), and subset() methods for improved API consistency
- regard an empty string as null in ValueConverter (except for asString)
- add fallback for creating a matrix from a ResultSet that does not have classTypeName set
- add size check when adding columns
- Row iterator is now based on an unmodifiable list
- add Column.removeNulls() and Column.plus() methods
- add lightweight Logger utility class
- add @CompileStatic to Stat class for performance improvements and type safety
- optimize Stat.means(), medians(), and sd() to use columnar access instead of row iteration
- critical bug fixes: row indices criteria evaluation, assertion throwing, variance division by zero, dropEmptyColumns blank string handling
- add JaCoCo code coverage and CodeNarc static analysis to build infrastructure
- Column.minus can now handle nulls so `matrix['columnA'] - null` now works the same as `matrix['columnA'].removeNulls()`

### 3.5.0, 2025-09-06
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-core/3.5.0/matrix-core-3.5.0.jar)
- enhance plus() to return clone if (matrix + null) instead of forcing users to do a null check.
- add a split method to Matrix taking a integer as parma to split the matrix into chunks
- ListConverter: add support for converting to a list of Short, LocalTime, and Bytes
- ValueConverter: add support for ZonedDateTime
- Change Matrix.convert(Converter[] converters) to Matrix.convert(Converter... converters) to allow for simpler usage.
- Add moveValue method to Matrix and Row which allows "manual" fixes of incomplete row data
  (e.g. when importing from a google sheet with null values)
- 

### 3.4.1, 2025-07-18
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-core/3.4.1/matrix-core-3.4.1.jar)
- ValueConverter
  - return null value when converting a blank string to LocalDate or LocalDateTime
  - Return null value if converting an empty string to a BigInteger
- Overload ListConverter.convert with an option for passing a Locale 

### 3.4.0, 2025-07-09
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-core/3.4.0/matrix-core-3.4.0.jar)
- Add Stat.groupBy() to group by column(s)
- Improve robustness of mapList in Builder (default to Object for columnType if value is null)
- Override asType for Row so it supports casting to Map, List, Set and String
- Override asType for Matrix so it supports casting to Map, List and Grid
- Add support for setting the locale for ValueConverter date methods.
- In Stat.str scan for datatype if type is null
- Enhance robustness of ValueConverter -> toLocalDate

### 3.3.0, 2025-05-25
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-core/3.3.0/matrix-core-3.3.0.jar)
- Add Matrix.getAt(List) to get statically compiled groovy to work using short notations
- Add Matrix.selectColumns(List<String> columnNames) behaving like the other selectColumns methods
- Add MatrixBuilder.data() method that takes a url in String format
- Add versions of toHtml and toMarkdown that takes the number of rows to show
- Add implement Cloneable to Matrix
- Add MatrixBuilder.addRow() to add a row to the matrix

### 3.2.0, 2025-04-01
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-core/3.2.0/matrix-core-3.2.0.jar)
- Add a static builder create methods to Matrix for name, columns and types
- Change the Matrix constructor to use a list instead of Columns 
- Make MatrixBuilder constructors package scoped
- Override unique() in Column to not mutate it. 
- Add common stats methods to Column as short hands for using Stat

### 3.1.0, 2025-03-26
- Add support for arbitrary metaData to a Matrix
- add conversion from minus and hyphen to the correct negation symbol when supplying a formatter to the conversion
- -add List<LocalDateTime> toLocalDateTimes(List<String> dates) to ListConverter
- fix LocalDateTime asLocalDateTime when given a LocalDate

### 3.0.0, 2025-03-12
- Require JDK 21
- override getAt for Column to allow type conversion
- override minus for row to mean remove a column and return a new list
- add Stat.iqr: inter quartile range
- add ValueConverter for Number
- add Number -> YearMonth conversion to ValueConverter
- ValueConverter.asString() now returns null when converting a null instead of 'null'
- add null value handling/assignment to all ValueConverter methods

### 2.3.1, 2025-02-21
- Don't strip out non-numeric characters when converting from String to BigDecimal, Double and Float to support scientific notation e.g. '7.594000000032963e-05'

### 2.3.0, 2025-02-16
- Add pivot (rows to columns) and unPivot (columns to rows) methods to a Matrix
- Add Matrix.cloneEmpty() to make a copy without data content.
- Remove the duplicate list for rows and types and rely solely on the column attributes (which fixed a bug in renameColumn in the process)
- Add subList(IntRange) to Column

### 2.2.0, 2025-01-06
- Change group name and package name from se.alipsa.groovy to se.alipsa.matrix

### 2.1.1, 2024-Dec-03
- Add Row.detach() to allow data manipulations independently of the Matrix parent.

### 2.1.0, 2024-Nov-26
- add MatrixBuilder.ginqResult() to create a Matrix from the result of a ginq query
- add Stat.summary(Column) to make it possible to get the summary of a single column
- Change signature of ListConverter to be a List instead of a List<Number> so it also applies to a list of Strings
- Add columnIndexFuzzy() to search for a column name that starts or ends with the name supplied
- Add Matrix.leftshift to support adding a List of columns
- Add Matrix.addColumns() for a List of indices or IntRange of a Matrix
- Deprecate Matrix removeEmptyColumns in favor of dropEmptyColumns() (we drop columns and remove rows)
- Fix bug in MatrixBuilder.rowList that had a circular reference
- add Matrix.typeName(Integer) to get the type simpleName
- add toHtml() to create a xhtml representation of the Matrix
- improve ValueConverter.asInteger to handle String decimals better and also handle boolean conversions
- add ValueConverter.asIntegerRound for nearest int value
- add Matrix findFirstRow(Integer columnIndex, Object value) overload
- Add MatrixBuilder.mapList to build from a list of Maps

### 2.0.0, 2024-10-31
note there are several (minor) api breaking changes due to extensive cleanup and consistency fixes
This release was mainly guided by a big port of an R based budget planning and reporting application 
to Groovy powered by Matrix (resulting in a code reduction with about 20% and an increased performance by
more than 300%).

- add constructor to create an empty Matrix with only name and the column names defined
- *Breaking change:* change Grid semantics so that getAt and putAt mean the same thing
  it was so that getAt (X = grid[0]) gets the row and putAt (grid[0] = X) puts the column
  but now both refers to the row.
- Added replaceColumn method to compensate for the change in putAt semantics for a Grid
- add dimensions() method to Grid and Matrix returning a Map of number of observations and variables
- add typed get at (e.g: myMatrix[0, 1, String]) using the ValueConverter to convert
- add ValueConverter for Long
- add Matrix.removeEmptyColumns
- add type conversion to Row (using the GroovyExtension mechanism to get the short notation to work as well)
- Fix Grid declaration (should implement Iterable<List<T>> not Iterable<T>)
- Changed Matrix.apply() and Matrix.subset() to apply to Row instead of a generic list
- Fix index adjustment for Matrix.dropColumns()
- safeguard Matrix maxContentLength from NPE when the column name is null
- Add several Java classes to make is much easier (and more Groovy like) to use a
  Matrix from Java code. See MatrixJavaTest for details
- Overload ListConverter methods, align naming and parameter order. 
- Add Matrix.getAt for column with type conversion. 
- Add NumberFormat as optional argument to OdsImporter.importOdsSheets and ValueConverter.isNumeric()
- Add a Grid.add(int, List) and Matrix.addRow(int, List) to allow for inserting a row at the designated place. 
- Add ValueTwoArgClosure to enable more elegant Java code.
- Fix Matrix.content() and head() to pretty print the column names 
- add Matrix.removeRows()
- change columnCount to count number of columns instead of number of columnNames
- add size check to Matrix.create()
- add check for missing column in Matrix.dropColumns()
- Modify Matrix.addColumns to include all columns from the supplied matrix if no columns are specified
- Fix bug in Matrix.diff() and add check for number of columns
- *Breaking change:* Add a builder to Matrix and remove all static create methods and constructors as a result
- change Matrix.columnTypes() to Matrix.types() 
- add putAt for ranges (e.g. myMatrix[0..2] = otherMatrix[1..3])
- change putAt to allow for add operations i.e. it is now possible to add an element using e.g. myMatrix[1,2] = 'Foo'
  note that the element to add must be at the size of the column i.e. it is not possible to do `myMatrix[2,2] = 'Foo'`
  if there is only 1 row in the matrix.
- Add Stat.apply() for various column operations (i.e. do something with values from two columns and assign the result to a third column)
- Add Matrix.dropColumns(IntRange columnIndices)
- Add Matrix.convert() for IntRange and individual column index, add formatters to the convert method taking a column name
- Change Matrix.diff() formatting for easier reading
- Add Matrix.columns(IntRange range) to get the specified range of columns
- Change equals to compare values and add a parameter for allowed diff used when comparing numbers
- add lastRowIndex and LastColumnIndex as convenience methods for rowCount -1 and ColumnCount -1 respectively
- add getAt for a range of rows or a range of columns
- add a MatrixBuilder.data() method for when the data is a list of custom objects
- *Breaking change:* changed some Matrix methods (e.g. the convert, apply, removeRows and orderBy methods) to mutate to make things more consistent
- Add Matrix.moveRow()
- Add Matrix.subset() for an IntRange of rows
- Enable using ginq by overriding get and set Property on a Row
- add support in MatrixBuilder for building from an existing Matrix
- add option to set default value if null to matrix getAt methods
- add support for null substitution to Matrix.convert() methods by overloading them.
- add MatrixBuilder.rowList to create a Matrix from a List of Rows
- Matrix.findFirstRow() now returns a Row instead of a List<?>
- Add Stat sumRows, meanRows, medianRows and ensure that median calculations no longer depends on a 
  sorted list by always sorting it internally
- Override getProperty for Matrix allowing the column to be accessed by dot notation
- *Breaking change:* Rename Matrix.getName() to Matrix.getMatrixName, setName() -> setMatrixName, withName() -> withMatrixName()
  to not collide with the common column name "name". Hence, `myMatrix.name` now refers to the column 'name' (if any) and
  `myMatrix.matrixName` refers to the name ot the Matrix.
- add Matrix withColumn(String, Closure), withColumn(int columnIndex, Closure operation), withColumns(IntRange, Closure)
- add Matrix.selectColumns(IntRange range), Matrix.columnNames(IntRange)
- enable short notation for adding a row. Both myMatrix.columnName = [1,2,3] and myMatrix['columnName'] = [1,2,3] works
- *Breaking change:* change sublist from min, max of range to the entire range (max excludes the last value) to be 
  consistent with the way IntRanges are handled w.r.t. collections in Groovy
- bugfix for putAt when supplying null as value e.g. `myMatrix[0,2] = null` or `myMatrix[0,'columnName'] = null` 
- *Breaking change:* leftShift (short notation <<) now only refers to column operations so removed the 
  "add row" since that is already covered with plus and added a leftshift for a Matrix. Plus is no longer mutating as 
  this `m + [1,2,3]` does not look intuitive, instead you need to do `m = m + [1,2,3]` which is much easier to read. 
  Plus (+) operations pertains to rows, left shift (<<) refers to columns.
- Add a column type that extends ArrayList that can do arithmetic operations on individual elements
- Removed Generics <?> constraints for List and Class as it was not adding value, just made the code harder to read
- *Breaking change:* change methodName Matrix.selectRowIndices to Matrix.rowIndices
- add leftShift short notation to add a column to a Matrix
- cleanup Row by removing the getString, getInt and getObject methods
- add support for converting nulls to specified value in Row.getAt
- add Row.toMap() to get a Map<String, ?> representation of the row
- Matrix.columnNames(Class type) to get all column names matching the type (including subclasses)

### 1.2.4, 2024-07-04
- add plus override to Matrix allowing for easy ways to append a row or append all rows from another matrix
- add constructor for an empty Matrix

### 1.2.3, 2024-03-17
- Add padding to head, tail, content to make the output much more readable
- add a column max length limit to head, tail and content
- add replace methods for simple data cleaning
- change to typed getAt methods in Row and Matrix
- add a getAt using the column name

## 1.2.2, 2023-12-22
- add putAt for a whole column for both Grid and Matrix enabling expressions like `myMatrix['id'] = [10, 11, 12, 13, 14]`
- Remove the create methods using a map as it assumes columnar data which goes against the basic idea of
using constructors for column data and create methods for row based data.
- Rename Matrix.selectRows() to selectRowIndices()
- add some convenience methods to Row, make it clear that iterations is over Row objects
- add a convert method to easily convert the entire matrix to a singular type
- add moveColumn to Matrix

## 1.2.1, 2023-11-19
- No changes

## 1.2.0, 2023-11-11
- add additional attributes parameter to Matrix.toMarkdown
- add a group frequency method to Stat similar to the R table function
- Remove rows from the matrix and use only a list of columns. 
- Regard a Matrix to be mutable to allow for native Groovy syntax constructs. 
- Add compact form syntax to a Matrix allowing easy adding and altering of data. 
- Add withColumns, replaceColumn and clone() methods
- Make Grid mono typed
- MapList enhancements

## 1.1.2, 2023-08-05
- allow min and max to work on all comparables
- add ignoreNonNumerics param to min functions
- add List<Double> toDoubles(...) and double[] toDoubleArray(...) to list converter

## 1.1.1, 2023-05-18
- add selectColumns
- Fix csv reading to make the rows List of String instead of String[]
- Add short syntax notation to grid
- add toMarkdown() to Matrix 
- add withName (setName + return this) for chained calls
- trim values in csv file import
- rename sort to orderBy and deprecate sort methods
- propagate table name to various methods returning a new matrix
- add some groovy docs

## 1.1.0, 2023-04-20
- Add null handling
- Stat changes
  - Add sumBy, countBy, medianBy, and meanBy
- ListConverter changes
  - Add toLocalDateTimes
  - Add toYearMonth
- Matrix changes
  - renamed it to Grid
- TableMatrix changes
  - Renamed it to Matrix
  - add columnIndex(columnName)
  - add rows() to replace matrix()
  - add columns()
  - add addColumn(s) and addRows(s)
  - detect and modify datatype change to something appropriate in apply() methods 
  (nearest common if not all rows are affected, the new datatype if all rows are affected) 
  - add sort
  - add split (eg to use in Stat.sumBy and Stat.countBy)
  - improve file import adding params for string quote and first row as header 
- ValueConverter additions
  - add toBoolean 
  - improve toLocalDate
  - improve toLocalDateTime
  - rename all 'to' methods to 'as'

  
## 1.0.1, 2023-mar-19
- Upgrade to groovy 4.0.10
- Add apply methods to Table matrix
- Enhance docs

## 1.0, 2023-mar-18
- Initial release
