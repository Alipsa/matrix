package test.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assumptions.assumeTrue

import groovy.transform.CompileStatic

import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.bigquery.BigQuery
import com.google.cloud.bigquery.BigQueryOptions
import com.google.cloud.bigquery.DatasetInfo

import se.alipsa.matrix.bigquery.Bq

/** Owns a unique real-cloud dataset; validates configuration before creating any resources. */
@CompileStatic
class ExternalBigQueryFixture implements AutoCloseable {

  final String projectId
  final String datasetName = 'matrix_bq_test_' + UUID.randomUUID().toString().replace('-', '')
  final Bq bq
  private final BigQuery service
  private boolean owned

  /** Creates an owned fixture dataset in the given location (default US). */
  ExternalBigQueryFixture(String location = 'US') {
    projectId = requireProject(System.getenv('GOOGLE_CLOUD_PROJECT'))
    GoogleCredentials credentials
    try {
      credentials = GoogleCredentials.getApplicationDefault()
          .createScoped(['https://www.googleapis.com/auth/cloud-platform'])
      credentials.refreshAccessToken()
    } catch (IOException e) {
      requireConfiguration(false, "Usable Application Default Credentials are required: ${e.message}")
      throw e
    }
    service = BigQueryOptions.newBuilder().setProjectId(projectId).setCredentials(credentials).setLocation(location).build().service
    bq = new Bq(credentials, projectId, true)
    service.create(DatasetInfo.newBuilder(datasetName).setLocation(location)
        .setDefaultTableLifetime(3_600_000L).build())
    owned = true
  }

  static String requireProject(String project) {
    requireConfiguration(project != null && !project.trim().empty, 'GOOGLE_CLOUD_PROJECT must be nonblank')
    project.trim()
  }

  private static void requireConfiguration(boolean valid, String message) {
    if (Boolean.parseBoolean(System.getProperty('bigquery.requireExternalTests')) && !valid) {
      throw new IllegalStateException(message)
    }
    assumeTrue(valid, message)
  }

  @Override
  void close() {
    if (owned) {
      bq.dropDataset(datasetName)
      assertFalse(bq.datasetExist(datasetName), "Temporary dataset was not removed: ${datasetName}")
      owned = false
    }
  }
}
