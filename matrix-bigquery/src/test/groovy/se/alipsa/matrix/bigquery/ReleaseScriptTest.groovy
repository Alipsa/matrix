package se.alipsa.matrix.bigquery

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertTrue
import static org.junit.jupiter.api.Assumptions.assumeFalse

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Files
import java.nio.file.Path

/** Tests the release validation gate with local stubs; no artifacts are published. */
class ReleaseScriptTest {

  @TempDir
  Path directory

  @Test
  void integrationFailurePreventsPublishing() {
    def result = runRelease(23)
    assertEquals(23, result.exitCode)
    assertTrue(Files.exists(directory.resolve('integration-ran')))
    assertFalse(Files.exists(directory.resolve('publish-ran')))
  }

  @Test
  void successfulIntegrationAllowsTheStubbedPublishCommand() {
    def result = runRelease(0)
    assertEquals(0, result.exitCode, result.output)
    assertTrue(Files.exists(directory.resolve('integration-ran')))
    assertTrue(Files.exists(directory.resolve('publish-ran')))
  }

  @Test
  void integrationScriptHonorsExplicitProjectAndUsesReleaseGate() {
    Map result = runIntegration('chosen-project', 0)
    assertEquals(0, result.exitCode, result.output)
    assertEquals('chosen-project', Files.readString(directory.resolve('selected-project')))
    assertTrue(Files.readString(directory.resolve('gradle-args')).contains(':matrix-bigquery:releaseExternalTest'))
  }

  @Test
  void integrationScriptFallsBackOnlyWhenProjectIsUnset() {
    Map result = runIntegration(null, 0)
    assertEquals(0, result.exitCode, result.output)
    assertEquals('active-project', Files.readString(directory.resolve('selected-project')))
  }

  @Test
  void blankProjectAndMissingCredentialsPreventIntegration() {
    Map result = runIntegration('  ', 0)
    assertEquals(1, result.exitCode)
    assertFalse(Files.exists(directory.resolve('gradle-args')))
    result = runIntegration('chosen-project', 1)
    assertEquals(1, result.exitCode)
    assertFalse(Files.exists(directory.resolve('gradle-args')))
  }

  private Map runIntegration(String project, int credentialExit) {
    assumeFalse(System.getProperty('os.name').startsWith('Windows'))
    Path script = directory.resolve('testIntegration.sh')
    Files.copy(Path.of('testIntegration.sh'), script, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    writeExecutable('gcloud', """#!/usr/bin/env bash
if [[ "\$1" == config ]]; then echo active-project; exit 0; fi
exit ${credentialExit}
""")
    writeExecutable('gradlew', '''#!/usr/bin/env bash
printf '%s' "$GOOGLE_CLOUD_PROJECT" > selected-project
printf '%s' "$*" > gradle-args
''')
    ProcessBuilder builder = new ProcessBuilder('bash', script.toString()).directory(directory.toFile())
    String searchPath = "${directory}:${System.getenv('PATH')}"
    builder.environment().put('PATH', searchPath)
    if (project == null) {
      builder.environment().remove('GOOGLE_CLOUD_PROJECT')
    } else {
      builder.environment().put('GOOGLE_CLOUD_PROJECT', project)
    }
    builder.redirectErrorStream(true)
    Process process = builder.start()
    String output = process.inputStream.getText('UTF-8')
    [exitCode: process.waitFor(), output: output]
  }

  private Map runRelease(int integrationExitCode) {
    assumeFalse(System.getProperty('os.name').startsWith('Windows'))
    Files.copy(Path.of('release.sh'), directory.resolve('release.sh'))
    writeExecutable('java', '#!/usr/bin/env bash\nprintf \'%s\' "$HOME" > child-home\nprintf \'openjdk version "21.0.1"\\n\' >&2\n')
    writeExecutable('jdk21', '#!/usr/bin/env bash\n:\n')
    writeExecutable('gcloud', '#!/usr/bin/env bash\nexit 0\n')
    writeExecutable('testIntegration.sh', "#!/usr/bin/env bash\ntouch integration-ran\nexit ${integrationExitCode}\n")
    writeExecutable('gradlew', '#!/usr/bin/env bash\ntouch publish-ran\nexit 0\n')
    Files.writeString(directory.resolve('build.gradle'), "version = '0.8.0-SNAPSHOT'\n")
    ProcessBuilder builder = new ProcessBuilder('bash', directory.resolve('release.sh').toString())
    String searchPath = "${directory}:${System.getenv('PATH')}"
    builder.environment().put('PATH', searchPath)
    builder.environment().put('HOME', directory.toString())
    builder.redirectErrorStream(true)
    Process process = builder.start()
    String output = process.inputStream.getText('UTF-8')
    int exitCode = process.waitFor()
    assertTrue(Files.exists(directory.resolve('child-home')), 'The stub Java command must run')
    assertEquals(directory.toString(), Files.readString(directory.resolve('child-home')))
    [exitCode: exitCode, output: output]
  }

  private void writeExecutable(String name, String content) {
    File file = directory.resolve(name).toFile()
    file.setText(content, 'UTF-8')
    assertTrue(file.setExecutable(true))
  }
}
