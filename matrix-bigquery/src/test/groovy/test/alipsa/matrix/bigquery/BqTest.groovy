package test.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.*

import se.alipsa.matrix.bigquery.Bq
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.MatrixAssertions
import se.alipsa.matrix.datasets.Dataset

/**
 * The GCloud testcontainer project is not yet mature enough to rely on so
 * these tests run against the actual Google Big Query. This means there must be a valid project
 * set. Since billing is connected to a project it cannot be hard coded here. Each user that
 * wants to run it must set the environment variable GOOGLE_CLOUD_PROJECT prior to running the
 * tests.
 *
 * Note: These tests use async query execution (useAsyncQueries=true) since they run against
 * real BigQuery in production. Async mode has no response size limits and is optimal for
 * production workloads.
 *
 * Performance optimization: Uses shared dataset and Bq instance to minimize network round-trips.
 */
@Tag("external")
@SuppressWarnings(['SpaceBeforeOpeningBrace', 'UnnecessaryGString'])
@CompileStatic
class BqTest {

  private static Bq bq
  private static String projectId
  private static ExternalBigQueryFixture fixture
  private static String DATASET_NAME

  @BeforeAll
  static void setupClass() {
    fixture = new ExternalBigQueryFixture()
    projectId = fixture.projectId
    DATASET_NAME = fixture.datasetName
    bq = fixture.bq
  }

  @AfterAll
  static void teardownClass() {
    fixture?.close()
  }

  @Test
  void testExample() {
    bq.execute("""CREATE TABLE `${projectId}.${DATASET_NAME}.questions` AS
        SELECT id, id * 10 AS view_count, 'google-bigquery' AS tags
        FROM UNNEST(GENERATE_ARRAY(1, 12)) AS id""")
    Matrix m = bq.query("""SELECT CONCAT('https://example.test/questions/', CAST(id AS STRING)) AS url,
        view_count FROM `${projectId}.${DATASET_NAME}.questions`
        WHERE tags LIKE '%google-bigquery%' ORDER BY view_count DESC LIMIT 10""")
    assertEquals(10, m.rowCount(), "Unexpected row count")
    assertEquals(2, m.columnCount(), "Unexpected column count")
  }

  @Test
  void testListProjects() {
    List projects = bq.getProjects().collect{it.displayName + ' (' + it.projectId + ')'}
    assertTrue(projects.size() > 0, "Projects are ${String.join('\n',projects)}")
  }

  @Test
  void testCreateAndRetrieve() {
    Matrix mtcars = Dataset.mtcars()
    bq.dropTable(DATASET_NAME, mtcars)
    bq.saveToBigQuery(mtcars, DATASET_NAME)
    String qry = "select * from `${projectId}.${DATASET_NAME}.mtcars`"
    Matrix mtcars2 = bq.query(qry).withMatrixName(mtcars.matrixName)
    MatrixAssertions.assertContentMatches(mtcars.orderBy("model"), mtcars2.orderBy("model"))
  }

  @Test
  void testCreateAndRetrieveAirquality() {
    Matrix airq = Dataset.airquality()
    airq.rename('Solar.R', 'solar_r')
    bq.dropTable(DATASET_NAME, airq)
    assertTrue(bq.saveToBigQuery(airq, DATASET_NAME))
    String qry = "select * from `${DATASET_NAME}.${airq.matrixName}`"
    Matrix airq2 = bq.query(qry).withMatrixName(airq.matrixName)
    MatrixAssertions.assertContentMatches(airq, airq2)
  }

  @Test
  void testListTableInfo() {
    bq.execute("CREATE TABLE `${projectId}.${DATASET_NAME}.metadata` (value INT64)")
    assertTrue(bq.getTableNames(DATASET_NAME).contains('metadata'))
    assertNotNull(bq.getTableInfo(DATASET_NAME, 'metadata'))
  }
}
