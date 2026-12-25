package test.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.opentest4j.TestAbortedException

/** Optional external tests skip; the release gate fails before allocating resources. */
class ExternalFixtureTest {

  @Test
  void missingAndBlankProjectsNeverPassSilently() {
    String original = System.getProperty('bigquery.requireExternalTests')
    try {
      [null, '', '  '].each { String project ->
        System.clearProperty('bigquery.requireExternalTests')
        assertThrows(TestAbortedException) { ExternalBigQueryFixture.requireProject(project) }
        System.setProperty('bigquery.requireExternalTests', 'true')
        assertThrows(IllegalStateException) { ExternalBigQueryFixture.requireProject(project) }
      }
      assertEquals('valid-project', ExternalBigQueryFixture.requireProject(' valid-project '))
    } finally {
      if (original == null) {
        System.clearProperty('bigquery.requireExternalTests')
      } else {
        System.setProperty('bigquery.requireExternalTests', original)
      }
    }
  }
}
