package test.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertNotNull
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

import com.google.cloud.NoCredentials
import com.google.cloud.bigquery.BigQueryOptions
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.testcontainers.gcloud.BigQueryEmulatorContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.bigquery.BqException
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.MatrixAssertions
import se.alipsa.matrix.datasets.Dataset

@Testcontainers
@Tag("flaky")  // BigQuery emulator testcontainer has threading issues - see issue #XXX
@SuppressWarnings(['UnnecessaryDotClass', 'UnnecessaryGString'])
class BqTestContainerTest {

  // https://github.com/goccy/bigquery-emulator/pkgs/container/bigquery-emulator
  @SuppressWarnings('FieldName')
  @Container
  private static final BigQueryEmulatorContainer container = new BigQueryEmulatorContainer(
      "ghcr.io/goccy/bigquery-emulator:0.6.6"
  )

  @Test
  void testCreateAndRetrieve() {
    String fullUrl = container.getEmulatorHttpEndpoint()
    assertNotNull(fullUrl)

    URI emulatorUri = new URI(fullUrl)
    String hostAndPort = emulatorUri.getAuthority()

    String projectId = container.getProjectId()

    System.setProperty("bigquery.host", hostAndPort)
    System.setProperty("bigquery.enable_write_api", "false")
    System.setProperty("google.cloud.project.id", projectId)

    try {
      BigQueryOptions options = BigQueryOptions
          .newBuilder()
          .setProjectId(projectId)
          .setHost(fullUrl)
          .setLocation(fullUrl)
          .setCredentials(NoCredentials.getInstance())
          .build()

      Bq bq = new Bq(options)
      String dsName = "BigQueryModuleTest"

      bq.createDataset(dsName)

      // Add a delay to ensure the emulator service is fully ready for streaming inserts
      // Testcontainers can be slow to fully initialize, especially on first run
      Thread.sleep(2000)

      Matrix airq = Dataset.airquality().rename('Solar.R', 'Solar_r')
      assertTrue(bq.saveToBigQuery(airq, dsName), "Failed to save matrix to big query")

     Matrix m = bq.query("select * from `${projectId}.${dsName}.${airq.matrixName}`")
          .withMatrixName(airq.matrixName)
      MatrixAssertions.assertContentMatches(airq, m, airq.diff(m))
      // Cover explicit job submission/status in addition to the default read fast path.
      assertEquals(airq.rowCount() as long,
          bq.executeLarge("select * from `${projectId}.${dsName}.${airq.matrixName}`"))
      for (String columnName in airq.columnNames()) {
        Class expected = airq.type(columnName)
        Class actual = m.type(columnName)
        if (expected == Short.class || expected == Integer.class) {
          // If the expected type was Short/Integer, the actual type MUST be Long (INT64)
          assertEquals(Long.class, actual, "BigQuery should promote small integers to Long")
        }
        // Check if the expected type is any other numeric type (e.g., BigDecimal)
        else if (Number.class.isAssignableFrom(expected)) {
          assertEquals(expected, actual, "Other numeric types should match exactly")
        }
        // Handle non-numeric types (like String, Date, etc.)
        else {
          assertEquals(expected, actual, "Non-numeric types should match exactly")
        }
      }

    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw new BqException("Test interrupted during sleep", e)
    } finally {
      // Always clean up the system properties after the test.
      System.clearProperty("bigquery.host")
      System.clearProperty("bigquery.enable_write_api")
      System.clearProperty("google.cloud.project.id") // Cleanup new property
    }
  }

  /**
   * Verifies that append=false overwrites existing rows when InsertAll is forced directly.
   */
  @Test
  void testInsertAllOverwriteWhenWriteApiDisabled() {
    assertSaveBehavior(true, false, [
        [3L, 'Charlie'],
        [4L, 'Delta']
    ])
  }

  /**
   * Verifies that append=true preserves existing rows when InsertAll is forced directly.
   */
  @Test
  void testInsertAllAppendWhenWriteApiDisabled() {
    assertSaveBehavior(true, true, [
        [1L, 'Alice'],
        [2L, 'Bob'],
        [3L, 'Charlie'],
        [4L, 'Delta']
    ])
  }

  /**
   * A rejected channel open must preserve existing rows and report its original failure.
   */
  @Test
  void testWriteChannelOpenFailureDoesNotFallbackOnOverwrite() {
    BqException ex = assertThrows(BqException) {
      assertSaveBehavior(false, false, [
          [3L, 'Charlie'],
          [4L, 'Delta']
      ])
    }
    assertChannelOpenFailure(ex)
  }

  /**
   * A rejected channel open must preserve existing rows and report its original failure.
   */
  @Test
  void testWriteChannelOpenFailureDoesNotFallbackOnAppend() {
    BqException ex = assertThrows(BqException) {
      assertSaveBehavior(false, true, [
          [1L, 'Alice'],
          [2L, 'Bob'],
          [3L, 'Charlie'],
          [4L, 'Delta']
      ])
    }
    assertChannelOpenFailure(ex)
  }

  @Test
  void testInsertAllPreservesTabsAndNewlines() {
    String fullUrl = container.getEmulatorHttpEndpoint()
    assertNotNull(fullUrl)

    URI emulatorUri = new URI(fullUrl)
    String hostAndPort = emulatorUri.getAuthority()
    String projectId = container.getProjectId()

    System.setProperty("bigquery.host", hostAndPort)
    System.setProperty("bigquery.enable_write_api", "false")
    System.setProperty("google.cloud.project.id", projectId)

    try {
      BigQueryOptions options = BigQueryOptions
          .newBuilder()
          .setProjectId(projectId)
          .setHost(fullUrl)
          .setLocation(fullUrl)
          .setCredentials(NoCredentials.getInstance())
          .build()

      Bq bq = new Bq(options)
      String dsName = "InsertAllStringRoundTrip"
      Matrix textData = Matrix.builder()
          .columnNames(['id', 'notes'])
          .rows([
              [1, "Hello\tWorld\nAgain"],
              [2, "Line1\r\nLine2\tTabbed"]
          ])
          .types([Integer, String])
          .matrixName('string_round_trip')
          .build()

      bq.createDataset(dsName)
      Thread.sleep(2000)

      assertTrue(bq.saveToBigQuery(textData, dsName), "Failed to save string round-trip matrix")

      Matrix retrieved = bq.query("select * from `${projectId}.${dsName}.${textData.matrixName}` order by id")
          .withMatrixName(textData.matrixName)

      assertEquals(textData.rowCount(), retrieved.rowCount())
      assertEquals(textData[0, 'notes'], retrieved[0, 'notes'])
      assertEquals(textData[1, 'notes'], retrieved[1, 'notes'])

    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw new BqException("Test interrupted during string round-trip", e)
    } finally {
      System.clearProperty("bigquery.host")
      System.clearProperty("bigquery.enable_write_api")
      System.clearProperty("google.cloud.project.id")
    }
  }

  private static void assertSaveBehavior(boolean disableWriteApi, boolean append, List<List<Object>> expectedRows) {
    String fullUrl = container.getEmulatorHttpEndpoint()
    assertNotNull(fullUrl)

    URI emulatorUri = new URI(fullUrl)
    String hostAndPort = emulatorUri.getAuthority()
    String projectId = container.getProjectId()

    System.setProperty("bigquery.host", hostAndPort)
    if (disableWriteApi) {
      System.setProperty("bigquery.enable_write_api", "false")
    } else {
      System.clearProperty("bigquery.enable_write_api")
    }
    System.setProperty("google.cloud.project.id", projectId)

    try {
      BigQueryOptions options = BigQueryOptions
          .newBuilder()
          .setProjectId(projectId)
          .setHost(fullUrl)
          .setLocation(fullUrl)
          .setCredentials(NoCredentials.getInstance())
          .build()

      Bq bq = new Bq(options)
      String mode = disableWriteApi ? 'disabled' : 'fallback'
      String action = append ? 'append' : 'overwrite'
      String dsName = "InsertAll${mode.capitalize()}${action.capitalize()}"

      bq.createDataset(dsName)

      // Add a delay to ensure the emulator service is fully ready
      Thread.sleep(2000)

      Matrix initialData = matrix('append_mode_test', [
          [1, 'Alice'],
          [2, 'Bob']
      ])
      Matrix replacementData = matrix('append_mode_test', [
          [3, 'Charlie'],
          [4, 'Delta']
      ])

      // Seed through InsertAll so a rejected write channel exercises the requested append mode.
      System.setProperty('bigquery.enable_write_api', 'false')
      assertTrue(bq.saveToBigQuery(initialData, dsName), "Failed to save initial matrix")
      if (!disableWriteApi) {
        System.clearProperty('bigquery.enable_write_api')
      }
      try {
        assertTrue(bq.saveToBigQuery(replacementData, dsName, append), "Failed to save replacement matrix")
      } catch (BqException failure) {
        Matrix retained = storedRows(bq, projectId, dsName, initialData.matrixName)
        MatrixAssertions.assertContentMatches(initialData, retained, initialData.diff(retained))
        throw failure
      }

      Matrix retrieved = storedRows(bq, projectId, dsName, replacementData.matrixName)

      assertEquals(expectedRows.size(), retrieved.rowCount(), "Unexpected row count for ${mode}/${action}")
      expectedRows.eachWithIndex { List<Object> expectedRow, int idx ->
        assertEquals(expectedRow[0], retrieved[idx, 'id'], "Unexpected id at row ${idx}")
        assertEquals(expectedRow[1], retrieved[idx, 'name'], "Unexpected name at row ${idx}")
      }

    } catch (InterruptedException e) {
      Thread.currentThread().interrupt()
      throw new BqException("Test interrupted during sleep", e)
    } finally {
      System.clearProperty("bigquery.host")
      System.clearProperty("bigquery.enable_write_api")
      System.clearProperty("google.cloud.project.id")
    }
  }

  private static void assertChannelOpenFailure(BqException failure) {
    assertTrue(failure.message.startsWith('Error opening BigQuery write channel'), failure.message)
    assertNotNull(failure.cause, failure.message)
    Throwable detail = failure
    while (detail != null) {
      println "Emulator write-channel error: ${detail.class.name}: ${detail.message}"
      detail = detail.cause
    }
  }

  private static Matrix storedRows(Bq bq, String projectId, String datasetName, String tableName) {
    bq.query("select * from `${projectId}.${datasetName}.${tableName}` order by id").withMatrixName(tableName)
  }

  private static Matrix matrix(String matrixName, List<List<Object>> rows) {
    Matrix.builder()
        .columnNames(['id', 'name'])
        .rows(rows)
        .types([Integer, String])
        .matrixName(matrixName)
        .build()
  }
}
