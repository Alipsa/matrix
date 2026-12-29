# Release history
Date format used below is yyyy-MM-dd

## v3.0.0 (unreleased)
- Built with Groovy 6.0.2. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.

### Dialect-aware SQL and reserved-word handling
- Generated SQL (CREATE TABLE, column definitions, primary-key constraints, INSERT, UPDATE, and DROP TABLE) now quotes identifiers using the target database dialect (backtick quotes for MySQL/MariaDB, double quotes `"` for standard SQL dialects, or the JDBC metadata quote character in the metadata-fallback case) and escapes embedded quote characters by doubling them. Previously `SqlIdentifier.quote()` always used `"`, failing on MySQL and MariaDB without `ANSI_QUOTES`. `addQuotes=false` still never quotes.
- Dialect precedence is explicit non-`UNKNOWN` `DataBaseProvider` > `DataBaseProvider.fromUrl(ci.url)` (including H2 `;MODE=` settings; used for SQL dialect only) > JDBC metadata for `MatrixSql(Connection, ...)` with an unknown provider (cached per `MatrixSql` instance, with metadata quote string falling back to `"` when null/blank) > standard SQL fallback (`"` and the SQL-standard keyword baseline) for lazy `ConnectionInfo` URLs with unknown providers. `createDdl()` never opens a connection or downloads a driver and uses the same dialect for a given `MatrixSql` instance as connected `create()`.
- Standalone `MatrixDbUtil` instances constructed with `new MatrixDbUtil(DataBaseProvider)` use that provider's dialect. Instances constructed with `new MatrixDbUtil(SqlTypeMapper)` (which stores no provider) resolve and cache the dialect per `Connection` on calls receiving a connection — never in a shared instance field, so calls with different connections never reuse one connection's dialect — and default to the standard double-quote dialect for connection-free calls unless given an explicit dialect/provider overload.
- The SQL-standard keyword baseline now includes `WITH` and other omitted reserved words, plus maintained per-provider vendor keyword sets selected by the resolved dialect. Only metadata-fallback dialects also read JDBC `getSQLKeywords()` (unioned with the standard baseline, normalized with `Locale.ROOT`). Keyword table names such as `with` are quoted consistently between `createDdl()` and `create()`, while ordinary simple table names remain unquoted.
- New public APIs: `SqlDialect` value class, `SqlDialect`-/`DataBaseProvider`-aware overloads on `SqlIdentifier`, `SqlGenerator`, and `MatrixDbUtil` (including `MatrixDbUtil(SqlTypeMapper, SqlDialect)`), and `MatrixSql.getSqlDialect()` / `MatrixSql.getDbProvider()`. All existing overloads remain source-compatible.

### Schema discovery and insert column resolution
- JDBC metadata pattern arguments for schema and table name in `getTables` and `getColumns` are now escaped using `DatabaseMetaData.getSearchStringEscape()`, and nonblank returned catalog/schema locations are validated exactly against the intended catalog/schema (preserving null vs. empty location distinctions, compatibility with drivers that omit location fields, and exact result filtering when no search escape is available). `tableExists()`, `getTableNames()`, primary-key lookup, prepared updates, and `create()` existence checks no longer match tables in lookalike schemas such as `AXB` when current schema is `A_B`, or schemas containing literal `%` or escape characters.
- Row and Matrix inserts through `MatrixSql` and `MatrixDbUtil` now resolve stored table and column spellings from JDBC metadata (reusing the update metadata cache and shared mapping validation) and quote them with the dialect's quote character. This fixes inserts after unquoted `addQuotes=false` table creation on case-folding databases such as H2 and Derby. Mappings and SQL are resolved once per insert (including batches) and values are bound by position in original row/Matrix column order from the raw stored cell values (via `Row.get(int)`), without applying Matrix declared-type coercion — a Double held in an Integer-typed column or a String held in a LocalDate-typed column is passed to JDBC as its raw value, matching pre-3.0 insert binding. Missing, ambiguous, or duplicate-target columns throw `IllegalArgumentException` before any statement is prepared or data inserted; when table metadata is unavailable, insert falls back to dialect rendering of original names without hiding metadata `SQLException`s. Explicit low-level `addQuotes=false` insert calls remain unquoted.

### Derby factory connection support and driver resolution
- Fixed generic `MatrixSqlFactory.create()` for embedded Derby URLs (`jdbc:derby:`): it now resolves and downloads all required Derby modules explicitly (`org.apache.derby:derby`, `derbytools`, and `derbyshared`) at one consistent version instead of `derby.jar` alone, with default driver `org.apache.derby.jdbc.EmbeddedDriver`. `ci.dependency` lists every coordinate separated by `;` because `MatrixSql` resolves each listed coordinate explicitly without transitive POM resolution. Explicit `ci.driver` and `version` overrides are preserved, and `createDerby(...)` keeps its embedded `jdbc:derby:<dbName>;create=true` URL and behavior.
- Generic `MatrixSqlFactory.create()` now also supports Derby network client URLs (`jdbc:derby://...`), resolving `org.apache.derby:derbyclient` and `org.apache.derby:derbyshared` at one version with default driver `org.apache.derby.client.ClientAutoloadedDriver` (case-insensitive `jdbc:derby://` prefix).
- Factory artifact coordinates and fallback version lookup now use the URL-prefix provider (`DataBaseProvider.findEnumMatch`) rather than `DataBaseProvider.fromUrl`. Previously an offline fallback for an H2 `;MODE=MySQL` URL failed with `IllegalStateException` and a `;MODE=Derby` URL applied the Derby version to `h2.jar`; both now resolve `com.h2database:h2` at the H2 fallback version.

### ResultSet stream updates and column labels
- Stream updates honor lengths and never close caller streams (breaking behavior fix): `updateAsciiStream`, `updateBinaryStream`, `updateCharacterStream`, `updateNCharacterStream`, and stream/reader-taking `updateObject` (bounded and unbounded) no longer close caller-supplied `InputStream`/`Reader` instances. Bounded overloads (including `long` lengths and `updateObject(..., scaleOrLength)` for streams) now read exactly the requested prefix and leave trailing input unread, instead of consuming the whole stream. Bounded values are stored as US_ASCII-decoded `String` (`updateAsciiStream`), `byte[]` (`updateBinaryStream`, stream `updateObject`), or `String` (`updateCharacterStream`/`updateNCharacterStream`/reader `updateObject`), and unbounded `updateObject` now converts streams to `byte[]` and readers to `String`. Zero length stores an empty value without reading; negative length (except `BigDecimal` negative scales, which still round as before), premature EOF before the declared length, or an I/O failure throws `SQLException` (preserving the `IOException` cause for I/O errors) without modifying the target cell; null stream input sets SQL `NULL`. Cursor position, column, and length are validated before reading any input.
- Case-insensitive `ResultSet` column labels: `findColumn`, label-based getters, and label-based updaters in `MatrixResultSet` now resolve column labels case-insensitively (locale-independent `equalsIgnoreCase`) and return the first matching column in column order even if a later column matches the requested case exactly. Missing or null labels and closed result sets throw `SQLException`. `Matrix`'s own `columnIndex` lookup remains case-sensitive.

### Dependency and fallback version alignment
- Updated H2 to `2.6.260` (from `2.5.252` in the catalog and divergent `2.4.240` literals in factory fallback, tests, and docs). H2 is fetched at runtime by `matrix-sql` rather than declared via `libs.h2`; `libs.h2` consumers `matrix-core` and `matrix-tablesaw` are updated to and tested on `2.6.260`. Updated versioned examples in `docs/tutorial/9-matrix-sql.md` and `matrix-core/readme.md`.
- Added `v_derby` (`10.17.1.0`) to the version catalog as the single source for pinned Derby versions in factory fallbacks and tests, alongside `v_h2` for H2. Preserved explicit caller version overrides and latest-version lookup on Maven Central.
- Factory fallback versions now come from a packaged `se/alipsa/matrix/sql/fallback-versions.properties` resource generated at build time from `v_h2` and `v_derby` and shipped in the `matrix-sql` JAR. `MatrixSqlFactory.FALLBACK_VERSIONS` keeps its `public static final Map<DataBaseProvider, String>` signature and is backed by a lazy map wrapper that reads the resource on first map access — never during `MatrixSqlFactory` class initialization. A missing resource or key throws a clear `IllegalStateException` naming the resource/key only when fallback versions are actually read or an offline fallback is attempted, leaving class loading and explicit-version `createH2`, `createDerby`, and `create` fully usable.
- Factory fallback lookups consult `FALLBACK_VERSIONS` only after a latest-version lookup failure (when `version == null`), keyed by URL-prefix provider, with clear coordinate-bearing errors for providers without a configured fallback.

### Testing changes (testing-only)
- Added opt-in `:matrix-sql:externalTest` Gradle task (`group = 'verification'`, includes JUnit tag `external`, sets `sql.requireExternalTests=true`, `outputs.upToDateWhen { false }`, not wired into `check` or `build`) selected via `./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql,mysql,mariadb`. Missing/blank selection, blank comma entries, and unknown profile names fail in `doFirst` with `GradleException` before any Docker or network work; selection tokens are trimmed, lowercased with `Locale.ROOT`, and deduplicated. `sql.*` configuration properties are forwarded to the forked test JVM from `-D` system properties and `-P` project properties, and `SQL_<PROFILE>_*` environment variables are supported for credentials/overrides.
- Ordinary `test` now excludes tag `external` (`useJUnitPlatform { excludeTags 'external' }`), so `test`, `check`, `build`, and root `test` never provision containers or contact external database servers. Embedded Derby and H2 compatibility-mode tests remain in ordinary `test`, with class GroovyDoc and README labels clarifying that `it.H2Test` runs native H2, `it.DerbyTest` runs real embedded Derby, and the other vendor-named `it/*Test` classes run H2 `MODE=...` compatibility modes which do not establish real vendor server or JDBC driver compatibility.
- Added six selectable real-database profiles with pinned server image tags and JDBC driver versions single-sourced in `libs.versions.toml`: `postgresql` (`postgres:17.7`, `org.postgresql:postgresql:42.7.15`), `mysql` (`mysql:8.4.7`, `com.mysql:mysql-connector-j:8.4.0`, default SQL modes without `ANSI_QUOTES`), `mariadb` (`mariadb:11.4.9`, `org.mariadb.jdbc:mariadb-java-client:3.5.11`), `sqlserver` (`mcr.microsoft.com/mssql/server:2022-CU21-ubuntu-22.04`, `com.microsoft.sqlserver:mssql-jdbc:13.6.3.jre11`, amd64-only image, `ACCEPT_EULA=Y`), `oracle` (`gvenzl/oracle-free:23.26.0-slim-faststart` multi-arch amd64/arm64, `com.oracle.database.jdbc:ojdbc11:23.26.0.0.0`), and `db2` (`icr.io/db2_community/db2:11.5.9.0` amd64/ppc64le/s390x, `com.ibm.db2:jcc:11.5.9.0`, `LICENSE=accept`, privileged mode). PostgreSQL/MySQL/MariaDB use Testcontainers `2.0.5` typed containers (`testcontainers-postgresql`, `testcontainers-mysql`, `testcontainers-mariadb`, plus core `testcontainers`); SQL Server/Oracle/DB2 use `GenericContainer`. Profiles also accept explicit external JDBC endpoints via `sql.<profile>.jdbcUrl` (no Docker required).
- External profiles use a require-fail pattern: under `externalTest` (`sql.requireExternalTests=true`) any explicitly selected profile that lacks Docker, fails to start/become JDBC-ready, or has an unreachable endpoint fails with `IllegalStateException` (never `assumeTrue`/`TestAbortedException` or Testcontainers `disabledWithoutDocker` silent skips); only pre-flight unavailability skips via `assumeTrue` in non-require (manual IDE) runs, and round-trip assertion/SQL errors always fail. Each selected profile reports as its own `DynamicTest` (`external.RealDatabaseExternalTest`). Added `SqlExternalFixture` (injectable pre-flight seams, `finally` container/connection cleanup), shared `SqlRoundTripContract` (create/select, row/Matrix/batch insert, PK-derived and explicit-match update, delete/drop, decimal precision/scale, temporal/binary/null values, reserved/quoted identifiers, capability-gated current-schema discovery and `A_B` vs `AXB` underscore regression on PostgreSQL, plus section 1/2/4/7 regressions), and 15 unit tests for the selection/config/fixture branches. README documents prerequisites, CPU architecture/emulation, EULA/licensing, pinned versions, all parameters/defaults, credential handling, commands, and cleanup.
- `externalTest` never lets user-supplied `-Dsql.requireExternalTests=false` or `-Psql.requireExternalTests=false` override its require switch: `ExternalTestProperties` filters that key from forwarded `-D`/`-P` properties, places `'true'` last, and `doFirst` sets `'true'` again before test execution (unit-tested and verified with real `externalTest` runs on a host without Docker).

## v2.5.0, 2026-09-22

Requires matrix-core 3.9.0 or later.

### Table discovery and derived updates
- `getTableNames(Connection)` and `tableExists(Connection, String)` now inspect only tables in the connection's current catalog and schema; views, temporary tables, and tables in other schemas are excluded.
- `update(String, Row)` now derives match columns from the table's primary key. The row must contain every primary-key column; use `update(String, Row, String...)` for tables without a primary key.
- Derived and explicit-match updates resolve and quote the table's stored identifier spelling, including mixed-case quoted names.
- Table and primary-key metadata is cached per connection and invalidated by Matrix SQL schema-changing operations or explicitly with `MatrixDbUtil.clearTableMetadataCache(Connection)`.
- Metadata matching tolerates drivers that report missing catalog or schema values across JDBC metadata calls.
- Ambiguous or duplicate case-insensitive column mappings are rejected instead of generating an unsafe update.
- Explicit single-row and batch updates reject Matrix columns that cannot be mapped unambiguously to stored table columns.
- Explicit match column names accept either the Matrix spelling or stored database spelling, matched case-insensitively.
- Explicit match columns that resolve to the same Matrix column are rejected as duplicates.

### DDL generation
- Generated decimal columns now reserve at least one integer digit. Columns containing only values below one are therefore sized one precision digit wider; for example, `NUMERIC(3, 3)` becomes `NUMERIC(4, 3)`.
- `create()`'s no-`scanNumRows` convenience overloads (`create(Matrix, String...)`, `create(String, Matrix, String...)`, `MatrixDbUtil.create(Connection, Matrix, boolean, String...)`) now always scan the full table for column sizing before inserting; this is a clarification of existing intent, not a behavior change (the previous `Math.max(DEFAULT_SCAN_ROWS, table.rowCount())` calculation always resolved to the full row count too, just less directly).
- `MatrixSql.createDdl(Matrix, boolean, int...)`'s default (no explicit `scanNumrows`) scan is now actually capped at `MatrixDbUtil.DEFAULT_SCAN_ROWS` (100 rows) as documented; previously the cap never engaged due to the same `Math.max` calculation. `createDdl` never inserts data, so this only affects the sizing of columns whose widest value occurs beyond the sampled rows - pass an explicit `scanNumrows` (e.g. `table.rowCount()`) to scan the full table.
- The duplicated `DEFAULT_SCAN_ROWS` default (previously a private constant in `MatrixSql` and a separate hard-coded `100` in `MatrixDbUtil`) is consolidated into one public `MatrixDbUtil.DEFAULT_SCAN_ROWS`.

### ResultSet and JDBC behavior
- `MatrixResultSet` cursor movement and state reporting now follow JDBC before-first and after-last semantics, including repeated `next()` calls after the final row.
- Decimal precision and scale metadata is derived as a compatible pair that accommodates both the largest integer part and the greatest scale in a column.
- Strengthened closed-state, column-index, update, metadata, calendar, URL, wrapper, numeric rounding, and null-handling behavior.
- JDBC batch sentinel values now produce non-negative affected-row counts.
- `deleteRow()` no longer desyncs the cursor from the underlying data: the row that slides into the deleted index is no longer silently skipped by the next `next()` call, deleting the last row correctly leaves the cursor after-last, and calling it when the cursor is not on a valid row now throws `SQLException` instead of an unchecked `IndexOutOfBoundsException`.
- `getDate`/`getTime`/`getTimestamp(int|String, Calendar)` now honor the supplied `Calendar` for every temporal cell type, not only raw `Number` (epoch millis) cells: `java.util.Date`/`java.sql.Date`/`Time`/`Timestamp`, `java.time.LocalDate`/`LocalTime`/`LocalDateTime`, `ZonedDateTime` (for `getTimestamp` only, discarding its own embedded zone and reinterpreting its local fields), and `String` cells are all reinterpreted in the given calendar's zone. This is a behavior change: these cell types previously ignored the `Calendar` argument entirely. For `String`-typed cells specifically, the `Calendar` overload intentionally requires stricter, zero-padded ISO-8601 syntax than the no-`Calendar` overload's lenient JDBC escape parsing (`Date.valueOf`/`Time.valueOf`/`Timestamp.valueOf`) - see the getter javadoc for the documented divergence and accepted cell types (`getDate`/`getTimestamp` accept only `String`; `getTime` accepts any `CharSequence`, matching each getter's own no-`Calendar` sibling).
- `previous()` now calls `relative(PREVIOUS_ROW_DELTA)` (a dedicated `-1` move-delta constant) instead of reusing the `BEFORE_FIRST` cursor-position sentinel as a relative-move delta; behavior is unchanged.

### Validation and connection handling
- Prepared updates report the specific row or match column missing from a stored-column mapping.
- Improved managed-connection lifecycle, connection validation, prepared parameter binding, and DDL metadata-cache invalidation.

## v2.4.0, 2026-04-30

### SQL identifier handling
- New `SqlIdentifier` utility class for safe quoting and rendering of table/column names containing spaces, mixed case, reserved words, punctuation, or embedded quotes.
- All generated SQL (DDL, INSERT, UPDATE, DROP) now routes through `SqlIdentifier`, replacing ad-hoc string concatenation with proper double-quote escaping.
- `MatrixDbUtil.tableName()` sanitises matrix names with a regex-based normaliser instead of targeted character replacements.

### Prepared-statement convenience APIs
- `select(String, List, String)` — parameterised SELECT returning a Matrix.
- `update(String, List)` — parameterised UPDATE/INSERT/DELETE.
- `delete(String, List)` — parameterised DELETE.
- `execute(String, List)` — parameterised arbitrary SQL returning a `Map<Integer, Object>` of result sets and update counts.
- `insert(String, Matrix)` — insert a Matrix into an explicitly named table.
- `update(String, Row)` — overload that always throws `IllegalArgumentException` to prevent accidental unconstrained updates; use `update(String, Row, String...)` with match columns instead.

### Managed (non-owning) connections
- New constructors `MatrixSql(Connection, DataBaseProvider)` and `MatrixSql(Connection, SqlTypeMapper)` wrap an externally supplied connection. `close()` leaves externally supplied connections open and usable.

### Factory offline fallback
- `MatrixSqlFactory.FALLBACK_VERSIONS` map centralises pinned fallback versions for H2 and Derby.
- `createH2()`, `createDerby()`, and generic `create()` fall back to the pinned version when Maven Central is unreachable instead of throwing.
- Error message for unsupported providers now includes the dependency coordinates and a "no fallback version is configured" hint.

### MatrixResultSet hardening
- Guards (`ensureOpen`, `ensureCurrentRow`, `checkedColumnIndex`) prevent operations on closed, unpositioned, or out-of-range result sets.
- All column accessors routed through `readValue()` helper for consistency.
- `updateRow()` is a documented no-op for detached result sets.
- Null-safe primitive getters return JDBC-specified defaults (0, false) when the value is null.
- `unwrap()` and `isWrapperFor()` follow the strict JDBC contract.
- Calendar-aware `getDate`, `getTime`, `getTimestamp` and `getURL` corrected.

### MatrixDbUtil improvements
- Default minimum sizes for VARCHAR (255), DECIMAL precision (38) and scale (10) when column scanning finds no data.
- `insert(Connection, String, Matrix, boolean)` overload passes `addQuotes` through to generated SQL.

### Build and dependency changes
- Remove `dependency-resolver` dependency; replaced by `maven-utils` which now covers the same functionality.
- Migrate inline dependency declarations to Gradle version catalog (`libs.versions.toml`).
- Add `groovier-junit` test dependency for Groovy-friendly JUnit assertions.
- Remove `log4j-to-slf4j` test runtime dependency.
- Dependency upgrades:
  - se.alipsa.groovy:data-utils [2.0.4 -> 2.0.6]
  - se.alipsa:maven-utils (replaces maven-3.9.11-utils 1.1.0) [-> 1.4.1]
  - commons-io:commons-io [2.21.0 -> 2.22.0]

### Documentation and test hygiene
- Comprehensive GroovyDoc on all public methods and constructors.
- Expanded README with runnable examples for all public workflows.
- Replaced all `println`/`System.err.println` in tests with assertions or Logger.

## v2.3.0, 2026-01-31
- add option to control whether column names are quoted when creating a table
- add an execute method to MatrixSql to run arbitrary sql (update, delete, insert etc.)
- MatrixSqlFactory.create attempts to infer and set the JDBC driver when missing
- MatrixSql connection lifecycle fixes (reconnect after close)
- safer, prepared-statement updates with match-column validation
- ResultSet improvements: updateRow is a no-op for detached sets, null-safe primitive/stream getters, strict unwrap contract
- close metadata ResultSets for table discovery utilities
- Dependency upgrades:
  - commons-io:commons-io [2.20.0 -> 2.21.0]
  - se.alipsa.groovy:data-utils [2.0.3 -> 2.0.4]
  - se.alipsa:maven-3.9.11-utils [1.0.0 -> 1.1.0]

## v2.2.0, 2025-10-25
- upgrade dependencies
  - commons-io:commons-io [2.19.0 -> 2.20.0]
  - Upgrade maven-3.9.4-utils to maven-3.9.11-utils
  - data-utils [2.0.1 -> 2.0.3]
- remove trying to "fix" sql (adding select etc.) 
- Add Jaas config for mssql+javaKerberos if not set.
- Add a MatrixSqlFactory method to create a MatrixSql from a url string with optional username, password, and versions parameters.

## v2.1.1, 2025-06-02
- upgrade dependencies
  - commons-io:commons-io [2.18.0 -> 2.19.0]
  - org.junit.jupiter:junit-jupiter-api [5.12.2 -> 5.13.0]
  - org.junit.jupiter:junit-jupiter-engine [5.12.2 -> 5.13.0]
  - org.junit.platform:junit-platform-launcher [1.12.2 -> 1.13.0]
  - se.alipsa:maven-3.9.4-utils [1.0.3 -> 1.1.0]
- add release java version to pom

Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-sql/2.1.1/matrix-sql-2.1.1.jar)

## v2.1.0, 2025-04-01
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-sql/2.1.0/matrix-sql-2.1.0.jar)

- add back MatrixSql.update(String)

## v2.0.1, 2025-03-26
- Compile statically where possible 

## v2.0.0, 2025-03-12
- add MatrixSqlFactory for simpler creation of some MatrixSql instances
- add optional matrix name argument to MatrixSql.select()
- Remove semicolon at the end of the ddl and insert statements to support Derby
- MatrixBuilder: Handle byte[] when building from a result set. 
- MatrixSql now requires Java 21 (hence semver bump to 2.0.0)

## v1.1.1, 2025-02-16
- Remove dependency on gradle-tooling-api

## v1.1.0, 2025-01-08
- adapt to matrix-core 2.2.0

## v1.0.1, 2024-10-31
- return a map of some info from create table. 
- NPE fix in MatrixSql. 
- Upgrade dependencies
- implement support for conversion of a Matrix to a ResultSet
- adapt to matrix 2.0.0

## v1.0.0, 2024-07-04
Initial version
