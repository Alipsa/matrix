[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-sql/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-sql)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-sql/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-sql)

# Matrix SQL

The Matrix SQL module makes communication between the Matrix library and a relational
database as simple as possible.

To use it, add the following to your Gradle build script:

```groovy
implementation 'org.apache.groovy:groovy:6.0.2'
implementation 'se.alipsa.matrix:matrix-core:3.9.0'
implementation 'se.alipsa.matrix:matrix-sql:2.5.0'
```

or if you use Maven:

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
    <artifactId>matrix-sql</artifactId>
    <version>2.5.0</version>
  </dependency>
</dependencies>
```

`MatrixSql` is the main high-level API. It can be created from a `ConnectionInfo`
from the [data-utils library](https://github.com/Alipsa/data-utils), or with
`MatrixSqlFactory`, which can infer the JDBC driver and dependency from the JDBC URL.
The driver is downloaded if needed and added to the classpath before connecting.

```groovy
import se.alipsa.groovy.datautil.ConnectionInfo
import se.alipsa.matrix.sql.MatrixSql

ConnectionInfo ci = new ConnectionInfo()
ci.setDependency('org.postgresql:postgresql:42.7.8')
ci.setUrl('jdbc:postgresql://somedb.somedomain.com/mydatabase')
ci.setUser('myuser')
ci.setPassword('123password')
ci.setDriver('org.postgresql.Driver')

try (MatrixSql matrixSql = new MatrixSql(ci)) {
  assert matrixSql.getTableNames() != null
}
```

The dependency string uses Gradle short form. For example, the PostgreSQL driver
coordinate can be found on [mvnrepository](https://mvnrepository.com/artifact/org.postgresql/postgresql)
under the `Gradle (short)` tab.

## Creating a MatrixSql

For common databases, use the factory:

```groovy
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory

String url = 'jdbc:h2:mem:matrixSqlExample;DB_CLOSE_DELAY=-1'

try (MatrixSql matrixSql = MatrixSqlFactory.create(url, 'sa', '123')) {
  assert matrixSql.connectionInfo.driver == 'org.h2.Driver'
  assert matrixSql.connectionInfo.dependency.startsWith('com.h2database:h2:')
}
```

If you already manage the `Connection`, pass it directly. `close()` does not close
externally supplied connections.

```groovy
import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory

String url = 'jdbc:h2:mem:managedConnectionExample;DB_CLOSE_DELAY=-1'

try (MatrixSql owner = MatrixSqlFactory.createH2(url, 'sa', '123')) {
  def connection = owner.connect()

  try (MatrixSql matrixSql = new MatrixSql(connection, DataBaseProvider.H2)) {
    assert !connection.isClosed()
  }

  assert !connection.isClosed()
}
```

If you prefer to manage every connection yourself, use `MatrixDbUtil`. Its API is
similar to `MatrixSql`, but every method takes a `java.sql.Connection`.

## Workflows

The examples below use the explicit H2 factory for brevity, but the same APIs work
for other supported databases. Use `MatrixSqlFactory.create(...)` as shown above
when you want Matrix SQL to infer the driver and dependency from the JDBC URL.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory
import se.alipsa.matrix.sql.SqlIdentifier

String url = 'jdbc:h2:mem:workflowExample;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE'

Matrix people = Matrix.builder('people').data([
    id: [1, 2, 3],
    name: ['Alice', 'Bob', 'Charlie']
]).types(int, String).build()

try (MatrixSql matrixSql = MatrixSqlFactory.createH2(url, 'sa', '123')) {
  String tableName = matrixSql.tableName(people)
  String quotedTable = SqlIdentifier.renderTable(tableName)

  if (matrixSql.tableExists(tableName)) {
    matrixSql.dropTable(tableName)
  }

  Map createResult = matrixSql.create(people, 'id')
  assert createResult.inserted == 3

  Matrix selected = matrixSql.select("select * from $quotedTable order by id")
  assert selected.rowCount() == 3
  assert selected[0, 'name'] == 'Alice'

  Matrix extraRows = Matrix.builder('incoming_people').data([
      id: [4],
      name: ['Diana']
  ]).types(int, String).build()
  assert matrixSql.insert(tableName, extraRows) == 1

  Row row = Matrix.builder('people').data([
      id: [2],
      name: ['Robert']
  ]).types(int, String).build().row(0)
  assert matrixSql.update(tableName, row, 'id') == 1

  // When the table has a primary key, the two-arg overload derives the match columns from it
  row['name'] = 'Bob'
  assert matrixSql.update(tableName, row) == 1

  Matrix updated = matrixSql.select("select * from $quotedTable where id = 2")
  assert updated[0, 'name'] == 'Bob'

  assert matrixSql.delete("delete from $quotedTable where id = 3") == 1

  Matrix remaining = matrixSql.select("select * from $quotedTable")
  assert remaining.rowCount() == 3
}
```

Derived row updates cache table and primary-key metadata per JDBC connection. SQL executed through
`MatrixSql` invalidates that cache automatically. If schema-changing SQL is executed directly through
`groovy.sql.Sql` or a raw JDBC `Statement`, clear the cache before the next derived update. Schema
changes made through another connection or process cannot invalidate a connection's cache automatically;
clear the cache on every affected long-lived `MatrixSql` connection after such a change:

```groovy
import groovy.sql.Sql
import se.alipsa.matrix.sql.MatrixDbUtil

def connection = matrixSql.connect()
new Sql(connection).execute('ALTER TABLE people ADD COLUMN nickname VARCHAR(100)')
MatrixDbUtil.clearTableMetadataCache(connection)
```

### Prepared Parameters

Use the prepared-parameter overloads when values come from users or other external
input.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory
import se.alipsa.matrix.sql.SqlIdentifier

String url = 'jdbc:h2:mem:preparedExample;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE'

Matrix people = Matrix.builder('people').data([
    id: [1, 2, 3],
    name: ['Alice', 'Bob', 'Charlie']
]).types(int, String).build()

try (MatrixSql matrixSql = MatrixSqlFactory.createH2(url, 'sa', '123')) {
  matrixSql.create(people, 'id')
  String tableName = SqlIdentifier.renderTable(matrixSql.tableName(people))

  Matrix selected = matrixSql.select(
      "select * from $tableName where id > ? order by id",
      [1],
      'selected_people'
  )
  assert selected.matrixName == 'selected_people'
  assert selected.column('name') == ['Bob', 'Charlie']

  int updated = matrixSql.update(
      "update $tableName set name = ? where id = ?",
      ['Bobby', 2]
  )
  assert updated == 1

  int deleted = matrixSql.delete("delete from $tableName where id = ?", [3])
  assert deleted == 1

  Map<Integer, Object> result = matrixSql.execute(
      "select * from $tableName where name = ?",
      ['Bobby']
  )
  assert result[0] instanceof Matrix
  assert ((Matrix) result[0]).rowCount() == 1
}
```

`execute(String, List)` returns a map where each key is the result index. Values are
`Matrix` instances for result sets and `Integer` update counts for update statements.

## LocalDate

When a Matrix contains `LocalDate` values, the database column type is `DATE`.
When reading the data back, Matrix SQL maps `DATE` to `java.sql.Date` because JDBC
does not distinguish between `LocalDate`, `java.util.Date`, and `java.sql.Date` in
the column metadata. Convert the column when you want `LocalDate` values again.

```groovy
import se.alipsa.matrix.core.ListConverter
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory

import java.time.LocalDate

Matrix complexData = Matrix.builder('complexData').data([
    place: [1, 20, 3],
    firstname: ['Lorena', 'Marianne', 'Lotte'],
    start: ListConverter.toLocalDates('2021-12-01', '2022-07-10', '2023-05-27')
]).types(int, String, LocalDate).build()

String url = 'jdbc:h2:mem:localDateExample;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE'

try (MatrixSql matrixSql = MatrixSqlFactory.createH2(url, 'sa', '123')) {
  matrixSql.create(complexData)

  Matrix stored = matrixSql.select('select * from "complexData"')
  assert stored.type('start') == java.sql.Date
  assert stored.column('start') == ListConverter.toSqlDates('2021-12-01', '2022-07-10', '2023-05-27')

  Matrix converted = stored.convert('start', LocalDate)
  assert converted.type('start') == LocalDate
  assert converted.column('start') == ListConverter.toLocalDates('2021-12-01', '2022-07-10', '2023-05-27')
}
```

## SQL Dialects and Identifier Quoting (3.0.0)

Generated SQL (CREATE TABLE, column declarations, primary-key constraints, INSERT, UPDATE, and
DROP TABLE) uses a dialect-aware quote character. MySQL and MariaDB use backticks
(`` ` ``) without requiring `ANSI_QUOTES`; standard SQL and other known dialects
use double quotes (`"`). Embedded quote characters are doubled (`"a""b"` or `` `a``b` ``).

Dialect precedence is resolved identically for connection-free `createDdl()` and connected SQL:

1. **Explicit non-`UNKNOWN` `DataBaseProvider`**: `new MatrixSql(ci, provider)`,
   `new MatrixSql(connection, provider)`, `new MatrixDbUtil(provider)`, or an explicit `SqlDialect`/
   `DataBaseProvider` argument passed to a method overload. Uses that provider's quote character and
   provider keyword set; never substitutes JDBC `getIdentifierQuoteString()`.
2. **URL-derived provider** via `DataBaseProvider.fromUrl(ci.url)` when rule 1 did not select a provider
   and `fromUrl` is not `UNKNOWN`. This includes H2 `;MODE=` mappings for dialect selection:
   `MODE=MySQL` → `MYSQL`, `MODE=MariaDB` → `MARIADB`, `MODE=PostgreSQL` → `POSTGRESQL`,
   `MODE=MSSQLServer` → `MSSQL`, `MODE=Oracle` → `ORACLE`, `MODE=DB2` → `DB2`, `MODE=Derby` → `DERBY`,
   and `MODE=HSQLDB` → `HSQLDB`. `fromUrl` is used **only** for SQL dialect selection: driver artifact
   coordinates and fallback driver versions use the URL-prefix provider
   `DataBaseProvider.findEnumMatch(ci.url)` (`jdbc:h2:...;MODE=MySQL` still resolves `com.h2database:h2`).
3. **Fallback when provider is `UNKNOWN` or URL provider is unknown**:
   - A live `Connection` was supplied (`MatrixSql(Connection, SqlTypeMapper)` with an unknown-provider
     mapper): resolves `getIdentifierQuoteString()`, `getDatabaseProductName()` keywords, and
     `getSQLKeywords()` (unioned with the SQL-standard baseline) from that connection's JDBC metadata
     on first dialect use and caches it once on the `MatrixSql` instance for both `createDdl()` and later connected calls. Reading
     metadata on an already-supplied connection opens no new connection and downloads no driver.
   - Only a lazy `ConnectionInfo` with an unrecognized URL exists: uses the standard SQL fallback
     (`"` and the SQL-standard keyword baseline) for both `createDdl()` and connected SQL. `createDdl()`
     never opens a connection or downloads a driver to inspect metadata.
4. **Metadata with null/blank quote string**: if rule 3 metadata reports a null or blank
   `getIdentifierQuoteString()`, explicit `SqlIdentifier.quote` calls use `"`, while `addQuotes=false`
   and simple-name `renderTable` remain unquoted. A driver that truly lacks identifier-quoting support
   may still reject quoted identifiers at execution time.

`MatrixSql` caches catalog/schema lazily per instance, so repeated single-row inserts and updates do
not call JDBC `getSchema()` per row (PostgreSQL executes a query for that getter). All table operations
use that same location. Raw SQL `update`, `execute`, `executeQuery`, and `delete` calls invalidate it,
including their prepared overloads and failed calls. Invalidation also reaches other `MatrixSql`
instances sharing the connection. For bulk loads, prefer `insert(String, Matrix)` to reuse a prepared
statement across rows.

After changing the connection’s catalog/schema or a table definition directly through JDBC, call
`MatrixDbUtil.clearTableMetadataCache(connection)` before further `MatrixSql` table operations.
Standalone `new MatrixDbUtil(...)` instances continue reading catalog/schema live on each call.
The utility returned by `ms.matrixDbUtil` uses that `MatrixSql` instance’s location cache. Stored columns
and primary keys remain cached separately for each catalog/schema/table:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.sql.MatrixDbUtil
import se.alipsa.matrix.sql.MatrixSqlFactory

try (def ms = MatrixSqlFactory.createH2('jdbc:h2:mem:schemaExample', 'sa', '')) {
  ms.execute('CREATE SCHEMA REPORTING')
  ms.connect().setSchema('REPORTING')
  MatrixDbUtil.clearTableMetadataCache(ms.connect())
  def people = Matrix.builder('people').data([id: [1], name: ['Ada']]).types(int, String).build()
  ms.create(people)
  ms.connect().createStatement().withCloseable { statement ->
    statement.execute('ALTER TABLE people ADD COLUMN extra INT')
  }
  MatrixDbUtil.clearTableMetadataCache(ms.connect())
  ms.insert('people', people.row(0))
}
```

The URL-based Derby factory requires Derby **10.15 or later**, including explicit version overrides.
Older versions fail with an `IllegalArgumentException` before driver dependencies are downloaded.
Connection-based `MatrixSql` constructors defer JDBC metadata reads until the dialect is first needed.

Other quoting rules that stay stable:

- `addQuotes=false` never quotes, even for reserved words. `MatrixDbUtil` low-level `insert(..., false)`
  renders identifiers unquoted verbatim.
- Column names with `addQuotes=true` are always quoted (`SqlIdentifier.render`). Table names use
  `renderTable`: ordinary simple non-keyword table names (`people`, `myTable`) are left unquoted so raw
  SQL such as `select * from people` keeps working, while reserved words (`with`, `select`, ...)
  and names with spaces/punctuation/embedded quotes are quoted. Simple mixed-case names such as
  `myTable` remain unquoted and follow database case folding. Automatic table quoting uses only
  `SqlDialect.STANDARD_KEYWORDS`: the compatibility list from earlier releases plus `WITH`, `EXCEPT`,
  `INTERSECT`, `FETCH`, `FOR`, and `USING`. Broader vendor/JDBC keyword lists do not trigger quoting.
  Non-reserved names such as `Groups`, `Range`, `Rows`, `Merge`, and `Filter` remain unquoted.

Example with explicit MySQL dialect on an H2 MySQL-mode URL (or any MySQL `jdbc:mysql:` URL):

```groovy
import se.alipsa.groovy.datautil.ConnectionInfo
import se.alipsa.groovy.datautil.DataBaseProvider
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.sql.MatrixSql

ConnectionInfo ci = new ConnectionInfo()
ci.setDependency('com.h2database:h2:2.6.260')
ci.setUrl('jdbc:h2:mem:dialectReadme;MODE=MySQL;DB_CLOSE_DELAY=-1')
ci.setUser('sa')
ci.setPassword('123')
ci.setDriver('org.h2.Driver')

try (MatrixSql ms = new MatrixSql(ci, DataBaseProvider.MYSQL)) {
  Matrix data = Matrix.builder('with').data([
      id: [1], 'display name': ['Alice']
  ]).types(int, String).build()

  String ddl = ms.createDdl(data, true)
  assert ddl.contains('`with`')
  assert ddl.contains('`display name`')

  Map created = ms.create('with', data, data.rowCount(), true, 'id')
  assert created.inserted == 1
  assert ms.tableExists('with')
}
```

### `SqlDialect` and main dialect-aware overloads

`SqlDialect` (`se.alipsa.matrix.sql.SqlDialect`) is an immutable value object with:

- Constructor `new SqlDialect(String quote, Collection<String> keywords)` — `quote` defaults to `"`
  when null/blank; `keywords` may be null and are uppercased with `Locale.ROOT` and unioned with
  `SqlDialect.STANDARD_KEYWORDS`.
- Static factories: `SqlDialect.standard()`, `SqlDialect.forProvider(DataBaseProvider)` (backticks for
  MySQL/MariaDB, `"` otherwise; null/`UNKNOWN` → `standard()`), `SqlDialect.fromConnection(Connection)`
  (throws `SQLException` on metadata failure; null connection → `standard()`),
  `SqlDialect.fromMetaData(DatabaseMetaData)`.
- Instance methods/getters: `getQuote()`, `getKeywords()`, `quote(String)`, `render(String, boolean addQuotes)`,
  `renderTable(String, boolean addQuotes)`, `renderAll(Collection<String>, boolean addQuotes)`,
  `constraintName(String prefix, String tableName, boolean addQuotes)`, `isKeyword(String)`,
  `requiresQuoting(String)`. Constants: `DOUBLE_QUOTE`, `BACKTICK`, `STANDARD_KEYWORDS`, `PROVIDER_KEYWORDS`.

Main public overloads and defaults (`addQuotes` defaults to `true` wherever declared with a default):

- `SqlIdentifier`: `quote(String)` / `quote(String, SqlDialect)`; `render(String, boolean addQuotes = true)` /
  `render(String, SqlDialect)` / `render(String, boolean, SqlDialect)`;
  `renderTable(String, boolean addQuotes = true)` / `renderTable(String, SqlDialect)` /
  `renderTable(String, boolean, SqlDialect)`; `renderAll(Collection<String>, boolean addQuotes = true)` with
  `SqlDialect` variants; `constraintName(String, String, boolean addQuotes = true)` with `SqlDialect` variants.
  Methods without a `SqlDialect` argument use `SqlDialect.standard()`.
- `MatrixSql`: constructors `MatrixSql(ConnectionInfo ci)`, `MatrixSql(ConnectionInfo ci, DataBaseProvider)`,
  `MatrixSql(Connection, DataBaseProvider)`, `MatrixSql(Connection, SqlTypeMapper)`; getters
  `getSqlDialect()` and `getDbProvider()` (returns the explicit provider, or null when constructed without one);
  `createDdl(Matrix table, boolean addQuotes = true, int... scanNumrows)`. `MatrixSql` builds its internal
  `MatrixDbUtil` with its resolved `SqlDialect` so `createDdl()` and `create()` agree.
- `MatrixDbUtil`: constructors `MatrixDbUtil(SqlTypeMapper)` (no stored provider; connection-taking calls
  resolve and cache the dialect **per `Connection`** from JDBC metadata, never in one shared instance field,
  so different connections never reuse each other's dialect, and connection-free calls default to standard
  unless given a dialect/provider argument), `MatrixDbUtil(SqlTypeMapper, SqlDialect)` (explicit dialect
  context), and `MatrixDbUtil(DataBaseProvider)` (explicit provider dialect for all calls).
  - `createTableDdl(tableName, table, props, boolean addQuotes = true, String... primaryKey)` plus overloads
    with `SqlDialect` (`createTableDdl(..., boolean, SqlDialect)` and `(..., boolean, SqlDialect, List<String>)`)
    or `DataBaseProvider` (`(..., boolean, DataBaseProvider)` and `(..., boolean, DataBaseProvider, List<String>)`).
  - `insert(Connection, Matrix)` / `insert(Connection, String, Matrix)` / `insert(Connection, String, Matrix, boolean addQuotes = true)`
    plus `insert(Connection, String, Matrix, SqlDialect)` and `insert(Connection, String, Matrix, boolean, SqlDialect)`;
    matching `Row` overloads.
  - `dropTable(Connection, String)` / `dropTable(Connection, String, SqlDialect)` /
    `dropTable(Connection, String, DataBaseProvider)`.
- `SqlGenerator` (connection-free): `createPreparedUpdate(table, row, matchColumns)` and
  `createPreparedUpdateSql(table, updateCols, matchCols, ...)` default to `SqlDialect.standard()` when no
  `SqlDialect` is passed; overloads accept `SqlDialect` and/or `Map<String, String>` stored column spellings.

## Inserts into Tables with Unquoted Columns (3.0.0)

When a table was created with `addQuotes=false` on a case-folding database (for example default H2 or
Derby, which store unquoted lowercase DDL names as `ID`, `NAME`, ...), row and Matrix inserts through
`MatrixSql` and `MatrixDbUtil` now resolve stored table and column spellings from JDBC metadata and quote
them with the dialect's quote character.

- Stored table and column spellings (including primary-key metadata for updates) are resolved from JDBC
  metadata **once per insert operation**, including batch Matrix inserts. Values are bound in the original
  `Row`/`Matrix` column order, even when input columns are in a different order.
  Raw stored cell values are bound by position (no Matrix declared-type conversion on insert).
- Missing columns, ambiguous case-insensitive matches, or two input columns mapping to the same stored
  column throw `IllegalArgumentException` **before** any statement is prepared or any row is inserted
  (rejected mappings insert zero rows).
- A JDBC `SQLException` while reading table metadata propagates — it is never hidden by the fallback.
- If table metadata is unavailable (the table is not visible in metadata lookup), insert falls back to
  rendering the original row/Matrix column names with the dialect.
- Low-level `MatrixDbUtil.insert(con, table, rowOrMatrix, false)` keeps `addQuotes=false` behavior: SQL
  identifiers are rendered unquoted as given, so unquoted DDL and unquoted inserts fold identically.

Complete example on default H2 (unquoted DDL folds to uppercase stored names):

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory

String url = 'jdbc:h2:mem:unquotedInsertReadme;DB_CLOSE_DELAY=-1'

try (MatrixSql ms = MatrixSqlFactory.createH2(url, 'sa', '123', null, '2.6.260')) {
  // addQuotes = false: unquoted DDL stores columns as ID, NAME, AMOUNT on default H2
  Matrix seed = Matrix.builder('unq_people').data([
      id: [1], name: ['seed'], amount: [1.25]
  ]).types(int, String, BigDecimal).build()
  ms.create('unq_people', seed, seed.rowCount(), false, 'id')

  // Default insert resolves stored column names from metadata, case-insensitively
  Row row = Matrix.builder('r').data([
      name: ['Bob'], amount: [2.50], id: [2]
  ]).types(String, BigDecimal, int).build().row(0)
  assert ms.insert('unq_people', row) == 1

  // Batch Matrix insert with lowercase, reordered columns also binds by resolved column name
  Matrix batch = Matrix.builder('anything').data([
      amount: [3.75, 4.25], id: [3, 4], name: ['Cid', 'Dana']
  ]).types(BigDecimal, int, String).build()
  assert ms.insert('unq_people', batch) == 2

  // Matrix whose name equals the table name can use insert(Matrix)
  Matrix named = Matrix.builder('unq_people').data([
      id: [5], name: ['Eve'], amount: [5.0]
  ]).types(int, String, BigDecimal).build()
  assert ms.insert(named) == 1

  assert ms.select('select * from unq_people').rowCount() == 5
}
```

## Derby Support in MatrixSqlFactory (3.0.0)

Generic `MatrixSqlFactory.create(url, user, password[, version])` and
`MatrixSqlFactory.create(ConnectionInfo ci[, version])` support both embedded and network-client Derby,
and `MatrixSqlFactory.createDerby(...)` continues to cover the dedicated embedded factory path.

| Derby URL form | Modules resolved into `ci.dependency` (at one version) | Default driver class (`ci.driver`) |
|---|---|---|
| Embedded `jdbc:derby:...` (not followed by `//`, e.g. `jdbc:derby:memory:myDb;create=true`) | `org.apache.derby:derby`, `org.apache.derby:derbytools`, `org.apache.derby:derbyshared` | `org.apache.derby.jdbc.EmbeddedDriver` |
| Network client `jdbc:derby://host:port/...` (prefix match is case-insensitive) | `org.apache.derby:derbyclient`, `org.apache.derby:derbyshared` | `org.apache.derby.client.ClientAutoloadedDriver` |

- **Why multiple artifacts and `;` separators**: `MatrixSql.dbConnect` resolves each `;`-separated
  coordinate in `ci.dependency` individually via `MavenUtils` and does **not** fetch transitive POM
  dependencies. Listing all required Derby modules at one version avoids `ClassNotFoundException` on
  `EmbeddedDriver`/`ClientAutoloadedDriver` or missing `derbyshared` classes. The `derbyclient` driver
  default uses `org.apache.derby.client.ClientAutoloadedDriver`, which is the public instantiable driver
  class in Derby `10.17.1.0`'s `derbyclient.jar` (`org.apache.derby.client.ClientDriver` is not present).
- **Overrides and defaults**: explicit caller `version` (fourth argument to `create(url, user, password, version)`
  or `ci, version` overload) pins every Derby module's version and skips Maven latest-version lookup.
  Non-blank explicit `ci.driver` is preserved for embedded and other URLs; for `jdbc:derby://` client URLs,
  a null/blank `ci.driver` (or an explicit embedded `EmbeddedDriver`) is replaced with `ClientAutoloadedDriver`.
  `createDerby(dbName[, version])` / `createDerby(File[, version])` build `jdbc:derby:<dbName>;create=true`
  with `EmbeddedDriver` and the embedded multi-artifact list.
- **Version resolution and URL-prefix matching**: when `version` is null, the factory asks Maven Central
  (`artifactLookup.fetchLatestVersion`) for the latest module version and falls back to
  `MatrixSqlFactory.FALLBACK_VERSIONS` only if that lookup fails. Both artifact coordinates and fallback
  versions use the URL-prefix provider `DataBaseProvider.findEnumMatch(ci.url)`, never `fromUrl` — so an
  H2 compatibility URL like `jdbc:h2:mem:x;MODE=Derby` or `;MODE=MySQL` resolves `com.h2database:h2` at the
  H2 version, never Derby or MySQL artifacts.
- **Lazy fallback versions resource**: `FALLBACK_VERSIONS` (`public static final Map<DataBaseProvider, String>`)
  reads packaged `se/alipsa/matrix/sql/fallback-versions.properties` **lazily on first map access** (lookup,
  subscript read, or iteration), never during `MatrixSqlFactory` class initialization. The resource is
  generated at build time from catalog `v_h2` and `v_derby` and shipped in the `matrix-sql` JAR (currently
  `h2=2.6.260` and `derby=10.17.1.0`). Only fallback entries for `H2` and `DERBY` exist (fallbacks for other
  providers still require a successful explicit version or latest-version lookup). If the resource or a key
  is missing, map reads or offline fallback resolution throw a direct `IllegalStateException` naming the
  resource/key — `MatrixSqlFactory` itself still initializes normally, and explicit-version calls such as
  `createH2(..., version = '...')`, `createDerby(..., version = '...')`, and `create(url, user, pass, '...')`
  work without reading it. Connecting downloads the pinned driver artifacts via `MavenUtils` (or uses
  previously cached artifacts).

Examples:

```groovy
import se.alipsa.matrix.sql.MatrixSql
import se.alipsa.matrix.sql.MatrixSqlFactory

// Dedicated embedded factory (version optional; omit for latest-version lookup with fallback)
try (MatrixSql ms = MatrixSqlFactory.createDerby('memory:derbyDedicatedReadme', '10.17.1.0')) {
  Matrix t1 = Matrix.builder('t1').data([id: [1], name: ['one']]).types(int, String).build()
  ms.create('t1', t1, t1.rowCount(), true, 'id')
  assert ms.select('select * from t1').rowCount() == 1
}

// Generic factory: embedded Derby (downloads/resolves derby, derbytools, derbyshared)
try (MatrixSql ms = MatrixSqlFactory.create(
    'jdbc:derby:memory:derbyGenericReadme;create=true', 'app', 'app', '10.17.1.0')) {
  assert ms.connect() != null
}

// Generic factory: network client Derby (derbyclient + derbyshared, ClientAutoloadedDriver)
// Replace <port> with a running Derby Network Server port
// try (MatrixSql clientMs = MatrixSqlFactory.create(
//     'jdbc:derby://localhost:<port>/sample;create=true', 'app', 'app', '10.17.1.0')) { ... }
```

## ResultSet Stream Updates and Column Labels (3.0.0)

`MatrixResultSet` (`se.alipsa.matrix.sql.MatrixResultSet`, a JDBC `ResultSet` backed by a `Matrix`) now
honors stream lengths, never closes caller streams, and resolves column labels case-insensitively.

### Bounded and unbounded stream updates

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.sql.MatrixResultSet

import java.nio.charset.StandardCharsets

Matrix m = Matrix.builder('streamDemo').data([
    txt: ['start'], data: [new byte[0]]
]).types(String, byte[].class).build()

ResultSet rs = new MatrixResultSet(m)
assert rs.next() // position on the current row (updaters update this cell in the backing Matrix)

Reader reader = new StringReader('abcdef')
rs.updateCharacterStream(1, reader, 3) // also available with long length or column label
assert rs.getString('TXT') == 'abc'    // label matched case-insensitively
assert reader.read() == (int) 'd'      // trailing input 'def' remains unread and reader stays open

InputStream input = new ByteArrayInputStream('WXYZ'.getBytes(StandardCharsets.US_ASCII))
rs.updateBinaryStream('data', input, 2)
assert rs.getBytes('data').length == 2
assert input.read() == (int) 'Y'       // trailing 'YZ' remains unread and stream stays open

// Unbounded overloads read to EOF (without closing):
rs.updateCharacterStream(1, new StringReader('full text'))
assert rs.getString(1) == 'full text'
```

Rules for `updateAsciiStream`, `updateBinaryStream`, `updateCharacterStream`, `updateNCharacterStream`,
and stream/reader-taking `updateObject` (bounded and unbounded, `int` and `long` lengths, index and label):

- **Ownership**: the caller owns every `InputStream` and `Reader`. No overload closes caller streams or
  readers. Unbounded overloads previously used Groovy `.text`/`.getText()`/`.getBytes()`, which closed the
  stream — that is fixed as a deliberate behavior change; unbounded overloads still read to EOF.
  Stream `updateObject(col, InputStream)` stores `byte[]` and `updateObject(col, Reader)` stores `String`;
  `updateObject(col, streamOrReader, scaleOrLength)` stores the bounded `byte[]` or `String` prefix.
- **Length semantics**: bounded reads consume exactly `length` units (characters for readers, bytes for
  binary/ASCII streams) using a `long` counter without narrowing to `int`. Length `0` consumes no input and
  stores an empty value (empty `byte[]` or empty `String`; `updateAsciiStream` stores `''`).
- **Stored types**: `updateAsciiStream` decodes stored bytes using US_ASCII (`String`), `updateBinaryStream`
  and stream `updateObject` store `byte[]`, and character/national-character readers store `String`.
- **Errors leave the cell unchanged**: negative `length` (except `BigDecimal` negative `scaleOrLength`,
  which keeps its numeric rounding behavior), premature EOF before `length` units are read, or an
  `IOException` during reading throws `SQLException` (with the `IOException` as `getCause()` for I/O errors)
  without modifying the target cell. Cursor position/state, column index, and length are validated before
  any input is read. Closed result sets, missing/invalid columns or labels, and invalid cursor states throw
  `SQLException`. Null stream/reader input sets SQL NULL (`null` cell value) without reading or closing
  anything.

### Case-insensitive ResultSet labels

`findColumn(String)`, all label-based getters (`getString('NAME')`, `getInt(...)`, `getTimestamp(...)`, etc.),
and all label-based updaters (`updateCharacterStream('TXT', ...)`, etc.) now match labels case-insensitively
using locale-independent `equalsIgnoreCase` and return the **first matching column in column order** (even
if a later column's spelling matches the requested case exactly — for example labels `['name', 'NAME']` with
lookup `'NAME'` return the first column). Missing or null labels and closed result sets throw `SQLException`.
The `Matrix` class's own API (`columnIndex`, column access, etc.) remains case-sensitive.

## Testing: H2 Compatibility Modes vs Real Database Servers

### Ordinary tests and what `it/*Test` actually run

`./gradlew test`, `./gradlew build`, and `./gradlew :matrix-sql:check` run only ordinary tests and **never**
contact external database servers, provision Testcontainers containers, or run proprietary database
profiles. The Gradle `test` task excludes JUnit tag `external` (`useJUnitPlatform { excludeTags 'external' }`).

Most vendor-named classes in `matrix-sql/src/test/groovy/it/` do **not** connect to that vendor's server or
use that vendor's JDBC driver — they run **H2** in a compatibility mode via `it.AbstractDbTest`:

| Test class | Engine actually used | Mode/settings in `AbstractDbTest` | What it proves |
|---|---|---|---|
| `it.H2Test` | Real H2 in-memory database | No `MODE=` setting (`jdbc:h2:mem:...`) | H2 behavior only |
| `it.DerbyTest` | **Real embedded Apache Derby** (`EmbeddedDriver`) | `jdbc:derby:memory:...;create=true` | Embedded Derby SQL/DDL behavior (not a network server) |
| `it.PostgresTest` | H2 | `MODE=PostgreSQL`, `DATABASE_TO_LOWER=TRUE`, `DEFAULT_NULL_ORDERING=HIGH` | H2 emulation of PostgreSQL syntax/mode only |
| `it.MySqlTest` | H2 | `MODE=MySQL`, `DATABASE_TO_LOWER=TRUE` | H2 emulation of MySQL mode only |
| `it.MariaDbTest` | H2 | `MODE=MariaDB`, `DATABASE_TO_LOWER=TRUE` | H2 emulation of MariaDB mode only |
| `it.SqlServerTest` | H2 | `MODE=MSSQLServer`, `DATABASE_TO_UPPER=FALSE`, `CASE_INSENSITIVE_IDENTIFIERS=TRUE` | H2 emulation of SQL Server mode only |
| `it.OracleTest` | H2 | `MODE=Oracle`, `DEFAULT_NULL_ORDERING=HIGH` | H2 emulation of Oracle mode only |
| `it.Db2Test` | H2 | `MODE=DB2`, `DEFAULT_NULL_ORDERING=HIGH` | H2 emulation of DB2 mode only |
| `it.HsqlDbTest` | H2 | `MODE=HSQLDB`, `DEFAULT_NULL_ORDERING=FIRST` | H2 emulation of HSQLDB mode only |

H2 compatibility modes are useful fast regression checks, but **do not establish real vendor server or
JDBC driver compatibility** (e.g. MySQL's default SQL mode without `ANSI_QUOTES`, real backtick execution
on MySQL/MariaDB servers, real PostgreSQL/Oracle/SQL Server/DB2 type handling, or real vendor JDBC driver
metadata behavior). Only the real-server external profiles below (and embedded Derby tests) exercise real
database engines and drivers.

### `:matrix-sql:externalTest` task and require semantics

Run opt-in real server/driver round-trip tests with the `externalTest` task:

```bash
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql,mysql,mariadb
```

Properties of the `externalTest` task (`matrix-sql/build.gradle`):

- Registered as a standalone `Test` task in group `verification` (also visible via
  `./gradlew :matrix-sql:tasks --group verification`). It is **not** wired into `check` or `build`.
- Runs only JUnit tag `external` (`useJUnitPlatform { includeTags 'external' }`) and disables up-to-date
  caching (`outputs.upToDateWhen { false }`) so every invocation actually runs the selected profiles.
- Always sets `sql.requireExternalTests=true` in the test JVM and forwards selection as the
  `sql.test.databases` system property (normalized, deduplicated lowercase list). User-supplied
  `-Dsql.requireExternalTests=...` or `-Psql.requireExternalTests=...` values are filtered out of
  property forwarding, `true` is applied last in `LinkedHashMap` order, and `doFirst` sets it to
  `'true'` again before execution, so require mode cannot be turned off from the command line on
  `externalTest`.
- Calls the module's shared SQL test version configuration (`configureSqlTestVersions`) so H2/Derby
  catalog test properties and driver-version properties are set consistently.
- **Selection validation in `doFirst` (before any test runs or any Docker/container/network work)**:
  - Missing or blank `-PsqlTestDatabases` fails with `GradleException` telling you the exact syntax
    `-PsqlTestDatabases=postgresql,mysql,mariadb`.
  - Entries are split on commas, trimmed, lowercased with `Locale.ROOT`, and deduplicated preserving order.
  - Blank entries after splitting (e.g. `postgresql,,mysql` or `postgresql,`) fail with `GradleException`.
  - Unknown names (e.g. `postgresq,db2` or `bogusdb`) fail with `GradleException` naming the unknown
    profile(s) and the supported list: `postgresql, mysql, mariadb, sqlserver, oracle, db2`.
- **Require pattern (fail loudly, never skip selected profiles)**:
  - Because `externalTest` sets `sql.requireExternalTests=true`, **every explicitly selected profile must
    run and pass or fail the task**. Missing/unavailable Docker daemon, container startup/readiness failure,
    unreachable configured JDBC endpoint, or container start/probe timeout throws
    `IllegalStateException` (or `GradleException` in `doFirst` for bad selection). The fixture never uses
    Testcontainers `disabledWithoutDocker=true` or JUnit assumptions on require paths.
  - Each selected profile appears as its **own `DynamicTest` result** (named `postgresql`, `mysql`, etc. on
    `external.RealDatabaseExternalTest`) via `@TestFactory` with `@Tag('external')` on the class.
    Unselected profiles produce **no test result** (they are not reported as passed or skipped). Failures
    are reported per profile, with 0 skipped.
  - Round-trip assertions and SQL errors always propagate as test failures. Only when
    `sql.requireExternalTests` is **not** `'true'` (e.g. running an external test method manually from an
    IDE) may pre-flight environment unavailability (Docker missing, container start/probe failure, or
    unreachable pre-flight endpoint) skip via JUnit `assumeTrue` (`TestAbortedException`).
  - SQL Server license notice: selecting `sqlserver` logs a lifecycle message and configures `ACCEPT_EULA=Y`
    on the SQL Server container — running the `sqlserver` profile **accepts the Microsoft SQL Server
    container license terms (EULA)**. Similarly, selecting `db2` logs a notice and sets `LICENSE=accept`
    on the DB2 container — selecting `db2` **accepts the IBM Db2 Community license terms**. Oracle Free uses
    `gvenzl/oracle-free` under Oracle's Free Use Terms and Conditions (no EULA env variable required).
    Default `test`/`check`/`build` never select or start any of these profiles.

### Prerequisites for external profiles

1. **JDK 21** and Docker with a running daemon reachable from the machine (Testcontainers checks
   `DockerClientFactory.instance().isDockerAvailable()` before starting containers; Docker Desktop on
   macOS/Windows or Docker Engine on Linux, or `DOCKER_HOST` pointing at a reachable daemon).
   The Docker socket/daemon must be reachable from the test JVM. For container profiles, **no external
   JDBC driver jars are needed on the test classpath**: the fixture builds a `MatrixSql` through
   `MatrixSqlFactory.create(ci, driverVersion)` with pinned `ci.dependency` coordinates, and
   `MatrixSql` downloads (or reuses cached) JDBC driver jars from Maven Central at the pinned version.
   First-time runs therefore need network access to Maven Central (and Docker registries for images).
   Explicit external endpoint mode (`sql.<profile>.jdbcUrl` set) does **not** require Docker at all.
2. **CPU architecture / emulation** (see table below). Images without a native `linux/arm64` build
   (`sqlserver`, `db2` on Apple Silicon) require an x86-64 (`linux/amd64`) host or explicitly working
   `amd64` emulation (for example Docker Desktop with Rosetta enabled on Apple Silicon). A profile that
   cannot run on a host due to missing Docker or CPU architecture/emulation limits is recorded as
   **unavailable** (with reason and CPU-architecture constraint) in validation records — never as passed.
   If explicitly selected via `-PsqlTestDatabases`, `externalTest` fails with `IllegalStateException`
   rather than silently skipping. On hosts where emulation fails, you can instead run the same profile
   against an external server of that vendor using `-Dsql.<profile>.jdbcUrl=...` (no local container).
3. **Memory / disk / time budget**:
   - PostgreSQL, MySQL, MariaDB containers typically start within seconds to ~30 seconds (fixture startup
     timeout 120s and JDBC readiness probe timeout 60s per profile).
   - SQL Server typically starts in 30–60s (startup timeout 180s, JDBC readiness probe 60s).
   - Oracle Free (`gvenzl/oracle-free:23.26.0-slim-faststart`) uses 2 GB shared memory
     (`withSharedMemorySize`), startup timeout 300s, and JDBC readiness probe 120s; first initialization
     can take several minutes. The fixture waits for `DATABASE IS READY TO USE!` and then probes JDBC.
   - IBM Db2 Community runs in privileged mode (`withPrivilegedMode(true)`) and can take **several minutes**
     to initialize `DBNAME` on first start (startup timeout 600s and JDBC readiness probe 120s). Ensure
     Docker has enough memory/CPU/disk allocated.
   - Ports are dynamically mapped by Testcontainers (`container.getMappedPort(...)`), so local port
     conflicts with existing local databases are avoided.

### Supported profiles, pinned images, drivers, and architectures

Image tags were checked against Docker Hub v2 tag API (`https://hub.docker.com/v2/repositories/<repo>/tags/<tag>`
→ HTTP 200, `images[].architecture`) and registry manifest endpoints (MCR `mcr.microsoft.com` manifest API
and IBM Container Registry `icr.io/v2/db2_community/db2/manifests/<tag>` manifest list platforms) at setup
time. JDBC driver versions are Maven Central release POMs and are single-sourced in
`gradle/libs.versions.toml` (version keys below, passed by Gradle to test tasks via
`matrix.sql.external.<profile>.driverVersion` system properties).

| Profile id | Provider / pinned server image tag | Image CPU architectures (manifest) | Host architecture / emulation requirement | Pinned JDBC driver coordinate (`version` catalog key) | Container JDBC URL built from mapped port | Default container user / password (local-only) |
|---|---|---|---|---|---|---|
| `postgresql` | PostgreSQL — `postgres:17.7` | `linux/amd64`, `linux/arm64`, `linux/386`, `linux/arm/v5`, `linux/arm/v7`, `linux/ppc64le`, `linux/riscv64`, `linux/s390x` | Native x86-64 or Apple Silicon (`arm64`) | `org.postgresql:postgresql:42.7.15` (`v_postgresql`) | `jdbc:postgresql://<host>:<mappedPort>/matrixdb` | `matrixuser` / `MatrixPg2026Pass` (superuser in disposable container; DB `matrixdb`) |
| `mysql` | MySQL — `mysql:8.4.7` (LTS) | `linux/amd64`, `linux/arm64` | Native x86-64 or Apple Silicon | `com.mysql:mysql-connector-j:8.4.0` (`v_mysql_connector`) | `jdbc:mysql://<host>:<mappedPort>/matrixdb` (default server SQL modes; no `ANSI_QUOTES` added) | `matrixuser` / `MatrixMy2026Pass` (DB `matrixdb`) |
| `mariadb` | MariaDB — `mariadb:11.4.9` (LTS) | `linux/amd64`, `linux/arm64`, `linux/ppc64le`, `linux/s390x` | Native x86-64 or Apple Silicon | `org.mariadb.jdbc:mariadb-java-client:3.5.11` (`v_mariadb_jdbc`) | `jdbc:mariadb://<host>:<mappedPort>/matrixdb` (default SQL modes; no `ANSI_QUOTES`) | `matrixuser` / `MatrixMar2026Pass` (DB `matrixdb`) |
| `sqlserver` | SQL Server — `mcr.microsoft.com/mssql/server:2022-CU21-ubuntu-22.04` | `linux/amd64` **only** | x86-64 host, or working amd64 emulation (e.g. Rosetta on Apple Silicon); on ARM64 without working emulation profile is unavailable | `com.microsoft.sqlserver:mssql-jdbc:13.6.3.jre11` (`v_mssql_jdbc`) | `jdbc:sqlserver://<host>:<mappedPort>;databaseName=master;encrypt=true;trustServerCertificate=true` (disposable DB defaults to `master`) | `sa` / `SqlServer2026aPass` (complexity-compliant local-only SA password); EULA `ACCEPT_EULA=Y` |
| `oracle` | Oracle Free — `gvenzl/oracle-free:23.26.0-slim-faststart` | `linux/amd64`, `linux/arm64` (multi-arch for this pinned tag) | Native x86-64 or Apple Silicon (`arm64`) | `com.oracle.database.jdbc:ojdbc11:23.26.0.0.0` (`v_ojdbc11`) | `jdbc:oracle:thin:@//<host>:<mappedPort>/FREEPDB1` | App user `matrixuser` (`APP_USER`) / `OracleApp2026Pass` (`APP_USER_PASSWORD`); SYS/SYSTEM `ORACLE_PASSWORD` default `OracleAdmin2026a` |
| `db2` | IBM Db2 Community — `icr.io/db2_community/db2:11.5.9.0` | `linux/amd64`, `linux/ppc64le`, `linux/s390x` (**no `linux/arm64`**) | Native `amd64`/`ppc64le`/`s390x`; on Apple Silicon requires working amd64 emulation, otherwise unavailable | `com.ibm.db2:jcc:11.5.9.0` (`v_db2_jcc`) | `jdbc:db2://<host>:<mappedPort>/testdb` | `db2inst1` / `Db2Inst2026aPass` (`DB2INST1_PASSWORD`; DB `DBNAME=testdb`; `LICENSE=accept`) |

The three primary profiles use Testcontainers typed JDBC containers
(`org.testcontainers.postgresql.PostgreSQLContainer`, `org.testcontainers.mysql.MySQLContainer`,
`org.testcontainers.mariadb.MariaDBContainer` from Testcontainers `2.0.5` modules
`org.testcontainers:testcontainers-postgresql`, `testcontainers-mysql`, `testcontainers-mariadb`, plus
core `org.testcontainers:testcontainers` — all `2.0.5` under BOM `org.testcontainers:testcontainers-bom:2.0.5`).
The `sqlserver`, `oracle`, and `db2` profiles use Testcontainers `GenericContainer` with pinned image names,
exposed ports, startup timeouts, and `Wait.forListeningPort()` / Oracle log readiness, followed by a bounded
JDBC connection probe loop before running the round trip. Driver classes passed on `ci.driver` are:
`org.postgresql.Driver`, `com.mysql.cj.jdbc.Driver`, `org.mariadb.jdbc.Driver`,
`com.microsoft.sqlserver.jdbc.SQLServerDriver`, `oracle.jdbc.OracleDriver`, and `com.ibm.db2.jcc.DB2Driver`.

Default credentials above are for **disposable local test containers only** — do not reuse them for any
real database. MySQL and MariaDB profiles do not enable `ANSI_QUOTES` or any non-default SQL mode, so
passing backtick DDL/insert/update proves section 1's real dialect fix.

### Configuration parameters and defaults

All profile configuration is optional except profile selection on `externalTest`. Precedence for each
setting is: **system property** `sql.<profile>.<key>` > **environment variable** `SQL_<PROFILE>_<KEY>` >
**profile default**. `externalTest` forwards `sql.*` properties from both the Gradle JVM system properties
(`-Dsql....=...`) and project properties (`-Psql....=...`) into the forked test JVM. Environment variables
(`SQL_...`) are inherited automatically by the forked test JVM. System property `sql.<profile>.driverVersion`
can also be supplied via `SQL_<PROFILE>_DRIVER_VERSION` env var.

| Property (system or `-P`/`-D` forwarded) | Environment variable | Default | Description |
|---|---|---|---|
| `sql.test.databases` (normally passed as `-PsqlTestDatabases=...`) | Not read from env | None — required for `externalTest` | Comma-separated profile ids to run. `externalTest` sets it from `-PsqlTestDatabases` (or `-Dsql.test.databases` if `-PsqlTestDatabases` is omitted) and validates/normalizes it in `doFirst`. |
| `sql.requireExternalTests` | Not read from env | `'true'` on `externalTest` (cannot be overridden by `-D`/`-P` on `externalTest`); unset on plain JVM runs | When `'true'` (case-insensitive), any selected profile that cannot run throws `IllegalStateException`. When false/unset (manual IDE runs only), pre-flight unavailability skips via `assumeTrue`. |
| `sql.<profile>.jdbcUrl` | `SQL_<PROFILE>_JDBC_URL` | Unset (null) → container mode | Non-blank value switches `<profile>` to explicit external JDBC endpoint mode: Docker is not checked and no container is started. The endpoint is probed first; if unreachable, require mode fails with `IllegalStateException` (non-require mode skips pre-flight). |
| `sql.<profile>.user` | `SQL_<PROFILE>_USER` | Table above (`matrixuser`, `sa`, or `db2inst1`) | JDBC user name (for containers also used to configure the created DB user where applicable; for `sqlserver` default `sa`; for `oracle` `APP_USER`). |
| `sql.<profile>.password` | `SQL_<PROFILE>_PASSWORD` | Local-only defaults in table above | JDBC password. In container mode also sets the container's password env/option (`withPassword`, `MSSQL_SA_PASSWORD`, `DB2INST1_PASSWORD`, `APP_USER_PASSWORD`). Must satisfy server password complexity rules (defaults already do). |
| `sql.<profile>.driverVersion` | `SQL_<PROFILE>_DRIVER_VERSION` | Pinned catalog version in table above | JDBC driver Maven version resolved at runtime by `MatrixSqlFactory` (`ci.dependency` = `<group>:<artifact>:<driverVersion>`). Driver class name stays the profile's `ci.driver`. |
| `sql.oracle.adminPassword` | `SQL_ORACLE_ADMIN_PASSWORD` | `OracleAdmin2026a` | Container-mode only: Oracle `ORACLE_PASSWORD` for SYS/SYSTEM (only relevant when using Oracle container and overriding admin password; default local value already works). |
| `matrix.sql.external.<profile>.driverVersion` | None | Catalog `v_*` version passed by Gradle | Internal Gradle-to-test-JVM wiring supplying the default driver versions for `test` and `externalTest`. Override with `sql.<profile>.driverVersion` instead. |

Behavior of explicit external endpoints with `<profile>` credentials defaults: if you set only
`sql.<profile>.jdbcUrl`, `user` and `password` default to the profile's container defaults unless you also
set `sql.<profile>.user`/`sql.<profile>.password` (or their env vars). Always set credentials explicitly
for external/managed databases.

### Exact commands

Run the three primary profiles together (PostgreSQL, MySQL, MariaDB) on a machine with Docker:

```bash
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql,mysql,mariadb
```

Run one profile at a time:

```bash
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=mysql
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=mariadb
```

Run proprietary profiles explicitly (Docker required; CPU architecture and license terms apply as in the
table above):

```bash
# Microsoft SQL Server: selects sqlserver -> accepts Microsoft SQL Server container EULA (ACCEPT_EULA=Y).
# x86-64 host required (or working amd64 emulation such as Rosetta on ARM64).
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=sqlserver

# Oracle Free (amd64 and arm64 native images): gvenzl/oracle-free terms apply.
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=oracle

# IBM Db2 Community: selecting db2 accepts the Db2 Community license (LICENSE=accept).
# Native amd64/ppc64le/s390x only (amd64 emulation required on arm64); first start takes several minutes.
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=db2

# Any combination of all six supported profiles:
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql,mysql,mariadb,sqlserver,oracle,db2
```

Run a profile against an explicitly configured external JDBC endpoint (no local container, no Docker check):

```bash
# Passing non-secret settings with -D (forwarded to the test JVM by externalTest):
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql \
  -Dsql.postgresql.jdbcUrl='jdbc:postgresql://db.example.com:5432/mydb?connectTimeout=5&socketTimeout=30'

# Or -P equivalents (also forwarded): -Psql.postgresql.jdbcUrl='...' -Psql.postgresql.user='...'
```

For short fail-fast probes on explicit URLs, include driver timeout parameters appropriate to that driver
in the URL (for example PostgreSQL `connectTimeout`/`socketTimeout` in seconds, MySQL/MariaDB
`connectTimeout`/`socketTimeout` in milliseconds, SQL Server `loginTimeout` in seconds). Fixture JDBC
readiness/connectivity probe opens a connection via `MatrixSqlFactory` and checks `Connection.isValid(10)`.
Once the probe succeeds, the shared round-trip contract runs and its assertion/SQL errors fail the test.

### Credential handling (keeping passwords out of shell history)

Passing `-Dsql.<profile>.password=...` or `-Psql.<profile>.password=...` directly on the command line puts the
password into your shell history and process command-line listing. Prefer environment variables
(`SQL_<PROFILE>_PASSWORD`, `SQL_<PROFILE>_USER`, `SQL_<PROFILE>_JDBC_URL`) — they are inherited by the forked
test JVM without appearing in Gradle task arguments or fixture failure messages (the fixture never prints
passwords in exceptions). To avoid secrets in inline env assignments (which also land in shell history),
either read interactively:

```bash
read -rs SQL_POSTGRESQL_PASSWORD && export SQL_POSTGRESQL_PASSWORD
export SQL_POSTGRESQL_USER=myuser
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql \
  -Dsql.postgresql.jdbcUrl='jdbc:postgresql://db.example.com:5432/mydb?connectTimeout=5&socketTimeout=30'
```

or source a `chmod 600` file kept outside version control (for example `~/.config/matrix-sql-tests.env`
containing `export SQL_POSTGRESQL_PASSWORD=...` and `export SQL_POSTGRESQL_USER=...`):

```bash
set -a; source ~/.config/matrix-sql-tests.env; set +a
./gradlew :matrix-sql:externalTest -PsqlTestDatabases=postgresql \
  -Dsql.postgresql.jdbcUrl='jdbc:postgresql://db.example.com:5432/mydb?connectTimeout=5&socketTimeout=30'
```

### What the shared round-trip contract verifies (and capability flags)

`external.SqlRoundTripContract` runs the same typed checks for each profile (table names unique per run via
`System.nanoTime()` hex suffixes, except keyword table `with` which is pre-dropped and dropped in `finally`):

- **Core CRUD & inserts**: `create` with primary key and explicit precision/scale props, `createDdl()`,
  `tableExists`, `select`, `insert(String, Row)`, `insert(String, Matrix)` (batch), `insert(Matrix)` (using
  Matrix name as table name), `update(String, Row)` (primary-key derived match columns),
  `update(String, Row, String...)` (explicit match columns), `delete`, `dropTable`.
- **Values**: `BigDecimal` precision 18 / scale 4 round trip (scale and value equality preserved), `LocalDate`
  and `LocalDateTime` (`2024-05-17T13:45:12` — whole seconds to avoid default fractional-second truncation),
  `byte[]` binary values (using profile-specific binary column DDL type: `bytea` on PostgreSQL,
  `varbinary(255)` on MySQL/MariaDB/SQL Server/DB2, `raw(255)` on Oracle — added via `ALTER TABLE`), and
  SQL `NULL` for decimal/temporal/binary/string values. Values are also checked to bind to the right columns
  when input `Row`/`Matrix` column order differs from table column order. Values are bound by position from raw cell values (no declared-type coercion).
- **Reserved & quoted identifiers**: columns named `with` (keyword), `MixedCase`, `col space`, and `col"q`
  (embedded double quote), plus table names containing spaces; mixed-case/space/keyword table name round trip.
- **Section 1 regression**: `createDdl()` contains backtick quoting (`` `with` ``, `` `Mixed Col` ``) for
  MySQL and MariaDB and `"` quoting for PostgreSQL/SQL Server/Oracle/DB2, and connected `create()` executes
  on the real server with default SQL modes (no `ANSI_QUOTES` enabled).
- **Section 7 regression**: keyword table `with` is quoted in DDL (`"with"` or `` `with` ``) and completes
  create/insert/update/select/delete/dropTable, while an ordinary simple table name remains unquoted in
  `createDdl()` (`create table rt_ddl_probe`, not `"rt_ddl_probe"` or `` `rt_ddl_probe` ``).
- **Section 4 regression**: table created with `addQuotes=false` and lowercase columns `id`, `label`, `amount`
  is populated through default `insert(String, Row)`, batch `insert(String, Matrix)`, `insert(Matrix)`, and
  low-level `MatrixDbUtil.insert(con, table, row, false)` — values land in the correct columns (verified by
  reading `label` back by `id`).
- **Current-schema discovery (`schemaDiscovery` capability, default `true` for all 6 profiles)**:
  `tableExists` finds tables in the current schema/catalog, `getTableNames()` lists them, and a nonexistent
  name returns false.
- **Section 2 underscore-schema literal `_` regression (`underscoreSchemaRegression` capability flag)**:
  enabled by default **only for `postgresql`** (`true`), disabled (`false`) by default for `mysql` and
  `mariadb` (JDBC `getSchema()` is null on MySQL/MariaDB because schemas = catalogs) and for `oracle`,
  `sqlserver`, and `db2` (schema setup semantics/privileges differ: Oracle schemas are database users and
  `CREATE SCHEMA` does not create an independent schema namespace). Where enabled, the contract creates
  quoted schemas `A_B` and `AXB`, tables `ONLY_AB` (only in `A_B`) and `ONLY_AXB` (only in `AXB`), switches
  `con.setSchema('A_B')`, and asserts `tableExists`, `getTableNames`, and `primaryKeyColumns` never match
  `AXB` objects from `A_B`, restoring original schema and dropping both schemas in `finally`. This flag is
  test-profile metadata on `SqlExternalProfile` (not a CLI system property).

### Failure reporting, reports, and container cleanup

- **Exit codes and meaning**: exit code `0` and `BUILD SUCCESSFUL` mean every selected profile connected to
  its pinned real server with its pinned JDBC driver version and passed the full contract. Exit code `1`
  (`BUILD FAILED`) means at least one selected profile failed (unavailable Docker/endpoint/container startup
  throws `IllegalStateException`, invalid selection throws `GradleException` before tests run) or a
  round-trip assertion/SQL operation failed. Failures are **never** reported as JUnit skips in
  `externalTest`. XML results are under `matrix-sql/build/test-results/externalTest/` and the HTML report
  is `matrix-sql/build/reports/tests/externalTest/index.html`.
- **Record unavailable profiles honestly**: on a host without Docker (for example an ARM64 macOS CI runner
  with no Docker daemon/socket), every container profile explicitly selected fails with
  `IllegalStateException` naming the profile, pinned image, image architectures, host architecture, and
  `DockerClientFactory.isDockerAvailable()` reason. Record such profiles as **unavailable** with that reason
  (and note SQL Server/DB2 amd64-only architecture constraints on ARM64 separately), never as passed.
  To run SQL Server on an ARM64 machine without working amd64 emulation, point `sql.sqlserver.jdbcUrl` at
  an external SQL Server instance instead.
- **Normal container teardown**: the fixture stops containers in `finally` even when pre-flight JDBC probes
  or round-trip assertions fail, and stops containers that fail JDBC readiness checks. It also closes its
  `MatrixSql` connection. Tables created by the contract are dropped in `finally` (best-effort drop never
  masks an original assertion failure), and PostgreSQL underscore-test schemas are dropped in `finally`.
- **Killed JVM / leftover containers**: Testcontainers starts its Ryuk cleanup sidecar container by default
  (`testcontainers/ryuk`) which removes labeled containers if the test JVM exits abnormally. If you disabled
  Ryuk (e.g. `TESTCONTAINERS_RYUK_DISABLED=true`) or containers remain after `kill -9`, inspect and clean up:

```bash
docker ps -a --filter "label=org.testcontainers=true"
# Review the listed containers before removing:
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
# If Ryuk itself is orphaned:
docker ps -a --filter "name=testcontainers-ryuk"
```

# Release Version Compatibility Matrix

Note: use the matrix-bom to manage compatible versions of matrix-sql and matrix-core. The table below is for reference only and may not be exhaustive. 

The following table illustrates the version compatibility of matrix-sql and matrix core.

| Matrix sql |    Matrix core |
|-----------:|---------------:|
|      1.0.0 |          1.2.4 |
|      1.0.1 | 2.0.0 -> 2.1.1 |
|      1.1.0 |          2.2.0 |
|      2.0.0 |          3.0.0 |
|      2.1.0 |          3.1.0 |
|      2.1.1 | 3.2.0 -> 3.3.0 |
|      2.2.0 | 3.4.0 -> 3.5.0 |
|      2.3.0 |          3.6.0 |
|      2.4.0 | 3.6.0 -> 3.7.1 |
|      2.5.0 |          3.9.0 |
