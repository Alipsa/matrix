package tech.tablesaw.io.xml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.tablesaw.api.StringColumn;
import tech.tablesaw.api.Table;

class XmlNonUtf8DefaultEncodingTest {

  @Test
  void writesCorrectDeclarationsForStreamAndWriterDestinations() {
    assertNotEquals(StandardCharsets.UTF_8, Charset.defaultCharset());
    Table table = Table.create("people").addColumns(StringColumn.create("name", new String[] {"Åsa"}));

    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    table.write().usingOptions(XmlWriteOptions.builder(bytes).build());
    String streamXml = bytes.toString(StandardCharsets.UTF_8);
    assertTrue(streamXml.contains("encoding=\"UTF-8\""));
    assertTrue(streamXml.contains("Åsa"));

    StringWriter writer = new StringWriter();
    table.write().usingOptions(XmlWriteOptions.builder(writer).build());
    String writerXml = writer.toString();
    assertTrue(writerXml.startsWith("<?xml version=\"1.0\"?>"));
    assertFalse(writerXml.contains("encoding="));
    assertTrue(writerXml.contains("Åsa"));
  }

  @Test
  void readsByteSourcesIndependentlyOfTheDefaultEncoding(@TempDir Path tempDir) throws IOException {
    assertNotEquals(StandardCharsets.UTF_8, Charset.defaultCharset());
    byte[] utf8 = "<table><tr><td name=\"name\">\u00c5sa \u20ac</td></tr></table>"
        .getBytes(StandardCharsets.UTF_8);
    Path file = Files.write(tempDir.resolve("people.xml"), utf8);

    assertEquals("\u00c5sa \u20ac", first(XmlReadOptions.builder(file.toFile())));
    assertEquals("\u00c5sa \u20ac", first(XmlReadOptions.builder(new ByteArrayInputStream(utf8))));
    assertEquals("\u00c5sa \u20ac", first(XmlReadOptions.builder(file.toUri().toURL())));
    assertEquals("\u00c5sa \u20ac",
        first(XmlReadOptions.builder(file.toFile()).charset(StandardCharsets.UTF_8)));
  }

  private static Object first(XmlReadOptions.Builder builder) {
    return Table.read().usingOptions(builder.build()).column(0).get(0);
  }
}
