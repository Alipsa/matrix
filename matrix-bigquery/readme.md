[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-bigquery/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-bigquery)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-bigquery/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-bigquery)
# Matrix Big Query

This module makes it simple to query data from Google BigQuery and get the result back as a Matrix, and to export a Matrix to BigQuery.

For the published v0.7.1 release, add the following to your Gradle build script:

```groovy
implementation 'org.apache.groovy:groovy:5.1.2'
implementation 'se.alipsa.matrix:matrix-core:3.9.0'
implementation 'se.alipsa.matrix:matrix-bigquery:0.7.1'
```

The upcoming v0.8.0 release requires matrix-core 4.0.0 or later and a Groovy 6 runtime.
Declare both explicitly: matrix-core is a compile-only dependency, and Groovy 6.0.2 arrives only
transitively at runtime (via groovy-json), so declare your Groovy 6 version to compile against it.

To export and import data:
```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.datasets.Dataset
import se.alipsa.matrix.bigquery.*

Matrix data = Dataset.cars()
String projectId = System.getenv('GOOGLE_CLOUD_PROJECT')
// This assumes you have set the environment variable
// GOOGLE_CLOUD_PROJECT. An alternative would be to pass
// the Big Query projectId to the constructor
Bq bq = new Bq()
// Export
bq.saveToBigQuery(data, 'mydataset')
// Import
Matrix d2 = bq.query("select * from `${projectId}.mydataset.${data.matrixName}` order by speed")
    .withMatrixName(data.matrixName)
assert data == d2
```

`saveToBigQuery(matrix, datasetName)` uses `matrix.matrixName` as the BigQuery table name.
The optional third parameter, `append`, defaults to `false`, which means the existing table data
is replaced. Pass `true` to append instead:

```groovy
// Overwrite existing rows in mydataset.cars (default behavior)
bq.saveToBigQuery(data, 'mydataset')

// Append to the existing table instead
bq.saveToBigQuery(data, 'mydataset', true)
```

When the write channel API is used, Matrix BigQuery shows a progress bar only if an interactive
terminal is available. You can override that behavior with the `bigquery.enable_progress_bar`
system property:

```groovy
System.setProperty('bigquery.enable_progress_bar', 'false') // Always disable
System.setProperty('bigquery.enable_progress_bar', 'true')  // Force enable
```

For detailed write metadata, use `insertRows(...)`. Its result records the write mechanism and,
for write-channel loads, the load statistics and job ID. Deprecated `insert(...)` remains compatible
but returns `null` after a successful InsertAll write because InsertAll has no load-job statistics.

```groovy
def outcome = bq.insertRows(data, 'mydataset')
assert outcome.requestedRowCount == data.rowCount()
assert outcome.loadStatistics == null || outcome.writeJobId != null
```

Unknown scalar values are stored as STRING text; enums use their names and `List`/`Map` values use
`groovy.json.JsonOutput` JSON text. Nested values use JsonOutput's native formatting rather than the
module's top-level BigQuery temporal and decimal formatting.


Before an InsertAll overwrite recreates a table, all rows are normalized and checked against
request-size limits. Invalid local payloads preserve the target. Server-side schema or REQUIRED-field
errors can still leave the recreated target empty or partially filled. Prefer the default
write-channel path for atomic loads.
Both paths accept Float/Double NaN and infinities using quoted FLOAT64 representations. BigQuery
stores Instant/Timestamp values at microsecond precision, truncating extra fractional digits.
A confirmed failed load raises `LoadJobFailedException` with server details; an unknown outcome
raises `BqException`. Reconcile unknown outcomes instead of blindly resubmitting writes.

## Executing SQL

`execute(String sql, boolean useLegacySql=false)` returns an `int`; use
`executeLarge(String sql, boolean useLegacySql=false)` for 64-bit counts. Both use standard SQL
by default. A standalone SELECT returns its result-row count. A script sums completed leaf
INSERT/UPDATE/DELETE/MERGE counts, including nested execution, and ignores DDL/SELECT results.
Both modes submit explicit jobs for `execute`/`executeLarge`, wait for completion and count from
job statistics. Recovery uses the server-returned job ID, including its location. Failed metadata
lookups raise `BqException`; falling back could silently miscount a script.
Scripts additionally list child jobs, reusing listed statistics when complete and fetching each
child's details only when needed. Listing the caller's own jobs requires no additional IAM
permission; `bigquery.jobs.list` grants visibility into other users' jobs (see the
[BigQuery jobs.list IAM documentation](https://docs.cloud.google.com/bigquery/docs/reference/rest/v2/jobs/list)).
Unavailable or incomplete metadata still raises `BqException`; a parent count can omit earlier
statements' effects and is not a safe fallback. Neither API submits the SQL again to obtain counts.
Standalone DML uses the same affected-row statistics in synchronous and asynchronous mode.
A script explicitly reporting zero child jobs returns zero.
Explicit-job submission rejections report `Query submission failed`; a confirmed DONE job with
a server error reports `Query execution failed`. A successful DONE job resumes counting without
submitting SQL again. Missing, pending or inaccessible status reports an unknown outcome and
includes the job ID. Interrupted waits preserve the interrupt flag and original cause.
Reconcile unknown outcomes before retrying statements with side effects. A confirmed failed
script can still retain changes from earlier statements.

`query()` is intended for reads. In default mode it calls `bigQuery.query(config)` without an
explicit ID, preserving the SDK's eligible fast path and avoiding extra metadata lookups.
Request failures do not carry write-retry warnings. Use `execute`/`executeLarge` for statements
with side effects and explicit outcome recovery. Async reads submit jobs explicitly and use the
same status recovery as execution; result-fetch failures after completion report completed SQL.

For regional jobs, the returned ID supplies the location after submission. To reconcile a lost
submission response too, configure the location before submitting:

```groovy
import com.google.cloud.bigquery.BigQueryOptions
import se.alipsa.matrix.bigquery.Bq

BigQueryOptions options = BigQueryOptions.newBuilder()
    .setProjectId('my-project-id')
    .setLocation('europe-north1')
    .build() // Uses Application Default Credentials
Bq regional = new Bq(options) // useAsyncQueries defaults to false
long affected = regional.executeLarge('UPDATE `my-project-id.analytics.events` SET active = TRUE WHERE NOT active')
```

Without a configured location, a lost submission response can leave the regional outcome unknown.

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

## Working with explicit configuration

```groovy
import com.google.auth.oauth2.GoogleCredentials
import se.alipsa.matrix.bigquery.Bq

GoogleCredentials credentials = GoogleCredentials.fromStream(new FileInputStream('service-account.json'))
Bq bq = new Bq(credentials, 'my-project-id', true)
```

## Query Execution Modes

Matrix BigQuery supports two query execution modes:

**Synchronous (default):**
```groovy
Bq bq = new Bq()  // or new Bq(false)
// SDK read query call, preserving its eligible fast path
```

**Asynchronous:**
```groovy
Bq bq = new Bq(true)  // Enable async queries
// Separate job submission, wait and result retrieval
```

Both modes wait for completion before returning. The mode controls `query()` reads;
`execute`/`executeLarge` always submit explicit jobs for reliable counts and outcome recovery.
**BigQuery emulators are currently unsupported for 0.8.0.** A Docker-backed check against
`goccy/bigquery-emulator:0.6.6` failed three of six tests: explicit-job result retrieval lacks
SDK-required destination metadata, and two write-fallback assertions fail. Use a real BigQuery
project for supported validation.

The manual BigQuery emulator diagnostics workflow retains the compatibility suite. With Docker,
run `./gradlew :matrix-bigquery:externalTest --tests 'test.alipsa.matrix.bigquery.BqTestContainerTest'`
to reproduce those known failures; it is not a release gate.
See the [BqTest](src/test/groovy/test/alipsa/matrix/bigquery/BqTest.groovy) for more usage examples.

## Integration and release validation

Use Java 21, the Google Cloud CLI, and an approved billing-enabled integration project with
permission to create/delete temporary datasets and tables and to submit/read query and load jobs.
Configure ADC once, then export the project explicitly:

```bash
gcloud auth application-default login
export GOOGLE_CLOUD_PROJECT='YOUR_APPROVED_TEST_PROJECT'
./gradlew :matrix-bigquery:releaseExternalTest --rerun-tasks
```

The release gate requires a nonblank project and usable ADC and excludes `flaky` emulator tests.
`./matrix-bigquery/testIntegration.sh` runs this gate, honoring an explicit environment project;
an unset variable falls back to the active gcloud project. An explicitly blank project is an
error. `release.sh` requires this gate to pass before publishing.

For diagnostics, the full task includes the unsupported emulator cases and is expected to fail
with emulator 0.6.6. With Docker available, run:

```bash
./gradlew :matrix-bigquery:externalTest --rerun-tasks
```

Optional external runs report JUnit skips if real-cloud configuration is absent. Emulator tests
use their own credentials. Real-cloud tests allocate unique owned datasets with one-hour default
table lifetimes and verify deletion during cleanup, including test failures. They use small
synthetic fixtures rather than scanning public data. Normal `:matrix-bigquery:test` stays offline.

## More documentation

- [Release notes](release.md)
- [Tutorial](../docs/tutorial/12-matrix-bigquery.md)
- [Cookbook recipes](../docs/cookbook/matrix-bigquery.md)

# 3:rd party libraries used

## com.google.cloud:google-cloud-bigquery
Used to access Google BigQuery
License: Apache 2.0

## com.google.auth:google-auth-library-oauth2-http
Used for authentication against Google BigQuery
License: BSD-3-Clause

## com.google.cloud:google-cloud-resourcemanager
Used for Google project and other resource operations
License: Apache 2.0

## com.google.cloud:google-cloud-bigquerystorage
Used for efficient data insertion and retrieval with BigQuery Storage API
License: Apache 2.0

## me.tongfei:progressbar
Used for showing progress bars during data insertion
License: MIT License
