package se.alipsa.gradle.logging;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared, local-only extraction and validation of the guide's documented setups. */
public final class LoggingGuide {
  private static final Pattern FENCE = Pattern.compile("(?ms)^```(\\w+)\\R(.*?)^```[ \\t]*$");
  private static final Pattern COORDINATE = Pattern.compile(
      "['\"]((?:org\\.slf4j|org\\.apache\\.logging\\.log4j|ch\\.qos\\.logback):[\\w.-]+)(?::([^'\"]+))?['\"]");
  private static final Map<String, List<String>> REQUIRED = Map.of(
      "SLF4J or Logback", List.of("org.slf4j:slf4j-bom", "ch.qos.logback:logback-classic",
          "org.slf4j:slf4j-jdk-platform-logging", "org.slf4j:jul-to-slf4j",
          "org.apache.logging.log4j:log4j-to-slf4j"),
      "Log4j 2", List.of("org.apache.logging.log4j:log4j-bom", "org.apache.logging.log4j:log4j-core",
          "org.apache.logging.log4j:log4j-slf4j2-impl", "org.apache.logging.log4j:log4j-jpl",
          "org.apache.logging.log4j:log4j-jul"),
      "JUL", List.of("org.slf4j:slf4j-jdk14", "org.apache.logging.log4j:log4j-to-jul"));

  private LoggingGuide() { }

  /** Extracted source blocks, shared by validation and the compiled-example runner. */
  public record Setup(String gradle, String maven, String startup, String logback) { }

  /** Extracts exactly one dependency block per format within each named setup. */
  public static Map<String, Setup> extract(String text) {
    Map<String, String> sections = new LinkedHashMap<>();
    Matcher headings = Pattern.compile("(?m)^## (.+)$").matcher(text);
    String current = null;
    int start = 0;
    while (headings.find()) {
      if (current != null) {
        putSection(sections, current, text.substring(start, headings.start()));
      }
      current = headings.group(1).trim();
      start = headings.end();
    }
    if (current != null) {
      putSection(sections, current, text.substring(start));
    }
    Map<String, Setup> result = new LinkedHashMap<>();
    for (String name : REQUIRED.keySet()) {
      String section = sections.get(name);
      require(section != null, "Missing setup heading: " + name);
      List<String> gradle = new ArrayList<>();
      List<String> maven = new ArrayList<>();
      List<String> startup = new ArrayList<>();
      List<String> logback = new ArrayList<>();
      Matcher fences = FENCE.matcher(section);
      int previousEnd = 0;
      String label = "";
      while (fences.find()) {
        Matcher labels = Pattern.compile("(?m)^(Gradle|Maven):\\s*$")
            .matcher(section.substring(previousEnd, fences.start()));
        while (labels.find()) {
          label = labels.group(1);
        }
        String language = fences.group(1);
        String body = fences.group(2).strip();
        if (language.equals("groovy") && body.startsWith("dependencies {") && label.equals("Gradle")) {
          gradle.add(body);
        } else if (language.equals("xml") && !body.startsWith("<configuration") && label.equals("Maven")) {
          maven.add(body);
        } else if (language.equals("groovy") && body.contains("import org.slf4j.bridge.SLF4JBridgeHandler")) {
          startup.add(body);
        } else if (language.equals("xml") && body.startsWith("<configuration")) {
          logback.add(body);
        }
        previousEnd = fences.end();
      }
      require(gradle.size() == 1, name + ": expected exactly one Gradle dependency block; found " + gradle.size());
      require(maven.size() == 1, name + ": expected exactly one Maven dependency block; found " + maven.size());
      if (name.equals("SLF4J or Logback")) {
        require(startup.size() == 1, name + ": expected exactly one bridge startup block");
        require(logback.size() == 1, name + ": expected exactly one Logback configuration block");
      }
      result.put(name, new Setup(gradle.getFirst(), maven.getFirst(),
          startup.isEmpty() ? "" : startup.getFirst(), logback.isEmpty() ? "" : logback.getFirst()));
    }
    return result;
  }

  private static void putSection(Map<String, String> sections, String name, String content) {
    require(sections.putIfAbsent(name, content) == null, "Duplicate setup heading: " + name);
  }

  /** Validates guide dependencies and existing Matrix/BOM coordinates. */
  public static void validate(Path guide, Path readme, Path bom, String moduleVersion,
      Map<String, String> versions) throws IOException {
    String guideText = Files.readString(guide);
    String readmeText = Files.readString(readme);
    validateMatrix(guide.toString(), guideText, "matrix-logging", moduleVersion);
    validateMatrix(readme.toString(), readmeText, "matrix-logging", moduleVersion);
    String bomVersion = child(parseXml(Files.readString(bom)).getDocumentElement(), "version")
        .replace("-SNAPSHOT", "");
    validateMatrix(readme.toString(), readmeText, "matrix-bom", bomVersion);
    validateSetups(guide.toString(), guideText, versions);
  }

  /** Validates all required dependencies in both documented build formats. */
  public static void validateSetups(String path, String text, Map<String, String> versions) {
    try {
      for (Map.Entry<String, Setup> entry : extract(text).entrySet()) {
        if (!entry.getValue().logback().isEmpty()) {
          parseXml(entry.getValue().logback());
        }
        validateCoordinates(path + " [" + entry.getKey() + " Gradle]",
            entry.getKey(), gradleCoordinates(entry.getValue().gradle()), versions);
        validateCoordinates(path + " [" + entry.getKey() + " Maven]",
            entry.getKey(), mavenCoordinates(entry.getValue().maven()), versions);
      }
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException(path + ": " + ex.getMessage(), ex);
    }
  }

  private record Dependency(String coordinate, String version, boolean bom, String scope) { }

  private static List<Dependency> gradleCoordinates(String text) {
    List<Dependency> result = new ArrayList<>();
    for (String line : text.split("\\R")) {
      String code = line.split("//", 2)[0];
      Matcher matcher = COORDINATE.matcher(code);
      while (matcher.find()) {
        result.add(new Dependency(matcher.group(1), matcher.group(2),
            code.matches(".*\\bplatform\\s*\\(.*"), ""));
      }
    }
    return result;
  }

  private static List<Dependency> mavenCoordinates(String text) {
    Document document = parseXml("<root>" + text + "</root>");
    List<Dependency> result = new ArrayList<>();
    var nodes = document.getElementsByTagName("dependency");
    for (int i = 0; i < nodes.getLength(); i++) {
      Element element = (Element) nodes.item(i);
      String coordinate = child(element, "groupId") + ":" + child(element, "artifactId");
      boolean managed = element.getParentNode().getParentNode().getNodeName().equals("dependencyManagement");
      String scope = child(element, "scope");
      result.add(new Dependency(coordinate, child(element, "version"),
          managed && child(element, "type").equals("pom") && scope.equals("import"), scope));
    }
    return result;
  }

  private static void validateCoordinates(String path, String setup, List<Dependency> dependencies,
      Map<String, String> versions) {
    for (String required : REQUIRED.get(setup)) {
      List<Dependency> matches = dependencies.stream().filter(d -> d.coordinate().equals(required)).toList();
      require(matches.size() == 1, path + ": expected " + required + "; found "
          + (matches.isEmpty() ? "missing coordinate" : "duplicate coordinates"));
    }
    for (Dependency dependency : dependencies) {
      String group = dependency.coordinate().split(":", 2)[0];
      String family = switch (group) {
        case "org.slf4j" -> "slf4j";
        case "org.apache.logging.log4j" -> "log4j";
        case "ch.qos.logback" -> "logback";
        default -> throw new IllegalArgumentException(path + ": unexpected dependency " + dependency.coordinate());
      };
      String expected = versions.get(family);
      String value = dependency.version();
      if (dependency.coordinate().endsWith("-bom")) {
        require(dependency.bom(), path + ": expected imported/platform BOM " + dependency.coordinate());
      }
      if (value == null || value.isBlank()) {
        String bom = group + ":" + family + "-bom";
        boolean managed = !family.equals("logback") && dependencies.stream().anyMatch(d ->
            d.coordinate().equals(bom) && d.bom() && expected.equals(d.version()));
        require(managed, path + ": " + dependency.coordinate() + " expected " + expected
            + "; found versionless without matching BOM");
      } else {
        require(value.equals(expected), path + ": " + dependency.coordinate() + " expected " + expected
            + "; found " + value);
      }
    }
  }

  private static void validateMatrix(String path, String text, String artifact, String expectedVersion) {
    String expected = "se.alipsa.matrix:" + artifact + ":" + expectedVersion;
    Matcher coordinates = Pattern.compile("se\\.alipsa\\.matrix:" + artifact + ":[^'\"\\s)]+").matcher(text);
    boolean found = false;
    while (coordinates.find()) {
      found = true;
      require(coordinates.group().equals(expected), path + ": expected " + expected + "; found " + coordinates.group());
    }
    require(found, path + ": expected " + expected + "; found missing coordinate");
  }

  /** Parses XML with external entity and DTD access disabled. */
  static Document parseXml(String text) {
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      return factory.newDocumentBuilder().parse(new InputSource(new StringReader(text)));
    } catch (Exception ex) {
      throw new IllegalArgumentException("Invalid documentation XML: " + ex.getMessage(), ex);
    }
  }

  /** Gets direct child text, avoiding accidental association with nested dependencies. */
  static String child(Element element, String name) {
    for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node instanceof Element child && child.getTagName().equals(name)) {
        return child.getTextContent().trim();
      }
    }
    return "";
  }

  private static void require(boolean condition, String message) {
    if (!condition) {
      throw new IllegalArgumentException(message);
    }
  }
}
