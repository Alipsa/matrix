package se.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue
import static org.mockito.Mockito.doThrow
import static org.mockito.Mockito.mock
import static org.mockito.Mockito.never
import static org.mockito.Mockito.verify
import static org.mockito.Mockito.when

import groovy.transform.CompileDynamic
import groovy.transform.CompileStatic

import com.google.api.gax.core.FixedCredentialsProvider
import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.NoCredentials
import com.google.cloud.bigquery.BigQuery
import com.google.cloud.bigquery.BigQueryError
import com.google.cloud.bigquery.BigQueryException
import com.google.cloud.bigquery.BigQueryOptions
import com.google.cloud.bigquery.Job
import com.google.cloud.bigquery.JobId
import com.google.cloud.bigquery.JobStatistics
import com.google.cloud.bigquery.JobStatus
import com.google.cloud.bigquery.Table
import com.google.cloud.bigquery.TableDataWriteChannel
import com.google.cloud.bigquery.TableId
import com.google.cloud.bigquery.WriteChannelConfiguration
import com.google.cloud.resourcemanager.v3.ProjectsSettings
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix

/**
 * Tests error-handling behavior in the BigQuery client wrapper.
 */
@CompileStatic
class BqErrorHandlingTest {

  @Test
  void sdkWaitFailureUsesTerminalJobStatusWithoutResubmitting() {
    BigQuery service = mock(BigQuery)
    Job waiting = mock(Job)
    Job completed = mock(Job)
    JobStatus status = mock(JobStatus)
    JobId id = JobId.newBuilder().setProject('matrix-project').setLocation('EU').setJob('failed-load').build()
    BigQueryException failure = new BigQueryException(400, 'load failed')
    when(waiting.jobId).thenReturn(id)
    when(waiting.waitFor()).thenThrow(failure)
    when(service.getJob(id)).thenReturn(completed)
    when(completed.status).thenReturn(status)
    when(status.state).thenReturn(JobStatus.State.DONE)
    when(status.error).thenReturn(new BigQueryError('invalid', 'row 1', 'bad input'))
    Bq bq = new Bq(service, 'matrix-project')
    LoadJobFailedException exception = assertThrows(LoadJobFailedException) {
      bq.waitForLoadJobAndGetStats(waiting, TableId.of('analytics', 'events'))
    }
    assertTrue(exception.message.contains('bad input'))
    assertSame(failure, exception.cause)
    when(status.state).thenReturn(JobStatus.State.RUNNING)
    BqException unknown = assertThrows(BqException) {
      bq.waitForLoadJobAndGetStats(waiting, TableId.of('analytics', 'events'))
    }
    assertFalse(unknown instanceof LoadJobFailedException)
    when(service.getJob(id)).thenThrow(new BigQueryException(503, 'unavailable'))
    assertSame(failure, assertThrows(BqException) {
      bq.waitForLoadJobAndGetStats(waiting, TableId.of('analytics', 'events'))
    }.cause)
  }

  @Test
  void flushFailureAbandonsUploadWithoutFinalizingIt() {
    OutputStream output = mock(OutputStream)
    IOException flushFailure = new IOException('flush failed')
    doThrow(flushFailure).when(output).flush()
    LoadFailureClient bq = new LoadFailureClient(fakeBigQueryForWriter(), 'matrix-project',
        new BqException('must not wait for a failed upload'), output)

    BqException exception = assertThrows(BqException) {
      bq.insertViaWriteChannel(sampleMatrix(), Bq.tableId('matrix-project', 'analytics', 'events'), false)
    }

    verify(output, never()).close()
    assertSame(flushFailure, exception.cause)
  }

  @Test
  void rowFailureAfterPartialUploadNeverFinalizesEitherWriteDisposition() {
    [false, true].each { boolean append ->
      [false, true].each { boolean fatal ->
        PendingUploadStream output = new PendingUploadStream()
        LoadFailureClient bq = new LoadFailureClient(fakeBigQueryForWriter(), 'matrix-project',
            new BqException('must not wait for a failed upload'), output)
        Matrix matrix = Matrix.builder().columnNames(['value']).types([Object])
            .rows([['valid' * 10_000], [new FailingValue(fatal)]]).matrixName('events').build()
        Class<? extends Throwable> expectedType = fatal ? AssertionError : BqException

        Throwable exception = assertThrows(expectedType) {
          bq.insertViaWriteChannel(matrix, Bq.tableId('matrix-project', 'analytics', 'events'), append)
        }

        assertTrue(output.size() > 0, 'Non-final chunks were uploaded before the failure')
        assertFalse(output.finalized, 'Failure must not finalize partial data')
        assertEquals('scalar conversion failed', fatal ? exception.message : exception.cause.message)
      }
    }
  }

  @Test
  void successfulSerializationFinalizesTheCompleteUpload() {
    PendingUploadStream output = new PendingUploadStream()
    BqException sentinel = new BqException('waiting reached after finalization')
    LoadFailureClient bq = new LoadFailureClient(fakeBigQueryForWriter(), 'matrix-project', sentinel, output)

    BqException exception = assertThrows(BqException) {
      bq.insertViaWriteChannel(sampleMatrix(), Bq.tableId('matrix-project', 'analytics', 'events'), false)
    }

    assertSame(sentinel, exception)
    assertTrue(output.finalized)
    assertTrue(output.toString('UTF-8').contains('Alice'))
    assertTrue(output.toString('UTF-8').contains('Bob'))
  }

  @Test
  void waitForTableWrapsInterruptedExceptionAndRestoresInterruptStatus() {
    Bq bq = new Bq(fakeBigQueryForWait(), 'matrix-project')

    try {
      Thread.currentThread().interrupt()
      BqException ex = assertThrows(BqException) {
        bq.waitForTable(Bq.tableId('matrix-project', 'analytics', 'events'), 10_000L)
      }

      assertTrue(ex.message.contains('Interrupted while waiting for table'))
      assertTrue(ex.cause instanceof InterruptedException)
      assertTrue(Thread.currentThread().isInterrupted())
    } finally {
      Thread.interrupted()
    }
  }

  @Test
  void writeChannelLoadJobFailuresKeepLoadJobMessage() {
    BqException loadFailure = new BqException('Write-channel load (JSON) failed for matrix-project:analytics.events: schema mismatch')
    LoadFailureClient bq = new LoadFailureClient(fakeBigQueryForWriter(), 'matrix-project', loadFailure)

    BqException ex = assertThrows(BqException) {
      bq.insertViaWriteChannel(sampleMatrix(), Bq.tableId('matrix-project', 'analytics', 'events'), false)
    }

    assertSame(loadFailure, ex)
    assertFalse(ex.message.contains('Error writing value'))
  }

  @Test
  void writeChannelSetupFailuresAreWrappedAsBqException() {
    IllegalStateException setupFailure = new IllegalStateException('stream unavailable')
    SetupFailureClient bq = new SetupFailureClient(fakeBigQueryForWriter(), 'matrix-project', setupFailure)

    BqException ex = assertThrows(BqException) {
      bq.insertViaWriteChannel(sampleMatrix(), Bq.tableId('matrix-project', 'analytics', 'events'), false)
    }

    assertTrue(ex.message.contains('Error opening BigQuery write channel'))
    assertSame(setupFailure, ex.cause)
  }

  @Test
  void missingDatasetHasContextualError() {
    Bq bq = new Bq(fakeBigQueryForMissingDataset(), 'matrix-project')

    BqException ex = assertThrows(BqException) {
      bq.getDatasetBuilder('missing')
    }

    assertEquals('Dataset matrix-project:missing does not exist', ex.message)
  }

  @Test
  void loadJobLifecycleFailuresAreReportedWithContext() {
    TableId tableId = Bq.tableId('matrix-project', 'analytics', 'events')
    Bq bq = new Bq(fakeBigQueryForWriter(), 'matrix-project')
    TableDataWriteChannel writer = mock(TableDataWriteChannel)
    when(writer.getJob()).thenReturn(null)

    BqException missing = assertThrows(BqException) {
      bq.waitForLoadJobAndGetStats(writer, tableId)
    }

    assertEquals("Load job was not created for ${tableId}", missing.message)

    Job deletedJob = mock(Job)
    when(deletedJob.waitFor()).thenReturn(null)
    BqException deleted = assertThrows(BqException) {
      bq.waitForLoadJobAndGetStats(deletedJob, tableId)
    }

    assertEquals("Load job no longer exists for ${tableId}", deleted.message)

    Job completedJob = mock(Job)
    when(completedJob.status).thenReturn(null)
    when(completedJob.statistics).thenReturn(null)
    Job waitingJob = mock(Job)
    when(waitingJob.waitFor()).thenReturn(completedJob)
    BqException missingStatistics = assertThrows(BqException) {
      bq.waitForLoadJobAndGetStats(waitingJob, tableId)
    }

    assertEquals("Unable to determine load-job outcome for ${tableId}", missingStatistics.message)
    when(completedJob.status).thenReturn(mock(JobStatus))
    assertEquals("Load job completed without statistics for ${tableId}", assertThrows(BqException) {
      bq.waitForLoadJobAndGetStats(waitingJob, tableId)
    }.message)
  }

  @Test
  void completedLoadJobFailureUsesThePublicDefiniteOutcomeType() {
    TableId tableId = Bq.tableId('matrix-project', 'analytics', 'events')
    JobStatus status = mock(JobStatus)
    when(status.error).thenReturn(new BigQueryError('invalid', 'name', 'schema mismatch'))
    Job completedJob = mock(Job)
    when(completedJob.status).thenReturn(status)
    Job waitingJob = mock(Job)
    when(waitingJob.waitFor()).thenReturn(completedJob)
    Bq bq = new Bq(fakeBigQueryForWriter(), 'matrix-project')

    LoadJobFailedException exception = assertThrows(LoadJobFailedException) {
      bq.waitForLoadJobAndGetStats(waitingJob, tableId)
    }

    assertTrue(exception.message.contains('schema mismatch'))
  }

  @Test
  void synchronousQueryAndExecuteRestoreTheInterruptFlag() {
    Bq bq = new Bq(fakeBigQueryThatInterrupts(), 'matrix-project')

    try {
      BqException executeFailure = assertThrows(BqException) {
        bq.execute('delete from analytics.events')
      }
      assertTrue(executeFailure.cause instanceof InterruptedException)
      assertTrue(executeFailure.message.contains('SQL may still complete'))
      assertTrue(executeFailure.message.contains('do not retry statements with side effects blindly'))
      assertTrue(Thread.currentThread().isInterrupted())
      Thread.interrupted()

      BqException queryFailure = assertThrows(BqException) {
        bq.query('select * from analytics.events')
      }
      assertTrue(queryFailure.cause instanceof InterruptedException)
      assertTrue(queryFailure.message.contains('SQL may still complete'))
      assertTrue(queryFailure.message.contains('do not retry statements with side effects blindly'))
      assertTrue(Thread.currentThread().isInterrupted())
    } finally {
      Thread.interrupted()
    }
  }

  @Test
  void projectSettingsUseExplicitCredentialsWhenAvailable() {
    GoogleCredentials credentials = GoogleCredentials.create(new AccessToken('token-value', new Date(System.currentTimeMillis() + 60_000L)))
    Bq bq = new Bq(credentials, 'matrix-project')

    ProjectsSettings settings = bq.createProjectsSettings()

    assertSame(credentials, settings.credentialsProvider.credentials)
  }

  @Test
  void projectSettingsDoNotReuseBigQueryOptionsCredentials() {
    GoogleCredentials credentials = GoogleCredentials.create(new AccessToken('token-value', new Date(System.currentTimeMillis() + 60_000L)))
    BigQueryOptions options = BigQueryOptions.newBuilder()
        .setProjectId('matrix-project')
        .setCredentials(credentials)
        .build()
    Bq bq = new Bq(options)

    ProjectsSettings settings = bq.createProjectsSettings()

    assertFalse(settings.credentialsProvider instanceof FixedCredentialsProvider)
  }

  private static Matrix sampleMatrix() {
    Matrix.builder()
        .columnNames(['id', 'name'])
        .rows([
            [1, 'Alice'],
            [2, 'Bob']
        ])
        .types([Integer, String])
        .matrixName('events')
        .build()
  }

  @CompileDynamic
  private static BigQuery fakeBigQueryForWait() {
    BigQueryOptions options = BigQueryOptions.newBuilder()
        .setProjectId('matrix-project')
        .setCredentials(NoCredentials.getInstance())
        .build()
    [
        getOptions: { -> options },
        getTable : { TableId tableId, Object... ignored -> null as Table }
    ] as BigQuery
  }

  @CompileDynamic
  private static BigQuery fakeBigQueryForWriter() {
    BigQueryOptions options = BigQueryOptions.newBuilder()
        .setProjectId('matrix-project')
        .setCredentials(NoCredentials.getInstance())
        .build()
    [
        getOptions: { -> options },
        getDataset: { Object... ignored -> null },
        writer    : { JobId jobId, WriteChannelConfiguration config -> null as TableDataWriteChannel }
    ] as BigQuery
  }

  @CompileDynamic
  private static BigQuery fakeBigQueryForMissingDataset() {
    BigQueryOptions options = BigQueryOptions.newBuilder()
        .setProjectId('matrix-project')
        .setCredentials(NoCredentials.getInstance())
        .build()
    [
        getOptions : { -> options },
        getDataset: { Object... ignored -> null }
    ] as BigQuery
  }

  @CompileDynamic
  private static BigQuery fakeBigQueryThatInterrupts() {
    BigQueryOptions options = BigQueryOptions.newBuilder()
        .setProjectId('matrix-project')
        .setCredentials(NoCredentials.getInstance())
        .build()
    [
        getOptions: { -> options },
        query     : { Object ignored, Object... ignoredOptions -> throw new InterruptedException('test interruption') }
    ] as BigQuery
  }

  private static final class PendingUploadStream extends ByteArrayOutputStream {
    boolean finalized

    @Override
    void close() {
      finalized = true
    }
  }

  private static final class FailingValue {
    private final boolean fatal

    FailingValue(boolean fatal) {
      this.fatal = fatal
    }

    @Override
    String toString() {
      if (fatal) {
        throw new AssertionError('scalar conversion failed')
      }
      throw new IllegalArgumentException('scalar conversion failed')
    }
  }

  @SuppressWarnings('ClassName')
  private static final class LoadFailureClient extends Bq {
    private final BqException loadFailure
    private final OutputStream output

    LoadFailureClient(BigQuery bigQuery, String projectId, BqException loadFailure,
                      OutputStream output = new ByteArrayOutputStream()) {
      super(bigQuery, projectId)
      this.loadFailure = loadFailure
      this.output = output
    }

    @Override
    OutputStream openWriterStream(TableDataWriteChannel writer) {
      output
    }

    @Override
    JobStatistics.LoadStatistics waitForLoadJobAndGetStats(TableDataWriteChannel writer, TableId tableId) throws BqException {
      throw loadFailure
    }
  }

  @SuppressWarnings('ClassName')
  private static final class SetupFailureClient extends Bq {
    private final RuntimeException setupFailure

    SetupFailureClient(BigQuery bigQuery, String projectId, RuntimeException setupFailure) {
      super(bigQuery, projectId)
      this.setupFailure = setupFailure
    }

    @Override
    OutputStream openWriterStream(TableDataWriteChannel writer) {
      throw setupFailure
    }
  }
}
