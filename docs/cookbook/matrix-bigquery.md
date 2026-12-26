# Matrix BigQuery

Focused recipes for practical BigQuery work with Matrix.

## Connect with an explicit project

```groovy
import se.alipsa.matrix.bigquery.Bq

Bq bq = new Bq('my-project-id')
```

Use `new Bq('my-project-id', true)` for separate job submission, waiting and result retrieval.
The default (`false`) preserves the SDK read fast path. Both modes wait for completion.
Use execute/executeLarge for statements with side effects and explicit job-outcome recovery.

## Connect with explicit credentials and options

```groovy
import com.google.auth.oauth2.GoogleCredentials
import se.alipsa.matrix.bigquery.Bq

GoogleCredentials credentials = GoogleCredentials.fromStream(new FileInputStream('service-account.json'))
Bq bq = new Bq(credentials, 'my-project-id', true)
```

## Query a BigQuery table into a Matrix

```groovy
import se.alipsa.matrix.bigquery.Bq

String projectId = 'my-project-id'
Bq bq = new Bq(projectId)

def sales = bq.query("""
  select order_id, order_date, total_amount
  from `${projectId}.analytics.orders`
  where order_date >= '2026-01-01'
  order by order_date
""").withMatrixName('sales')
```

## Create a dataset only if it does not already exist

```groovy
import se.alipsa.matrix.bigquery.Bq

Bq bq = new Bq('my-project-id')

if (!bq.datasetExist('analytics')) {
  bq.createDataset('analytics', 'Analytics dataset for Matrix jobs')
}
```

## Create a table from a Matrix schema

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.datasets.Dataset

Bq bq = new Bq('my-project-id')
def cars = Dataset.cars()

bq.createDataset('analytics')
bq.createTable(cars, 'analytics')
```

`createTable(...)` uses the Matrix column types to build a BigQuery schema automatically.

## Overwrite a table with `saveToBigQuery`

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.datasets.Dataset

Bq bq = new Bq('my-project-id')
def cars = Dataset.cars()

bq.saveToBigQuery(cars, 'analytics')
```

`append` defaults to `false`, so this replaces existing rows in `analytics.cars`.

## Append instead of overwrite

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.datasets.Dataset

Bq bq = new Bq('my-project-id')
def cars = Dataset.cars()

bq.saveToBigQuery(cars, 'analytics', true)
```

Use `true` explicitly any time you want additive writes and do not want overwrite semantics.

## Round-trip date/time and numeric types

```groovy
import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.core.Matrix

Bq bq = new Bq('my-project-id')

Matrix events = Matrix.builder()
    .matrixName('events')
    .columnNames(['id', 'event_date', 'event_time', 'created_at', 'amount'])
    .types([Integer, LocalDate, LocalTime, Instant, BigDecimal])
    .rows([
        [1, LocalDate.parse('2026-03-21'), LocalTime.parse('10:15:30'), Instant.parse('2026-03-21T10:15:30Z'), 12.50],
        [2, LocalDate.parse('2026-03-22'), LocalTime.parse('12:45:00'), Instant.parse('2026-03-22T12:45:00Z'), 99.95]
    ])
    .build()

bq.saveToBigQuery(events, 'analytics')
```

Common mappings:

- `BigDecimal` -> `BIGNUMERIC`
- `LocalDate` -> `DATE`
- `LocalTime` -> `TIME`
- `LocalDateTime` -> `DATETIME`
- `Instant` / `Timestamp` -> `TIMESTAMP`
- `ZonedDateTime` -> `STRING` with its ISO-8601 zone representation preserved

For example, `Instant.parse('2026-03-21T10:15:30Z')` is stored in a `TIMESTAMP` column, while
`ZonedDateTime.parse('2026-03-21T10:15:30+01:00[Europe/Paris]')` is stored as the corresponding
text in a `STRING` column. This preserves the original zone identifier, which BigQuery TIMESTAMP
does not retain.

## Inspect datasets, tables, and table metadata

```groovy
import se.alipsa.matrix.bigquery.Bq

Bq bq = new Bq('my-project-id')

println bq.getDatasets()
println bq.getTableNames('analytics')
println bq.getTableInfo('analytics', 'orders').content()
```

## Execute DDL or DML

```groovy
import se.alipsa.matrix.bigquery.Bq

Bq bq = new Bq('my-project-id', true)

bq.execute("create table `my-project-id.analytics.temp_people` (id int64, name string)")
bq.execute("insert into `my-project-id.analytics.temp_people` (id, name) values (1, 'Alice')")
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

## Diagnose unsupported emulator behavior

Emulators are currently unsupported for 0.8.0. The configuration below is for manual diagnostics;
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

The diagnostic configuration uses:

- sync queries (`new Bq(options)`)
- `bigquery.enable_write_api=false`
- `bigquery.enable_progress_bar=false`

## Force progress bars off in an interactive shell

```groovy
System.setProperty('bigquery.enable_progress_bar', 'false')
```

Unset means auto-detect: progress bars appear only when an interactive terminal is available.

---
[Back to index](cookbook.md)
