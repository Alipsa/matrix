package test.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.*

import com.google.auth.oauth2.GoogleCredentials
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
