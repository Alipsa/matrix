package se.alipsa.gradle.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LoggingGuideTest {
  @TempDir Path temp;
  private final Map<String, String> versions = Map.of("slf4j", "2.0.20", "log4j", "2.26.1", "logback", "1.6.10");

  static String fixture() throws Exception {
    try (var stream = LoggingGuideTest.class.getResourceAsStream("/guide.md")) {
      assertNotNull(stream);
      return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  @Test
  void acceptsAdjacentXmlRootsAndBomManagedArtifacts() throws Exception {
    String guide = fixture();
    LoggingGuide.validateSetups("guide.md", guide, versions);
    var setups = LoggingGuide.extract(guide);
    assertEquals(3, setups.size());
    assertTrue(setups.get("SLF4J or Logback").logback().startsWith("<configuration>"));
    assertTrue(setups.get("SLF4J or Logback").startup().contains("SLF4JBridgeHandler.install()"));
  }

  @Test
  void rejectsStaleVersionsInBothFormatsWithNamedDiagnostics() throws Exception {
    String guide = fixture();
    for (String stale : new String[] {
        guide.replace("platform('org.slf4j:slf4j-bom:2.0.20')", "platform('org.slf4j:slf4j-bom:2.0.1')"),
        guide.replace("<version>1.6.10</version>", "<version>1.5.21</version>"),
        guide.replace("log4j-to-jul:2.26.1", "log4j-to-jul:2.25.0"),
        guide.replace("<version>2.26.1</version>", "<version>2.25.0</version>")}) {
      var error = assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", stale, versions));
      assertTrue(error.getMessage().contains("guide.md"));
      assertTrue(error.getMessage().contains("expected"));
      assertTrue(error.getMessage().contains("found"));
    }
  }

  @Test
  void rejectsMissingOrDuplicateStructureAndCoordinates() throws Exception {
    String guide = fixture();
    String gradle = LoggingGuide.extract(guide).get("JUL").gradle();
    String maven = LoggingGuide.extract(guide).get("JUL").maven();
    for (String broken : new String[] {
        guide.replace("## JUL", "## Renamed"),
        guide + "\n## JUL\n",
        guide.replace(gradle, ""),
        guide + "\n## SLF4J or Logback\n",
        guide.replace(gradle, gradle + "\n```\nGradle:\n```groovy\n" + gradle),
        guide.replace(maven, ""),
        guide.replace(maven, maven + "\n```\nMaven:\n```xml\n" + maven),
        guide.replace("  runtimeOnly 'org.slf4j:slf4j-jdk14:2.0.20'", ""),
        guide.replace("<artifactId>slf4j-jdk14</artifactId>", "<artifactId>wrong-artifact</artifactId>"),
        guide.replace("import org.slf4j.bridge.SLF4JBridgeHandler", "// removed"),
        guide.replace("<configuration>", "<other>").replace("</configuration>", "</other>")}) {
      assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", broken, versions));
    }
  }

  @Test
  void requiresCorrectBomForVersionlessDependencies() throws Exception {
    String guide = fixture();
    for (String broken : new String[] {
        guide.replace("  implementation platform('org.slf4j:slf4j-bom:2.0.20')", ""),
        guide.replace("platform('org.apache.logging.log4j:log4j-bom:2.26.1')",
            "'org.apache.logging.log4j:log4j-bom:2.26.1'"),
        guide.replace("<scope>import</scope>", "<scope>runtime</scope>"),
        guide.replace("<artifactId>slf4j-bom</artifactId>", "<artifactId>wrong-bom</artifactId>")}) {
      assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", broken, versions));
    }
  }

  @Test
  void enforcesCompileVisibilityInBothFormats() throws Exception {
    String guide = fixture();
    for (String configuration : new String[] {"runtimeOnly", "compileOnly", "testImplementation"}) {
      for (String declaration : new String[] {"implementation 'org.slf4j:jul-to-slf4j'",
          "implementation platform('org.slf4j:slf4j-bom:2.0.20')"}) {
        String broken = guide.replace(declaration, declaration.replace("implementation", configuration));
        var error = assertThrows(IllegalArgumentException.class,
            () -> LoggingGuide.validateSetups("guide.md", broken, versions));
        assertTrue(error.getMessage().contains("compile-visible scope"), error.getMessage());
      }
    }
    for (String scope : new String[] {"runtime", "provided", "test"}) {
      String broken = guide.replace("<artifactId>jul-to-slf4j</artifactId>",
          "<artifactId>jul-to-slf4j</artifactId><scope>" + scope + "</scope>");
      var error = assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", broken, versions));
      assertTrue(error.getMessage().contains("default or compile"), error.getMessage());
    }
    LoggingGuide.validateSetups("guide.md", guide.replace("<artifactId>jul-to-slf4j</artifactId>",
        "<artifactId>jul-to-slf4j</artifactId><scope>compile</scope>"), versions);
    LoggingGuide.validateSetups("guide.md", guide.replace("implementation 'org.slf4j:jul-to-slf4j'",
        "implementation(\"org.slf4j:jul-to-slf4j\")"), versions);
  }

  @Test
  void acceptsMultilineDeclarationsAndEnforcedPlatforms() throws Exception {
    String guide = fixture().replace("runtimeOnly 'org.slf4j:slf4j-jdk14:2.0.20'",
        "runtimeOnly(\n    'org.slf4j:slf4j-jdk14:2.0.20'\n  )")
        .replace("implementation 'org.slf4j:jul-to-slf4j'",
            "api /* compile and runtime */ (\n    \"org.slf4j:jul-to-slf4j\"\n  )")
        .replace("platform(", "enforcedPlatform(\n    ");
    LoggingGuide.validateSetups("guide.md", guide, versions);
    var error = assertThrows(IllegalArgumentException.class,
        () -> LoggingGuide.validateSetups("guide.md", guide.replace("slf4j-jdk14:2.0.20", "slf4j-jdk14:2.0.1"), versions));
    assertTrue(error.getMessage().contains("slf4j-jdk14 expected 2.0.20; found 2.0.1"), error.getMessage());
  }

  @Test
  void validatesEveryCoordinateInVarargDeclarations() throws Exception {
    String guide = fixture();
    String original = LoggingGuide.extract(guide).get("JUL").gradle();
    for (String declaration : new String[] {
        "runtimeOnly 'org.slf4j:slf4j-jdk14:2.0.20',\n    'org.apache.logging.log4j:log4j-to-jul:2.26.1'",
        "runtimeOnly('org.example:unrelated:1', 'org.slf4j:slf4j-jdk14:2.0.20',\n"
            + "    /* third argument */ \"org.apache.logging.log4j:log4j-to-jul:2.26.1\")",
        "runtimeOnly(\n    'org.slf4j:slf4j-jdk14:2.0.20', // next coordinate\n"
            + "    'org.apache.logging.log4j:log4j-to-jul:2.26.1'\n  )"}) {
      String variant = guide.replace(original, "dependencies {\n  " + declaration + "\n}");
      LoggingGuide.validateSetups("guide.md", variant, versions);
      var error = assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md",
              variant.replace("log4j-to-jul:2.26.1", "log4j-to-jul:2.25.0"), versions));
      assertTrue(error.getMessage().contains("log4j-to-jul expected 2.26.1; found 2.25.0"), error.getMessage());
    }
  }

  @Test
  void rejectsStaleOptionalVarargsAndIgnoresCommentedArguments() throws Exception {
    String guide = fixture();
    String original = "runtimeOnly 'org.slf4j:slf4j-jdk14:2.0.20'";
    for (String arguments : new String[] {",\n    'ch.qos.logback:logback-core:0.1'",
        ", 'org.example:unrelated:1',\n    \"ch.qos.logback:logback-core:0.1\""}) {
      var error = assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", guide.replace(original, original + arguments), versions));
      assertTrue(error.getMessage().contains("logback-core expected 1.6.10; found 0.1"), error.getMessage());
    }
    LoggingGuide.validateSetups("guide.md", guide.replace(original, original
        + ", /* 'ch.qos.logback:logback-core:0.1', */\n    'org.example:unrelated:1'"), versions);
  }

  @Test
  void sharesScopeAndPlatformMetadataCorrectlyAcrossVarargs() throws Exception {
    String guide = fixture();
    String bridge = "implementation 'org.slf4j:jul-to-slf4j'";
    String bom = "implementation platform('org.slf4j:slf4j-bom:2.0.20')";
    for (String declaration : new String[] {
        "implementation('org.example:unrelated:1',\n    'org.slf4j:jul-to-slf4j')",
        "implementation(platform('org.slf4j:slf4j-bom:2.0.20'),\n    'org.slf4j:jul-to-slf4j')",
        "implementation enforcedPlatform('org.slf4j:slf4j-bom:2.0.20'),\n    'org.slf4j:jul-to-slf4j'"}) {
      String variant = guide.replace(bridge, declaration);
      if (declaration.contains("slf4j-bom")) {
        variant = variant.replace(bom, "");
      }
      LoggingGuide.validateSetups("guide.md", variant, versions);
      String snippet = LoggingGuide.extract(variant).get("SLF4J or Logback").gradle();
      String negative = LoggingGuide.withGradleScope(snippet, "org.slf4j:jul-to-slf4j", "runtimeOnly");
      assertEquals(snippet.replace(declaration, "runtimeOnly" + declaration.substring("implementation".length())), negative);
      String broken = variant.replace(snippet, negative);
      var error = assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", broken, versions));
      assertTrue(error.getMessage().contains("compile-visible scope"), error.getMessage());
    }
  }

  @Test
  void derivesGradleScopeRegressionsFromTheSameDeclarationsAsTheChecker() throws Exception {
    String guide = fixture();
    String original = "implementation 'org.slf4j:jul-to-slf4j'";
    for (String declaration : new String[] {original, "implementation(\"org.slf4j:jul-to-slf4j\")",
        "api 'org.slf4j:jul-to-slf4j'", "api(\n    'org.slf4j:jul-to-slf4j'\n  )",
        "implementation /* keep this comment */ (\n    \"org.slf4j:jul-to-slf4j\"\n  )"}) {
      String variant = guide.replace(original, declaration);
      LoggingGuide.validateSetups("guide.md", variant, versions);
      String snippet = LoggingGuide.extract(variant).get("SLF4J or Logback").gradle();
      String scope = declaration.startsWith("api") ? "api" : "implementation";
      String negative = LoggingGuide.withGradleScope(snippet, "org.slf4j:jul-to-slf4j", "runtimeOnly");
      assertEquals(snippet.replace(declaration, "runtimeOnly" + declaration.substring(scope.length())), negative);
      var error = assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", variant.replace(snippet, negative), versions));
      assertTrue(error.getMessage().contains("compile-visible scope"), error.getMessage());
    }
    assertThrows(IllegalArgumentException.class,
        () -> LoggingGuide.withGradleScope("// " + original, "org.slf4j:jul-to-slf4j", "runtimeOnly"));
    assertThrows(IllegalArgumentException.class,
        () -> LoggingGuide.withGradleScope(original + "\n" + original, "org.slf4j:jul-to-slf4j", "runtimeOnly"));
  }

  @Test
  void ignoresBlockCommentsAndPreservesQuotedCommentDelimiters() throws Exception {
    String guide = fixture().replace("dependencies {", "dependencies {\n"
        + "  /* runtimeOnly 'ch.qos.logback:logback-core:0.1' */\n"
        + "  /*\nimplementation 'org.slf4j:jul-to-slf4j'\n*/\n"
        + "  runtimeOnly files('/* a path // with delimiters */')");
    LoggingGuide.validateSetups("guide.md", guide, versions);
    String snippet = LoggingGuide.extract(guide).get("SLF4J or Logback").gradle();
    String negative = LoggingGuide.withGradleScope(snippet, "org.slf4j:jul-to-slf4j", "runtimeOnly");
    assertTrue(negative.contains("/*\nimplementation 'org.slf4j:jul-to-slf4j'\n*/"));
    assertTrue(negative.contains("  runtimeOnly 'org.slf4j:jul-to-slf4j'"));
    assertTrue(negative.contains("files('/* a path // with delimiters */')"));
  }

  @Test
  void removesMavenDeclarationsBeforeGeneratingThePom() throws Exception {
    String guide = fixture().replace("<dependencyManagement>",
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- Maven fragment -->\n<dependencyManagement>");
    LoggingGuide.validateSetups("guide.md", guide, versions);
    String fragment = LoggingGuide.extract(guide).get("SLF4J or Logback").maven();
    assertFalse(fragment.contains("<?xml"));
    assertTrue(fragment.startsWith("<!-- Maven fragment -->"));
    String pom = "<project>" + DocExamples.withGroovy(fragment,
        "<dependency><groupId>org.apache.groovy</groupId><artifactId>groovy</artifactId>"
            + "<version>6.0.0</version></dependency>") + "</project>";
    assertEquals("project", LoggingGuide.parseXml(pom).getDocumentElement().getTagName());
  }

  @Test
  void ignoresUnrelatedDependenciesInBothFormats() throws Exception {
    String guide = fixture().replace("dependencies {", "dependencies {\n  implementation 'org.apache.groovy:groovy:6.0.0'")
        .replace("<dependencies>", "<dependencies><dependency><groupId>org.apache.groovy</groupId>"
            + "<artifactId>groovy</artifactId><version>6.0.0</version></dependency>");
    LoggingGuide.validateSetups("guide.md", guide, versions);
  }

  @Test
  void preservesCoordinatesAfterQuotedSlashesAndStripsOnlyRealComments() throws Exception {
    String guide = fixture();
    for (String prefix : new String[] {"runtimeOnly files('http://x'); ",
        "runtimeOnly files(\"http://x\"); ", "runtimeOnly files('it\\'s // a file'); "}) {
      String broken = guide.replace("runtimeOnly 'ch.qos.logback:logback-classic:1.6.10'",
          prefix + "runtimeOnly 'ch.qos.logback:logback-classic:0.1'");
      var error = assertThrows(IllegalArgumentException.class,
          () -> LoggingGuide.validateSetups("guide.md", broken, versions));
      assertTrue(error.getMessage().contains("expected 1.6.10; found 0.1"), error.getMessage());
    }
    LoggingGuide.validateSetups("guide.md", guide.replace("dependencies {", "dependencies {\n"
        + "  // runtimeOnly 'ch.qos.logback:logback-core:0.1'"), versions);
  }

  @Test
  void classifiesXmlRootsDespiteCommentsDeclarationsAndOtherConfigurations() throws Exception {
    String guide = fixture();
    for (String prefix : new String[] {"<!-- example -->\n", "<?xml version=\"1.0\"?>\n",
        "<?xml version=\"1.0\"?>\n<!-- example -->\n"}) {
      LoggingGuide.validateSetups("guide.md", guide.replace("<configuration>", prefix + "<configuration>"), versions);
      LoggingGuide.validateSetups("guide.md", guide.replace("<dependencyManagement>",
          prefix + "<dependencyManagement>"), versions);
    }
    String log4j = LoggingGuide.extract(guide).get("Log4j 2").maven();
    LoggingGuide.validateSetups("guide.md", guide.replace(log4j,
        log4j + "\n```\n```xml\n<Configuration status=\"WARN\"><Loggers/></Configuration>"), versions);
  }

  @Test
  void ignoresHeadingsInFencedCode() throws Exception {
    String guide = fixture();
    for (String fence : new String[] {"```", "```text", "~~~text"}) {
      String close = fence.startsWith("~") ? "~~~" : "```";
      LoggingGuide.validateSetups("guide.md", guide.replace("## JUL", fence + "\n## JUL\n"
          + close + "\n\n## JUL"), versions);
    }
  }

  @Test
  void reportsOnePathAndDeterministicFirstSetup() throws Exception {
    String broken = fixture().replace("2.0.20", "2.0.1").replace("2.26.1", "2.25.0");
    var error = assertThrows(IllegalArgumentException.class,
        () -> LoggingGuide.validateSetups("guide.md", broken, versions));
    assertEquals("guide.md: [SLF4J or Logback Gradle]: org.slf4j:slf4j-bom expected 2.0.20; found 2.0.1",
        error.getMessage());
    assertEquals(java.util.List.of("SLF4J or Logback", "Log4j 2", "JUL"),
        new java.util.ArrayList<>(LoggingGuide.extract(fixture()).keySet()));
  }

  @Test
  void explainsMissingMavenDependenciesWhenAddingGroovy() {
    var error = assertThrows(IllegalArgumentException.class,
        () -> DocExamples.withGroovy("<dependencyManagement/>", "<dependency/>"));
    assertTrue(error.getMessage().contains("Expected a Maven dependencies block"));
  }

  @Test
  void preservesMatrixAndBomValidation() throws Exception {
    Path guide = temp.resolve("guide.md");
    Path readme = temp.resolve("README.md");
    Path bom = temp.resolve("bom.xml");
    Files.writeString(guide, fixture());
    Files.writeString(readme, "'se.alipsa.matrix:matrix-logging:0.1.3'\n'se.alipsa.matrix:matrix-bom:3.0.0'");
    Files.writeString(bom, "<project><version>3.0.0-SNAPSHOT</version></project>");
    LoggingGuide.validate(guide, readme, bom, "0.1.3", versions);
    Files.writeString(readme, "'se.alipsa.matrix:matrix-logging:0.1.2'\n'se.alipsa.matrix:matrix-bom:3.0.0'");
    assertThrows(IllegalArgumentException.class, () -> LoggingGuide.validate(guide, readme, bom, "0.1.3", versions));
    Files.writeString(readme, "'se.alipsa.matrix:matrix-logging:0.1.3'\n'se.alipsa.matrix:matrix-bom:2.0.0'");
    assertThrows(IllegalArgumentException.class, () -> LoggingGuide.validate(guide, readme, bom, "0.1.3", versions));
  }

  @Test
  void derivesMavenNegativeVariantsWithoutHardCodedVersionCopies() throws Exception {
    String snippet = LoggingGuide.extract(fixture()).get("SLF4J or Logback").maven();
    String scope = DocExamples.transformMaven(snippet, true);
    assertTrue(scope.contains("<artifactId>jul-to-slf4j</artifactId>"));
    var document = LoggingGuide.parseXml("<root>" + scope + "</root>");
    var dependencies = document.getElementsByTagName("dependency");
    for (int i = 0; i < dependencies.getLength(); i++) {
      var dependency = (org.w3c.dom.Element) dependencies.item(i);
      if (LoggingGuide.child(dependency, "artifactId").equals("jul-to-slf4j")) {
        assertEquals("runtime", LoggingGuide.child(dependency, "scope"));
      }
    }
    String noBom = DocExamples.transformMaven(snippet, false);
    assertFalse(noBom.contains("<artifactId>slf4j-bom</artifactId>"));
    assertTrue(noBom.contains("<version>2.0.20</version>"));
  }
}
