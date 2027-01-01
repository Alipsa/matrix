package tech.tablesaw.io;

import java.util.List;
import tech.tablesaw.api.BooleanColumn;
import tech.tablesaw.api.DateColumn;
import tech.tablesaw.api.DateTimeColumn;
import tech.tablesaw.api.InstantColumn;
import tech.tablesaw.api.NumericColumn;
import tech.tablesaw.api.Table;
import tech.tablesaw.api.TimeColumn;
import tech.tablesaw.columns.Column;

/** Checks that a table can be stored in an XML 1.0 based format, such as XML or ODS. */
public final class XmlCharacters {

  private XmlCharacters() {
  }

  /**
   * Verifies the table name, the column names and the text values.
   *
   * @param table the table to check
   * @throws IllegalArgumentException if any of them holds a character that XML 1.0 cannot
   *     represent; the message names the location
   */
  public static void validate(Table table) {
    if (!isXmlText(table.name())) {
      throw invalidCharacter("the table name");
    }
    List<Column<?>> columns = table.columns();
    for (int i = 0; i < columns.size(); i++) {
      if (!isXmlText(columns.get(i).name())) {
        throw invalidCharacter("the name of column " + i);
      }
    }
    for (Column<?> column : columns) {
      if (canHoldText(column)) {
        validateValues(column);
      }
    }
  }

  private static boolean canHoldText(Column<?> column) {
    return !(column instanceof NumericColumn || column instanceof BooleanColumn
        || column instanceof DateColumn || column instanceof DateTimeColumn
        || column instanceof TimeColumn || column instanceof InstantColumn);
  }

  private static void validateValues(Column<?> column) {
    for (int row = 0; row < column.size(); row++) {
      if (!column.isMissing(row) && !isXmlText(String.valueOf(column.get(row)))) {
        throw invalidCharacter("column '" + column.name() + "' at row " + row);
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
