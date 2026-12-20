package se.alipsa.gradle.logging;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LoggingDocsPluginTest {
  @TempDir Path project;

  private void fixture() throws Exception {
    write("settings.gradle", "rootProject.name = 'fixture'\n");
    write("build.gradle", "plugins { id 'java'; id 'logging-docs' }\nversion = '0.1.3-SNAPSHOT'\n");
    write("docs/logging.md", LoggingGuideTest.fixture());
    write("README.md", "'se.alipsa.matrix:matrix-logging:0.1.3'\n'se.alipsa.matrix:matrix-bom:3.0.0'");
    write("matrix-bom/bom.xml", "<project><version>3.0.0-SNAPSHOT</version></project>");
    write("gradle/libs.versions.toml", "[versions]\nv_slf4j = '2.0.20'\nv_log4j = '2.26.1'\n"
        + "v_logback = '1.6.10'\nv_groovy = '6.0.1'\n");
  }

  private void write(String relative, String text) throws Exception {
    Path path = project.resolve(relative);
    Files.createDirectories(path.getParent());
    Files.writeString(path, text);
  }

  private GradleRunner runner() {
    return GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath()
        .withArguments("checkDocumentedVersion", "--configuration-cache",
            "--configuration-cache-problems=fail", "--offline", "--console=plain", "--stacktrace");
  }

  @Test
  void unchangedInputsReuseConfigurationCacheAndTaskOutput() throws Exception {
    fixture();
    assertEquals(TaskOutcome.SUCCESS, runner().build().task(":checkDocumentedVersion").getOutcome());
    BuildResult reused = runner().build();
    assertEquals(TaskOutcome.UP_TO_DATE, reused.task(":checkDocumentedVersion").getOutcome());
    assertTrue(reused.getOutput().contains("Configuration cache entry reused."), reused.getOutput());
    assertFalse(reused.getOutput().contains("configuration cache problems"), reused.getOutput());
  }

  @Test
  void catalogChangesInvalidateAndMissingAliasHasConfigurationDiagnostic() throws Exception {
    fixture();
    runner().build();
    Path catalog = project.resolve("gradle/libs.versions.toml");
    String original = Files.readString(catalog);
    write("gradle/libs.versions.toml", original.replace("2.0.20", "2.0.21"));
    BuildResult stale = runner().buildAndFail();
    assertEquals(TaskOutcome.FAILED, stale.task(":checkDocumentedVersion").getOutcome());
    assertTrue(stale.getOutput().contains("expected 2.0.21"), stale.getOutput());
    write("docs/logging.md", LoggingGuideTest.fixture().replace("2.0.20", "2.0.21"));
    runner().build();
    write("gradle/libs.versions.toml", Files.readString(catalog).replace("v_logback = '1.6.10'\n", ""));
    BuildResult missing = runner().buildAndFail();
    assertTrue(missing.getOutput().contains("v_logback"), missing.getOutput());
    assertTrue(missing.getOutput().contains("libs"), missing.getOutput());
    assertTrue(missing.getOutput().contains("Failed to apply plugin 'logging-docs'"), missing.getOutput());
    // Distinguish restoration from an older successful cache entry with identical inputs.
    write("gradle/libs.versions.toml", original.replace("2.0.20", "2.0.21") + "# restored alias\n");
    BuildResult restored = runner().build();
    assertTrue(restored.getOutput().contains(
        "configuration cache cannot be reused because file 'gradle/libs.versions.toml' has changed"), restored.getOutput());
    assertEquals(TaskOutcome.UP_TO_DATE, restored.task(":checkDocumentedVersion").getOutcome());
  }
}
