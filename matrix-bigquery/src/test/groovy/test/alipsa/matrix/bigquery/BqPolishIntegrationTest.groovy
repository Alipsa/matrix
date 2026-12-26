package test.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.*

import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.bigquery.BigQuery
import com.google.cloud.bigquery.BigQueryOptions
import com.google.cloud.bigquery.Job
import com.google.cloud.bigquery.JobStatistics
import com.google.cloud.bigquery.QueryJobConfiguration
import com.google.cloud.bigquery.TableResult
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.bigquery.BqException
import se.alipsa.matrix.bigquery.LoadJobFailedException
import se.alipsa.matrix.core.Matrix

import java.sql.Timestamp
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Regression tests against real BigQuery, confined to an owned temporary dataset. */
@Tag('external')
class BqPolishIntegrationTest {

  private static ExternalBigQueryFixture fixture

  @BeforeAll
  static void setup() {
    fixture = new ExternalBigQueryFixture()
  }

  @AfterAll
  static void cleanup() {
    fixture?.close()
  }

  @Test
  void syntaxAndMissingDatasetFailuresAreDefiniteInBothApisAndModes() {
    String missing = 'matrix_missing_' + UUID.randomUUID().toString().replace('-', '')
    List<String> queries = ['SELEC 1', "SELECT * FROM `${fixture.projectId}.${missing}.missing_table`"]
    [false, true].each { boolean async ->
      Bq bq = new Bq(GoogleCredentials.getApplicationDefault(), fixture.projectId, async)
      queries.each { String sql ->
        [ { bq.executeLarge(sql) }, { bq.query(sql) } ].eachWithIndex { Closure action, int index ->
          BqException failure = assertThrows(BqException, action)
          String expected = index == 1 && !async ? 'Query request failed' : 'Query execution failed'
          assertTrue(failure.message.startsWith(expected), failure.message)
          assertFalse(failure.message.contains('SQL may still complete'), failure.message)
          assertFalse(failure.message.contains('do not retry'), failure.message)
          assertNotNull(failure.cause)
        }
      }
    }
  }

  @Test
  void regionalFailuresUseTheServerReturnedLocation() {
    new ExternalBigQueryFixture('europe-north1').withCloseable { ExternalBigQueryFixture regional ->
      String table = "`${regional.projectId}.${regional.datasetName}.regional_values`"
      regional.bq.execute("CREATE TABLE ${table} AS SELECT 1 AS value")
      [false, true].each { boolean async ->
        // Leave the client location unset; BigQuery infers it from the table.
        Bq bq = new Bq(GoogleCredentials.getApplicationDefault(), regional.projectId, async)
        BqException failure = assertThrows(BqException) {
          bq.executeLarge("SELECT ERROR('regional-boom') FROM ${table}")
        }
        assertTrue(failure.message.startsWith('Query execution failed'), failure.message)
        assertTrue(failure.message.contains('europe-north1'), failure.message)
        assertFalse(failure.message.contains('outcome is unknown'), failure.message)
        assertEquals(1L, bq.executeLarge("SELECT value FROM ${table}"))
        assertEquals(1L, bq.query("SELECT value FROM ${table}")[0, 0])
      }
    }
  }

  @Test
  void deniedSubmissionIsDefiniteInBothApisAndModes() {
    [false, true].each { boolean async ->
      Bq bq = new Bq(GoogleCredentials.getApplicationDefault(), 'bigquery-public-data', async)
      [ { bq.executeLarge('SELECT 1') }, { bq.query('SELECT 1') } ].eachWithIndex { Closure action, int index ->
        BqException failure = assertThrows(BqException, action)
        String expected = index == 1 && !async ? 'Query request failed' : 'Query submission failed'
        assertTrue(failure.message.startsWith(expected), failure.message)
        assertFalse(failure.message.contains('SQL may still complete'), failure.message)
        assertFalse(failure.message.contains('do not retry'), failure.message)
        assertEquals(403, (failure.cause as com.google.cloud.bigquery.BigQueryException).code)
      }
    }
  }

  @Test
  void invalidInsertAllOverwritePreservesSentinel() {
    Bq bq = fixture.bq
    String table = qualified('sentinel')
    bq.saveToBigQuery(data('sentinel', ['keep-me'], String), fixture.datasetName)
    withInsertAll {
      assertThrows(BqException) {
        bq.saveToBigQuery(data('sentinel', ['x' * 12_000_000], String), fixture.datasetName)
      }
    }
    assertEquals('keep-me', bq.query("SELECT value FROM ${table}")[0, 0])
  }

  @Test
  void specialFloatsRoundTripThroughBothMechanisms() {
    [false, true].each { boolean insertAll ->
      String name = insertAll ? 'floats_insertall' : 'floats_load'
      Matrix floats = Matrix.builder(name).data(
          double_value: [Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY],
          float_value: [Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY]
      ).types(Double, Float).build()
      Closure save = { fixture.bq.saveToBigQuery(floats, fixture.datasetName) }
      if (insertAll) {
        withInsertAll(save)
      } else {
        save.call()
      }
      Matrix result = fixture.bq.query("""SELECT COUNTIF(IS_NAN(value)) AS nan_count,
          COUNTIF(IS_INF(value) AND value > 0) AS positive,
          COUNTIF(IS_INF(value) AND value < 0) AS negative FROM ${qualified(name)},
          UNNEST([double_value, float_value]) AS value""")
      assertEquals([2L, 2L, 2L], result.row(0) as List)
    }
  }

  @Test
  void timestampsRetainBigQueryMicrosecondTruncation() {
    Instant nanos = Instant.parse('2026-01-01T00:00:00.123456789Z')
    Instant micros = nanos.truncatedTo(ChronoUnit.MICROS)
    [Instant, Timestamp].each { Class type ->
      String name = 'timestamp_' + type.simpleName.toLowerCase(Locale.ROOT)
      List values = type == Instant ? [nanos, micros] : [Timestamp.from(nanos), Timestamp.from(micros)]
      fixture.bq.saveToBigQuery(data(name, values, type), fixture.datasetName)
      assertEquals([micros, micros], fixture.bq.query("SELECT value FROM ${qualified(name)}").column(0) as List)
    }
  }

  @Test
  void invalidJsonLoadReportsConfirmedFailure() {
    fixture.bq.execute("CREATE TABLE ${qualified('invalid_load')} (value INT64)")
    LoadJobFailedException failure = assertThrows(LoadJobFailedException) {
      fixture.bq.insertRows(data('invalid_load', ['not-an-integer'], String),
          Bq.tableId(fixture.projectId, fixture.datasetName, 'invalid_load'), false)
    }
    assertTrue(failure.message.contains('invalid'))
    assertNotNull(failure.cause)
  }

  @Test
  void scriptsAggregateDmlInBothModes() {
    [false, true].each { boolean async ->
      Bq bq = new Bq(GoogleCredentials.getApplicationDefault(), fixture.projectId, async)
      String script = '''CREATE TEMP TABLE counts AS SELECT value FROM UNNEST([1,2,3]) AS value;
          BEGIN
            UPDATE counts SET value=value+1 WHERE TRUE;
            DELETE FROM counts WHERE value=2;
          END;
          SELECT * FROM counts;'''
      assertEquals(4L, bq.executeLarge(script))
      assertEquals(4, bq.execute(script))
      assertEquals(0L, bq.executeLarge('''CREATE TEMP TABLE zero_counts (value INT64);
          DELETE FROM zero_counts WHERE TRUE; SELECT * FROM zero_counts;'''))
      assertEquals(3L, bq.executeLarge('SELECT value FROM UNNEST([1,2,3]) AS value'))
    }
  }

  @Test
  void storedProcedureEffectsAreCountedOnce() {
    String procedure = qualified('polish_procedure')
    fixture.bq.execute("""CREATE PROCEDURE ${procedure}()
        BEGIN
          CREATE TEMP TABLE procedure_counts AS SELECT value FROM UNNEST([1,2,3]) AS value;
          UPDATE procedure_counts SET value=value+1 WHERE TRUE;
          DELETE FROM procedure_counts WHERE value=2;
        END""")
    assertEquals(4L, fixture.bq.executeLarge("CALL ${procedure}(); SELECT 1;"))
  }

  @Test
  void handledStatementErrorsContributeZeroInBothModes() {
    String script = '''CREATE TEMP TABLE handled_counts AS SELECT value FROM UNNEST([1,2]) AS value;
        BEGIN
          INSERT INTO handled_counts SELECT CAST(1 / divisor AS INT64) FROM UNNEST([0]) AS divisor;
        EXCEPTION WHEN ERROR THEN
          UPDATE handled_counts SET value=value+1 WHERE TRUE;
        END;
        SELECT * FROM handled_counts;'''
    BigQuery service = BigQueryOptions.newBuilder().setProjectId(fixture.projectId).build().service
    TableResult result = service.query(QueryJobConfiguration.newBuilder(script).setUseLegacySql(false).build())
    Job parent = service.getJob(result.jobId)
    assertNull(parent.status.error)
    List<Job> failed = service.listJobs(BigQuery.JobListOption.parentJobId(parent.jobId.job))
        .iterateAll().collect { Job child -> service.getJob(child.jobId) }.findAll { Job child -> child.status.error != null }
    assertTrue(failed.any { Job child ->
      child.getStatistics().statementType == JobStatistics.QueryStatistics.StatementType.INSERT
    }, 'BigQuery must retain the handled INSERT failure in child-job metadata')
    [false, true].each { boolean async ->
      Bq bq = new Bq(GoogleCredentials.getApplicationDefault(), fixture.projectId, async)
      assertEquals(2L, bq.executeLarge(script))
      assertEquals(2, bq.execute(script))
    }
  }

  @Test
  void handledProcedureErrorsRetainEarlierSuccessfulDml() {
    String procedure = qualified('polish_handled_procedure')
    fixture.bq.execute("""CREATE PROCEDURE ${procedure}()
        BEGIN
          CREATE TEMP TABLE partial_counts AS SELECT value FROM UNNEST([1,2]) AS value;
          UPDATE partial_counts SET value=value+1 WHERE TRUE;
          INSERT INTO partial_counts SELECT CAST(1 / divisor AS INT64) FROM UNNEST([0]) AS divisor;
        END""")
    String script = """BEGIN
        CALL ${procedure}();
      EXCEPTION WHEN ERROR THEN
        UPDATE partial_counts SET value=value+1 WHERE TRUE;
      END;"""
    [false, true].each { boolean async ->
      Bq bq = new Bq(GoogleCredentials.getApplicationDefault(), fixture.projectId, async)
      assertEquals(4L, bq.executeLarge(script))
      assertEquals(4, bq.execute(script))
    }
  }

  private static Matrix data(String name, List values, Class type) {
    Matrix.builder(name).columnNames(['value']).types([type]).rows(values.collect { [it] }).build()
  }

  private static String qualified(String name) {
    "`${fixture.projectId}.${fixture.datasetName}.${name}`"
  }

  private static void withInsertAll(Closure action) {
    String previous = System.getProperty('bigquery.enable_write_api')
    try {
      System.setProperty('bigquery.enable_write_api', 'false')
      action.call()
    } finally {
      if (previous == null) {
        System.clearProperty('bigquery.enable_write_api')
      } else {
        System.setProperty('bigquery.enable_write_api', previous)
      }
    }
  }
}
