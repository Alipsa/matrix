package se.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.*
import static org.mockito.Mockito.*

import groovy.transform.CompileStatic

import com.google.cloud.PageImpl
import com.google.cloud.bigquery.*
import org.junit.jupiter.api.Test

/** Counts use SDK metadata, including paginated script children, without resubmitting SQL. */
class ExecutionCountTest {

  @Test
  void synchronousCountsDoNotWrap() {
    BigQuery staticService = mock(BigQuery)
    Job staticJob = job('static-select', 'SELECT', null)
    stubCountResults(staticService, staticJob.jobId, 1L)
    stubCreate(staticService, staticJob)
    staticOverloads(new Bq(staticService, 'test-project'))
    [0L, Integer.MAX_VALUE as long, 2_147_483_648L, 3_000_000_000L].each { long count ->
      BigQuery service = mock(BigQuery)
      Job select = job('select', 'SELECT', null)
      stubCountResults(service, select.jobId, count)
      stubCreate(service, select)
      Bq bq = new Bq(service, 'test-project')
      assertEquals(count, bq.executeLarge('SELECT value'))
      if (count <= Integer.MAX_VALUE) {
        assertEquals(count, bq.execute('SELECT value', false))
      } else {
        BqException failure = assertThrows(BqException) { bq.execute('SELECT value', false) }
        assertTrue(failure.message.contains('executeLarge'))
        assertTrue(failure.message.contains('completed'))
      }
    }
  }

  @Test
  void asyncSelectCountsAndMissingMetadataAreExplicit() {
    BigQuery service = mock(BigQuery)
    Job select = job('select', 'SELECT', null)
    QueryResponse result = stubCountResults(service, select.jobId, 0L)
    stubCreate(service, select)
    Bq bq = new Bq(service, 'test-project', true)
    [0L, Integer.MAX_VALUE as long, 2_147_483_648L, 3_000_000_000L].each { long count ->
      when(result.totalRows).thenReturn(count)
      assertEquals(count, bq.executeLarge('SELECT value'))
      if (count <= Integer.MAX_VALUE) {
        assertEquals(count, bq.execute('SELECT value'))
      } else {
        assertThrows(BqException) { bq.execute('SELECT value') }
      }
    }
    Job missing = job('finished-query', 'SELECT', null)
    when(missing.statistics).thenReturn(null)
    stubCreate(service, missing)
    BqException failure = assertThrows(BqException) {
      new Bq(service, 'test-project').executeLarge('SELECT value')
    }
    assertTrue(failure.message.contains('finished-query'))
    assertTrue(failure.message.contains('SQL completed'))
  }

  @Test
  void asyncDmlSumsAllEffectsAndChecksLongOverflow() {
    BigQuery service = mock(BigQuery)
    Job job = job('dml', 'MERGE', null)
    DmlStats dml = DmlStats.newBuilder().setInsertedRowCount(1_000_000_000L)
        .setUpdatedRowCount(1_000_000_000L).setDeletedRowCount(1_000_000_000L).build()
    when(job.statistics.dmlStats).thenReturn(dml)
    stubCreate(service, job)
    Bq bq = new Bq(service, 'test-project', true)
    assertEquals(3_000_000_000L, bq.executeLarge('MERGE values'))
    assertThrows(BqException) { bq.execute('MERGE values') }
    when(job.statistics.dmlStats).thenReturn(DmlStats.newBuilder().setInsertedRowCount(Long.MAX_VALUE)
        .setUpdatedRowCount(1L).build())
    assertThrows(BqException) { bq.executeLarge('MERGE values') }
  }

  @Test
  void scriptsCountOnlyLeafDmlAcrossPagesAndNestedJobs() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      Job parent = job('parent', 'SCRIPT', null)
      Job nested = job('nested', 'SCRIPT', null)
      List<Job> firstPage = [job('update', 'UPDATE', 3L), job('ddl', 'CREATE_TABLE_AS_SELECT', null)]
      List<Job> secondPage = [nested, job('select', 'SELECT', null)]
      List<Job> leaves = [job('delete', 'DELETE', 1L), job('zero', 'INSERT', 0L)]
      // iterateAll deliberately crosses a real PageImpl page boundary.
      def last = new PageImpl(null, null, secondPage)
      def first = new PageImpl({ last } as PageImpl.NextPageFetcher, 'next', firstPage)
      when(service.listJobs(BigQuery.JobListOption.parentJobId('parent'))).thenReturn(first)
      when(service.listJobs(BigQuery.JobListOption.parentJobId('nested'))).thenReturn(new PageImpl(null, null, leaves))
      ([parent] + firstPage + secondPage + leaves).each { Job j -> when(service.getJob(j.jobId)).thenReturn(j) }
      Bq bq = scriptClient(service, parent, async)
      assertEquals(4L, bq.executeLarge('script'))
      assertEquals(4, bq.execute('script'))
      verifyCreate(service, 2)
      verifyQuery(service, 0)
    }
  }

  @Test
  void handledStatementErrorsContributeZeroInBothModes() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      Job parent = job('handled-parent', 'SCRIPT', null)
      Job failedInsert = job('failed-insert', 'INSERT', null)
      Job update = job('handler-update', 'UPDATE', 2L)
      when(failedInsert.status.error).thenReturn(new BigQueryError('invalidQuery', null, 'handled error'))
      when(service.listJobs(BigQuery.JobListOption.parentJobId('handled-parent')))
          .thenReturn(new PageImpl(null, null, [failedInsert, update]))
      [parent, failedInsert, update].each { Job child -> when(service.getJob(child.jobId)).thenReturn(child) }
      Bq bq = scriptClient(service, parent, async)

      assertEquals(2L, bq.executeLarge('handled script'))
      assertEquals(2, bq.execute('handled script'))
      when(failedInsert.status.state).thenReturn(JobStatus.State.RUNNING)
      assertThrows(BqException) { bq.executeLarge('handled script') }
      when(failedInsert.status.state).thenReturn(JobStatus.State.DONE)
      when(failedInsert.statistics).thenReturn(null)
      assertThrows(BqException) { bq.executeLarge('handled script') }
      when(service.getJob(failedInsert.jobId)).thenReturn(null)
      assertThrows(BqException) { bq.executeLarge('handled script') }
    }
  }

  @Test
  void handledNestedScriptFailureRetainsItsEarlierDmlEffects() {
    BigQuery service = mock(BigQuery)
    Job parent = job('root', 'SCRIPT', null)
    Job nested = job('failed-nested', 'SCRIPT', null)
    Job update = job('earlier-update', 'UPDATE', 1L)
    Job failedInsert = job('failed-leaf', 'INSERT', null)
    Job handlerUpdate = job('handler', 'UPDATE', 2L)
    when(nested.status.error).thenReturn(new BigQueryError('invalidQuery', null, 'caught nested failure'))
    when(failedInsert.status.error).thenReturn(new BigQueryError('invalidQuery', null, 'caught leaf failure'))
    when(service.listJobs(BigQuery.JobListOption.parentJobId('root')))
        .thenReturn(new PageImpl(null, null, [nested, handlerUpdate]))
    when(service.listJobs(BigQuery.JobListOption.parentJobId('failed-nested')))
        .thenReturn(new PageImpl(null, null, [update, failedInsert]))
    [parent, nested, update, failedInsert, handlerUpdate].each { Job child ->
      when(service.getJob(child.jobId)).thenReturn(child)
    }
    stubCreate(service, parent)
    Bq bq = new Bq(service, 'test-project', true)
    assertEquals(3L, bq.executeLarge('handled nested script'))
    when(parent.status.error).thenReturn(new BigQueryError('invalidQuery', null, 'uncaught root failure'))
    assertThrows(BqException) { bq.executeLarge('unhandled script') }
  }

  @Test
  void unavailableOrOverflowingScriptCountsFailExplicitly() {
    BigQuery service = mock(BigQuery)
    Job parent = job('parent', 'SCRIPT', null)
    stubCreate(service, parent)
    Bq bq = new Bq(service, 'test-project', true)
    when(service.listJobs(BigQuery.JobListOption.parentJobId('parent'))).thenReturn(new PageImpl(null, null, []))
    assertTrue(assertThrows(BqException) { bq.executeLarge('script') }.message.contains('parent'))
    Job missing = job('missing', 'UPDATE', null)
    when(service.listJobs(BigQuery.JobListOption.parentJobId('parent'))).thenReturn(new PageImpl(null, null, [missing]))
    when(service.getJob(missing.jobId)).thenReturn(missing)
    assertThrows(BqException) { bq.executeLarge('script') }
    Job metadataMissing = job('metadata-missing', 'SELECT', null)
    when(metadataMissing.statistics).thenReturn(null)
    when(service.getJob(metadataMissing.jobId)).thenReturn(metadataMissing)
    when(service.listJobs(BigQuery.JobListOption.parentJobId('parent'))).thenReturn(new PageImpl(null, null, [metadataMissing]))
    assertTrue(assertThrows(BqException) { bq.executeLarge('script') }.message.contains('metadata-missing'))
    List<Job> large = [job('a', 'UPDATE', Long.MAX_VALUE), job('b', 'DELETE', 1L)]
    large.each { Job j -> when(service.getJob(j.jobId)).thenReturn(j) }
    when(service.listJobs(BigQuery.JobListOption.parentJobId('parent'))).thenReturn(new PageImpl(null, null, large))
    assertThrows(BqException) { bq.executeLarge('script') }
    when(service.listJobs(BigQuery.JobListOption.parentJobId('parent'))).thenThrow(new BigQueryException(403, 'denied'))
    BqException failure = assertThrows(BqException) { bq.executeLarge('script') }
    assertTrue(failure.message.contains('SQL completed'))
    assertTrue(failure.message.contains('parent'))
  }

  @Test
  void synchronousDmlUsesTheSameMetadataCountsAsAsync() {
    BigQuery service = mock(BigQuery)
    Job dml = job('sync-dml', 'MERGE', null)
    when(dml.statistics.dmlStats).thenReturn(DmlStats.newBuilder().setInsertedRowCount(2L)
        .setUpdatedRowCount(3L).setDeletedRowCount(4L).build())
    when(service.getJob(dml.jobId)).thenReturn(dml)
    Bq bq = scriptClient(service, dml, false)
    assertEquals(9L, bq.executeLarge('MERGE values'))
    assertEquals(9, bq.execute('MERGE values'))
  }

  @Test
  @CompileStatic
  void sdkQueryErrorsReportUncertainExecutionOutcome() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      Job accepted = job('accepted-job', 'UPDATE', 1L)
      stubCreate(service, accepted)
      when(accepted.waitFor()).thenThrow(new BigQueryException(503, 'wait failed'))
      BqException failure = assertThrows(BqException) {
        new Bq(service, 'test-project', async).executeLarge('UPDATE values')
      }
      assertTrue(failure.message.contains('SQL may still complete'))
      assertTrue(failure.message.contains('do not retry statements with side effects blindly'))
      assertInstanceOf(BigQueryException, failure.cause)
    }
  }

  @Test
  void interruptedQueryWaitsPreserveCauseAndWarnAgainstRetries() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      InterruptedException interruption = new InterruptedException('wait interrupted')
      Job parent = job('interrupted-parent', 'SCRIPT', null)
      stubCreate(service, parent)
      when(parent.waitFor()).thenThrow(interruption)
      try {
        BqException failure = assertThrows(BqException) {
          new Bq(service, 'test-project', async).executeLarge('UPDATE values')
        }
        assertSame(interruption, failure.cause)
        assertTrue(Thread.currentThread().isInterrupted())
        assertTrue(failure.message.contains('SQL may still complete'))
        assertTrue(failure.message.contains('do not retry statements with side effects blindly'))
      } finally {
        Thread.interrupted()
      }
    }
  }

  @Test
  void confirmedJobErrorsAreDefiniteInBothApisAndModes() {
    [false, true].each { boolean async ->
      [400, 403, 404, 503].each { int code ->
        BigQuery service = mock(BigQuery)
        BigQueryException sdkFailure = new BigQueryException(code, 'SDK query error')
        Job failed = job('confirmed-failure', 'SELECT', null, 'europe-north1')
        when(failed.status.error).thenReturn(new BigQueryError('invalidQuery', null, 'confirmed server failure'))
        stubQueryFailure(service, sdkFailure)
        stubCreate(service, failed)
        when(failed.waitFor()).thenThrow(sdkFailure)
        when(service.getJob(failed.jobId)).thenReturn(failed)
        Bq bq = new Bq(service, 'test-project', async)
        BqException failure = assertThrows(BqException) { bq.executeLarge('SELEC 1') }
        assertTrue(failure.message.startsWith('Query execution failed'))
        assertTrue(failure.message.contains('confirmed server failure'))
        assertTrue(failure.message.contains('europe-north1'))
        assertFalse(failure.message.contains('SQL may still complete'))
        assertSame(sdkFailure, failure.cause)
        failure = assertThrows(BqException) { bq.query('SELEC 1') }
        assertTrue(failure.message.startsWith(async ? 'Query execution failed' : 'Query request failed'))
        assertFalse(failure.message.contains('SQL may still complete'))
        assertFalse(failure.message.contains('do not retry'))
        assertSame(sdkFailure, failure.cause)
        verifyQuery(service, async ? 0 : 1)
        verifyCreate(service, async ? 2 : 1)
        verify(service, times(async ? 2 : 1)).getJob(failed.jobId)
      }
    }
  }

  @Test
  @CompileStatic
  void rejectedSubmissionsAreDefiniteInBothModes() {
    [false, true].each { boolean async ->
      [400, 401, 403, 404, 503].each { int code ->
        BigQuery service = mock(BigQuery)
        BigQueryException sdkFailure = new BigQueryException(code, 'submission error')
        when(service.create(any(JobInfo))).thenThrow(sdkFailure)
        Bq bq = new Bq(service, 'test-project', async)
        BqException failure = assertThrows(BqException) { bq.executeLarge('UPDATE values') }
        assertSame(sdkFailure, failure.cause)
        if (code == 503) {
          assertTrue(failure.message.contains('Query outcome is unknown'))
          verify(service).getJob(any(JobId))
        } else {
          assertTrue(failure.message.startsWith('Query submission failed'))
          assertFalse(failure.message.contains('SQL may still complete'))
          verify(service, never()).getJob(any(JobId))
        }
        verifyCreate(service, 1)
        verifyQuery(service, 0)
      }
    }
  }

  @Test
  void successfulJobRecoveryCountsDmlWithoutResubmittingOrFetchingResults() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      BigQueryException transientFailure = new BigQueryException(503, 'lost response')
      Job completed = job('completed-dml', 'UPDATE', 7L, 'europe-north1')
      stubCreate(service, completed)
      when(completed.waitFor()).thenThrow(transientFailure)
      when(service.getJob(completed.jobId)).thenReturn(completed)
      assertEquals(7L, new Bq(service, 'test-project', async).executeLarge('UPDATE values'))
      verifyQuery(service, 0)
      verifyCreate(service, 1)
      verify(service).getJob(completed.jobId)
      verify(completed, never()).getQueryResults()
    }
  }

  @Test
  void successfulJobRecoveryReturnsSelectResultsAndSeparatesResultFailures() {
    BigQuery service = mock(BigQuery)
    BigQueryException transientFailure = new BigQueryException(503, 'lost response')
    Job completed = job('completed-select', 'SELECT', null)
    TableResult result = mock(TableResult)
    when(result.schema).thenReturn(Schema.of(Field.of('value', StandardSQLTypeName.STRING)))
    when(result.iterateAll()).thenReturn([])
    when(completed.getQueryResults()).thenReturn(result)
    stubCreate(service, completed)
    when(completed.waitFor()).thenThrow(transientFailure)
    when(service.getJob(completed.jobId)).thenReturn(completed)
    Bq bq = new Bq(service, 'test-project', true)
    assertEquals(0, bq.query('SELECT value').rowCount())
    when(completed.getQueryResults()).thenThrow(new BigQueryException(503, 'results unavailable'))
    BqException failure = assertThrows(BqException) { bq.query('SELECT value') }
    assertTrue(failure.message.contains('Query completed but result retrieval failed'))
    assertFalse(failure.message.contains('SQL may still complete'))
    assertFalse(failure.message.contains('do not retry'))
    verifyQuery(service, 0)
    verifyCreate(service, 2)
  }

  @Test
  void pendingJobsAndLookupFailuresKeepTheOriginalUncertainCause() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      BigQueryException sdkFailure = new BigQueryException(503, 'lost response')
      Job pending = job('pending-query', 'UPDATE', null)
      when(pending.status.state).thenReturn(JobStatus.State.RUNNING)
      stubCreate(service, pending)
      when(pending.waitFor()).thenThrow(sdkFailure)
      stubLookup(service, pending)
      Bq bq = new Bq(service, 'test-project', async)
      BqException failure = assertThrows(BqException) { bq.executeLarge('UPDATE values') }
      assertSame(sdkFailure, failure.cause)
      assertTrue(failure.message.contains('Query outcome is unknown'))
      BigQueryException lookupFailure = new BigQueryException(403, 'metadata denied')
      stubLookupFailure(service, lookupFailure)
      failure = assertThrows(BqException) { bq.executeLarge('UPDATE values') }
      assertSame(sdkFailure, failure.cause)
      assertTrue(failure.message.contains('Query outcome is unknown'))
      assertEquals([lookupFailure], failure.cause.suppressed as List)
    }
  }

  @Test
  @CompileStatic
  void submissionRecoveryUsesConfiguredLocationAndUniqueJobIdsInBothModes() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      when(service.options).thenReturn(BigQueryOptions.newBuilder().setProjectId('test-project')
          .setLocation('europe-north1').setCredentials(com.google.cloud.NoCredentials.getInstance()).build())
      when(service.create(any(JobInfo))).thenThrow(new BigQueryException(503, 'lost response'))
      Bq bq = new Bq(service, 'test-project', async)
      2.times { assertThrows(BqException) { bq.executeLarge('UPDATE values') } }
      def requests = org.mockito.ArgumentCaptor.forClass(JobInfo)
      verify(service, times(2)).create(requests.capture())
      assertEquals(2, requests.allValues*.jobId*.job.toSet().size())
      requests.allValues.each { JobInfo request ->
        assertEquals('test-project', request.jobId.project)
        assertEquals('europe-north1', request.jobId.location)
        verify(service).getJob(request.jobId)
      }
      verifyQuery(service, 0)
    }
  }

  @Test
  void synchronousReadUsesOnlyTheSdkFastPath() {
    BigQuery service = mock(BigQuery)
    TableResult result = mock(TableResult)
    when(result.schema).thenReturn(Schema.of(Field.of('value', StandardSQLTypeName.STRING)))
    when(result.iterateAll()).thenReturn([])
    stubQuery(service, result)
    assertEquals(0, new Bq(service, 'test-project').query('SELECT value').rowCount())
    verifyQuery(service, 1)
    verifyCreate(service, 0)
    verifyNoMoreInteractions(service)
  }

  @Test
  @CompileStatic
  void selectCountsRequestZeroRowsWithoutDestinationTableDownloads() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      Job select = job('regional-select', 'SELECT', null, 'europe-north1')
      stubCreate(service, select)
      stubCountResults(service, select.jobId, 3_000_000_000L)
      assertEquals(3_000_000_000L, new Bq(service, 'test-project', async).executeLarge('SELECT value'))
      verify(service).getQueryResults(select.jobId, BigQuery.QueryResultsOption.pageSize(0L))
      verify(select, never()).getQueryResults()
    }
  }

  @Test
  void realSdkResponsesRetainCompatibleCountAccessors() {
    [false, true].each { boolean async ->
      [0L, 1L, 3L, 250_000L, 3_000_000_000L].each { long count ->
        BigQuery service = mock(BigQuery)
        Job select = job('real-sdk-response', 'SELECT', null, 'europe-north1')
        stubCreate(service, select)
        stubCountResponse(service, select.jobId, QueryResponseFixture.create(true, count))
        Bq bq = new Bq(service, 'test-project', async)
        assertEquals(count, bq.executeLarge('SELECT value'))
        if (count <= Integer.MAX_VALUE) {
          assertEquals(count, bq.execute('SELECT value'))
        } else {
          assertThrows(BqException) { bq.execute('SELECT value') }
        }
      }
    }
  }

  @Test
  void missingSdkAccessorsAreWrappedWithJobContextAndOriginalCause() {
    List<RuntimeException> failures = [
        new MissingPropertyException('completed', QueryResponse),
        new MissingMethodException('getCompleted', QueryResponse, new Object[0])
    ]
    [false, true].each { boolean async ->
      failures.each { RuntimeException accessorFailure ->
        BigQuery service = mock(BigQuery)
        Job select = job('changed-sdk-response', 'SELECT', null)
        stubCreate(service, select)
        QueryResponse response = stubCountResults(service, select.jobId, 1L)
        when(response.completed).thenThrow(accessorFailure)
        Bq bq = new Bq(service, 'test-project', async)
        [ { bq.executeLarge('SELECT value') }, { bq.execute('SELECT value') } ].each { Closure action ->
          BqException failure = assertThrows(BqException, action)
          assertTrue(failure.message.contains('count is unavailable'))
          assertTrue(failure.message.contains('changed-sdk-response'))
          assertSame(accessorFailure, failure.cause)
        }
      }
    }
  }

  @Test
  void incompleteOrErrorResponsesDoNotBecomeZeroCounts() {
    BigQuery service = mock(BigQuery)
    Job select = job('incomplete-select', 'SELECT', null)
    stubCreate(service, select)
    QueryResponse response = stubCountResults(service, select.jobId, 42L)
    Bq bq = new Bq(service, 'test-project')
    when(response.completed).thenReturn(false)
    assertTrue(assertThrows(BqException) { bq.executeLarge('SELECT value') }.message.contains('count is unavailable'))
    when(response.completed).thenReturn(true)
    when(response.errors).thenReturn(com.google.common.collect.ImmutableList.of(new BigQueryError('backendError', null, 'test error')))
    assertTrue(assertThrows(BqException) { bq.executeLarge('SELECT value') }.message.contains('count is unavailable'))
  }

  @Test
  void scriptsReuseCompleteListedMetadataAndFetchOnlyMissingDetails() {
    BigQuery service = mock(BigQuery)
    Job parent = job('listed-parent', 'SCRIPT', null)
    Job complete = job('listed-update', 'UPDATE', 3L)
    Job partial = job('partial-update', 'UPDATE', null)
    Job detailed = job('partial-update', 'UPDATE', 2L)
    when(service.getJob(partial.jobId)).thenReturn(detailed)
    when(service.listJobs(BigQuery.JobListOption.parentJobId('listed-parent')))
        .thenReturn(new PageImpl(null, null, [complete, partial]))
    stubCreate(service, parent)
    assertEquals(5L, new Bq(service, 'test-project', true).executeLarge('script'))
    verify(service, never()).getJob(complete.jobId)
    verify(service, times(1)).getJob(partial.jobId)
  }

  @Test
  void nonQueryChildStatisticsFailWithJobContext() {
    BigQuery service = mock(BigQuery)
    Job parent = job('query-parent', 'SCRIPT', null)
    Job child = job('non-query-child', 'SELECT', null)
    when(child.statistics).thenReturn(mock(JobStatistics.LoadStatistics))
    when(service.getJob(child.jobId)).thenReturn(child)
    when(service.listJobs(BigQuery.JobListOption.parentJobId('query-parent')))
        .thenReturn(new PageImpl(null, null, [child]))
    stubCreate(service, parent)
    BqException failure = assertThrows(BqException) {
      new Bq(service, 'test-project', true).executeLarge('script')
    }
    assertTrue(failure.message.contains('non-query-child'))
    assertTrue(failure.message.contains('count is unavailable'))
  }

  @Test
  void explicitlyEmptyScriptsReturnZeroButMissingChildrenStillFail() {
    [false, true].each { boolean async ->
      BigQuery service = mock(BigQuery)
      Job parent = job('empty-parent', 'SCRIPT', null)
      when(parent.statistics.numChildJobs).thenReturn(0L)
      when(service.getJob(parent.jobId)).thenReturn(parent)
      when(service.listJobs(BigQuery.JobListOption.parentJobId('empty-parent')))
          .thenReturn(new PageImpl(null, null, []))
      Bq bq = scriptClient(service, parent, async)
      assertEquals(0L, bq.executeLarge('BEGIN END;'))
      assertEquals(0, bq.execute('BEGIN END;'))
      when(parent.statistics.numChildJobs).thenReturn(1L)
      assertThrows(BqException) { bq.executeLarge('script with missing child') }
    }
  }

  private static Bq scriptClient(BigQuery service, Job parent, boolean async) {
    stubCreate(service, parent)
    new Bq(service, 'test-project', async)
  }

  private static QueryResponse stubCountResults(BigQuery service, JobId id, long count) {
    QueryResponse response = mock(QueryResponse)
    when(response.completed).thenReturn(true)
    when(response.totalRows).thenReturn(count)
    stubCountResponse(service, id, response)
    response
  }

  @CompileStatic
  private static void stubCountResponse(BigQuery service, JobId id, QueryResponse response) {
    when(service.getQueryResults(id, BigQuery.QueryResultsOption.pageSize(0L))).thenReturn(response)
  }

  @CompileStatic
  private static void stubLookup(BigQuery service, Job result) {
    when(service.getJob(any(JobId))).thenReturn(result)
  }

  @CompileStatic
  private static void stubLookupFailure(BigQuery service, BigQueryException failure) {
    when(service.getJob(any(JobId))).thenThrow(failure)
  }

  @CompileStatic
  private static void stubQuery(BigQuery service, TableResult result) {
    when(service.query(any(QueryJobConfiguration))).thenReturn(result)
  }

  @CompileStatic
  private static void stubQueryFailure(BigQuery service, Exception failure) {
    when(service.query(any(QueryJobConfiguration))).thenThrow(failure)
  }

  @CompileStatic
  private static void verifyQuery(BigQuery service, int count) {
    verify(service, times(count)).query(any(QueryJobConfiguration))
  }

  @CompileStatic
  private static void stubCreate(BigQuery service, Job job) {
    when(service.create(any(JobInfo))).thenReturn(job)
  }

  @CompileStatic
  private static void verifyCreate(BigQuery service, int count) {
    verify(service, times(count)).create(any(JobInfo))
  }

  @CompileStatic
  private static void staticOverloads(Bq bq) {
    long first = bq.executeLarge('SELECT 1')
    long second = bq.executeLarge('SELECT 1', false)
    int third = bq.execute('SELECT 1')
    int fourth = bq.execute('SELECT 1', false)
    assert first + second + third + fourth >= 0
  }

  private static Job job(String id, String type, Long affected, String location = 'US') {
    Job job = mock(Job)
    JobStatistics.QueryStatistics stats = mock(JobStatistics.QueryStatistics)
    JobStatus status = mock(JobStatus)
    when(job.jobId).thenReturn(JobId.newBuilder().setProject('test-project').setLocation(location).setJob(id).build())
    when(job.statistics).thenReturn(stats)
    when(stats.statementType).thenReturn(JobStatistics.QueryStatistics.StatementType.valueOf(type))
    when(stats.numDmlAffectedRows).thenReturn(affected)
    when(stats.numChildJobs).thenReturn(null)
    when(status.state).thenReturn(JobStatus.State.DONE)
    when(job.status).thenReturn(status)
    when(job.waitFor()).thenReturn(job)
    job
  }
}
