# Matrix BigQuery Module

The Matrix BigQuery module lets you query BigQuery into a `Matrix`, manage datasets and tables, and save a `Matrix` back to BigQuery with automatic schema creation.

## Installation

### Gradle

```groovy
implementation 'org.apache.groovy:groovy:6.0.2'
implementation platform('se.alipsa.matrix:matrix-bom:2.6.0')
implementation 'se.alipsa.matrix:matrix-core'
implementation 'se.alipsa.matrix:matrix-bigquery'
```

### Maven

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
      <artifactId>matrix-bigquery</artifactId>
    </dependency>
  </dependencies>
</project>
```

## Authentication

`Bq` uses normal Google Cloud authentication:

1. Set `GOOGLE_CLOUD_PROJECT` and use `new Bq()`
2. Or pass the project explicitly with `new Bq('my-project-id')`
3. Or pass credentials explicitly with `new Bq(credentials, 'my-project-id')`

Typical local setup uses Application Default Credentials:

```bash
gcloud auth application-default login
export GOOGLE_CLOUD_PROJECT=my-project-id
```

Service-account setup works too:

```bash
export GOOGLE_APPLICATION_CREDENTIALS=/path/to/service-account.json
export GOOGLE_CLOUD_PROJECT=my-project-id
```

## Creating a Bq instance

```groovy
import com.google.auth.oauth2.GoogleCredentials
import se.alipsa.matrix.bigquery.Bq

Bq defaultBq = new Bq()
Bq explicitProject = new Bq('my-project-id')
Bq asyncBq = new Bq('my-project-id', true)

GoogleCredentials credentials = GoogleCredentials.fromStream(new FileInputStream('service-account.json'))
Bq credentialBased = new Bq(credentials, 'my-project-id', true)
```

Sync mode (`useAsyncQueries=false`, the default) uses the SDK read query call without an explicit
job ID, preserving its eligible fast path. Async reads (`useAsyncQueries=true`) submit jobs, wait,
and retrieve results separately. Both modes wait before returning. `execute`/`executeLarge` always
submit explicit jobs and recover using the server-returned ID, including regional location.
Use those methods for statements with side effects; use `query()` for reads.

BigQuery emulators are currently unsupported for 0.8.0. Use a real BigQuery project for validation;
the manual emulator diagnostics suite has known explicit-job and write-fallback failures.

For explicit jobs, confirmed DONE status with an error reports a definite execution failure. A successful DONE job
resumes counting or result retrieval without submitting SQL again. Unknown status and interrupted
waits report uncertainty and the job ID; reconcile these outcomes before retrying statements
with side effects. Read-only queries can be retried.

## Querying into a Matrix

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.core.Matrix

Bq bq = new Bq('my-project-id')

Matrix topCars = bq.query("""
  select model, mpg, hp
  from `my-project-id.analytics.mtcars`
  order by mpg desc
  limit 10
""").withMatrixName('topCars')
```

Use `.withMatrixName(...)` if you want the returned matrix to carry a stable, meaningful name in later processing.

## Creating datasets and tables safely

Dataset names are project-scoped to the `Bq` instance. The helper methods below all work against that configured project.

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.datasets.Dataset

Bq bq = new Bq('my-project-id')

if (!bq.datasetExist('analytics')) {
  bq.createDataset('analytics', 'Analytics data for Matrix examples')
}

def cars = Dataset.cars()
if (!bq.tableExist('analytics', cars.matrixName)) {
  bq.createTable(cars, 'analytics')
}
```

If you do not provide a custom schema, `createTable(...)` derives the BigQuery schema from the Matrix column types.

## Saving a Matrix

`saveToBigQuery(matrix, datasetName)` uses `matrix.matrixName` as the table name. The dataset argument is only the dataset.

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.datasets.Dataset

Bq bq = new Bq('my-project-id')
def cars = Dataset.cars()

// Overwrite existing table contents (default)
bq.saveToBigQuery(cars, 'analytics')

// Append instead of overwrite
bq.saveToBigQuery(cars, 'analytics', true)
```

If the table does not exist, `saveToBigQuery(...)` creates it first. If it already exists and `append` is `false`, existing rows are replaced.

## Round-trip example

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.datasets.Dataset
import se.alipsa.matrix.core.MatrixAssertions

String projectId = 'my-project-id'
Bq bq = new Bq(projectId)
def cars = Dataset.cars()

bq.createDataset('analytics')
bq.saveToBigQuery(cars, 'analytics')

def copy = bq.query("select * from `${projectId}.analytics.${cars.matrixName}` order by speed")
    .withMatrixName(cars.matrixName)

MatrixAssertions.assertContentMatches(cars, copy)
```

## Date, time, and numeric types

The module maps common Matrix types to BigQuery types and converts values into BigQuery-friendly JSON formats when necessary.

Common cases:

- `Integer`, `Long`, `Short`, `Byte` -> `INT64`
- `Double`, `Float` -> `FLOAT64`
- `BigDecimal` -> `BIGNUMERIC`
- `LocalDate` and `Date` -> `DATE`
- `LocalTime` and `Time` -> `TIME`
- `LocalDateTime` -> `DATETIME`
- `Instant`, `Timestamp` -> `TIMESTAMP`
- `ZonedDateTime` -> `STRING` (ISO-8601 text retains the original zone identifier)

Example:

```groovy
import se.alipsa.matrix.core.Matrix

Matrix events = Matrix.builder()
    .matrixName('events')
    .columnNames(['id', 'created_at', 'amount'])
    .types([Integer, Instant, BigDecimal])
    .rows([
        [1, Instant.parse('2026-03-21T10:15:30Z'), 12.50],
        [2, Instant.parse('2026-03-21T11:45:30Z'), 19.95]
    ])
    .build()
```

`Instant.parse('2026-03-21T10:15:30Z')` creates a `TIMESTAMP` column and preserves the instant.
For a value whose original zone matters, use a `ZonedDateTime` column instead:

```groovy
ZonedDateTime scheduled = ZonedDateTime.parse('2026-03-21T10:15:30+01:00[Europe/Paris]')
// BigQuery schema: scheduled STRING
// Stored text: 2026-03-21T10:15:30+01:00[Europe/Paris]
```

BigQuery `TIMESTAMP` represents an instant and does not retain a region zone identifier, so the
module deliberately stores `ZonedDateTime` as `STRING`.

## Metadata and administration helpers

```groovy
import se.alipsa.matrix.bigquery.Bq

Bq bq = new Bq('my-project-id')

List<String> datasets = bq.getDatasets()
List<String> tables = bq.getTableNames('analytics')
Matrix tableInfo = bq.getTableInfo('analytics', 'mtcars')
def projects = bq.getProjects()
```

`getTableInfo(...)` returns column metadata from `INFORMATION_SCHEMA.COLUMNS`.

## Executing DDL and DML

```groovy
import se.alipsa.matrix.bigquery.Bq

Bq bq = new Bq('my-project-id', true)

bq.execute("create table `my-project-id.analytics.temp_people` (id int64, name string)")
bq.execute("insert into `my-project-id.analytics.temp_people` (id, name) values (1, 'Alice')")
bq.execute("update `my-project-id.analytics.temp_people` set name = 'Bob' where id = 1")
```


`execute(String sql, boolean useLegacySql=false)` returns an `int`; use
`executeLarge(String sql, boolean useLegacySql=false)` for 64-bit counts. Both use standard SQL
by default. A standalone SELECT returns its result-row count. A script sums completed leaf
INSERT/UPDATE/DELETE/MERGE counts, including nested execution, and ignores DDL/SELECT results.
Both APIs submit explicit jobs in either mode and recover using the server-returned ID,
including its location. Configured client location is retained for lost submission responses.
Unavailable metadata raises `BqException`; falling back could silently miscount a script.
Scripts additionally read child-job metadata. Neither API resubmits SQL to obtain counts.
Default `query()` reads preserve the SDK's eligible fast path without added metadata lookups.
For a successful script that handles an error with `EXCEPTION`, failed leaf statements contribute
zero; successful DML before the error and in the handler still contributes to the total.

```groovy
import se.alipsa.matrix.bigquery.Bq

Bq bq = new Bq(System.getenv('GOOGLE_CLOUD_PROJECT'), true)
long affected = bq.executeLarge('''
  CREATE TEMP TABLE counts AS SELECT value FROM UNNEST([1, 2, 3]) AS value;
  UPDATE counts SET value = value + 1 WHERE TRUE;
  DELETE FROM counts WHERE value = 2;
''')
assert affected == 4L
```

`execute` throws `BqException` for counts outside the int range, directing callers to
`executeLarge`. Count overflow or unavailable job metadata can be reported **after SQL has
completed**. Do not retry mutating SQL blindly; reconcile the completed job first. Migrate to
`executeLarge` before submitting work expected to affect more than Integer.MAX_VALUE rows.


Before an InsertAll overwrite recreates a table, all rows are normalized and checked against
request-size limits. Invalid local payloads preserve the target, but InsertAll replacement is
still non-atomic after writing begins. Prefer the default write-channel path for atomic loads.
Both paths accept Float/Double NaN and infinities using quoted FLOAT64 representations. BigQuery
stores Instant/Timestamp values at microsecond precision, truncating extra fractional digits.
A confirmed failed load raises `LoadJobFailedException` with server details; an unknown outcome
raises `BqException`. Reconcile unknown outcomes instead of blindly resubmitting writes.

## Unsupported emulator diagnostics

Emulators are currently unsupported for 0.8.0. This configuration is for manual diagnostics;
explicit-job results and write-fallback checks have known failures. Use a real BigQuery project
for supported release validation.

```groovy
import com.google.cloud.NoCredentials
import com.google.cloud.bigquery.BigQueryOptions
import se.alipsa.matrix.bigquery.Bq

System.setProperty('bigquery.enable_write_api', 'false')
System.setProperty('bigquery.enable_progress_bar', 'false')

BigQueryOptions options = BigQueryOptions.newBuilder()
    .setProjectId('emulator-project')
    .setHost('http://localhost:9050')
    .setCredentials(NoCredentials.getInstance())
    .build()

Bq bq = new Bq(options)
```

Useful properties:

- `bigquery.enable_write_api=false` forces `InsertAll` instead of the write channel
- `bigquery.enable_progress_bar=false` suppresses the write progress bar even when a TTY is present

## Error handling

Matrix BigQuery wraps failures in `BqException`:

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.bigquery.BqException

try {
  new Bq('my-project-id').query('select * from `missing.dataset.table`')
} catch (BqException e) {
  println "BigQuery error: ${e.message}"
}
```
