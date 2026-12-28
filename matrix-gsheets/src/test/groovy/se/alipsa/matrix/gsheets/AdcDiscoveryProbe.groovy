package se.alipsa.matrix.gsheets

import groovy.json.JsonOutput

import com.google.auth.oauth2.GoogleCredentials
import com.google.auth.oauth2.UserCredentials

/** Child-JVM entry point; all ADC values are synthetic and never refreshed. */
class AdcDiscoveryProbe {
  private static final String CLIENT_ID = 'gsheets-synthetic-client'

  static void main(String[] args) {
    String mode = args[0]
    if (mode == 'launch-check') {
      ['fixture.DirectorySentinel', 'fixture.JarSentinel'].each { name ->
        def loaded = AdcDiscoveryProbe.classLoader.loadClass(name)
        def location = new File(loaded.protectionDomain.codeSource.location.toURI())
        boolean directorySentinel = name.endsWith('DirectorySentinel')
        String expected = directorySentinel ? '日本 🧪 fixtures' : '日本 🧪 dependency.jar'
        assert location.name == expected
        assert directorySentinel ? location.isDirectory() : location.isFile()
      }
      println 'GSHEETS_LAUNCH_OK'
      return
    }
    String json = JsonOutput.toJson([type: 'authorized_user', client_id: CLIENT_ID,
                                    client_secret: 'synthetic-not-a-secret', refresh_token: 'synthetic-not-a-token'])
    switch (mode) {
      case 'persist' -> {
        File written = GsAuthUtils.persistDefaultAdc(json)
        assert written.exists()
        println 'GSHEETS_PERSIST_OK'
      }
      case 'discover' -> {
        def credentials = GoogleCredentials.getApplicationDefault()
        assert credentials instanceof UserCredentials
        assert credentials.clientId == CLIENT_ID
        println 'GSHEETS_DISCOVER_OK'
      }
      case 'missing-appdata' -> {
        assert GsAuthenticator.ADC_FILE_PATH == null
        def credentials = GoogleCredentials.newBuilder().build()
        def serviceFactory = GsheetsReader.getDeclaredMethod('buildSheetsService', GoogleCredentials)
        serviceFactory.accessible = true
        assert serviceFactory.invoke(null, credentials) != null
        try {
          GsAuthUtils.persistDefaultAdc(json)
          throw new AssertionError('Expected missing APPDATA failure')
        } catch (SheetOperationException expected) {
          assert expected.operation == 'persist default ADC'
        }
        println 'GSHEETS_MISSING_APPDATA_OK'
      }
      default -> throw new IllegalArgumentException('Unknown ADC probe mode')
    }
  }
}
