package se.alipsa.gradle.logging;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compiles and runs the guide itself in isolated Gradle and Maven applications. */
public final class DocExamples {
  private static final String MARKER = "matrix-logging-guide-jul-marker";
  private static final String DEPENDENCY_PLUGIN = "org.apache.maven.plugins:maven-dependency-plugin:3.8.1:";
  private static final String GMAVENPLUS_VERSION = "4.3.1";

  private DocExamples() { }

  /** Runs positive examples, scope regressions, and BOM mediation diagnostics. */
  public static void run(Path guide, Path work, Path gradle, Map<String, String> versions) throws Exception {
    if (Runtime.version().feature() != 21) {
      throw new IllegalStateException("Logging documentation examples require JDK 21");
    }
    Files.createDirectories(work);
    String maven = System.getProperty("os.name").startsWith("Windows") ? "mvn.cmd" : "mvn";
    Result prerequisites;
    try {
      prerequisites = execute(work, "maven-version", List.of(maven, "--version"));
    } catch (IOException ex) {
      throw new IllegalStateException("Logging documentation examples require Maven >= 3.9.9 on PATH", ex);
    }
    requireSuccess(prerequisites);
    Matcher version = Pattern.compile("Apache Maven (\\d+)\\.(\\d+)\\.(\\d+)").matcher(prerequisites.output());
    if (!version.find() || !supportedMaven(version)) {
      throw new IllegalStateException("Logging documentation examples require Maven >= 3.9.9: " + prerequisites.output());
    }
    LoggingGuide.Setup setup = LoggingGuide.extract(Files.readString(guide)).get("SLF4J or Logback");
    String source = setup.startup() + "\n"
        + "def factory = Class.forName('org.slf4j.LoggerFactory').getMethod('getILoggerFactory').invoke(null)\n"
        + "assert factory.class.name == 'ch.qos.logback.classic.LoggerContext'\n"
        + "def appender = Class.forName('ch.qos.logback.core.read.ListAppender').getConstructor().newInstance()\n"
        + "appender.context = factory\nappender.start()\n"
        + "factory.getLogger('guide.fixture').addAppender(appender)\n"
        + "java.util.logging.Logger.getLogger('guide.fixture').warning('" + MARKER + "')\n"
        + "assert appender.list.any { it.formattedMessage == '" + MARKER + "' } : 'JUL did not reach Logback'\n";
    Path gradleProject = work.resolve("gradle");
    reset(gradleProject);
    write(gradleProject.resolve("settings.gradle"), "rootProject.name = 'logging-guide-fixture'\n");
    write(gradleProject.resolve("src/main/groovy/Startup.groovy"), source);
    write(gradleProject.resolve("src/main/resources/logback.xml"), setup.logback());
    String build = "plugins { id 'groovy'; id 'application' }\nrepositories { mavenCentral() }\n"
        + "java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }\n"
        + "application { mainClass = 'Startup' }\n"
        + "dependencies { implementation 'org.apache.groovy:groovy:" + versions.get("groovy") + "' }\n"
        + setup.gradle() + "\n"
        + "tasks.register('loggingArtifacts') { doLast { configurations.runtimeClasspath.resolvedConfiguration"
        + ".resolvedArtifacts.each { println 'LOGGING_ARTIFACT ' + it.moduleVersion.id } } }\n";
    write(gradleProject.resolve("build.gradle"), build);
    List<String> gradleCommand = List.of(gradle.toAbsolutePath().toString(), "-p", gradleProject.toString(),
        "--no-configuration-cache", "--console=plain");
    Result gradleRun = execute(work, "gradle-positive", append(gradleCommand, "run", "loggingArtifacts"));
    requireSuccess(gradleRun);
    requireMarker(gradleRun);
    requireAligned(gradleRun.output(), versions.get("slf4j"));
    String negativeBuild = build.replace("implementation 'org.slf4j:jul-to-slf4j'",
        "runtimeOnly 'org.slf4j:jul-to-slf4j'");
    if (negativeBuild.equals(build)) {
      throw new IllegalStateException("Cannot derive JUL Gradle scope regression from the extracted guide");
    }
    write(gradleProject.resolve("build.gradle"), negativeBuild);
    requireScopeFailure(execute(work, "gradle-negative-scope", append(gradleCommand, "clean", "compileGroovy")));
    write(gradleProject.resolve("build.gradle"), build);

    Path mavenProject = work.resolve("maven");
    reset(mavenProject);
    write(mavenProject.resolve("src/main/groovy/Startup.groovy"), source);
    write(mavenProject.resolve("src/main/resources/logback.xml"), setup.logback());
    String pomPrefix = "<project xmlns=\"http://maven.apache.org/POM/4.0.0\"><modelVersion>4.0.0</modelVersion>"
        + "<groupId>fixture</groupId><artifactId>logging-guide</artifactId><version>1</version>"
        + "<properties><project.build.sourceEncoding>UTF-8</project.build.sourceEncoding></properties>";
    String pomSuffix = "<build><plugins><plugin><groupId>org.codehaus.gmavenplus</groupId>"
        + "<artifactId>gmavenplus-plugin</artifactId><version>" + GMAVENPLUS_VERSION + "</version>"
        + "<executions><execution><goals><goal>compile</goal></goals></execution></executions>"
        + "<configuration><targetBytecode>21</targetBytecode></configuration></plugin></plugins></build></project>";
    String groovyDependency = "<dependency><groupId>org.apache.groovy</groupId><artifactId>groovy</artifactId>"
        + "<version>" + versions.get("groovy") + "</version></dependency>";
    String pom = pomPrefix + withGroovy(setup.maven(), groovyDependency) + pomSuffix;
    write(mavenProject.resolve("pom.xml"), pom);
    List<String> mvn = List.of(maven, "-B", "-ntp", "-f", mavenProject.resolve("pom.xml").toString());
    Result mavenRun = execute(work, "maven-positive-compile", append(mvn, "compile",
        DEPENDENCY_PLUGIN + "build-classpath", "-Dmdep.outputFile=runtime-classpath.txt"));
    requireSuccess(mavenRun);
    String runtimeClasspath = mavenProject.resolve("target/classes") + File.pathSeparator
        + Files.readString(mavenProject.resolve("runtime-classpath.txt")).trim();
    String javaBinary = Path.of(System.getProperty("java.home"), "bin",
        System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
    Result mavenRuntime = execute(work, "maven-positive-run", List.of(javaBinary, "-cp", runtimeClasspath, "Startup"));
    requireSuccess(mavenRuntime);
    requireMarker(mavenRuntime);
    Result tree = execute(work, "maven-positive-tree", append(mvn, DEPENDENCY_PLUGIN + "tree"));
    requireSuccess(tree);
    requireAligned(tree.output(), versions.get("slf4j"));

    String badScope = transformMaven(setup.maven(), true);
    write(mavenProject.resolve("pom.xml"), pomPrefix + withGroovy(badScope, groovyDependency) + pomSuffix);
    requireScopeFailure(execute(work, "maven-negative-scope", append(mvn, "clean", "compile")));
    String noBom = transformMaven(setup.maven(), false);
    write(mavenProject.resolve("pom.xml"), pomPrefix + withGroovy(noBom, groovyDependency) + pomSuffix);
    Result negativeTree = execute(work, "maven-without-bom-tree", append(mvn, DEPENDENCY_PLUGIN + "tree"));
    requireSuccess(negativeTree);
    Set<String> distinct = slf4jVersions(negativeTree.output());
    if (distinct.isEmpty()) {
      throw new IllegalStateException("Maven BOM diagnostic did not report SLF4J artifacts");
    }
    System.out.println("Without SLF4J BOM, resolved versions: " + distinct
        + (distinct.size() == 1 ? " (upstream currently aligns without the BOM)" : " (mixed versions reproduced)"));
    write(mavenProject.resolve("pom.xml"), pom);
    System.out.println("Logging guide examples passed; scope regressions failed as expected. Logs: " + work);
  }

  static String withGroovy(String fragment, String dependency) {
    int close = fragment.lastIndexOf("</dependencies>");
    if (close < 0) {
      throw new IllegalArgumentException("Expected a Maven dependencies block for the Groovy fixture dependency");
    }
    return fragment.substring(0, close) + dependency + fragment.substring(close);
  }

  /** Derives scope/BOM negative variants structurally from the actual Maven example. */
  static String transformMaven(String fragment, boolean badScope) throws Exception {
    var document = LoggingGuide.parseXmlFragment(fragment);
    var nodes = document.getElementsByTagName("dependency");
    Element bom = null;
    String bomVersion = "";
    List<Element> slf4j = new ArrayList<>();
    for (int i = 0; i < nodes.getLength(); i++) {
      Element dependency = (Element) nodes.item(i);
      if (LoggingGuide.child(dependency, "groupId").equals("org.slf4j")) {
        if (LoggingGuide.child(dependency, "artifactId").equals("slf4j-bom")) {
          bom = dependency;
          bomVersion = LoggingGuide.child(dependency, "version");
        } else {
          slf4j.add(dependency);
        }
      }
      if (badScope && LoggingGuide.child(dependency, "artifactId").equals("jul-to-slf4j")) {
        Element scope = (Element) dependency.getElementsByTagName("scope").item(0);
        if (scope == null) {
          scope = document.createElement("scope");
          dependency.appendChild(scope);
        }
        scope.setTextContent("runtime");
      }
    }
    if (!badScope) {
      if (bom == null || bomVersion.isEmpty()) {
        throw new IllegalArgumentException("Expected the guide's SLF4J BOM for the derived diagnostic");
      }
      for (Element dependency : slf4j) {
        if (LoggingGuide.child(dependency, "version").isEmpty()) {
          Element version = document.createElement("version");
          version.setTextContent(bomVersion);
          dependency.appendChild(version);
        }
      }
      bom.getParentNode().removeChild(bom);
    }
    StringWriter output = new StringWriter();
    var transformer = TransformerFactory.newInstance().newTransformer();
    transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
    for (Node node = document.getDocumentElement().getFirstChild(); node != null; node = node.getNextSibling()) {
      transformer.transform(new DOMSource(node), new StreamResult(output));
    }
    return output.toString();
  }

  private static boolean supportedMaven(Matcher matcher) {
    int major = Integer.parseInt(matcher.group(1));
    int minor = Integer.parseInt(matcher.group(2));
    int patch = Integer.parseInt(matcher.group(3));
    return major > 3 || (major == 3 && (minor > 9 || (minor == 9 && patch >= 9)));
  }

  private static List<String> append(List<String> command, String... arguments) {
    List<String> result = new ArrayList<>(command);
    result.addAll(List.of(arguments));
    return result;
  }

  record Result(int exit, String output, Path log) { }

  private static Result execute(Path work, String name, List<String> command) throws Exception {
    return execute(work, name, command, Duration.ofMinutes(10));
  }

  static Result execute(Path work, String name, List<String> command, Duration timeout) throws Exception {
    Path log = work.resolve(name + ".txt");
    ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
    builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
    Process process = builder.start();
    try {
      if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
        throw new IllegalStateException("Timed out: " + command + "; see " + log);
      }
      return new Result(process.exitValue(), Files.readString(log), log);
    } finally {
      if (process.isAlive()) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        process.waitFor();
      }
    }
  }

  private static void requireSuccess(Result result) {
    if (result.exit() != 0) {
      throw new IllegalStateException("Example failed; see " + result.log() + "\n" + result.output());
    }
  }

  private static void requireMarker(Result result) {
    if (!result.output().contains(MARKER) || result.output().contains("Failed to instantiate")) {
      throw new IllegalStateException("JUL marker did not reach Logback: " + result.log() + "\n" + result.output());
    }
  }

  private static void requireScopeFailure(Result result) {
    if (result.exit() == 0 || !result.output().contains("unable to resolve class org.slf4j.bridge.SLF4JBridgeHandler")) {
      throw new IllegalStateException("Expected missing JUL bridge at compile time: " + result.log() + "\n" + result.output());
    }
  }

  private static Set<String> slf4jVersions(String output) {
    Matcher matcher = Pattern.compile("org\\.slf4j:[\\w.-]+:(?:jar:)?([\\d][\\w.-]*)").matcher(output);
    Set<String> versions = new LinkedHashSet<>();
    while (matcher.find()) {
      versions.add(matcher.group(1));
    }
    return versions;
  }

  private static void requireAligned(String output, String expected) {
    Set<String> versions = slf4jVersions(output);
    if (!versions.equals(Set.of(expected))) {
      throw new IllegalStateException("Expected only SLF4J " + expected + "; resolved " + versions + "\n" + output);
    }
  }

  private static void write(Path path, String content) throws IOException {
    Files.createDirectories(path.getParent());
    Files.writeString(path, content);
  }

  private static void reset(Path directory) throws IOException {
    if (Files.exists(directory)) {
      try (var files = Files.walk(directory)) {
        for (Path path : files.sorted(Comparator.reverseOrder()).toList()) {
          Files.delete(path);
        }
      }
    }
    Files.createDirectories(directory);
  }
}
