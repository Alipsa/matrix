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
  private static final String GRADLE_ARGUMENT = "(?:(platform|enforcedPlatform)\\s*\\(\\s*)?"
      + "['\"]([\\w.-]+:[\\w.-]+)(?::([^'\"\\r\\n]+))?['\"]";
  private static final Pattern COORDINATE = Pattern.compile("\\b(\\w+)\\s*(?:\\(\\s*)?" + GRADLE_ARGUMENT);
  private static final Pattern NEXT_COORDINATE = Pattern.compile("\\s*,\\s*" + GRADLE_ARGUMENT);
  private static final Map<String, List<String>> REQUIRED = requiredDependencies();

  private static Map<String, List<String>> requiredDependencies() {
    Map<String, List<String>> required = new LinkedHashMap<>();
    required.put("SLF4J or Logback", List.of("org.slf4j:slf4j-bom", "ch.qos.logback:logback-classic",
          "org.slf4j:slf4j-jdk-platform-logging", "org.slf4j:jul-to-slf4j",
          "org.apache.logging.log4j:log4j-to-slf4j"));
    required.put("Log4j 2", List.of("org.apache.logging.log4j:log4j-bom", "org.apache.logging.log4j:log4j-core",
          "org.apache.logging.log4j:log4j-slf4j2-impl", "org.apache.logging.log4j:log4j-jpl",
          "org.apache.logging.log4j:log4j-jul"));
    required.put("JUL", List.of("org.slf4j:slf4j-jdk14", "org.apache.logging.log4j:log4j-to-jul"));
    return required;
  }

  private LoggingGuide() { }

  /** Extracted source blocks, shared by validation and the compiled-example runner. */
  public record Setup(String gradle, String maven, String startup, String logback) { }

  /** Extracts exactly one dependency block per format within each named setup. */
  public static Map<String, Setup> extract(String text) {
    Map<String, String> sections = new LinkedHashMap<>();
    Matcher headings = Pattern.compile("(?m)^## (.+)$").matcher(withoutFencedCode(text));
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
        } else if (language.equals("xml")) {
          Element root = parseXmlFragment(body).getDocumentElement();
          for (Node node = root.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
              if ((element.getTagName().equals("dependencies")
                  || element.getTagName().equals("dependencyManagement")) && label.equals("Maven")) {
                maven.add(withoutXmlDeclaration(body));
                break;
              } else if (element.getTagName().equals("configuration")) {
                logback.add(body);
                break;
              }
            }
          }
        } else if (language.equals("groovy") && body.contains("import org.slf4j.bridge.SLF4JBridgeHandler")) {
          startup.add(body);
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

  private static String withoutFencedCode(String text) {
    StringBuilder masked = new StringBuilder(text);
    Matcher fences = Pattern.compile("(?ms)^(`{3,}|~{3,})[^\\r\\n]*\\R.*?^\\1[ \\t]*$").matcher(text);
    while (fences.find()) {
      for (int i = fences.start(); i < fences.end(); i++) {
        if (text.charAt(i) != '\n' && text.charAt(i) != '\r') {
          masked.setCharAt(i, ' ');
        }
      }
    }
    return masked.toString();
  }

  // Mask comments without moving source offsets, so matched scopes can be edited in the original text.
  private static String withoutGradleComments(String text) {
    StringBuilder code = new StringBuilder(text);
    char quote = 0;
    boolean lineComment = false;
    boolean blockComment = false;
    for (int i = 0; i < text.length(); i++) {
      char character = text.charAt(i);
      char next = i + 1 < text.length() ? text.charAt(i + 1) : 0;
      if (lineComment || blockComment) {
        if (character == '\n' || character == '\r') {
          lineComment = false;
        } else {
          code.setCharAt(i, ' ');
          if (blockComment && character == '*' && next == '/') {
            code.setCharAt(++i, ' ');
            blockComment = false;
          }
        }
      } else if (quote != 0) {
        if (character == '\\') {
          i++;
        } else if (character == quote) {
          quote = 0;
        }
      } else if (character == '\'' || character == '"') {
        quote = character;
      } else if (character == '/' && (next == '/' || next == '*')) {
        lineComment = next == '/';
        blockComment = next == '*';
        code.setCharAt(i, ' ');
        code.setCharAt(++i, ' ');
      }
    }
    return code.toString();
  }

  private static String withoutXmlDeclaration(String text) {
    return text.stripLeading().replaceFirst("^<\\?xml\\s[^?]*\\?>", "").stripLeading();
  }

  /** Parses adjacent XML roots, allowing an optional XML declaration. */
  static Document parseXmlFragment(String text) {
    return parseXml("<root>" + withoutXmlDeclaration(text) + "</root>");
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
        validateCoordinates("[" + entry.getKey() + " Gradle]",
            entry.getKey(), gradleCoordinates(entry.getValue().gradle()), versions, true);
        validateCoordinates("[" + entry.getKey() + " Maven]",
            entry.getKey(), mavenCoordinates(entry.getValue().maven()), versions, false);
      }
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException(path + ": " + ex.getMessage(), ex);
    }
  }

  private record Dependency(String coordinate, String version, boolean bom, String scope) { }

  private record GradleDeclaration(Dependency dependency, int scopeStart, int scopeEnd) { }

  private static List<GradleDeclaration> gradleDeclarations(String text) {
    List<GradleDeclaration> result = new ArrayList<>();
    String code = withoutGradleComments(text);
    Matcher matcher = COORDINATE.matcher(code);
    Matcher next = NEXT_COORDINATE.matcher(code);
    while (matcher.find()) {
      String scope = matcher.group(1);
      int scopeStart = matcher.start(1);
      int scopeEnd = matcher.end(1);
      Dependency dependency = gradleArgument(matcher, 2, scope);
      result.add(new GradleDeclaration(dependency, scopeStart, scopeEnd));
      int end = gradleArgumentEnd(code, matcher.end(), dependency.bom());
      next.region(end, code.length());
      while (next.lookingAt()) {
        dependency = gradleArgument(next, 1, scope);
        result.add(new GradleDeclaration(dependency, scopeStart, scopeEnd));
        end = gradleArgumentEnd(code, next.end(), dependency.bom());
        next.region(end, code.length());
      }
      matcher.region(end, code.length());
    }
    return result;
  }

  private static Dependency gradleArgument(Matcher matcher, int firstGroup, String scope) {
    return new Dependency(matcher.group(firstGroup + 1), matcher.group(firstGroup + 2),
        matcher.group(firstGroup) != null, scope);
  }

  private static int gradleArgumentEnd(String code, int end, boolean platform) {
    if (platform) {
      while (end < code.length() && Character.isWhitespace(code.charAt(end))) {
        end++;
      }
      if (end < code.length() && code.charAt(end) == ')') {
        end++;
      }
    }
    return end;
  }

  private static List<Dependency> gradleCoordinates(String text) {
    return gradleDeclarations(text).stream().map(GradleDeclaration::dependency).toList();
  }

  /** Changes only the requested declaration's scope, preserving its quoting, layout, and comments. */
  static String withGradleScope(String text, String coordinate, String scope) {
    List<GradleDeclaration> matches = gradleDeclarations(text).stream()
        .filter(declaration -> declaration.dependency().coordinate().equals(coordinate)).toList();
    require(matches.size() == 1, "Expected exactly one Gradle declaration for " + coordinate
        + "; found " + matches.size());
    GradleDeclaration declaration = matches.getFirst();
    return text.substring(0, declaration.scopeStart()) + scope + text.substring(declaration.scopeEnd());
  }

  private static List<Dependency> mavenCoordinates(String text) {
    Document document = parseXmlFragment(text);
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
      Map<String, String> versions, boolean gradle) {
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
        default -> null;
      };
      if (family == null) {
        continue;
      }
      if (setup.equals("SLF4J or Logback")) {
        if (dependency.coordinate().equals("org.slf4j:jul-to-slf4j")
            || (gradle && dependency.coordinate().equals("org.slf4j:slf4j-bom"))) {
          boolean compileVisible = gradle ? List.of("implementation", "api").contains(dependency.scope())
              : dependency.scope().isEmpty() || dependency.scope().equals("compile");
          require(compileVisible, path + ": " + dependency.coordinate()
              + " expected compile-visible scope (" + (gradle ? "implementation or api" : "default or compile")
              + "); found " + dependency.scope());
        }
      }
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
