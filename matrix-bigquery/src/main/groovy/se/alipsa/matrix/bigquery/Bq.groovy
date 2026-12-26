package se.alipsa.matrix.bigquery

import static se.alipsa.matrix.bigquery.TypeMapper.*

import groovy.json.JsonOutput
import groovy.transform.PackageScope

import com.fasterxml.jackson.core.JsonEncoding
import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonGenerator
import com.google.api.gax.core.FixedCredentialsProvider
import com.google.api.gax.paging.Page
import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.bigquery.*
import com.google.cloud.bigquery.BigQuery.DatasetDeleteOption
import com.google.cloud.bigquery.BigQuery.DatasetListOption
import com.google.cloud.bigquery.BigQuery.TableListOption
import com.google.cloud.bigquery.InsertAllRequest.RowToInsert
import com.google.cloud.resourcemanager.v3.Project
import com.google.cloud.resourcemanager.v3.ProjectsClient
import com.google.cloud.resourcemanager.v3.ProjectsSettings
import me.tongfei.progressbar.ProgressBar

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Row
import se.alipsa.matrix.core.util.Logger

import java.nio.channels.Channels
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.sql.Time
import java.sql.Timestamp
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit

/**
 * BigQuery client wrapper providing Matrix-oriented operations for Google BigQuery.
 *
 * <p>This class provides a high-level API for interacting with BigQuery, including:
 * <ul>
 *   <li>Executing queries and returning results as Matrix objects</li>
 *   <li>Inserting Matrix data into BigQuery tables</li>
 *   <li>Managing datasets and tables (create, drop, check existence)</li>
 *   <li>Schema creation based on Matrix column types</li>
 * </ul>
 *
 * <h2>Query Execution Modes</h2>
 * <p>The class supports two query execution modes controlled by the {@code useAsyncQueries} parameter:</p>
 * <ul>
 *   <li><b>Synchronous (default)</b>: Uses the SDK query call with an explicit job ID.</li>
 *   <li><b>Asynchronous</b>: Separately submits a job, waits, and retrieves its results.
 *       Enable with {@code new Bq(true)} or {@code new Bq(projectId, true)}.</li>
 * </ul>
 *
 * <h2>Insert Strategy</h2>
 * <p>Data insertion uses a two-tier fallback strategy:</p>
 * <ol>
 *   <li><b>Write Channel API</b> (primary): Streams NDJSON data for optimal performance with large datasets.</li>
 *   <li><b>InsertAll API</b> (fallback): Used when write channel fails due to connection errors,
 *       common with BigQuery emulators.</li>
 * </ol>
 *
 * <h2>Configurable Options</h2>
 * <ul>
 *   <li><b>waitForTableTimeoutMs</b>: Timeout for waiting for table availability after creation.
 *       Default: 60 seconds. Configure via {@link #setWaitForTableTimeoutMs}.</li>
 *   <li><b>bigquery.enable_progress_bar</b>: Controls write progress display. When unset,
 *       progress bars are shown only when an interactive terminal is available. Set to
 *       {@code false} to always disable them or {@code true} to force them on.</li>
 * </ul>
 *
 * <h2>Thread Safety</h2>
 * <p><b>This class is NOT thread-safe.</b> Each thread should use its own Bq instance.
 * The underlying BigQuery client is thread-safe, but this wrapper maintains state
 * (projectId, useAsyncQueries) that could cause issues if shared across threads.</p>
 *
 * <h2>Usage Example</h2>
 * <pre>{@code
 * // Create client using environment variable GOOGLE_CLOUD_PROJECT
 * Bq bq = new Bq()
 *
 * // Or with explicit project ID and async mode for production
 * Bq bq = new Bq("my-project-id", true)
 *
 * // Configure timeout for slow table propagation
 * bq.setWaitForTableTimeoutMs(120_000L)  // 2 minutes
 *
 * // Query data
 * Matrix result = bq.query("SELECT * FROM dataset.table LIMIT 100")
 *
 * // Insert data
 * bq.saveToBigQuery(myMatrix, "my_dataset")
 * }</pre>
 *
 * @see Matrix
 * @see TypeMapper
 */
@SuppressWarnings('ClassSize')
class Bq {

  private static final Logger log = Logger.getLogger(Bq)
  static final String ENABLE_PROGRESS_BAR_PROPERTY = 'bigquery.enable_progress_bar'
  private static final String ENABLE_WRITE_API_PROPERTY = 'bigquery.enable_write_api'
  private static final String TRUE_VALUE = 'true'
  private static final String FALSE_VALUE = 'false'
  private static final String NEWLINE = '\n'
  private static final int DEFAULT_PAGE_SIZE = 100
  private static final int KIBIBYTE = 1024
  private static final int MEBIBYTE = KIBIBYTE * KIBIBYTE
  private static final int MAX_DATASET_NAME_LENGTH = KIBIBYTE

  /** Number of load-job lookups after an ambiguous write-channel connection failure. */
  @PackageScope
  static final int JOB_LOOKUP_GRACE_ATTEMPTS = 10

  /** Delay between ambiguous-write load-job lookups. */
  @PackageScope
  static final long JOB_LOOKUP_GRACE_INTERVAL_MS = 1_000L

  /** Target encoded InsertAll request size, leaving room below BigQuery's 10 MB limit. */
  @PackageScope
  static final int INSERT_ALL_TARGET_REQUEST_BYTES = 5 * MEBIBYTE

  /** BigQuery's recommended maximum InsertAll rows per request. */
  @PackageScope
  static final int INSERT_ALL_DEFAULT_MAX_ROWS = 500

  /** BigQuery's hard InsertAll row limit. */
  @PackageScope
  static final int INSERT_ALL_HARD_MAX_ROWS = 50_000

  @SuppressWarnings('DuplicateNumberLiteral')
  private static final int INSERT_ALL_HARD_MAX_REQUEST_BYTES = 10 * MEBIBYTE
  private static final int INSERT_ALL_ROW_ENVELOPE_BYTES = 128

  /** Date formatter for BigQuery DATE type using java.time API. Thread-safe. */
  static final DateTimeFormatter BQ_DATE_FORMATTER = DateTimeFormatter.ofPattern('yyyy-MM-dd')

  /** Date formatter for legacy java.util.Date values using the JVM default timezone. Thread-safe. */
  static final DateTimeFormatter BQ_LEGACY_DATE_FORMATTER = BQ_DATE_FORMATTER.withZone(ZoneId.systemDefault())

  /** DateTime formatter for BigQuery DATETIME type with microsecond precision. Thread-safe. */
  static final DateTimeFormatter BQ_DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS")

  /** Time formatter for BigQuery TIME type with optional microsecond precision. Thread-safe. */
  static final DateTimeFormatter BQ_TIME_FORMATTER = DateTimeFormatter.ofPattern('HH:mm:ss[.SSSSSS]')

  /** TIME parser accepting optional fractions of one through six digits. */
  @PackageScope
  static final DateTimeFormatter BQ_TIME_PARSER = new DateTimeFormatterBuilder()
      .appendPattern('HH:mm:ss')
      .optionalStart()
      .appendFraction(ChronoField.NANO_OF_SECOND, 1, 6, true)
      .optionalEnd()
      .toFormatter()

  /** @deprecated use {@link #BQ_DATE_FORMATTER}. */
  @Deprecated
  @SuppressWarnings('PropertyName')
  static final DateTimeFormatter bqDateFormatter = BQ_DATE_FORMATTER

  /** @deprecated use {@link #BQ_LEGACY_DATE_FORMATTER}. */
  @Deprecated
  @SuppressWarnings('PropertyName')
  static final DateTimeFormatter bqLegacyDateFormatter = BQ_LEGACY_DATE_FORMATTER

  /** @deprecated use {@link #BQ_DATE_TIME_FORMATTER}. */
  @Deprecated
  @SuppressWarnings('PropertyName')
  static final DateTimeFormatter bqDateTimeFormatter = BQ_DATE_TIME_FORMATTER

  /** @deprecated use {@link #BQ_TIME_FORMATTER}. */
  @Deprecated
  @SuppressWarnings('PropertyName')
  static final DateTimeFormatter bqTimeFormatter = BQ_TIME_FORMATTER

  /** Default timeout for waiting for table availability (60 seconds). */
  static final long DEFAULT_WAIT_FOR_TABLE_TIMEOUT_MS = 60_000L

  private final BigQuery bigQuery
  private final String projectId
  private final boolean useAsyncQueries
  private final GoogleCredentials credentials
  private long waitForTableTimeoutMs = DEFAULT_WAIT_FOR_TABLE_TIMEOUT_MS
  @PackageScope int jobLookupGraceAttempts = JOB_LOOKUP_GRACE_ATTEMPTS
  @PackageScope long jobLookupGraceIntervalMs = JOB_LOOKUP_GRACE_INTERVAL_MS
  @PackageScope int insertAllTargetRequestBytes = INSERT_ALL_TARGET_REQUEST_BYTES
  @PackageScope int insertAllMaxRows = INSERT_ALL_DEFAULT_MAX_ROWS

  /**
   * Creates a Bq instance from pre-configured BigQueryOptions.
   *
   * <p>Use this constructor when you need full control over BigQuery client configuration,
   * such as custom retry settings, timeouts, or transport options.</p>
   *
   * @param options pre-configured BigQueryOptions
   * @param useAsyncQueries if true, submits and waits for jobs separately;
   *        if false (default), uses the SDK query call with an explicit job ID. Both wait for completion.
   */
  Bq(BigQueryOptions options, boolean useAsyncQueries = false) {
    bigQuery = options.getService()
    projectId = options.getProjectId()
    this.useAsyncQueries = useAsyncQueries
    credentials = null
  }

  @PackageScope
  Bq(BigQuery bigQuery, String projectId, boolean useAsyncQueries = false) {
    this.bigQuery = bigQuery
    this.projectId = projectId
    this.useAsyncQueries = useAsyncQueries
    credentials = null
  }

  /**
   * Creates a Bq instance with explicit credentials.
   *
   * <p>Use this constructor when you need to authenticate with specific credentials,
   * such as a service account key file or impersonated credentials.</p>
   *
   * @param credentials Google Cloud credentials for authentication
   * @param projectId the Google Cloud project ID
   * @param useAsyncQueries if true, submits and waits for jobs separately;
   *        if false (default), uses the SDK query call with an explicit job ID. Both wait for completion.
   */
  Bq(GoogleCredentials credentials, String projectId, boolean useAsyncQueries = false) {
    this.projectId = projectId
    this.useAsyncQueries = useAsyncQueries
    this.credentials = credentials
    bigQuery = BigQueryOptions.newBuilder()
        .setCredentials(credentials)
        .setProjectId(projectId)
        .build()
        .getService()
  }

  /**
   * Creates a Bq instance with a specific project ID using Application Default Credentials.
   *
   * <p>Credentials are resolved using Google Cloud's Application Default Credentials (ADC) mechanism,
   * which checks (in order): GOOGLE_APPLICATION_CREDENTIALS environment variable, gcloud CLI credentials,
   * or compute engine/cloud shell default service account.</p>
   *
   * @param projectId the Google Cloud project ID (must not be null)
   * @param useAsyncQueries if true, submits and waits for jobs separately;
   *        if false (default), uses the SDK query call with an explicit job ID. Both wait for completion.
   * @throws IllegalArgumentException if projectId is null
   */
  Bq(String projectId, boolean useAsyncQueries = false) {
    if (projectId == null) {
      throw new IllegalArgumentException('ProjectId cannot be null')
    }
    this.projectId = projectId
    this.useAsyncQueries = useAsyncQueries
    credentials = null
    bigQuery = BigQueryOptions.newBuilder()
        .setProjectId(projectId)
        .build()
        .getService()
  }

  /**
   * Creates a Bq instance using the GOOGLE_CLOUD_PROJECT environment variable.
   *
   * <p>This is the simplest constructor for environments where the project ID
   * is already configured via environment variables (e.g., Cloud Run, GKE, local development
   * with gcloud configured).</p>
   *
   * @param useAsyncQueries if true, submits and waits for jobs separately;
   *        if false (default), uses the SDK query call with an explicit job ID. Both wait for completion.
   * @throws IllegalStateException if GOOGLE_CLOUD_PROJECT environment variable is not set
   */
  Bq(boolean useAsyncQueries = false) {
    String projectId = System.getenv('GOOGLE_CLOUD_PROJECT')
    if (projectId == null) {
      throw new IllegalStateException('Please set the environment variable GOOGLE_CLOUD_PROJECT prior to creating this class (or pass it as a parameter)')
    }
    this.projectId = projectId
    this.useAsyncQueries = useAsyncQueries
    credentials = null
    bigQuery = BigQueryOptions.newBuilder()
        .setProjectId(projectId)
        .build()
        .getService()
  }

  /**
   * Gets the timeout for waiting for table availability after creation.
   *
   * @return the timeout in milliseconds
   * @see #setWaitForTableTimeoutMs
   */
  long getWaitForTableTimeoutMs() {
    return waitForTableTimeoutMs
  }

  /**
   * Sets the timeout for waiting for table availability after creation.
   *
   * <p>When creating a new table via {@link #saveToBigQuery}, BigQuery may have a brief delay
   * before the table is available for inserts. This timeout controls how long to wait.</p>
   *
   * <p>Example usage:</p>
   * <pre>{@code
   * Bq bq = new Bq("my-project")
   * bq.setWaitForTableTimeoutMs(120_000L)  // Wait up to 2 minutes
   * bq.saveToBigQuery(matrix, "my_dataset")
   * }</pre>
   *
   * @param timeoutMs the timeout in milliseconds (must be positive)
   * @throws IllegalArgumentException if timeoutMs is not positive
   * @see #getWaitForTableTimeoutMs
   * @see #saveToBigQuery
   */
  void setWaitForTableTimeoutMs(long timeoutMs) {
    if (timeoutMs <= 0) {
      throw new IllegalArgumentException("Timeout must be positive, got: $timeoutMs")
    }
    this.waitForTableTimeoutMs = timeoutMs
  }

  /**
   * Execute an insert, update or delete query. Technically it is possible to
   * also execute a SELECT query, returning its result-row count. Scripts return the sum of
   * leaf INSERT, UPDATE, DELETE and MERGE counts, ignoring failed statements, DDL and SELECT results.
   * Every synchronous call with a result job ID makes an additional jobs.get request, including
   * standalone SELECT/DML. A failed metadata lookup throws even if the SQL already completed.
   *
   * @param qry SQL to execute
   * @param useLegacySql whether to use legacy SQL (default false)
   * @return the affected-row or SELECT result-row count
   * @throws BqException on query failure, unavailable counts or int overflow; SQL may already
   * have completed, so do not blindly retry. Use executeLarge for counts above Integer.MAX_VALUE.
   */
  int execute(String qry, boolean useLegacySql = false) throws BqException {
    long count = executeLarge(qry, useLegacySql)
    try {
      Math.toIntExact(count)
    } catch (ArithmeticException e) {
      throw new BqException('SQL completed but its row count exceeds int range; use executeLarge. Do not retry the SQL blindly.', e)
    }
  }

  /**
   * Executes SQL and returns a 64-bit count. Scripts sum leaf DML effects; standalone SELECT
   * returns its result-row count. Ordinary queries retain the constructor's sync/async mode.
   * Every synchronous call with a result job ID reads job metadata through an additional
   * jobs.get request, including standalone SELECT/DML. A lookup failure throws even when the
   * query result already contains a row count. Scripts also read their child-job metadata.
   *
   * @param qry SQL to execute
   * @param useLegacySql whether to use legacy SQL (default false)
   * @return the affected-row or SELECT result-row count
   * @throws BqException on execution or count-retrieval failure; SQL may already have completed
   */
  long executeLarge(String qry, boolean useLegacySql = false) throws BqException {
    QueryJobConfiguration config = QueryJobConfiguration.newBuilder(qry).setUseLegacySql(useLegacySql).build()
    QueryExecution execution = executeQuery(config)
    Job job = execution.job
    TableResult result = execution.result
    try {
      if (job != null) {
        return countQueryJob(job)
      }
      // Query results describe the final statement, not the script parent. Inspect its job
      // metadata when available, without issuing the SQL a second time.
      if (result.jobId != null) {
        job = bigQuery.getJob(result.jobId)
        if (job == null) {
          throw countUnavailable(result.jobId)
        }
        if (isScript(job)) {
          return countScript(job, [] as Set<String>)
        }
        JobStatistics.QueryStatistics stats = queryStatistics(job)
        if (isDml(stats)) {
          return countDml(job, stats)
        }
      }
      result.totalRows
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw countUnavailable(job?.jobId ?: result?.jobId, e)
    } catch (BigQueryException e) {
      throw countUnavailable(job?.jobId ?: result?.jobId, e)
    }
  }

  private long countQueryJob(Job job) throws BqException {
    if (isScript(job)) {
      return countScript(job, [] as Set<String>)
    }
    JobStatistics.QueryStatistics stats = queryStatistics(job)
    if (isDml(stats)) {
      return countDml(job, stats)
    }
    job.getQueryResults().totalRows
  }

  private static boolean isScript(Job job) {
    JobStatistics.QueryStatistics stats = queryStatistics(job)
    stats?.statementType == JobStatistics.QueryStatistics.StatementType.SCRIPT || (stats?.numChildJobs ?: 0L) > 0
  }

  private static JobStatistics.QueryStatistics queryStatistics(Job job) throws BqException {
    JobStatistics stats = job.getStatistics()
    if (!(stats instanceof JobStatistics.QueryStatistics)) {
      throw countUnavailable(job.jobId)
    }
    stats
  }

  private static boolean hasCountMetadata(Job job) {
    if (job.status?.state != JobStatus.State.DONE) {
      return false
    }
    JobStatistics stats = job.getStatistics()
    if (!(stats instanceof JobStatistics.QueryStatistics)) {
      return false
    }
    if (!hasStatementMetadata(stats)) {
      return false
    }
    !isDml(stats) || job.status.error != null || stats.numDmlAffectedRows != null ||
        stats.dmlStats?.insertedRowCount != null || stats.dmlStats?.updatedRowCount != null ||
        stats.dmlStats?.deletedRowCount != null
  }

  private static boolean hasStatementMetadata(JobStatistics.QueryStatistics stats) {
    stats.statementType != null || stats.dmlStats != null
  }

  private static boolean isDml(JobStatistics.QueryStatistics stats) {
    stats?.statementType?.toString() in ['INSERT', 'UPDATE', 'DELETE', 'MERGE'] || stats?.dmlStats != null
  }

  private long countScript(Job parent, Set<String> visited) throws BqException {
    if (!visited.add(parent.jobId.job)) {
      throw countUnavailable(parent.jobId)
    }
    long count = 0L
    long children = 0L
    try {
      for (Job listed : bigQuery.listJobs(BigQuery.JobListOption.parentJobId(parent.jobId.job)).iterateAll()) {
        // Reuse complete listed metadata; fetch location-aware details only when needed.
        Job child = hasCountMetadata(listed) ? listed : bigQuery.getJob(listed.jobId)
        if (child == null || child.status?.state != JobStatus.State.DONE) {
          throw countUnavailable(parent.jobId)
        }
        children++
        JobStatistics.QueryStatistics stats = queryStatistics(child)
        if (!hasStatementMetadata(stats)) {
          throw countUnavailable(child.jobId)
        }
        // The successful root may have caught a child's error. Failed leaf statements affect
        // zero rows, but a failed nested script can contain earlier successful DML statements.
        long affected = 0L
        if (isScript(child)) {
          affected = countScript(child, visited)
        } else if (child.status.error == null && isDml(stats)) {
          affected = countDml(child, stats)
        }
        count = Math.addExact(count, affected)
      }
    } catch (BigQueryException | ArithmeticException e) {
      throw countUnavailable(parent.jobId, e)
    }
    Long expectedChildren = queryStatistics(parent).numChildJobs
    if ((children == 0 && expectedChildren == null) || (expectedChildren != null && children != expectedChildren)) {
      throw countUnavailable(parent.jobId)
    }
    count
  }

  private static long countDml(Job job, JobStatistics.QueryStatistics stats) throws BqException {
    if (stats.numDmlAffectedRows != null) {
      return stats.numDmlAffectedRows
    }
    DmlStats dml = stats.dmlStats
    if (dml == null || (dml.insertedRowCount == null && dml.updatedRowCount == null && dml.deletedRowCount == null)) {
      throw countUnavailable(job.jobId)
    }
    try {
      Math.addExact(Math.addExact(dml.insertedRowCount ?: 0L, dml.updatedRowCount ?: 0L), dml.deletedRowCount ?: 0L)
    } catch (ArithmeticException e) {
      throw new BqException("SQL completed but its row count exceeds long range for job ${job.jobId}", e)
    }
  }

  private static BqException queryOutcomeUnknown(JobId jobId, Throwable cause) {
    new BqException("Query outcome is unknown for job ${jobId}: ${cause?.message ?: 'Job no longer exists'}; SQL may still complete or may already have completed; do not retry statements with side effects blindly.", cause)
  }

  private Job recoverQueryJob(JobId jobId, BigQueryException failure) throws BqException {
    Job completed
    try {
      completed = bigQuery.getJob(jobId)
    } catch (BigQueryException lookupFailure) {
      failure.addSuppressed(lookupFailure)
      throw queryOutcomeUnknown(jobId, failure)
    }
    if (completed?.status?.state != JobStatus.State.DONE) {
      throw queryOutcomeUnknown(jobId, failure)
    }
    if (completed.status.error != null) {
      throw queryFailed(completed, failure)
    }
    completed
  }

  private static BqException queryFailed(Job job, Throwable cause = null) {
    new BqException("Query execution failed for job ${job.jobId}: ${job.status.error}", cause)
  }

  private JobId newQueryJobId() {
    JobId.newBuilder().setProject(projectId).setJob(UUID.randomUUID().toString()).build()
  }

  private QueryExecution executeQuery(QueryJobConfiguration config) throws BqException {
    if (useAsyncQueries) {
      Job job = runQuery(config)
      return new QueryExecution(job: job, jobId: job.jobId)
    }
    JobId jobId = newQueryJobId()
    try {
      new QueryExecution(result: bigQuery.query(config, jobId), jobId: jobId)
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw queryOutcomeUnknown(jobId, e)
    } catch (BigQueryException e) {
      Job job = recoverQueryJob(jobId, e)
      new QueryExecution(job: job, jobId: job.jobId)
    }
  }

  /** A synchronous result or a confirmed completed job, without resubmitting SQL. */
  private static class QueryExecution {
    TableResult result
    Job job
    JobId jobId
  }

  private static BqException countUnavailable(JobId jobId, Throwable cause = null) {
    new BqException("SQL completed but its row count is unavailable for job ${jobId}; do not retry the SQL blindly.", cause)
  }

  private Job runQuery(QueryJobConfiguration queryConfig) throws BqException {
    JobId jobId = newQueryJobId()
    Job queryJob
    try {
      queryJob = bigQuery.create(JobInfo.newBuilder(queryConfig).setJobId(jobId).build())
    } catch (BigQueryException e) {
      // This call only submits the job; these HTTP errors confirm API rejection.
      if (!e.isRetryable() && e.code in [400, 401, 403, 404]) {
        throw new BqException("Query submission failed for job ${jobId}: ${e.message}", e)
      }
      return recoverQueryJob(jobId, e)
    }
    queryJob = waitForQueryJob(queryJob)
    if (queryJob == null) {
      throw queryOutcomeUnknown(jobId, null)
    }
    if (queryJob.status?.error != null) {
      throw queryFailed(queryJob)
    }
    queryJob
  }

  @PackageScope
  Job waitForQueryJob(Job queryJob) throws BqException {
    try {
      queryJob.waitFor()
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw queryOutcomeUnknown(queryJob.jobId, e)
    } catch (BigQueryException e) {
      recoverQueryJob(queryJob.jobId, e)
    }
  }

  /**
   * Execute a query and return the results as a Matrix.
   *
   * <p>Query execution mode is controlled by the useAsyncQueries flag:</p>
   * <ul>
   * <li>Synchronous (default, useAsyncQueries=false): SDK query call with an explicit job ID</li>
   * <li>Asynchronous (useAsyncQueries=true): Separate job submission, wait and result retrieval</li>
   * </ul>
   *
   * @param qry the query to execute
   * @param useLegacySql Sets whether to use BigQuery's legacy SQL dialect for this query.
   * @return Matrix containing the query results
   * @throws BqException if the query fails
   */
  Matrix query(String qry, boolean useLegacySql = false) throws BqException {
    QueryJobConfiguration queryConfig = QueryJobConfiguration.newBuilder(qry)
        .setUseLegacySql(useLegacySql)
        .build()
    query(queryConfig)
  }

  private Matrix query(QueryJobConfiguration queryConfig) throws BqException {
    QueryExecution execution = executeQuery(queryConfig)
    try {
      TableResult result = execution.result ?: execution.job.getQueryResults()
      convertToMatrix(result)
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw new BqException("Query completed but result retrieval failed for job ${execution.jobId}: ${e.message}", e)
    } catch (BigQueryException e) {
      throw new BqException("Query completed but result retrieval failed for job ${execution.jobId}: ${e.message}", e)
    }
  }

  /**
   * Saves a Matrix to BigQuery, creating the table if it doesn't exist.
   *
   * <p>This is a convenience method that handles the complete workflow:
   * <ol>
   *   <li>Checks if the table exists (using {@link #tableExist})</li>
   *   <li>Creates the table with auto-generated schema if needed (using {@link #createTable})</li>
   *   <li>Waits for the table to be ready (newly created tables may have propagation delay)</li>
   *   <li>Inserts the data (using {@link #insertRows})</li>
   * </ol>
   *
   * <p>The table name is derived from {@link Matrix#getMatrixName()}. The schema is
   * automatically generated based on the Matrix column types using {@link TypeMapper#toStandardSqlType}.</p>
   *
   * @param matrix the Matrix to save (matrixName will be used as table name)
   * @param datasetName the BigQuery dataset name
   * @return true on success
   * @throws BqException if any step fails
   * @see #createTable
   * @see #insertRows
   * @see #setWaitForTableTimeoutMs
   */
  boolean saveToBigQuery(Matrix matrix, String datasetName, boolean append = false) throws BqException {
    String tableName = validateMatrixName(matrix?.matrixName)
    String safeDatasetName = validateSaveDatasetName(datasetName)
    if (!tableExist(safeDatasetName, tableName)) {
      TableSchema defs = createTable(matrix, safeDatasetName)
      waitForTable(defs.table.tableId, waitForTableTimeoutMs)
    }
    TableId tableId = tableId(safeDatasetName, tableName)
    insertRows(matrix, tableId, append)
    return true
  }

  /**
   * Waits for a table to become available after creation.
   *
   * <p>Newly created BigQuery tables may not be immediately available due to
   * eventual consistency. This method polls until the table exists or timeout occurs.</p>
   *
   * <h3>Backoff Strategy</h3>
   * <p>Uses exponential backoff starting at 300ms, multiplied by 1.7x each iteration,
   * capped at 5 seconds between attempts. This balances responsiveness (fast initial checks)
   * with efficiency (reduced API calls for slow propagation).</p>
   *
   * <p>Example backoff sequence: 300ms → 510ms → 867ms → 1.5s → 2.5s → 4.2s → 5s → 5s...</p>
   *
   * @param tableId the table identifier to wait for
   * @param timeoutMs maximum time to wait in milliseconds
   * @throws BqException if the table is not ready within the timeout period
   * @see #setWaitForTableTimeoutMs
   */
  @PackageScope
  void waitForTable(TableId tableId, long timeoutMs) {
    long start = System.currentTimeMillis()
    long backoff = 300L
    while (System.currentTimeMillis() - start < timeoutMs) {
      Table t = bigQuery.getTable(tableId)
      if (t?.exists()) {
        return
      }
      try {
        Thread.sleep(backoff)
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt()
        throw new BqException("Interrupted while waiting for table ${tableId} to be ready.", e)
      }
      backoff = Math.min((long)(backoff * 1.7), 5000L)
    }
    throw new BqException("Timed out waiting for table ${tableId} to be ready.")
  }

  /**
   * Creates a BigQuery table based on a Matrix structure using auto-generated schema.
   *
   * <p>Convenience method that uses the instance's projectId.</p>
   *
   * @param matrix the Matrix whose structure defines the table schema (matrixName becomes table name)
   * @param datasetName the BigQuery dataset name
   * @return TableSchema containing the created table and schema
   * @throws BqException if table creation fails
   * @see #createSchema
   */
  TableSchema createTable(Matrix matrix, String datasetName) throws BqException {
    createTable(matrix, datasetName, projectId)
  }

  /**
   * Creates a BigQuery table based on a Matrix structure with auto-generated schema.
   *
   * <p>The schema is automatically generated from the Matrix column types using
   * {@link TypeMapper#toStandardSqlType}.</p>
   *
   * @param matrix the Matrix whose structure defines the table schema (matrixName becomes table name)
   * @param datasetName the BigQuery dataset name
   * @param projectId the Google Cloud project ID
   * @return TableSchema containing the created table and schema
   * @throws BqException if table creation fails
   * @see #createSchema
   */
  TableSchema createTable(Matrix matrix, String datasetName, String projectId) throws BqException {
    Schema schema = createSchema(matrix)
    createTable(matrix, datasetName, projectId, schema)
  }

  /**
   * Creates a BigQuery table with a custom schema.
   *
   * <p>Use this method when you need explicit control over the BigQuery schema,
   * such as specifying nullable fields, descriptions, or custom type mappings.</p>
   *
   * @param matrix the Matrix (matrixName becomes table name)
   * @param datasetName the BigQuery dataset name
   * @param projectId the Google Cloud project ID
   * @param schema the BigQuery schema to use for the table
   * @return TableSchema containing the created table and schema
   * @throws BqException if table creation fails
   */
  TableSchema createTable(Matrix matrix, String datasetName, String projectId, Schema schema) throws BqException {
    try {
      String tableName = matrix.matrixName
      TableId tableId = tableId(projectId, datasetName, tableName)
      TableDefinition tableDefinition = StandardTableDefinition.of(schema)
      TableInfo tableInfo = TableInfo.newBuilder(tableId, tableDefinition).build()
      Table table = bigQuery.create(tableInfo)
      log.info("Table $datasetName.$tableName created successfully")
      return new TableSchema(table, schema)
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Inserts data from a Matrix into a BigQuery table.
   *
   * <p>Convenience method that uses the instance's projectId. The table must already exist.</p>
   *
   * @param matrix the Matrix containing data to insert (matrixName must match table name)
   * @param dataSet the BigQuery dataset name
   * @return load statistics from the insert operation
   * @throws BqException if the insert fails
   * @deprecated use {@link #insertRows(Matrix, String)}. This method returns null after a
   * successful InsertAll write because that API has no load statistics.
   * @see #insertRows(Matrix, String)
   */
  @Deprecated
  JobStatistics.LoadStatistics insert(Matrix matrix, String dataSet) throws BqException {
    insertRows(matrix, dataSet).loadStatistics
  }

  /**
   * Inserts data from a Matrix into a BigQuery table.
   *
   * <p>This method first attempts to use the write channel API for streaming JSON data.
   * If a connection error occurs (common with emulators), it automatically falls back
   * to the InsertAll API.</p>
   *
   * <p>The write channel API can be disabled by setting the system property
   * {@code bigquery.enable_write_api=false}, which forces use of the InsertAll API.
   * This is useful for BigQuery emulators that don't support the write channel.</p>
   *
   * @param matrix the Matrix containing data to insert
   * @param tableId the BigQuery table identifier
   * @param append if true, preserves existing rows; if false, overwrites existing table data
   * @return load statistics for a write-channel operation, or null for InsertAll
   * @throws BqException if the insert fails or its outcome cannot be determined
   * @deprecated use {@link #insertRows(Matrix, TableId, boolean)}. This method returns null after
   * a successful InsertAll write because that API has no load statistics.
   */
  @Deprecated
  JobStatistics.LoadStatistics insert(Matrix matrix, TableId tableId, boolean append) throws BqException {
    insertRows(matrix, tableId, append).loadStatistics
  }

  /**
   * Inserts a Matrix and returns a result for either supported write mechanism.
   *
   * <p>A connection failure before upload finalization falls back to InsertAll immediately.
   * For failures during or after finalization, this method waits up to ten seconds for the
   * known load job to appear before permitting a fallback. If a job appears, its outcome is
   * returned or reported; it is never submitted again through InsertAll.</p>
   *
   * @param matrix rows to insert
   * @param tableId target table
   * @param append true to append; false to overwrite
   * @return insert outcome; InsertAll results have no load statistics
   * @throws LoadJobFailedException if BigQuery reports that the created load job definitely failed
   * @throws BqException if insertion fails or the write outcome is unknown
   */
  BqInsertResult insertRows(Matrix matrix, TableId tableId, boolean append) throws BqException {
    // Check if write API is disabled (e.g., for emulator compatibility)
    String enableWriteApi = System.getProperty(ENABLE_WRITE_API_PROPERTY, TRUE_VALUE)
    String operationSalt = createOperationSalt()
    if (FALSE_VALUE.equalsIgnoreCase(enableWriteApi)) {
      log.debug('Write channel API disabled via system property, using InsertAll')
      return insertViaInsertAll(matrix, tableId, append, null, operationSalt)
    }

    JobId jobId = createLoadJobId(tableId)
    try {
      JobStatistics.LoadStatistics stats = insertViaWriteChannel(matrix, tableId, append, jobId)
      return new BqInsertResult(matrix.rowCount(), stats.outputRows, BqInsertResult.WriteMechanism.WRITE_CHANNEL, jobId, stats)
    } catch (Exception e) {
      if (isConnectionError(e)) {
        if (e instanceof UploadAbandonedException) {
          log.debug('Upload abandoned before finalization; falling back to InsertAll without load-job lookup')
          return insertViaInsertAll(matrix, tableId, append, e, operationSalt)
        }
        try {
          Job existingJob = findCreatedLoadJob(jobId, tableId)
          if (existingJob != null) {
            JobStatistics.LoadStatistics stats = waitForExistingLoadJobAndGetStats(existingJob, tableId)
            return new BqInsertResult(matrix.rowCount(), stats.outputRows, BqInsertResult.WriteMechanism.WRITE_CHANNEL, jobId, stats)
          }
        } catch (BqException outcomeException) {
          outcomeException.addSuppressed(e)
          throw outcomeException
        }
        log.warn('Streaming insert failed and no load job appeared during the grace period. Falling back to InsertAll...')
        return insertViaInsertAll(matrix, tableId, append, e, operationSalt)
      }
      throw e
    }
  }

  /**
   * Inserts into a table in the configured project and returns the write outcome.
   *
   * @param matrix rows to insert
   * @param dataSet target dataset
   * @return insert outcome
   */
  BqInsertResult insertRows(Matrix matrix, String dataSet) throws BqException {
    insertRows(matrix, dataSet, projectId, false)
  }

  /**
   * Inserts into an explicitly project-scoped table and returns the write outcome.
   *
   * @param matrix rows to insert
   * @param dataSet target dataset
   * @param targetProjectId target project
   * @param append true to append; false to overwrite
   * @return insert outcome
   */
  BqInsertResult insertRows(Matrix matrix, String dataSet, String targetProjectId, boolean append) throws BqException {
    insertRows(matrix, TableId.of(targetProjectId, dataSet, matrix.matrixName), append)
  }

  /**
   * Creates a load-job ID in the target dataset's location so subsequent job lookups work for
   * regional datasets as well as the US and EU multi-regions.
   *
   * @param tableId target table
   * @return a random, location-aware load-job ID
   */
  @PackageScope
  JobId createLoadJobId(TableId tableId) {
    String location = resolveDatasetLocation(tableId)
    JobId.Builder builder = JobId.newBuilder().setProject(projectId).setRandomJob()
    if (location) {
      builder.setLocation(location)
    }
    builder.build()
  }

  private String resolveDatasetLocation(TableId tableId) {
    String datasetProject = tableId.project ?: projectId
    try {
      Dataset dataset = bigQuery.getDataset(DatasetId.of(datasetProject, tableId.dataset))
      dataset?.location ?: bigQuery.options.location
    } catch (BigQueryException e) {
      log.debug("Unable to determine the location of ${datasetProject}:${tableId.dataset}; using the configured BigQuery location: ${e.message}")
      bigQuery.options.location
    }
  }

  /**
   * Checks if an exception represents a connection error that warrants fallback.
   *
   * <p>This method traverses the entire cause chain to detect connection errors,
   * which may be wrapped in multiple layers of exceptions (e.g., BqException wrapping
   * BigQueryException wrapping ConnectException).</p>
   *
   * @param e the exception to check
   * @return true if this is a connection-related error anywhere in the cause chain
   */
  private static boolean isConnectionError(Exception e) {
    Throwable current = e
    while (current != null) {
      if (current instanceof ConnectException) {
        return true
      }
      if (current.message?.contains('Connection refused')) {
        return true
      }
      current = current.cause
    }
    return false
  }

  /**
   * Inserts data using BigQuery's write channel API with NDJSON format.
   *
   * <p>This is the preferred method for large datasets as it supports streaming
   * and has better performance characteristics.</p>
   *
   * @param matrix the Matrix containing data to insert
   * @param tableId the BigQuery table identifier
   * @param append if true, appends to the table; if false, truncates before writing
   * @return load statistics from the insert operation
   * @throws BqException if the insert fails
   */
  @PackageScope
  JobStatistics.LoadStatistics insertViaWriteChannel(Matrix matrix, TableId tableId, boolean append) throws BqException {
    JobId jobId = createLoadJobId(tableId)
    insertViaWriteChannel(matrix, tableId, append, jobId)
  }

  @PackageScope
  JobStatistics.LoadStatistics insertViaWriteChannel(Matrix matrix, TableId tableId, boolean append, JobId jobId) throws BqException {
    validateBinaryValues(matrix)
    int rowIdx = 0
    Object lastValue = null
    final BigDecimal tickPercent = 0.05

    JobInfo.WriteDisposition writeDisposition = append ? JobInfo.WriteDisposition.WRITE_APPEND : JobInfo.WriteDisposition.WRITE_TRUNCATE

    WriteChannelConfiguration wcfg = WriteChannelConfiguration.newBuilder(tableId)
        .setFormatOptions(FormatOptions.json())
        .setWriteDisposition(writeDisposition)
        .build()

    TableDataWriteChannel writer
    AbortableUploadStream out = null
    JsonGenerator json = null
    try {
      writer = bigQuery.writer(jobId, wcfg)
      out = new AbortableUploadStream(openWriterStream(writer))
      json = new JsonFactory().createGenerator(out, JsonEncoding.UTF8)
      json.disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET)
    } catch (Exception e) {
      closeJsonGenerator(json, out, tableId, e)
      throw new UploadAbandonedException("Error opening BigQuery write channel for ${tableId}", e)
    }

    List<String> columnNames = matrix.columnNames()
    int rowCount = matrix.rowCount()
    int stepSize = Math.max(1, (int) (rowCount * tickPercent))
    ProgressBar pb = createProgressBar("Inserting into ${tableId.dataset}.${tableId.table}", rowCount)

    Exception rowFailure = null
    boolean allRowsWritten = false
    try {
      for (Row row : matrix.rows()) {
        rowIdx++
        lastValue = writeRowAsJson(json, row, columnNames)

        if (pb != null && rowIdx % stepSize == 0) {
          pb.stepBy(stepSize)
        }
      }
      if (pb != null) {
        pb.stepTo(rowIdx)
      }
      allRowsWritten = true
    } catch (Exception e) {
      rowFailure = e
    } finally {
      if (!allRowsWritten) {
        out.abort()
      }
      pb?.close()
      closeJsonGenerator(json, out, tableId, rowFailure)
    }

    if (rowFailure != null) {
      throw new UploadAbandonedException("Error writing value '${lastValue}' (type=${lastValue?.class?.name}) on row ${rowIdx}", rowFailure)
    }

    return waitForLoadJobAndGetStats(writer, tableId)
  }

  @PackageScope
  Job findCreatedLoadJob(JobId jobId, TableId tableId) throws BqException {
    validateJobLookupGraceConfiguration()
    for (int attempt = 0; attempt < jobLookupGraceAttempts; attempt++) {
      try {
        Job job = bigQuery.getJob(jobId)
        if (job != null) {
          return job
        }
      } catch (Exception e) {
        throw new BqException("Write outcome is unknown for ${tableId}; load-job lookup failed and the operation must not be retried automatically", e)
      }
      if (attempt < jobLookupGraceAttempts - 1) {
        try {
          Thread.sleep(jobLookupGraceIntervalMs)
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt()
          throw new BqException("Write outcome is unknown for ${tableId}; interrupted while looking up the load job and the operation must not be retried automatically", e)
        }
      }
    }
    null
  }

  private void validateJobLookupGraceConfiguration() throws BqException {
    if (jobLookupGraceAttempts < 1 || jobLookupGraceIntervalMs < 0) {
      throw new BqException('Job lookup grace attempts must be at least one and its interval must not be negative')
    }
  }

  private JobStatistics.LoadStatistics waitForExistingLoadJobAndGetStats(Job job, TableId tableId) throws BqException {
    try {
      waitForLoadJobAndGetStats(job, tableId)
    } catch (BqException e) {
      if (e instanceof LoadJobFailedException) {
        throw e
      }
      throw new BqException("Write outcome is unknown for ${tableId}; the load job could not establish an outcome and the operation must not be retried automatically", e)
    }
  }

  @PackageScope
  static boolean progressBarEnabled(boolean hasInteractiveTerminal = System.console() != null) {
    String configured = System.getProperty(ENABLE_PROGRESS_BAR_PROPERTY)?.trim()
    if (!configured) {
      return hasInteractiveTerminal
    }
    configured.toBoolean()
  }

  private static ProgressBar createProgressBar(String taskName, int rowCount) {
    if (!progressBarEnabled()) {
      return null
    }
    new ProgressBar(taskName, rowCount)
  }

  /**
   * Writes a single row to the JSON generator in NDJSON format.
   *
   * @param json the JSON generator
   * @param row the row data
   * @param columnNames the column names to write
   * @return the last value written (for error reporting)
   */
  private static Object writeRowAsJson(JsonGenerator json, Row row, List<String> columnNames) {
    Object lastValue = null
    json.writeStartObject()

    for (String name : columnNames) {
      Object value = row[name]
      lastValue = value
      json.writeFieldName(name)
      writeJsonValue(json, value)
    }

    json.writeEndObject()
    json.writeRaw(NEWLINE)
    return lastValue
  }

  /**
   * Writes a single value to the JSON generator with appropriate type handling.
   *
   * @param json the JSON generator
   * @param value the value to write
   */
  @PackageScope
  static void writeJsonValue(JsonGenerator json, Object value) {
    Object normalized = normalizeValue(value)
    if (normalized == null) {
      json.writeNull()
    } else if (normalized instanceof Number) {
      json.writeNumber(normalized.toString())
    } else if (normalized instanceof Boolean) {
      json.writeBoolean((Boolean) normalized)
    } else if (normalized instanceof byte[]) {
      json.writeBinary((byte[]) normalized)
    } else {
      json.writeString((String) normalized)
    }
  }

  /**
   * Opens an output stream for a BigQuery table data write channel.
   *
   * @param writer the table data write channel
   * @return output stream connected to the write channel
   */
  @PackageScope
  OutputStream openWriterStream(TableDataWriteChannel writer) {
    Channels.newOutputStream(writer)
  }

  private static void closeJsonGenerator(JsonGenerator json, AbortableUploadStream out, TableId tableId,
                                         Throwable rowFailure) throws BqException {
    Throwable failure = rowFailure
    boolean finalizationAttempted = false
    if (failure != null) {
      out?.abort()
    }
    try {
      json?.close()
    } catch (Exception jsonException) {
      failure = recordFailure(failure, jsonException)
      out?.abort()
    }
    // Closing the channel commits the upload; only a completely serialized and flushed
    // document may reach this point. Failed sessions are abandoned, never finalized.
    if (failure == null) {
      try {
        finalizationAttempted = true
        out?.close()
      } catch (Exception closeException) {
        failure = closeException
        out?.abort()
      }
    }
    if (rowFailure == null && failure != null) {
      String message = "Error closing BigQuery write channel for ${tableId}"
      if (!finalizationAttempted) {
        throw new UploadAbandonedException(message, failure)
      }
      throw new BqException(message, failure)
    }
  }

  private static Throwable recordFailure(Throwable primary, Exception secondary) {
    if (primary == null) {
      return secondary
    }
    if (primary != secondary) {
      primary.addSuppressed(secondary)
    }
    primary
  }

  /**
   * Waits for a load job to complete and returns the statistics.
   *
   * @param writer the table data write channel
   * @param tableId the table identifier (for error messages)
   * @return load statistics from the completed job
   * @throws BqException if the job fails
   */
  @PackageScope
  JobStatistics.LoadStatistics waitForLoadJobAndGetStats(TableDataWriteChannel writer, TableId tableId) throws BqException {
    Job loadJob = writer.getJob()
    if (loadJob == null) {
      throw new BqException("Load job was not created for ${tableId}")
    }
    waitForLoadJobAndGetStats(loadJob, tableId)
  }

  @PackageScope
  JobStatistics.LoadStatistics waitForLoadJobAndGetStats(Job loadJob, TableId tableId) throws BqException {
    Job completedJob
    Exception waitFailure = null
    try {
      completedJob = loadJob.waitFor()
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw new BqException("Interrupted while waiting for BigQuery load job for ${tableId}", e)
    } catch (Exception e) {
      waitFailure = e
      try {
        completedJob = loadJob.status?.state == JobStatus.State.DONE ? loadJob :
            (loadJob.jobId == null ? null : bigQuery.getJob(loadJob.jobId))
      } catch (Exception lookupFailure) {
        e.addSuppressed(lookupFailure)
        throw new BqException("Unable to determine load-job outcome for ${tableId}", e)
      }
      if (completedJob?.status?.state != JobStatus.State.DONE) {
        throw new BqException("Unable to determine load-job outcome for ${tableId}", e)
      }
    }

    if (completedJob == null) {
      throw new BqException("Load job no longer exists for ${tableId}")
    }

    JobStatus status = completedJob.getStatus()
    if (status == null) {
      throw new BqException("Unable to determine load-job outcome for ${tableId}", waitFailure)
    }
    BigQueryError primary = status.getError()
    List<BigQueryError> execErrs = status.getExecutionErrors()

    if (primary != null || (execErrs != null && !execErrs.isEmpty())) {
      String details = buildErrorDetails(primary, execErrs)
      throw new LoadJobFailedException("Write-channel load (JSON) failed for ${tableId}: ${details}", waitFailure)
    }

    JobStatistics.LoadStatistics stats = completedJob.getStatistics()
    if (stats == null) {
      throw new BqException("Load job completed without statistics for ${tableId}")
    }
    long rowsInserted = stats.getOutputRows()
    log.info("Load job completed successfully. Inserted $rowsInserted rows")
    return stats
  }

  /**
   * Builds a detailed error message from BigQuery errors.
   *
   * @param primary the primary error (may be null)
   * @param execErrs execution errors (may be null or empty)
   * @return formatted error details string
   */
  private static String buildErrorDetails(BigQueryError primary, List<BigQueryError> execErrs) {
    List<BigQueryError> allErrors = []
    if (primary != null) {
      allErrors << primary
    }
    if (execErrs != null) {
      allErrors.addAll(execErrs)
    }
    return allErrors
        .collect { e -> "${e.message} (reason=${e.reason}, location=${e.location})" }
        .join('; ')
  }

  /**
   * Inserts data using BigQuery's InsertAll API.
   *
   * <p>This method is used either as a fallback when write channel fails (e.g., with emulators),
   * or as the primary insert method when write channel is disabled via system property.</p>
   *
   * @param matrix the Matrix containing data to insert
   * @param tableId the BigQuery table identifier
   * @param append if true, appends to the table; if false, recreates the table before inserting
   * @param originalException the original exception that triggered the fallback (null if called directly)
   * @return load statistics (placeholder, as InsertAll doesn't provide detailed stats)
   * @throws BqException if the insert fails
   */
  private BqInsertResult insertViaInsertAll(Matrix matrix, TableId tableId, boolean append, Exception originalException,
                                            String operationSalt) throws BqException {
    try {
      validateBinaryValues(matrix)
      validateInsertAllBatchConfiguration()
      validateInsertAllRows(matrix, tableId, operationSalt)
      prepareInsertAllTargetTable(tableId, append)
      submitInsertAllBatches(matrix, tableId, operationSalt)
      log.info("InsertAll successful. Inserted ${matrix.rowCount()} rows")
      new BqInsertResult(matrix.rowCount(), (long) matrix.rowCount(), BqInsertResult.WriteMechanism.INSERT_ALL, null, null)
    } catch (Exception fallbackException) {
      if (isExpectedInsertAllPreconditionFailure(fallbackException)) {
        log.debug("InsertAll failed: ${fallbackException.message}")
      } else {
        log.error("InsertAll failed: ${fallbackException.message}")
      }
      if (originalException != null) {
        BqException combined = new BqException("Streaming insert failed: ${originalException.message}. Fallback also failed: ${fallbackException.message}", fallbackException)
        combined.addSuppressed(originalException)
        throw combined
      }
      throw new BqException("InsertAll failed: ${fallbackException.message}", fallbackException)
    }
  }

  @PackageScope
  static boolean isExpectedInsertAllPreconditionFailure(Exception exception) {
    exception instanceof InsertAllPreconditionException
  }

  @PackageScope
  void prepareInsertAllTargetTable(TableId tableId, boolean append) throws BqException {
    if (append) {
      return
    }

    Table existingTable = bigQuery.getTable(tableId)
    if (existingTable == null || !existingTable.exists()) {
      throw new InsertAllPreconditionException("Cannot overwrite ${tableId} via InsertAll because the table does not exist")
    }

    log.info("Recreating ${tableId.dataset}.${tableId.table} before InsertAll overwrite to preserve append=false semantics")
    TableInfo replacementTable = createInsertAllReplacementTableInfo(existingTable)
    boolean deleted = bigQuery.delete(tableId)
    if (!deleted) {
      throw new InsertAllPreconditionException("Failed to recreate ${tableId} for InsertAll overwrite because the existing table could not be deleted")
    }
    bigQuery.create(replacementTable)
    waitForTable(tableId, waitForTableTimeoutMs)
  }

  @PackageScope
  static TableInfo createInsertAllReplacementTableInfo(TableInfo existingTable) {
    TableInfo.Builder builder = TableInfo.newBuilder(existingTable.tableId, existingTable.definition)

    if (existingTable.friendlyName != null) {
      builder.setFriendlyName(existingTable.friendlyName)
    }
    if (existingTable.description != null) {
      builder.setDescription(existingTable.description)
    }
    if (existingTable.expirationTime != null) {
      builder.setExpirationTime(existingTable.expirationTime)
    }
    if (existingTable.labels != null) {
      builder.setLabels(existingTable.labels)
    }
    if (existingTable.resourceTags != null) {
      builder.setResourceTags(existingTable.resourceTags)
    }
    if (existingTable.encryptionConfiguration != null) {
      builder.setEncryptionConfiguration(existingTable.encryptionConfiguration)
    }
    if (existingTable.requirePartitionFilter != null) {
      builder.setRequirePartitionFilter(existingTable.requirePartitionFilter)
    }
    if (existingTable.defaultCollation != null) {
      builder.setDefaultCollation(existingTable.defaultCollation)
    }
    if (existingTable.tableConstraints != null) {
      builder.setTableConstraints(existingTable.tableConstraints)
    }

    builder.build()
  }

  // Deliberately validate in a separate pass: retaining normalized rows would duplicate the
  // entire payload in memory. Submission keeps only a bounded batch, at the cost of conversion twice.
  private static void validateInsertAllRows(Matrix matrix, TableId tableId, String operationSalt) throws BqException {
    List<String> columnNames = matrix.columnNames()
    int offset = 0
    for (Row row : matrix.rows()) {
      validateInsertAllRowSize(convertRowForInsertAll(row, columnNames), tableId, offset, operationSalt)
      offset++
    }
  }

  private static int validateInsertAllRowSize(Map<String, Object> content, TableId tableId, int offset,
                                              String operationSalt) throws BqException {
    int bytes = estimateInsertAllRowBytes(content, formatInsertId(tableId, offset, operationSalt))
    if (bytes >= INSERT_ALL_HARD_MAX_REQUEST_BYTES) {
      throw new BqException("InsertAll row ${offset} for ${tableId} is estimated at ${bytes} bytes, exceeding BigQuery's 10 MB request limit")
    }
    bytes
  }

  @PackageScope
  void submitInsertAllBatches(Matrix matrix, TableId tableId, String operationSalt) throws BqException {
    List<String> columnNames = matrix.columnNames()
    List<RowToInsert> batch = []
    int batchBytes = 0
    int rowOffset = 0
    int batchStartOffset = 0
    for (Row row : matrix.rows()) {
      Map<String, Object> content = convertRowForInsertAll(row, columnNames)
      String insertId = formatInsertId(tableId, rowOffset, operationSalt)
      int rowBytes = validateInsertAllRowSize(content, tableId, rowOffset, operationSalt)
      if (!batch.isEmpty() && (batch.size() >= insertAllMaxRows || batchBytes + rowBytes >= insertAllTargetRequestBytes)) {
        submitInsertAllBatch(tableId, batch, batchStartOffset)
        batch = []
        batchBytes = 0
        batchStartOffset = rowOffset
      }
      batch << RowToInsert.of(insertId, content)
      batchBytes += rowBytes
      rowOffset++
    }
    if (!batch.isEmpty()) {
      submitInsertAllBatch(tableId, batch, batchStartOffset)
    }
  }

  private void submitInsertAllBatch(TableId tableId, List<RowToInsert> rows, int batchStartOffset) throws BqException {
    InsertAllRequest request = InsertAllRequest.newBuilder(tableId)
        .setRows(rows)
        .build()
    InsertAllResponse response = bigQuery.insertAll(request)
    if (response.hasErrors()) {
      String errorDetails = buildInsertAllErrorDetails(response, batchStartOffset)
      throw new BqException("InsertAll failed with errors:\n${errorDetails}")
    }
  }

  private void validateInsertAllBatchConfiguration() throws BqException {
    if (insertAllMaxRows < 1 || insertAllMaxRows > INSERT_ALL_HARD_MAX_ROWS) {
      throw new BqException("InsertAll row limit must be between 1 and ${INSERT_ALL_HARD_MAX_ROWS}")
    }
    if (insertAllTargetRequestBytes < 1 || insertAllTargetRequestBytes >= INSERT_ALL_HARD_MAX_REQUEST_BYTES) {
      throw new BqException("InsertAll target request size must be between 1 and ${INSERT_ALL_HARD_MAX_REQUEST_BYTES - 1} bytes")
    }
  }

  @PackageScope
  static int estimateInsertAllRowBytes(Map<String, Object> content, String insertId) {
    int contentBytes = content.collect { String name, Object value ->
      estimateJsonStringBytes(name) + estimateInsertAllValueBytes(value) + 2
    }.sum(0) as int
    contentBytes + insertId.getBytes(StandardCharsets.UTF_8).length + INSERT_ALL_ROW_ENVELOPE_BYTES
  }

  @SuppressWarnings('DuplicateNumberLiteral')
  private static int estimateInsertAllValueBytes(Object value) {
    if (value instanceof byte[]) {
      return 4 * (value.length + 2).intdiv(3) + 2
    }
    if (value instanceof CharSequence) {
      return estimateJsonStringBytes(value.toString())
    }
    String.valueOf(value).getBytes(StandardCharsets.UTF_8).length
  }

  @SuppressWarnings('DuplicateNumberLiteral')
  private static int estimateJsonStringBytes(String value) {
    int bytes = 2
    for (int i = 0; i < value.length(); i++) {
      char character = value.charAt(i)
      if (Character.isSurrogate(character)) {
        if (Character.isHighSurrogate(character) && i + 1 < value.length()
            && Character.isLowSurrogate(value.charAt(i + 1))) {
          bytes += 4
          i++
        } else {
          // JSON encoders can escape an unpaired UTF-16 surrogate as six ASCII bytes.
          bytes += 6
        }
      } else if (character < 32 || character == 0x2028 || character == 0x2029 || '<>&=\''.indexOf(character as int) >= 0) {
        bytes += 6
      } else if (character == 34 || character == 92) {
        bytes += 2
      } else {
        bytes += character < 128 ? 1 : (character < 2048 ? 2 : 3)
      }
    }
    bytes
  }

  @PackageScope
  static String formatInsertId(TableId tableId, int rowOffset, String operationSalt) {
    String identity = JsonOutput.toJson([tableId.project, tableId.dataset, tableId.table, rowOffset, operationSalt])
    "v2:${MessageDigest.getInstance('SHA-256').digest(identity.getBytes(StandardCharsets.UTF_8)).encodeHex()}"
  }

  @PackageScope
  String createOperationSalt() {
    UUID.randomUUID().toString()
  }

  /**
   * Converts a matrix row to a map suitable for InsertAll API.
   *
   * @param row the row data
   * @param columnNames the column names
   * @return a map with normalized values used by both insert APIs
   */
  @PackageScope
  static Map<String, Object> convertRowForInsertAll(Row row, List<String> columnNames) {
    Map<String, Object> content = [:]

    for (String name : columnNames) {
      content.put(name, normalizeValue(row[name]))
    }

    return content
  }

  /**
   * Builds error details from an InsertAllResponse.
   *
   * @param response the response containing errors
   * @return formatted error details string
   */
  private static String buildInsertAllErrorDetails(InsertAllResponse response, int batchStartOffset) {
    return response.getInsertErrors().collect { Map.Entry<Long, List<BigQueryError>> entry ->
      String rowErrors = entry.value*.message.join(', ')
      "Row ${batchStartOffset + entry.getKey()}: ${rowErrors}"
    }.join(NEWLINE)
  }

  private static void validateBinaryValues(Matrix matrix) throws BqException {
    matrix.columns().each { column ->
      column.eachWithIndex { Object value, int rowIndex ->
        if (value instanceof Byte[]) {
          try {
            validateBinaryValue(value)
          } catch (BqException e) {
            throw new BqException("Invalid Byte[] in column '${column.name}' at row ${rowIndex} (zero-based): ${e.message}", e)
          }
        }
      }
    }
  }

  private static void validateBinaryValue(Byte[] value) throws BqException {
    if (value.any { it == null }) {
      throw new BqException('Byte[] values cannot contain null elements')
    }
  }

  @PackageScope
  static Object normalizeValue(Object value) {
    if (value instanceof Double && !Double.isFinite(value)) {
      return value.isNaN() ? 'NaN' : (value > 0 ? 'Infinity' : '-Infinity')
    }
    if (value instanceof Float && !Float.isFinite(value)) {
      return value.isNaN() ? 'NaN' : (value > 0 ? 'Infinity' : '-Infinity')
    }
    if (needsConversion(value)) {
      return sanitizeString(convertObjectValue(value))
    }
    if (value instanceof Byte[]) {
      validateBinaryValue(value)
      return value as byte[]
    }
    if (value == null || value instanceof Number || value instanceof Boolean || value instanceof byte[]) {
      return value
    }
    if (value instanceof CharSequence) {
      return sanitizeString(value.toString())
    }
    if (value instanceof Enum) {
      return ((Enum) value).name()
    }
    if (value instanceof List || value instanceof Map) {
      return JsonOutput.toJson(value)
    }
    sanitizeString(String.valueOf(value))
  }

  /**
   * Checks if a value requires conversion before insertion into BigQuery.
   *
   * <p>BigQuery's JSON insert API requires certain types to be converted to strings
   * in specific formats. This method identifies values that need such conversion.</p>
   *
   * <h3>Types requiring conversion:</h3>
   * <ul>
   *   <li>{@link BigDecimal} - to avoid scientific notation</li>
   *   <li>{@link BigInteger} - to string representation</li>
   *   <li>{@link java.sql.Time} - to HH:mm:ss[.SSSSSS] format</li>
   *   <li>{@link LocalDateTime} - to yyyy-MM-dd'T'HH:mm:ss.SSSSSS format</li>
   *   <li>{@link LocalTime} - to HH:mm:ss[.SSSSSS] format</li>
   *   <li>{@link Instant} - to ISO-8601 format</li>
   *   <li>{@link Timestamp} - to ISO-8601 format</li>
   *   <li>{@link ZonedDateTime} - to ISO-8601 format with timezone</li>
   *   <li>{@link Date} - to yyyy-MM-dd format</li>
   *   <li>{@link LocalDate} - to yyyy-MM-dd format</li>
   * </ul>
   *
   * @param orgVal the value to check
   * @return true if the value requires conversion via {@link #convertObjectValue}
   * @see #convertObjectValue
   */
  static boolean needsConversion(Object orgVal) {
    return orgVal instanceof BigDecimal
        || orgVal instanceof BigInteger
        || orgVal instanceof Time
        || orgVal instanceof LocalDateTime
        || orgVal instanceof LocalTime
        || orgVal instanceof Instant
        || orgVal instanceof Timestamp
        || orgVal instanceof ZonedDateTime
        || orgVal instanceof Date
        || orgVal instanceof LocalDate
  }

  /**
   * Converts a Java object to a string format suitable for BigQuery JSON insertion.
   *
   * <p>BigQuery's JSON API requires specific string formats for certain data types.
   * This method performs the necessary conversions:</p>
   *
   * <h3>Type Conversion Rules:</h3>
   * <table border="1">
   *   <tr><th>Java Type</th><th>Output Format</th><th>Example</th></tr>
   *   <tr><td>BigDecimal</td><td>Plain string (no scientific notation)</td><td>"123456.789"</td></tr>
   *   <tr><td>BigInteger</td><td>String representation</td><td>"123456789"</td></tr>
   *   <tr><td>LocalDate</td><td>yyyy-MM-dd</td><td>"2024-01-15"</td></tr>
   *   <tr><td>LocalDateTime</td><td>yyyy-MM-dd'T'HH:mm:ss.SSSSSS</td><td>"2024-01-15T10:30:00.000000"</td></tr>
   *   <tr><td>LocalTime</td><td>HH:mm:ss[.SSSSSS]</td><td>"10:30:00.123456"</td></tr>
   *   <tr><td>Timestamp</td><td>ISO-8601 instant</td><td>"2024-01-15T10:30:00Z"</td></tr>
   *   <tr><td>ZonedDateTime</td><td>ISO-8601 with zone</td><td>"2024-01-15T10:30:00+01:00[Europe/Paris]"</td></tr>
   *   <tr><td>Time (SQL)</td><td>HH:mm:ss[.SSSSSS]</td><td>"10:30:00"</td></tr>
   *   <tr><td>Date (java.util)</td><td>yyyy-MM-dd</td><td>"2024-01-15"</td></tr>
   *   <tr><td>Other</td><td>String.valueOf()</td><td>varies</td></tr>
   * </table>
   *
   * <p><b>Note:</b> Time values are truncated to microsecond precision as BigQuery
   * does not support nanoseconds.</p>
   *
   * @param orgVal the value to convert
   * @return string representation suitable for BigQuery JSON insertion
   * @see #needsConversion
   */
  static String convertObjectValue(Object orgVal) {
    if (orgVal instanceof BigDecimal) {
      BigDecimal val = (BigDecimal) orgVal
      // toPlainString() is crucial to avoid scientific notation
      return val.toPlainString()
    }
    if (orgVal instanceof BigInteger) {
      BigInteger val = (BigInteger) orgVal
      return val.toString()
    }
    if (orgVal instanceof LocalDate) {
      LocalDate date = (LocalDate) orgVal
      return date.format(BQ_DATE_FORMATTER)
    }
    if (orgVal instanceof LocalDateTime) {
      LocalDateTime date = (LocalDateTime) orgVal
      return date.format(BQ_DATE_TIME_FORMATTER)
    }
    if (orgVal instanceof Instant) {
      Instant instant = (Instant) orgVal
      return instant.toString()
    }
    if (orgVal instanceof Timestamp) {
      Timestamp ts = (Timestamp) orgVal
      return ts.toInstant().toString()
    }
    if (orgVal instanceof ZonedDateTime) {
      ZonedDateTime ts = (ZonedDateTime) orgVal
      return ts.format(DateTimeFormatter.ISO_ZONED_DATE_TIME)
    }
    if (orgVal instanceof LocalTime) {
      LocalTime t = ((LocalTime) orgVal).truncatedTo(ChronoUnit.MICROS)
      return BQ_TIME_FORMATTER.format(t)
    }
    // Time is a subclass of Date so must come before Date
    if (orgVal instanceof Time) {
      Time t = (Time) orgVal
      LocalTime lt = t.toLocalTime().truncatedTo(ChronoUnit.MICROS)
      return BQ_TIME_FORMATTER.format(lt)
    }
    if (orgVal instanceof java.sql.Date) {
      return orgVal.toLocalDate().format(BQ_DATE_FORMATTER)
    }
    if (orgVal instanceof Date) {
      Date date = (Date) orgVal
      return BQ_LEGACY_DATE_FORMATTER.format(date.toInstant())
    }
    String.valueOf(orgVal)
  }

  /**
   * Inserts data from a Matrix into a BigQuery table with explicit project ID.
   *
   * <p>The table must already exist. Use {@link #saveToBigQuery} for automatic table creation.</p>
   *
   * @param matrix the Matrix containing data to insert (matrixName must match table name)
   * @param dataSet the BigQuery dataset name
   * @param projectId the Google Cloud project ID
   * @return load statistics from the insert operation
   * @throws BqException if the insert fails
   * @deprecated use {@link #insertRows(Matrix, String, String, boolean)}. This method returns null
   * after a successful InsertAll write because that API has no load statistics.
   * @see #insertRows(Matrix, String, String, boolean)
   */
  @Deprecated
  JobStatistics.LoadStatistics insert(Matrix matrix, String dataSet, String projectId, boolean append = false) throws BqException {
    insertRows(matrix, dataSet, projectId, append).loadStatistics
  }

  /**
   * Converts a BigQuery TableResult to a Matrix.
   *
   * <p>This method handles type conversion from BigQuery types to Java types using
   * {@link TypeMapper#convertType} and {@link TypeMapper#convertFieldValue}.</p>
   *
   * @param result the BigQuery query result
   * @return a Matrix containing the query results with appropriate Java types
   * @see TypeMapper#convertType
   * @see TypeMapper#convertFieldValue
   */
  static Matrix convertToMatrix(TableResult result) {
    Schema schema = result.getSchema()
    List<String> colNames = []
    List<Field> fields = []
    schema.fields.each {
      colNames << it.name
      fields << it
    }

    List<List> rows = []
    List<Object> row
    for (FieldValueList fvl : result.iterateAll()) {
      row = []
      int i = 0
      for (FieldValue fv : fvl.iterator()) {
        row << convertFieldValue(fv, fields[i++])
      }
      rows << row
    }
    Matrix.builder()
        .rows(rows)
        .types(fields.collect { convertType(it) })
        .columnNames(colNames)
        .build()
  }

  /**
   * Lists all dataset names in the current project.
   *
   * @return list of dataset names, empty list if none exist
   * @throws BqException if the API call fails
   */
  List<String> getDatasets() throws BqException {
    try {
      Page<Dataset> datasets = bigQuery.listDatasets(projectId, DatasetListOption.pageSize(DEFAULT_PAGE_SIZE))
      if (datasets == null) {
        log.debug("Project ${projectId} does not contain any datasets")
        return []
      }
      return datasets
          .iterateAll()
          .collect {
            it.getDatasetId().dataset
          }
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Lists all Google Cloud projects accessible with current credentials.
   *
   * <p>Requires the Resource Manager API to be enabled and appropriate IAM permissions.</p>
   *
   * @return list of Project objects
   * @throws BqException if the API call fails
   */
  List<Project> getProjects() throws BqException {
    try {
      ProjectsSettings projectsSettings = createProjectsSettings()
      ProjectsClient.create(projectsSettings).withCloseable { ProjectsClient pc ->
        return pc.searchProjects('').iterateAll().collect()
      }
    } catch (Exception e) {
      throw new BqException(e)
    }
  }

  @PackageScope
  ProjectsSettings createProjectsSettings() {
    ProjectsSettings.Builder projectsSettingsBuilder = ProjectsSettings.newBuilder()
    if (credentials != null) {
      projectsSettingsBuilder.setCredentialsProvider(FixedCredentialsProvider.create(credentials))
    }
    projectsSettingsBuilder.build()
  }

  /**
   * Lists all table names in a dataset.
   *
   * @param datasetName the dataset to list tables from
   * @return list of table names
   * @throws BqException if the API call fails or dataset doesn't exist
   */
  List<String> getTableNames(String datasetName) throws BqException {
    try {
      Page<Table> tables = bigQuery.listTables(datasetId(datasetName), TableListOption.pageSize(DEFAULT_PAGE_SIZE))
      return tables.iterateAll().collect {
        it.tableId.table
      }
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Retrieves column metadata for a table from INFORMATION_SCHEMA.
   *
   * <p>Returns column information including name, data type, nullability, and ordinal position.</p>
   *
   * @param datasetName the dataset containing the table
   * @param tableName the table name
   * @return Matrix containing column metadata from INFORMATION_SCHEMA.COLUMNS
   * @throws BqException if the query fails
   */
  Matrix getTableInfo(String datasetName, String tableName) throws BqException {
    query(createTableInfoQueryConfiguration(datasetName, tableName))
  }

  @PackageScope
  DatasetId datasetId(String datasetName) {
    DatasetId.of(projectId, datasetName)
  }

  @PackageScope
  TableId tableId(String datasetName, String tableName) {
    TableId.of(projectId, datasetName, tableName)
  }

  @PackageScope
  static TableId tableId(String projectId, String datasetName, String tableName) {
    TableId.of(projectId, datasetName, tableName)
  }

  @PackageScope
  static String validateMatrixName(String matrixName) {
    String name = matrixName?.trim()
    if (!name) {
      throw new IllegalArgumentException('Matrix matrixName cannot be null or blank when saving to BigQuery')
    }
    name
  }

  @PackageScope
  static String validateSaveDatasetName(String datasetName) {
    String name = datasetName?.trim()
    if (!name) {
      throw new IllegalArgumentException('Dataset name cannot be null or blank when saving to BigQuery')
    }
    name
  }

  @PackageScope
  static QueryJobConfiguration createTableInfoQueryConfiguration(String datasetName, String tableName) {
    String safeDatasetName = validateDatasetIdentifier(datasetName)
    String safeTableName = validateTableName(tableName)
    QueryJobConfiguration.newBuilder("""
      select *
      from `${safeDatasetName}.INFORMATION_SCHEMA.COLUMNS`
      where table_name = @tableName
      """.stripIndent())
        .addNamedParameter('tableName', QueryParameterValue.string(safeTableName))
        .setUseLegacySql(false)
        .build()
  }

  @PackageScope
  static String validateDatasetIdentifier(String datasetName) {
    String identifier = datasetName?.trim()
    if (!identifier) {
      throw new IllegalArgumentException('Dataset name cannot be null or blank')
    }
    if (identifier.length() > MAX_DATASET_NAME_LENGTH) {
      throw new IllegalArgumentException("Dataset name '$datasetName' exceeds BigQuery's 1024 character limit")
    }
    if (!(identifier ==~ /[A-Za-z0-9_]+/)) {
      throw new IllegalArgumentException("Dataset name '$datasetName' contains invalid characters. Only letters, digits, and underscores are allowed")
    }
    identifier
  }

  @PackageScope
  static String validateTableName(String tableName) {
    String name = tableName?.trim()
    if (!name) {
      throw new IllegalArgumentException('Table name cannot be null or blank')
    }
    // The table name is bound as a query parameter, not interpolated as an identifier,
    // so blank/null validation is sufficient here for safety. Identifier validation is
    // only required for datasetName because INFORMATION_SCHEMA requires inline identifiers.
    name
  }

  /**
   * Retrieves a Dataset object for the specified dataset name.
   *
   * @param datasetName the dataset name
   * @return the Dataset object, or null if not found
   * @throws BqException if the API call fails
   */
  Dataset getDataset(String datasetName) throws BqException {
    try {
      bigQuery.getDataset(datasetId(datasetName))
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Retrieves a Dataset.Builder for modifying an existing dataset.
   *
   * <p>Use this to update dataset properties like description, labels, or access controls.</p>
   *
   * @param datasetName the dataset name
   * @return Dataset.Builder for the specified dataset
   * @throws BqException if the dataset doesn't exist or API call fails
   * @see #updateDataset
   */
  Dataset.Builder getDatasetBuilder(String datasetName) throws BqException {
    Dataset dataset = getDataset(datasetName)
    if (dataset == null) {
      throw new BqException("Dataset ${projectId}:${datasetName} does not exist")
    }
    dataset.toBuilder()
  }

  /**
   * Creates a new dataset or returns existing one if it already exists.
   *
   * <p>This method is idempotent - calling it multiple times with the same dataset name
   * will not cause errors.</p>
   *
   * @param datasetName the name for the new dataset
   * @param description optional description for the dataset (null for no description)
   * @return the created or existing Dataset
   * @throws BqException if creation fails (other than already existing)
   */
  Dataset createDataset(String datasetName, String description = null) throws BqException {
    try {
      DatasetId datasetId = datasetId(datasetName)
      Dataset dataset = bigQuery.getDataset(datasetId)
      if (dataset != null) {
        log.debug("Dataset $datasetName already exists")
        return dataset
      }
      DatasetInfo.Builder builder = DatasetInfo.newBuilder(datasetId)
      if (description != null) {
        builder.setDescription(description)
      }
      DatasetInfo datasetInfo = builder.build()
      Dataset ds = bigQuery.create(datasetInfo)
      String newDatasetName = ds.getDatasetId().getDataset()
      log.info("$newDatasetName created successfully")
      ds
    } catch (BigQueryException e) {
      throw new BqException("Dataset was not created: ${e.message}", e)
    }
  }

  /**
   * Updates an existing dataset with modified properties.
   *
   * <p>Obtain a builder using {@link #getDatasetBuilder}, modify properties, then call this method.</p>
   *
   * @param ds the Dataset.Builder with updated properties
   * @return the updated Dataset
   * @throws BqException if the update fails
   * @see #getDatasetBuilder
   */
  Dataset updateDataset(Dataset.Builder ds) throws BqException {
    try {
      bigQuery.update(ds.build())
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Creates a BigQuery Schema from a Matrix structure.
   *
   * <p>Maps Matrix column types to BigQuery types using {@link TypeMapper#toStandardSqlType}.
   * All fields are created as NULLABLE by default.</p>
   *
   * @param matrix the Matrix to generate schema from
   * @return BigQuery Schema matching the Matrix structure
   * @see TypeMapper#toStandardSqlType
   */
  static Schema createSchema(Matrix matrix) {
    List<Field> fields = []
    matrix.columns().each { c ->
      fields << Field.of(c.name, toStandardSqlType(c.type))
    }
    Schema.of(fields as Field[])
  }

  /**
   * Deletes a dataset and all its contents.
   *
   * <p><b>Warning:</b> This permanently deletes the dataset and ALL tables within it.
   * This operation cannot be undone.</p>
   *
   * @param datasetName the dataset to delete
   * @return true if deleted, false if dataset was not found
   * @throws BqException if the deletion fails
   */
  boolean dropDataset(String datasetName) throws BqException {
    try {
      boolean success = bigQuery.delete(datasetId(datasetName), DatasetDeleteOption.deleteContents())
      if (success) {
        log.info("Dataset $datasetName deleted successfully")
      } else {
        log.warn("Dataset $datasetName was not found")
      }
      return success
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Deletes a table from a dataset.
   *
   * <p>Convenience method that uses the Matrix's matrixName as the table name.</p>
   *
   * @param datasetName the dataset containing the table
   * @param matrix the Matrix whose matrixName identifies the table to delete
   * @return true if deleted, false if table was not found
   * @throws BqException if the deletion fails
   */
  boolean dropTable(String datasetName, Matrix matrix) throws BqException {
    dropTable(datasetName, matrix.matrixName)
  }

  /**
   * Deletes a table from a dataset.
   *
   * <p><b>Warning:</b> This permanently deletes the table and all its data.
   * This operation cannot be undone.</p>
   *
   * @param datasetName the dataset containing the table
   * @param tableName the table to delete
   * @return true if deleted, false if table was not found
   * @throws BqException if the deletion fails
   */
  boolean dropTable(String datasetName, String tableName) throws BqException {
    try {
      boolean success = bigQuery.delete(tableId(datasetName, tableName))
      if (success) {
        log.info("Table $datasetName.$tableName deleted successfully")
      } else {
        log.warn("Table $datasetName.$tableName was not found")
      }
      return success
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Checks if a dataset exists.
   *
   * @param datasetName the dataset name to check
   * @return true if the dataset exists, false otherwise
   * @throws BqException if the API call fails
   */
  boolean datasetExist(String datasetName) throws BqException {
    try {
      Dataset dataset = bigQuery.getDataset(datasetId(datasetName))
      return dataset != null
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Checks if a table exists in a dataset.
   *
   * @param datasetName the dataset name
   * @param tableName the table name to check
   * @return true if the table exists, false otherwise
   * @throws BqException if the API call fails
   */
  boolean tableExist(String datasetName, String tableName) throws BqException {
    try {
      Table table = bigQuery.getTable(tableId(datasetName, tableName))
      return table != null && table.exists()
    } catch (BigQueryException e) {
      throw new BqException(e)
    }
  }

  /**
   * Converts an input value to a string for JSON insertion without mutating its content.
   *
   * <p>Both write paths ultimately serialize through JSON. Jackson already escapes valid JSON
   * control characters such as tabs, newlines, carriage returns, and NUL, so stripping broad
   * Unicode categories here caused avoidable data corruption. This method is kept as the shared
   * coercion point for string-like values and intentionally preserves the original text.</p>
   *
   * @param input the object to convert (toString() is called)
   * @return the original string content, or null if input is null
   */
  static String sanitizeString(Object input) {
    input?.toString()
  }

}
