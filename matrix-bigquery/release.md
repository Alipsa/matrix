# Matrix-bigquery Release History

## v0.8.0 (unreleased)
- Count successful DML in scripts that handle statement errors with `EXCEPTION`; failed leaf
  statements contribute zero, while earlier successful DML in nested execution is retained.
- Both modes use explicit jobs for `execute`/`executeLarge`, counting from completed metadata
  and recovering with the server-returned ID and location. Configured client location is retained
  for submission-failure lookups. Failed metadata lookups remain explicit; scripts read child jobs.
- Locally validate InsertAll row conversion, size and batching options before recreating an
  overwrite target. Local size/conversion errors preserve existing data. Server-side schema or
  REQUIRED-field errors can still leave an overwrite empty or partially filled; use write-channel
  loads for atomic replacement.
- Reuse complete listed child-job statistics and fetch details only when needed. Listing the
  caller's own jobs requires no additional `bigquery.jobs.list` permission; see the
  [API IAM documentation](https://docs.cloud.google.com/bigquery/docs/reference/rest/v2/jobs/list).
  Unavailable counts still fail explicitly. Non-query child statistics report `BqException`.
- Return zero for scripts explicitly reporting zero children and use the same affected-row
  statistics for standalone DML in sync and async modes; count lookup failures identify the
  completed job.
- Reconcile explicit-job SDK errors with `jobs.get`. Confirmed
  DONE errors report definite execution failure; successful DONE jobs resume counting/result
  retrieval without resubmission. Missing, pending or inaccessible status and interrupts report
  uncertainty. Result-fetch errors after confirmed completion report completed execution.
  Rejected submissions report definite failure in both modes. Unknown outcomes require
  reconciliation before retrying statements with side effects.
- Restore default `query()` reads to the SDK call without an explicit job ID or added metadata
  lookups, preserving its eligible fast path. Use execute/executeLarge for side effects and
  explicit outcome recovery.
- Count standalone SELECT results using a zero-row query-results request, avoiding destination
  table metadata and first-page row downloads. Add Docker-backed emulator verification and
  diagnostic exception messages in fallback assertions.
- Wrap missing SDK query-response accessors in BqException with the completed job ID and original
  cause. Add offline compatibility coverage using a concrete SDK response to detect BOM drift.
- Serialize Float/Double NaN and infinities as quoted BigQuery FLOAT64 values on both write paths.
- Report confirmed failed loads as `LoadJobFailedException`, retaining SDK causes and server
  error details; uncertain outcomes remain `BqException` and are never resubmitted automatically.
- Add `executeLarge(sql, useLegacySql=false)` for 64-bit counts. Existing `execute` throws on
  int overflow instead of wrapping. SQL may already have completed when counting fails.
- Aggregate leaf DML counts for scripts, including nested execution; ignore DDL/SELECT results
  within scripts. Metadata/count failures identify the completed job rather than returning zero.
- Require a nonblank project and usable ADC for release integration validation. Optional external
  tests skip when configuration is absent. Tests use owned temporary datasets and synthetic data.
- Honor explicit `GOOGLE_CLOUD_PROJECT` in `testIntegration.sh`, falling back to the active gcloud
  project only when unset. Missing configuration or failing integration prevents release publishing.
- Fall back to InsertAll immediately after connection failures in uploads abandoned before
  finalization. Retain the load-job lookup grace period for finalization and job-wait failures.
- Dependency updates (now aligned through `com.google.cloud:libraries-bom` 26.97.0):
  - com.google.cloud:google-cloud-bigquery 2.71.0 -> 2.80.0
  - com.google.cloud:google-cloud-bigquerystorage 3.33.0 -> 3.42.0
  - com.google.cloud:google-cloud-resourcemanager 1.99.0 -> 1.108.0
  - com.google.auth:google-auth-library-oauth2-http 1.52.0 -> 1.61.0
  - org.apache.groovy:groovy 5.1.2 -> 6.0.2
- Google Auth is now managed through `libraries-bom` instead of a separate
  `google-auth-library-bom` import.
- Generate bounded `v2:<SHA-256>` InsertAll IDs from the target table, invocation salt and global
  row offset. IDs remain stable within an invocation and distinct across explicit invocations.
- Include JSON escaping, field delimiters and Base64 expansion in InsertAll size estimates.
- Support `java.sql.Date` and boxed `Byte[]` values on both write paths; accept TIME strings with
  one through six fractional digits while keeping six-digit TIME output.
- Finalize the upload stream only after successful JSON serialization and flushing. Failed
  resumable uploads are abandoned without finalizing partial data; local JSON cleanup discards
  buffered bytes. The SDK has no upload-cancel API, so abandoned sessions expire server-side.
- Reject null elements in boxed byte arrays with column and zero-based row context before writing.
- Count unpaired UTF-16 surrogates conservatively in InsertAll request-size estimates.
- Run the non-flaky `releaseExternalTest` gate before every individual release. Running
  `./matrix-bigquery/release.sh` from the repository root is supported.
- Requires matrix-core 4.0.0 or later and a Groovy 6 runtime. matrix-core is a compile-only
  dependency and must be declared explicitly by consumers.

## v0.7.1, 2026-09-22
- Add `insertRows(...)`, which reports the selected write mechanism and optional load-job metadata.
  Existing deprecated `insert(...)` methods remain source and binary compatible and return `null`
  after a successful InsertAll write.
- Prevent duplicate fallback writes after ambiguous write-channel failures by looking up the known
  load job for up to 10 seconds before using InsertAll. A bounded residual race remains after that
  grace period; an unknown job lookup or job outcome now fails without automatic resubmission.
- Batch InsertAll writes to 500 rows or roughly 5 MiB, with deterministic insert IDs. `append=false`
  fallback still recreates the table, so BigQuery's streaming buffer can temporarily reject rows.
- Store unknown scalar values as STRING text, enums by name, and `List`/`Map` values as JsonOutput
  JSON text. Nested fallback values use JsonOutput formatting rather than BigQuery-safe top-level
  temporal and decimal formatting.
- Dependency updates
  - com.google.auth:google-auth-library-bom 1.48.0 -> 1.52.0
  - com.google.auth:google-auth-library-oauth2-http 1.48.0 -> 1.52.0
  - com.google.cloud:google-cloud-bigquery 2.67.0 -> 2.71.0
  - com.google.cloud:google-cloud-bigquerystorage 3.29.0 -> 3.33.0
  - com.google.cloud:google-cloud-resourcemanager 1.95.0 -> 1.99.0


## v0.7.0, 2026-07-05
- Add support for converting BigQuery nested result values:
  - `ARRAY`/repeated fields now convert to `List` values instead of being forced through primitive string access
  - `STRUCT`/record fields now convert to `Map<String, Object>` values when field schema is available
  - unsupported scalar fallback conversion now uses the raw BigQuery value instead of `FieldValue.getStringValue()`, avoiding `ClassCastException` for metadata columns returned by `INFORMATION_SCHEMA`
- Preserve repeated BigQuery field types as `List` in the resulting `Matrix` column metadata.
- Improve write-channel and InsertAll fallback error handling:
  - load-job failures now keep the BigQuery load-job error as the top-level `BqException` message instead of being reported as an unrelated row/value serialization failure
  - when write-channel insert fails and InsertAll fallback also fails, the fallback failure is now the exception cause and the original streaming failure is attached as suppressed
  - interrupted load-job and table-propagation waits now restore interrupt status and are wrapped in `BqException`
- Make `getProjects()` use explicit `GoogleCredentials` supplied to the `Bq` instance instead of always falling back to Application Default Credentials.
- Clean up misleading `getDatasets()` debug logging.
- Update the release script to tolerate missing local SDKMAN/JDK helper commands, abort when Java is not 21, and only enable external integration tests when `gclogin` is available.
- Dependency updates:
  - com.google.auth:google-auth-library-bom 1.46.0 -> 1.48.0
  - com.google.auth:google-auth-library-oauth2-http 1.46.0 -> 1.48.0
  - com.google.cloud:google-cloud-bigquery 2.65.0 -> 2.67.0
  - com.google.cloud:google-cloud-bigquerystorage 3.27.0 -> 3.29.0
  - com.google.cloud:google-cloud-resourcemanager 1.93.0 -> 1.95.0

## v0.6.1, 2026-04-22
- Bug fix: Added isExpectedInsertAllPreconditionFailure() helper and downgraded expected InsertAll precondition failures from log.error → log.debug to reduce noise.
- Dependency updates:
  - com.google.auth:google-auth-library-bom 1.43.0 -> 1.46.0
  - com.google.auth:google-auth-library-oauth2-http 1.43.0 -> 1.46.0
  - com.google.cloud:google-cloud-bigquery 2.62.0 -> 2.65.0
  - com.google.cloud:google-cloud-bigquerystorage 3.24.0 -> 3.27.0
  - com.google.cloud:google-cloud-resourcemanager 1.90.0 -> 1.93.0
- Codenarc fixes, build now fails if any new violations are introduced

## v0.6.0, 2026-03-21
- `com.google.auth:google-auth-library-bom` [1.42.1 -> 1.43.0]
- `com.google.cloud:google-cloud-bigquery` [2.58.0 -> 2.62.0]
- `com.google.cloud:google-cloud-bigquerystorage` [3.20.0 -> 3.24.0]
- `com.google.cloud:google-cloud-resourcemanager` [1.84.0 -> 1.90.0]
- parameterize `getTableInfo(...)` and validate dataset identifiers before building the `INFORMATION_SCHEMA` query
- replace the shared `SimpleDateFormat` with thread-safe `DateTimeFormatter` usage for legacy `Date` handling
- add explicit `Instant` handling in `convertObjectValue(...)`
- validate `matrix.matrixName` and `datasetName` early in `saveToBigQuery(...)`
- preserve microsecond precision when converting BigQuery timestamps to `Instant`
- scope dataset and table IDs consistently to the configured project
- honor `append=false` even when writes go through `InsertAll`, including disabled-write-api and connection-error fallback paths
- stop stripping tabs, newlines, NUL, and format characters from strings before JSON serialization
- auto-disable write progress bars when no interactive terminal is present; add `bigquery.enable_progress_bar` to force enable or disable
- refresh the README, tutorial, and cookbook documentation for the current API

### Behavioral clarifications
- `saveToBigQuery(matrix, datasetName)` uses `matrix.matrixName` as the table name; the second argument is the dataset only
- `saveToBigQuery(..., append)` defaults to `append=false`, which means overwrite existing table data
- valid JSON control characters are escaped by Jackson instead of being removed from string content

### Migration notes
- if you relied on the old fallback bug where `append=false` still appended rows on `InsertAll`, pass `true` explicitly
- if you worked around stripped tabs/newlines by pre-encoding strings before saving, you can remove that workaround in `0.6.0`

## v0.5.1, 2026-01-30
- Honour `bigquery.enable_write_api` system property. When set to `"false"`, skips write channel and uses InsertAll directly
- Fixed `isConnectionError`. Now traverses the full cause chain to detect connection errors wrapped in multiple exception layers
- Updated `insertViaInsertAll`. Properly handles null `originalException` when called directly

## v0.5.0, 2026-01-30
- `com.google.auth:google-auth-library-bom` [1.38.0 -> 1.41.0]
- `com.google.auth:google-auth-library-oauth2-http` [1.39.0 -> 1.41.0]
- `com.google.cloud:google-cloud-bigquery` [2.54.2 -> 2.56.0]
- `com.google.cloud:google-cloud-bigquerystorage` [3.16.3 -> 3.18.0]
- `com.google.cloud:google-cloud-resourcemanager` [1.75.0 -> 1.82.0]
- add `execute(...)` to `Bq` to allow update, delete, or insert queries
- add configurable sync/async query execution mode (defaults to sync for emulator compatibility, opt-in async for production)
- add configurable wait-for-table timeout
- add progress bar when inserting data
- add comprehensive unit tests that run in CI without external dependencies (`TypeMapper` and `Bq` utilities)
- fallback to InsertAll for BigQuery data insertion when streaming inserts fail due to connection errors
- refactor insert method into smaller methods with single responsibilities
- fix Timestamp type mapping bug (was incorrectly mapped to DATE instead of TIMESTAMP)
- map `Short` type to `INT64` for better type compatibility
- add Testcontainers coverage using the BigQuery emulator (`BqTestContainerTest.groovy`)
- add JavaDoc documentation and code quality improvements

## v0.4.0, 2025-09-06
- Change `saveToBigQuery(...)` to use the BigQuery Write API instead of the older load job API. This should be faster and more reliable for larger datasets
- upgrade dependencies
  - `com.google.cloud:google-cloud-bigquerystorage` [3.16.0 -> 3.16.3]
  - `com.google.auth:google-auth-library-bom` [1.37.1 -> 1.38.0]
  - `com.google.cloud:google-cloud-bigquery` [2.53.0 -> 2.54.2]
  - `com.google.cloud:google-cloud-resourcemanager` [1.70.0 -> 1.75.0]
- improve type mapping, especially for date/time types

Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bigquery/0.4.0/matrix-bigquery-0.4.0.jar)

## v0.3.2, 2025-07-19
- upgrade dependencies
  - `com.google.cloud:google-cloud-bigquery` [2.52.0 -> 2.53.0]
  - `com.google.cloud:google-cloud-bigquerystorage` [3.15.3 -> 3.16.0]
  - `com.google.cloud:google-cloud-resourcemanager` [1.69.0 -> 1.70.0]

Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bigquery/0.3.2/matrix-bigquery-0.3.2.jar)

## v0.3.1, 2025-07-10
- upgrade
  - `com.google.auth:google-auth-library-bom` [1.35.0 -> 1.37.1]
  - `com.google.cloud:google-cloud-bigquery` [2.50.1 -> 2.52.0]
  - `com.google.cloud:google-cloud-resourcemanager` [1.65.0 -> 1.69.0]
  - `com.google.cloud:google-cloud-bigquerystorage` [3.15.2 -> 3.15.3]
- add `google-cloud-bigquerystorage:3.15.2`
- convert complex objects such as `BigDecimal`, `Date`, and `LocalDate` to string formats that BigQuery can accept as primitives

## v0.3.0, 2025-05-25
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-bigquery/0.3.0/matrix-bigquery-0.3.0.jar)
- upgrade
  - `com.google.auth:google-auth-library-bom` [1.33.1 -> 1.35.0]
  - `com.google.auth:google-auth-library-oauth2-http` [1.33.1 -> 1.35.0]
  - `com.google.cloud:google-cloud-bigquery` [2.49.0 -> 2.50.1]
  - `com.google.cloud:google-cloud-resourcemanager` [1.62.0 -> 1.65.0]

## v0.2, 2025-03-12
- require JDK 21
- implement `getProjects()`
- upgrade dependencies

## v0.1, 2025-02-16
- initial release
