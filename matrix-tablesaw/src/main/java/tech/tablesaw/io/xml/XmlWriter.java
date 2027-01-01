package tech.tablesaw.io.xml;

import org.dom4j.Document;
import org.dom4j.DocumentHelper;
import org.dom4j.Element;
import org.dom4j.io.OutputFormat;
import org.dom4j.io.XMLWriter;
import tech.tablesaw.api.Row;
import tech.tablesaw.api.Table;
import tech.tablesaw.io.DataWriter;
import tech.tablesaw.io.Destination;
import tech.tablesaw.io.RuntimeIOException;
import tech.tablesaw.io.WriterRegistry;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Writer for XML format using dom4j.
 *
 * <p>This writer exports Tablesaw tables to XML format files. The generated XML structure is:
 * <pre>{@code
 * <table name="tableName">
 *   <tr>
 *     <td name="columnName">value</td>
 *     <td name="columnName2">value2</td>
 *   </tr>
 *   ...
 * </table>
 * }</pre>
 *
 * <p>Each row is represented as a {@code <tr>} element, with each column value as a {@code <td>}
 * element containing a name attribute for the column name and the value as text content. Null values
 * result in empty {@code <td>} elements.
 *
 * <p>The writer is automatically registered for the ".xml" extension in the default writer registry.
 *
 * @see XmlWriteOptions
 * @see XmlReader
 */
public class XmlWriter implements DataWriter<XmlWriteOptions> {

  private static final XmlWriter INSTANCE = new XmlWriter();

  static {
    register(Table.defaultWriterRegistry);
  }

  /**
   * Creates an XML writer.
   */
  public XmlWriter() {
  }

  /**
   * Register this writer with the given registry.
   *
   * @param registry the writer registry to register with
   */
  public static void register(WriterRegistry registry) {
    registry.registerExtension("xml", INSTANCE);
    registry.registerOptions(XmlWriteOptions.class, INSTANCE);
  }

  /**
   * Write the table to the destination using default options.
   *
   * @param table the table to write
   * @param dest the destination to write to
   */
  @Override
  public void write(Table table, Destination dest) {
    write(table, XmlWriteOptions.builder(dest).build());
  }

  /**
   * Write the table to an XML file using the specified options.
   *
   * <p>Creates an XML document with a root {@code <table>} element containing the table name
   * as an attribute. Each row becomes a {@code <tr>} element with {@code <td>} child elements
   * for each column value.
   *
   * @param table the table to write
   * @param options the write options specifying the destination
   * @throws RuntimeIOException if an I/O error occurs during writing
   * @throws IllegalArgumentException if the table name, a column name or a value holds a character
   *     that XML 1.0 cannot represent; nothing is written in that case
   */
  @Override
  public void write(Table table, XmlWriteOptions options) {
    validate(table);
    Document doc = DocumentHelper.createDocument();
    Element root = doc.addElement("table");
    root.addAttribute("name", table.name());
    for (Row row : table) {
      Element r = root.addElement("tr");
      for (String name : row.columnNames()) {
        var element = r.addElement("td");
        element.addAttribute("name", name);
        if (!row.isMissing(name)) {
          var value = row.getObject(name);
          element.setText(String.valueOf(value));
        }
      }
    }
    Writer destinationWriter = options.destination().writer();
    OutputFormat format = OutputFormat.createCompactFormat();
    format.setTrimText(false);
    format.setEncoding(StandardCharsets.UTF_8.name());
    format.setOmitEncoding(destinationWriter != null);
    try {
      Writer writer;
      if (destinationWriter != null) {
        writer = destinationWriter;
      } else {
        OutputStream stream = options.destination().stream();
        writer = new OutputStreamWriter(stream, StandardCharsets.UTF_8);
      }
      try (XMLWriter xmlWriter = new XMLWriter(writer, format)) {
        xmlWriter.write(doc);
      }
    } catch (IOException e) {
      throw new RuntimeIOException(e);
    }
  }

  private static void validate(Table table) {
    if (!isXmlText(table.name())) {
      throw invalidCharacter("the table name");
    }
    List<String> names = table.columnNames();
    for (int i = 0; i < names.size(); i++) {
      if (!isXmlText(names.get(i))) {
        throw invalidCharacter("the name of column " + i);
      }
    }
    for (Row row : table) {
      for (String name : names) {
        if (!row.isMissing(name) && !isXmlText(String.valueOf(row.getObject(name)))) {
          throw invalidCharacter("column '" + name + "' at row " + row.getRowNumber());
        }
      }
    }
  }

  private static boolean isXmlText(String text) {
    return text == null || text.codePoints().allMatch(c ->
        c == 0x9 || c == 0xA || c == 0xD
            || (c >= 0x20 && c <= 0xD7FF)
            || (c >= 0xE000 && c <= 0xFFFD)
            || c >= 0x10000);
  }

  private static IllegalArgumentException invalidCharacter(String location) {
    return new IllegalArgumentException("Invalid XML 1.0 character in " + location);
  }
}
