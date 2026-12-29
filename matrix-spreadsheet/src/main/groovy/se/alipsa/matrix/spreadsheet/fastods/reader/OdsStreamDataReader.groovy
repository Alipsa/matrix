package se.alipsa.matrix.spreadsheet.fastods.reader

import static se.alipsa.matrix.core.ValueConverter.asBigDecimal
import static se.alipsa.matrix.core.ValueConverter.asInteger
import static se.alipsa.matrix.spreadsheet.fastods.OdsXmlUtil.OFFICE_URN
import static se.alipsa.matrix.spreadsheet.fastods.OdsXmlUtil.TABLE_URN
import static se.alipsa.matrix.spreadsheet.fastods.OdsXmlUtil.TEXT_URN
import static se.alipsa.matrix.spreadsheet.fastods.reader.OptimizedXMLInputFactory.INSTANCE

import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.spreadsheet.fastods.FastOdsException
import se.alipsa.matrix.spreadsheet.fastods.Sheet

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

import javax.xml.stream.XMLStreamReader

/**
 * Minimal stream reader that discards styles and only reads the content
 * into a list of rows. It is the default reader for fastods.
 *
 * <h2>Empty Row Handling</h2>
 * <p>ODS files often encode blank regions with a {@code table:number-rows-repeated} attribute,
 * frequently with a huge repeat count (e.g., 1048576 rows) to represent the "rest of the sheet".</p>
 *
 * <p>This reader tracks empty rows as a pending logical count instead of materializing them
 * eagerly:</p>
 * <ul>
 *   <li>Interior empty rows (followed by populated rows inside the requested range) are
 *   materialized as null rows so positional integrity is preserved, regardless of the gap size.</li>
 *   <li>Trailing empty rows are omitted from unbounded reads, keeping memory and work bounded
 *   regardless of the repeat count.</li>
 *   <li>Bounded reads materialize exactly the requested {@code startRow}..{@code endRow} range,
 *   clipping repeated blocks arithmetically; a range requesting only blank rows returns null rows.</li>
 *   <li>Bounded reads terminate as soon as the requested end row has been passed.</li>
 * </ul>
 */
final class OdsStreamDataReader extends OdsDataReader {
  private static final Logger log = Logger.getLogger(OdsStreamDataReader)

  /**
   * Profiling statistics collector. Uses Null Object pattern to avoid branch overhead.
   * Set JVM system property -Dmatrix.spreadsheet.ods.profile=true to enable profiling.
   */
  private static final ProfileStats PROFILE_STATS = Boolean.parseBoolean(System.getProperty('matrix.spreadsheet.ods.profile'))
      ? new RealProfileStats()
      : new NoOpProfileStats()

  private static final int DEFAULT_ROW_CAPACITY = 16

  private static final String EL_TABLE = 'table'
  private static final String EL_TABLE_ROW = 'table-row'
  private static final String EL_TABLE_CELL = 'table-cell'
  private static final String EL_COVERED_TABLE_CELL = 'covered-table-cell'
  private static final String EL_ANNOTATION = 'annotation'
  private static final String EL_PARAGRAPH = 'p'
  private static final String EL_HEADING = 'h'
  private static final String ATTR_NUMBER_COLUMNS_REPEATED = 'number-columns-repeated'
  private static final String NEWLINE = '\n'

  /**
   * Adaptive row capacity tracking.
   * Learns the actual row width from parsed data to minimize ArrayList resizing.
   * Initialized to 16 (typical minimum), grows to match the widest row seen.
   */
  private int rowCapacity = DEFAULT_ROW_CAPACITY

  static OdsStreamDataReader create() {
    new OdsStreamDataReader()
  }

  Sheet processContent(final InputStream is, Object sheet, Integer startRow, Integer endRow, Integer startCol, Integer endCol) {
    Integer sheetCount = 1
    final XMLStreamReader reader = INSTANCE.createXMLStreamReader(is)
    if (sheet == null) {
      throw new FastOdsException('Sheet name or number must be provided but was null')
    }
    PROFILE_STATS.reset()
    try {
      while (reader.hasNext()) {
        reader.next()
        if (reader.isStartElement() && reader.localName == EL_TABLE) {
          // Keep the exact stored name: significant whitespace is part of the sheet identity
          String sheetName = reader.getAttributeValue(TABLE_URN, 'name')
          if (sheetName != null && (sheet == sheetName || sheet == sheetCount)) {
            // Reset rowCapacity for each sheet to learn its specific width
            rowCapacity = DEFAULT_ROW_CAPACITY
            Sheet s = processSheet(reader, startRow, endRow, startCol, endCol)
            if (s == null) {
              throw new FastOdsException("Failed to process '$sheet' in the ODS file")
            }
            s.name = sheetName
            PROFILE_STATS.log(sheetName)
            return s
          }
          sheetCount++
        }
      }
    } finally {
      reader.close()
    }
    throw new FastOdsException("Failed to find sheet '$sheet' in the ODS file")
  }

  final Sheet processSheet(final XMLStreamReader reader, final int startRow, final int endRow, int startColumn, int endColumn) {
    // Cache URN constant locally for hot path
    final String tableUrn = TABLE_URN

    Sheet sheet = new Sheet()
    long sheetStart = System.nanoTime()
    // Logical position (1-indexed) of the first row of the current physical block.
    long rowCount = 1
    // Empty rows seen since the last populated row; not yet materialized.
    long pendingEmptyRows = 0
    // Logical position (1-indexed) of the first pending empty row.
    long pendingStartRow = 1
    int maxRowWidth = 0
    boolean boundedColumns = endColumn != Integer.MAX_VALUE
    boolean boundedRows = endRow != Integer.MAX_VALUE
    // Width of materialized empty rows: null-padded to the requested slice when bounded
    int emptyRowWidth = boundedColumns ? endColumn - startColumn + 1 : 0
    while (reader.hasNext() && !(reader.isEndElement() && reader.localName == EL_TABLE)) {
      if (reader.isStartElement() && reader.localName == EL_TABLE_ROW) {
        PROFILE_STATS.incrementPhysicalRows()
        int repeatRows = parseRepeatCount(reader.getAttributeValue(tableUrn, 'number-rows-repeated'))

        // Parse this physical row ONCE (consumes until </table-row>), using learned capacity
        List<Object> rowValues = processRow(reader, startColumn, endColumn, rowCapacity)

        // Learn from actual row size for future rows
        rowCapacity = Math.max(rowCapacity, rowValues.size())

        long blockEnd = rowCount + repeatRows - 1
        boolean isEmptyRow = rowValues.isEmpty() || rowValues.every { it == null }

        if (isEmptyRow) {
          if (boundedRows && blockEnd > endRow) {
            // Block extends past the requested end: materialize the in-range part, then stop
            flushEmptyRows(sheet, pendingEmptyRows, pendingStartRow, startRow, emptyRowWidth)
            addEmptyRows(sheet, Math.max(0, endRow - Math.max(rowCount, startRow) + 1), emptyRowWidth)
            pendingEmptyRows = 0
            break
          }
          // Defer materialization: the block may be trailing padding that is never needed
          if (pendingEmptyRows == 0) {
            pendingStartRow = rowCount
          }
          pendingEmptyRows += repeatRows
        } else {
          flushEmptyRows(sheet, pendingEmptyRows, pendingStartRow, startRow, emptyRowWidth)
          pendingEmptyRows = 0
          long inRangeCount = boundedRows
              ? Math.max(0, Math.min(blockEnd, endRow) - Math.max(rowCount, startRow) + 1)
              : Math.max(0, repeatRows - (Math.max(rowCount, startRow) - rowCount))
          for (int i = 0; i < inRangeCount; i++) {
            sheet.add(new ArrayList<>(rowValues))
            PROFILE_STATS.incrementLogicalRows()
          }
          maxRowWidth = Math.max(maxRowWidth, rowValues.size())
          if (boundedRows && blockEnd > endRow) {
            break
          }
        }
        rowCount = blockEnd + 1
        if (boundedRows && rowCount > endRow) {
          break
        }
        // don't call processRow again for the same physical row
      }
      if (reader.hasNext()) {
        reader.next()
      } else {
        break
      }
    }
    if (pendingEmptyRows > 0 && boundedRows && rowCount <= endRow) {
      // Bounded read: trailing blank rows inside the requested range must be honored
      flushEmptyRows(sheet, pendingEmptyRows, pendingStartRow, startRow, emptyRowWidth)
    }
    PROFILE_STATS.addProcessSheetTime(System.nanoTime() - sheetStart)
    // Thread the requested column width into the sheet so importers can normalize
    // sparse rows to the full schema instead of letting trailing absent cells shrink it.
    sheet.columnCount = boundedColumns ? endColumn - startColumn + 1 : maxRowWidth
    return sheet
  }

  /**
   * Materialize pending empty rows, skipping rows that lie before the requested start row.
   *
   * @param sheet the sheet to add rows to
   * @param pendingEmptyRows number of deferred empty rows
   * @param pendingStartRow logical position of the first pending empty row
   * @param startRow first row of the requested range
   * @param rowWidth width of materialized rows, or 0 to add empty lists (unbounded column reads)
   */
  private static void flushEmptyRows(Sheet sheet, long pendingEmptyRows, long pendingStartRow, int startRow, int rowWidth) {
    if (pendingEmptyRows <= 0) {
      return
    }
    long skippedBeforeStart = Math.max(0, Math.min(pendingEmptyRows, startRow - pendingStartRow))
    addEmptyRows(sheet, pendingEmptyRows - skippedBeforeStart, rowWidth)
  }

  private static void addEmptyRows(Sheet sheet, long count, int rowWidth) {
    for (long i = 0; i < count; i++) {
      if (rowWidth > 0) {
        sheet.add(new ArrayList<>(Collections.nCopies(rowWidth, null)))
      } else {
        sheet.add([])
      }
      PROFILE_STATS.incrementLogicalRows()
    }
  }

  private static int parseRepeatCount(String raw) {
    if (raw == null) {
      return 1
    }
    long value
    try {
      value = Long.parseLong(raw)
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Invalid table:number-rows-repeated value '$raw'", e)
    }
    if (value < 1 || value > Integer.MAX_VALUE) {
      throw new IllegalArgumentException(
          "Invalid table:number-rows-repeated value '$raw': must be between 1 and ${Integer.MAX_VALUE}")
    }
    value as int
  }

  final static List<Object> processRow(final XMLStreamReader reader, final int startColumn, final int endColumn, final int initialCapacity) {
    long start = System.nanoTime()
    try {
      return processRowInternal(reader, startColumn, endColumn, initialCapacity)
    } finally {
      PROFILE_STATS.addProcessRowTime(System.nanoTime() - start)
    }
  }

  private static List<Object> processRowInternal(final XMLStreamReader reader, final int startColumn, final int endColumn, final int initialCapacity) {
    // Cache URN constant locally for hot path
    final String tableUrn = TABLE_URN

    // Use adaptive capacity if available, otherwise calculate from range
    int capacity = initialCapacity > 0 ? initialCapacity :
        (endColumn == Integer.MAX_VALUE ? DEFAULT_ROW_CAPACITY : Math.max(0, endColumn - startColumn + 1))
    List<Object> row = new ArrayList<>(capacity)
    int columnCount = 1

    // We enter with cursor at <table-row>; consume its children until </table-row>
    while (reader.hasNext() && !(reader.isEndElement() && reader.localName == EL_TABLE_ROW)) {
      if (endColumn != Integer.MAX_VALUE && columnCount > endColumn) {
        skipToEndRow(reader)
        break
      }
      if (reader.isStartElement() && reader.localName == EL_TABLE_CELL) {
        int repeatColumns = asInteger(reader.getAttributeValue(tableUrn, ATTR_NUMBER_COLUMNS_REPEATED) ?: 1)
        Object cellValue = extractValue(reader)
        // drain to </table-cell>
        while (reader.hasNext() && !(reader.isEndElement() && reader.localName == EL_TABLE_CELL)) {
          reader.next()
        }
        columnCount = appendRepeatedValue(row, columnCount, repeatColumns, startColumn, endColumn, cellValue)
      } else if (reader.isStartElement() && reader.localName == EL_COVERED_TABLE_CELL) {
        int repeatColumns = asInteger(reader.getAttributeValue(tableUrn, ATTR_NUMBER_COLUMNS_REPEATED) ?: 1)
        // drain to </covered-table-cell>
        while (reader.hasNext() && !(reader.isEndElement() && reader.localName == EL_COVERED_TABLE_CELL)) {
          reader.next()
        }
        columnCount = appendRepeatedValue(row, columnCount, repeatColumns, startColumn, endColumn, null)
      }
      reader.next()
    }
    return row
  }

  private static void skipToEndRow(final XMLStreamReader reader) {
    while (reader.hasNext() && !(reader.isEndElement() && reader.localName == EL_TABLE_ROW)) {
      reader.next()
    }
  }

  private static int appendRepeatedValue(List<Object> row, int columnCount, int repeatColumns,
                                         int startColumn, int endColumn, Object value) {
    if (repeatColumns == 1) {
      if (columnCount >= startColumn && columnCount <= endColumn) {
        row.add(value)
        PROFILE_STATS.incrementCellsAdded()
      } else {
        PROFILE_STATS.incrementCellsSkipped()
      }
      return columnCount + 1
    }
    int rangeStart = columnCount
    int rangeEnd = columnCount + repeatColumns - 1
    if (rangeEnd < startColumn || rangeStart > endColumn) {
      PROFILE_STATS.incrementCellsSkipped(repeatColumns)
      return columnCount + repeatColumns
    }
    int addFrom = Math.max(rangeStart, startColumn)
    int addTo = Math.min(rangeEnd, endColumn)
    int addCount = addTo - addFrom + 1
    for (int i = 0; i < addCount; i++) {
      row.add(value)
    }
    PROFILE_STATS.incrementCellsAdded(addCount)
    PROFILE_STATS.incrementCellsSkipped(repeatColumns - addCount)
    return columnCount + repeatColumns
  }

  final static Object extractValue(final XMLStreamReader reader) {
    long start = System.nanoTime()
    try {
      return extractValueInternal(reader)
    } finally {
      PROFILE_STATS.addExtractValueTime(System.nanoTime() - start)
    }
  }

  private static Object extractValueInternal(final XMLStreamReader reader) {
    // Cache URN constants locally to reduce field access overhead
    final String officeUrn = OFFICE_URN
    final String textUrn = TEXT_URN

    // Cursor is at <table:table-cell ...> here
    String valueType = reader.getAttributeValue(officeUrn, 'value-type')

    // Fast path: typed values extracted from attributes (90% of cells)
    // Using switch for better JIT optimization vs if-else chain
    if (valueType != null) {
      switch (valueType) {
        case 'boolean':
          return extractBooleanValue(reader, officeUrn)
        case 'float':
        case 'percentage':
        case 'currency':
          return extractNumericValue(reader, officeUrn)
        case 'date':
          return extractDateValue(reader, officeUrn)
        case 'time':
          return extractTimeValue(reader, officeUrn)
        case 'string':
          return extractStringValue(reader, officeUrn, textUrn)
        default:
          // fall through to text extraction for unknown types
          break
      }
    }

    // Slow path: text content from child elements (10% of cells)
    return extractTextContent(reader, textUrn)
  }

  /**
   * Extract boolean value from office:boolean-value attribute.
   */
  @SuppressWarnings('BooleanMethodReturnsNull')
  private static Boolean extractBooleanValue(final XMLStreamReader reader, final String officeUrn) {
    String v = reader.getAttributeValue(officeUrn, 'boolean-value')
    return v != null ? Boolean.parseBoolean(v) : null
  }

  /**
   * Extract numeric value from office:value attribute.
   * Handles float, percentage, and currency types.
   */
  private static BigDecimal extractNumericValue(final XMLStreamReader reader, final String officeUrn) {
    String v = reader.getAttributeValue(officeUrn, 'value')
    return v != null ? asBigDecimal(v) : null
  }

  /**
   * Extract date/datetime value from office:date-value attribute.
   * Returns LocalDate for date-only values (10 chars: YYYY-MM-DD),
   * LocalDateTime for datetime values (19+ chars: YYYY-MM-DDTHH:MM:SS). Offset values are
   * accepted and converted to their local wall-clock time.
   */
  private static Object extractDateValue(final XMLStreamReader reader, final String officeUrn) {
    String v = reader.getAttributeValue(officeUrn, 'date-value')
    if (v == null) {
      return null
    }
    if (v.length() == 10) {
      return LocalDate.parse(v)
    }
    if (!v.contains('T')) {
      try {
        return LocalDate.parse(v, DateTimeFormatter.ISO_OFFSET_DATE)
      } catch (DateTimeParseException e) {
        throw new IllegalArgumentException("Invalid office:date-value '$v'", e)
      }
    }
    try {
      return LocalDateTime.parse(v)
    } catch (DateTimeParseException ignored) {
      try {
        return OffsetDateTime.parse(v).toLocalDateTime()
      } catch (DateTimeParseException e) {
        throw new IllegalArgumentException("Invalid office:date-value '$v'", e)
      }
    }
  }

  /**
   * Extract string value from the office:string-value attribute (ODF 1.3 §19.911), which
   * holds the stored value and takes precedence over displayed paragraph text. When the
   * attribute is absent, fall back to the text content of the cell (paragraphs/headings).
   */
  private static String extractStringValue(final XMLStreamReader reader, final String officeUrn, final String textUrn) {
    String v = reader.getAttributeValue(officeUrn, 'string-value')
    if (v != null) {
      return v
    }
    extractTextContent(reader, textUrn)
  }

  /**
   * Extract time duration value from office:time-value attribute.
   */
  private static Duration extractTimeValue(final XMLStreamReader reader, final String officeUrn) {
    String v = reader.getAttributeValue(officeUrn, 'time-value')
    return v != null ? Duration.parse(v) : null
  }

  /**
   * Extract text content from child elements (text:p, text:s, etc.).
   * Pre-allocates StringBuilder with 64-char capacity to reduce resizing.
   * Handles empty/self-closing cells by returning null.
   */
  private static void appendParagraphBreak(StringBuilder text) {
    if (text.length() > 0) {
      text.append(NEWLINE)
    }
  }

  @SuppressWarnings('UnnecessaryToString')
  private static String extractTextContent(final XMLStreamReader reader, final String textUrn) {
    // Pre-allocate typical cell text size to reduce StringBuilder resizing
    StringBuilder text = new StringBuilder(64)
    boolean inParagraph = false

    while (reader.hasNext()) {
      int eventType = reader.next()

      // Fast path: character data (most common in text cells)
      if (inParagraph && (eventType == XMLStreamReader.CHARACTERS ||
          eventType == XMLStreamReader.CDATA ||
          eventType == XMLStreamReader.SPACE)) {
        text.append(reader.getText())
        continue
      }

      // Element handling
      if (eventType == XMLStreamReader.START_ELEMENT) {
        String localName = reader.localName  // Cache to avoid repeated calls
        if (localName == EL_ANNOTATION && OFFICE_URN == reader.namespaceURI) {
          skipElement(reader, OFFICE_URN, EL_ANNOTATION)
          continue
        }
        inParagraph = handleTextStartElement(reader, text, textUrn, inParagraph)
      } else if (eventType == XMLStreamReader.END_ELEMENT) {
        if ((reader.localName == EL_PARAGRAPH || reader.localName == EL_HEADING) && TEXT_URN == reader.namespaceURI) {
          inParagraph = false
        } else if (reader.localName == EL_TABLE_CELL) {
          // Stop at end of cell (covers empty/self-closing cells)
          break
        }
      }
    }

    String s = text.toString()
    return s.isEmpty() ? null : s
  }

  private static boolean handleTextStartElement(XMLStreamReader reader, StringBuilder text, String textUrn, boolean inParagraph) {
    if (TEXT_URN != reader.namespaceURI) {
      return inParagraph
    }
    String localName = reader.localName
    if (localName == EL_PARAGRAPH || localName == EL_HEADING) {
      appendParagraphBreak(text)
      return true
    }
    if (localName == 's') {
      // <text:s c="N"/> ⇒ N spaces (default 1)
      int numSpaces = asInteger(reader.getAttributeValue(textUrn, 'c')) ?: 1
      text.append(' '.repeat(numSpaces))
    } else if (localName == 'line-break') {
      text.append(NEWLINE)
    } else if (localName == 'tab') {
      text.append('\t')
    }
    inParagraph
  }

  /** Advance the reader past the matching end element of the current start element. */
  private static void skipElement(final XMLStreamReader reader, final String namespaceUri, final String localName) {
    int depth = 1
    while (reader.hasNext() && depth > 0) {
      int event = reader.next()
      if (event == XMLStreamReader.START_ELEMENT && reader.localName == localName && namespaceUri == reader.namespaceURI) {
        depth++
      } else if (event == XMLStreamReader.END_ELEMENT && reader.localName == localName && namespaceUri == reader.namespaceURI) {
        depth--
      }
    }
  }

  /**
   * Abstract base class for profiling statistics.
   * Uses Null Object pattern to avoid branching overhead in hot paths.
   */
  private static abstract class ProfileStats {

    abstract void reset()
    abstract void log(String sheetName)
    abstract void incrementPhysicalRows()
    abstract void incrementLogicalRows()
    abstract void incrementCellsAdded()
    abstract void incrementCellsSkipped()
    abstract void incrementCellsSkipped(int count)
    abstract void incrementCellsAdded(int count)
    abstract void addExtractValueTime(long nanos)
    abstract void addProcessRowTime(long nanos)
    abstract void addProcessSheetTime(long nanos)

    // Support ++ operator
    ProfileStats next() { return this }

  }

  /**
   * No-op implementation for production use (profiling disabled).
   * All methods are empty to eliminate overhead.
   */
  private static final class NoOpProfileStats extends ProfileStats {

    @Override void reset() {}
    @Override void log(String sheetName) {}
    @Override void incrementPhysicalRows() {}
    @Override void incrementLogicalRows() {}
    @Override void incrementCellsAdded() {}
    @Override void incrementCellsSkipped() {}
    @Override void incrementCellsSkipped(int count) {}
    @Override void incrementCellsAdded(int count) {}
    @Override void addExtractValueTime(long nanos) {}
    @Override void addProcessRowTime(long nanos) {}
    @Override void addProcessSheetTime(long nanos) {}

  }

  /**
   * Real implementation for profiling use.
   * Collects and logs detailed performance statistics.
   */
  private static final class RealProfileStats extends ProfileStats {

    long physicalRows = 0
    long logicalRows = 0
    long cellsAdded = 0
    long cellsSkipped = 0
    long extractValueCalls = 0
    long extractValueNanos = 0
    long processRowNanos = 0
    long processSheetNanos = 0

    @Override
    void reset() {
      physicalRows = 0
      logicalRows = 0
      cellsAdded = 0
      cellsSkipped = 0
      extractValueCalls = 0
      extractValueNanos = 0
      processRowNanos = 0
      processSheetNanos = 0
    }

    @Override
    void log(String sheetName) {
      long sheetMs = nanosToMillis(processSheetNanos)
      long rowMs = nanosToMillis(processRowNanos)
      long extractMs = nanosToMillis(extractValueNanos)
      long avgExtract = extractValueCalls == 0 ? 0L : ((extractMs / extractValueCalls) as long)
      String message = "ODS profile ${sheetName}: sheet=${sheetMs} ms, rows(physical/logical)=${physicalRows}/${logicalRows}, " +
          "cells(added/skipped)=${cellsAdded}/${cellsSkipped}, extractValue=${extractMs} ms (calls=${extractValueCalls}, avg=${avgExtract} ms), " +
          "processRow=${rowMs} ms"
      log.info(message)
    }

    @Override void incrementPhysicalRows() { physicalRows++ }
    @Override void incrementLogicalRows() { logicalRows++ }
    @Override void incrementCellsAdded() { cellsAdded++ }
    @Override void incrementCellsSkipped() { cellsSkipped++ }
    @Override void incrementCellsSkipped(int count) { cellsSkipped += count }
    @Override void incrementCellsAdded(int count) { cellsAdded += count }

    @Override
    void addExtractValueTime(long nanos) {
      extractValueCalls++
      extractValueNanos += nanos
    }

    @Override
    void addProcessRowTime(long nanos) {
      processRowNanos += nanos
    }

    @Override
    void addProcessSheetTime(long nanos) {
      processSheetNanos += nanos
    }

    private static long nanosToMillis(long nanos) {
      return (nanos / 1_000_000L) as long
    }

  }

}
