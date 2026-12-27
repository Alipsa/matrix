package se.alipsa.matrix.core

import groovy.transform.CompileDynamic
import groovy.transform.PackageScope

import se.alipsa.matrix.core.util.ClassUtils
import se.alipsa.matrix.core.util.ClipboardUtil
import se.alipsa.matrix.core.util.CsvHelper
import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.core.util.SourceNameUtil

import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Array
import java.sql.Blob
import java.sql.Clob
import java.sql.ResultSet
import java.sql.ResultSetMetaData
import java.sql.Time
import java.sql.Timestamp
import java.sql.Types
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.OffsetDateTime
import java.time.OffsetTime
import java.time.Period
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Fluent builder for constructing matrices from rows, columns, files, streams, CSV text and JDBC results.
 */
@SuppressWarnings(['JavadocMissingParamDescription', 'JavadocEmptyReturnTag'])
class MatrixBuilder {

  private static final String TRIM_OPTION = 'trim'

  private static final Logger log = Logger.getLogger(MatrixBuilder)

  private static final List<String> DEFAULT_NULL_STRINGS = ['NULL', 'null', 'NA']
  private static final String DOT = '.'
  private static final String COMMA = ','
  private static final int UNKNOWN_SIZE = -1
  private static final int ARRAY_CLASS_PREFIX_LENGTH = 2
  private static final String ARRAY_PREFIX = '['
  private static final Map<String, Class> PRIMITIVE_ARRAY_COMPONENTS = [
      Z: boolean,
      B: byte,
      C: char,
      D: double,
      F: float,
      I: int,
      J: long,
      S: short
  ]
  private static final String NAME_DIRECTIVE = 'name:'
  private static final String METADATA_DIRECTIVE = 'metadata.'
  private static final String INDEX_DIRECTIVE = 'index:'
  private static final String TYPES_DIRECTIVE = 'types:'
  private static final String TRUE_TEXT = 'true'
  private static final String FALSE_TEXT = 'false'
  private static final Map<String, Class> TYPE_ALIASES = [
      int           : Integer,
      Integer       : Integer,
      long          : Long,
      Long          : Long,
      short         : Short,
      Short         : Short,
      byte          : Byte,
      Byte          : Byte,
      float         : Float,
      Float         : Float,
      double        : Double,
      Double        : Double,
      char          : Character,
      Character     : Character,
      boolean       : Boolean,
      Boolean       : Boolean,
      String        : String,
      BigDecimal    : BigDecimal,
      BigInteger    : BigInteger,
      Number        : Number,
      Object        : Object,
      LocalDate     : LocalDate,
      LocalDateTime : LocalDateTime,
      LocalTime     : LocalTime,
      YearMonth     : YearMonth,
      Year          : Year,
      MonthDay      : MonthDay,
      DayOfWeek     : DayOfWeek,
      OffsetDateTime: OffsetDateTime,
      OffsetTime    : OffsetTime,
      ZonedDateTime : ZonedDateTime,
      Instant       : Instant,
      Duration      : Duration,
      Period        : Period,
      ZoneId        : ZoneId,
      ZoneOffset    : ZoneOffset,
      Date          : Date,
      Time          : Time,
      Timestamp     : Timestamp
  ].asImmutable()

  String matrixName
  List<String> headerList
  List<List> columns
  List<Class> dataTypes
  Map<String, Object> metadata = [:]
  private List<String> indexColumns = null
  private int explicitRowCount = 0

  /**
   * Create a MatrixBuilder with no name. This is package scoped as the way to create a MatrixBuilder
   * is by using the Matrix.builder() methods.
   *
   * @return a new MatrixBuilder
   */
  @PackageScope
  MatrixBuilder() {}

  /**
   * Create a MatrixBuilder with a matrix name. This is package scoped as the way to create a MatrixBuilder
   * is by using the Matrix.builder() methods.
   *
   * @param matrixName
   */
  @PackageScope
  MatrixBuilder(String matrixName) {
    this.matrixName = matrixName
  }

  /**
   * Replaces the column data and clears a previous zero-column row count.
   * @param columns replacement column data
   */
  void setColumns(List<List> columns) {
    this.@columns = columns
    explicitRowCount = 0
  }

  Matrix build() {
    Matrix m = new Matrix(matrixName, headerList, columns, dataTypes)
    if (explicitRowCount > 0) {
      m.setRowCount(explicitRowCount)
    }
    if (!metadata.isEmpty()) {
      m.metaData.putAll(metadata)
    }
    if (indexColumns != null && !indexColumns.isEmpty()) {
      m.createIndex(indexColumns as String[])
    }
    m
  }

  private void clearPendingIndexColumns() {
    indexColumns = null
  }

  MatrixBuilder matrixName(String name) {
    this.matrixName = name
    this
  }

  MatrixBuilder columnNames(List<String> columnNames) {
    clearPendingIndexColumns()
    headerList = columnNames
    this
  }

  MatrixBuilder columnNames(Set<String> columnNames) {
    clearPendingIndexColumns()
    headerList = new ArrayList<>(columnNames)
    this
  }

  MatrixBuilder columnNames(String... colNames) {
    columnNames(colNames as List<String>)
  }

  MatrixBuilder columnNames(Matrix template) {
    columnNames(template.columnNames())
  }

  /**
   * Populate the data of the Matrix. Use only one of rows, rowList, columns or data methods i.e.
   * either provide the rows (observations) or the columns (variables) or one of the data methods
   * if you use multiple ones, only the last one will be used.
   *
   * @param columns a list of variables
   * @return this builder
   */
  MatrixBuilder columns(List<List> columns) {
    clearPendingIndexColumns()
    if (columns.size() > 0 && !(columns[0] instanceof List)) {
      throw new IllegalArgumentException("The List of columns does not contain lists but ${columns[0].class}")
    }
    this.explicitRowCount = 0
    this.columns = columns
    this
  }

  MatrixBuilder columns(List... columns) {
    clearPendingIndexColumns()
    this.explicitRowCount = 0
    this.columns = columns as List<List>
    this
  }

  /**
   * Populate the Matrix from column-oriented map data.
   * Both raw {@code Map<String, List>} and typed list maps are accepted for Java source compatibility.
   *
   * @param columnData map of column names to column values
   * @return this builder
   */
  MatrixBuilder columns(Map<String, ? extends List> columnData) {
    clearPendingIndexColumns()
    int expectedSize = UNKNOWN_SIZE
    columnData.each { k, v ->
      int size = v == null ? 0 : v.size()
      if (expectedSize < 0) {
        expectedSize = size
      } else if (size != expectedSize) {
        throw new IllegalArgumentException(
            "Column '$k' has $size rows but previous columns have $expectedSize rows; all columns must have the same size"
        )
      }
    }
    List<String> headers = []
    List<List> cols = []
    columnData.each { k, v ->
      headers << String.valueOf(k)
      cols << (v == null ? [] : v.collect())
    }
    columnNames(headers)
    columns(cols)
    this
  }

  /**
   * Populate the data of the Matrix. Use only one of rows, rowList, columns or data methods i.e.
   * either provide the rows (observations) or the columns (variables) or one of the data methods
   * if you use multiple ones, only the last one will be used.
   *
   * @param rows a list of observations
   * @return this builder
   */
  MatrixBuilder rows(List<List> rows) {
    clearPendingIndexColumns()
    if (rows == null || rows.isEmpty()) {
      return this
    }
    if (rows.every { it == null || it.isEmpty() }) {
      this.columns = []
      this.explicitRowCount = rows.size()
      return this
    }
    validateRowWidths(rows)
    this.explicitRowCount = 0
    this.columns = rows.transpose()
    this
  }

  /**
   * Allows for incremental building of the matrix by adding rows one by one.
   *
   * @param row a list of values to add to the matrix
   * @return this builder
   */
  MatrixBuilder addRow(List row) {
    clearPendingIndexColumns()
    if (row == null) {
      throw new IllegalArgumentException('Row cannot be null')
    }
    if (columns == null) {
      columns = []
    }
    int expectedSize = columns.isEmpty() && !noColumnNames() ? headerList.size() : columns.size()
    if (expectedSize > 0 && row.size() != expectedSize) {
      throw new IllegalArgumentException(
          "The number of elements in the row (${row.size()}) does not match the number of columns (${expectedSize})"
      )
    }
    if (!row.isEmpty()) {
      explicitRowCount = 0
    }
    row.eachWithIndex { it, idx ->
      if (columns.size() <= idx) {
        columns << []
      }
      columns[idx] << it
    }
    this
  }

  /**
   * Allows for incremental building of the matrix by adding rows one by one.
   * This should NOT be used with a combination with rows, rowList, columns or data methods UNLESS
   * you purposely want to add a row to the existing bulk data.
   *
   * @param rowDate the values to add to the matrix
   * @return this builder
   */
  MatrixBuilder addRow(Object... rowData) {
    addRow(rowData as List)
  }

  /**
   * Populate the data of the Matrix. Use only one of rows, rowList, columns or data methods i.e.
   * either provide the rows (observations) or the columns (variables) or one of the data methods
   * if you use multiple ones, only the last one will be used.
   * This method populates column names, types and data so is superior if you have a list of Row
   * instead of only a List of List.
   *
   * @param rows a list of observations
   * @return this builder
   */
  MatrixBuilder rowList(List<Row> rows) {
    if (rows.isEmpty()) {
      return this
    }
    Row row = rows.first()
    columnNames(row.columnNames())
    types(row.types())
    this.rows(rows as List<List>)
  }

  /**
   * Build a Matrix (Column names, data content, types) from a List of Maps.
   * The types are assigned from the data in the first row. Each map has the column name as key and the data content
   * as value.
   *
   * @param rows
   * @return
   */
  MatrixBuilder mapList(List<Map> rows) {
    if (rows.isEmpty()) {
      return this
    }
    Map<String, ?> row = rows.first()
    List keys = row.keySet() as List
    List<String> headers = keys.collect { String.valueOf(it) }
    columnNames(headers)
    List<Class> t = []
    row.each {
      t << it.value?.class ?: Object
    }
    types(t)
    def r = rows.collect { Map values ->
      keys.collect { key -> values[key] }
    }
    this.rows(r)
  }

  // This allows us to extract ginq results without relying on ginq as a dependency
  @CompileDynamic
  MatrixBuilder ginqResult(Object ginqResult) {
    if (ginqResult == null) {
      return this
    }
    if ('QueryableCollection' == ginqResult.class.getSimpleName()) {
      // this is a QueryableCollection (from GINQ) we need to convert it. We can only read it once and
      // some data contains desirable metadata that we want (hence toList() is a no-go)
      List r = []
      ginqResult.each {
        r << it
      }
      if (r.isEmpty()) {
        return this
      }
      Object row = r.first()
      if (row instanceof Row) {
        // This happens when the whole object is returned in ginq (as a result of querying a Matrix)
        columnNames(row.columnNames())
        types(row.types())
        rows(r)
      } else if ('NamedRecord' == row.class.simpleName) {
        // this happens when a select contains more than one named item
        List<String> colNames = row.getNameList()
        List<Class> t = []
        boolean isTypesCollected = false
        def rowValues = []
        r.each { namedRecord ->
          def vals = []
          colNames.each {
            vals << namedRecord[it]
            if (!isTypesCollected) {
              t << (namedRecord[it]?.class ?: Object)
            }
          }
          isTypesCollected = true
          rowValues << vals
        }
        columnNames(colNames)
        rows(rowValues)
        types(t)
      } else if (row instanceof Collection) {
        // assuming it is some list of data equivalent to a row, not sure if this ever happens
        def ct = []
        r.first().each {
          ct << (it?.class ?: Object)
        }
        types(ct)
        rows(r)
      } else {
        // This happens when a single variable is selected
        types([r.first()?.class ?: Object])
        columns([r])
      }
    } else {
      throw new IllegalArgumentException("Dont know what to do with $ginqResult.class")
    }
  }

  /**
   * Takes a List of objects and turn them into rows using reflection
   * The names of the variables will be the column names sorted alphabetically
   * Example:
   * <code><pre>
   * class Person {
   *   String name
   *   int id
   *
   *   Person(int id, String name) {
   *     this.id = id
   *     this.name = name
   *   }
   * }
   * def observations = [new Person(1, 'Per'), new Person(2, 'Louise')]
   * def m = Matrix.builder().data(observations).build()
   * assert m[0, 'id'] == 1
   * assert m[1, 1} == 'Louise'
   * </pre></code>
   *
   * Note: this is a bit experimental as it uses some reflection magic to guess the structure
   * of the custom objects. If your custom objects are POJOS it should be fine, but if you do something more
   * exotic, you are probably better off converting the data to a List of List of values and use the
   * rows() method instead.
   *
   * @param observations
   * @return
   */
  MatrixBuilder data(List observations) {
    if (observations == null || observations.isEmpty()) {
      throw new IllegalArgumentException('The list of observations contains no data')
    }
    Object o = observations.first()
    List<String> colNames = o.class.declaredFields
        .findAll { !it.synthetic && !Modifier.isStatic(it.modifiers) }
        *.name
        .sort()
    List<List> rowList = []
    List row
    observations.each { obs ->
      row = []
      colNames.each { p ->
        if (obs == null || p == null) {
          row << null
        } else {
          row.add(obs.getProperties().get(p))
          //row << obs.properties.(p)
        }
      }
      rowList << row
    }
    columnNames(colNames)
    rows(rowList)
    this
  }

  /**
   * Populate the Matrix from column-oriented map data.
   * Delegates to {@link #columns(Map)}.
   *
   * @param columnData map of column names to column values
   * @return this builder
   */
  MatrixBuilder data(Map<String, ? extends List> columnData) {
    columns(columnData)
  }

  MatrixBuilder data(Grid grid) {
    rows(grid.data)
  }

  /**
   * The cvs parsing is fast but rather primitive. For a much more thorough solution, use the CsvImporter in the
   * matrix-csv library.
   *
   * Physical-line reader: multiline quoted cells and comment directives are unsupported.
   *
   * @param file
   * @param delimiter column separator, default ','
   * @param stringQuote quote token, default empty (disabled)
   * @param firstRowAsHeader true by default
   * @return
   */
  MatrixBuilder data(File file, String delimiter = ',', String stringQuote = '', boolean firstRowAsHeader = true, List<String> nullStrings=DEFAULT_NULL_STRINGS) {
    data(Files.newInputStream(file.toPath()), delimiter, stringQuote, firstRowAsHeader, nullStrings)
    if (noName()) {
      matrixName(SourceNameUtil.matrixName(file))
    }
    this
  }

  /**
   * The cvs parsing is fast but rather primitive. For a much more thorough solution, use the CsvImporter in the
   * matrix-csv library.
   *
   * Physical-line reader: multiline quoted cells and comment directives are unsupported.
   *
   * @param file
   * @param delimiter column separator, default ','
   * @param stringQuote quote token, default empty (disabled)
   * @param firstRowAsHeader true by default
   * @return
   */
  MatrixBuilder data(Path file, String delimiter = ',', String stringQuote = '', boolean firstRowAsHeader = true, List<String> nullStrings=DEFAULT_NULL_STRINGS) {
    data(Files.newInputStream(file), delimiter, stringQuote, firstRowAsHeader, nullStrings)
    if (noName()) {
      matrixName(SourceNameUtil.stripExtension(file.getFileName().toString()))
    }
    this
  }

  /**
   * Add data from the url to the csv specified to the matrix.
   * Note: The cvs parsing is reasonably fast but rather primitive and does not handle BOMs or irregularities well.
   * For a much more robust solution, use the CsvImporter in the matrix-csv library.
   *
   * Physical-line reader: multiline quoted cells and comment directives are unsupported.
   *
   * @param url
   * @param delimiter column separator, default ','
   * @param stringQuote quote token, default empty (disabled)
   * @param firstRowAsHeader true by default
   * @return
   */
  MatrixBuilder data(URL url, String delimiter = ',', String stringQuote = '', boolean firstRowAsHeader = true, List<String> nullStrings=DEFAULT_NULL_STRINGS) {
    try (InputStream inputStream = url.openStream()) {
      String n = SourceNameUtil.matrixName(url)
      data(inputStream, delimiter, stringQuote, firstRowAsHeader, nullStrings)
      if (noName()) {
        matrixName(n)
      }
    }
    this
  }

  /**
   * Add data from the url to the csv specified (in String format) to the matrix.
   * note: The cvs parsing is fast but rather primitive and does not handle BOMs or irregularities well.
   * For a much more robust solution, use the CsvImporter in the
   * matrix-csv library.
   *
   * @param url the url to the csv file
   * @param delimiter the delimiter to use, default is ','
   * @param stringQuote the string quote to use, default is ''
   * @param firstRowAsHeader if true, the first row is used as header, default is true
   * @return this builder
   */
  MatrixBuilder data(String url, String delimiter = ',', String stringQuote = '', boolean firstRowAsHeader = true, List<String> nullStrings=DEFAULT_NULL_STRINGS) {
    data(new URI(url).toURL(), delimiter, stringQuote, firstRowAsHeader, nullStrings)
  }

  /**
   * The cvs parsing is fast but rather primitive. For a much more thorough solution, use the CsvImporter in the
   * matrix-csv library.
   *
   * Physical-line reader: multiline quoted cells and comment directives are unsupported.
   *
   * @param inputStream
   * @param delimiter column separator, default ','
   * @param stringQuote quote token, default empty (disabled)
   * @param firstRowAsHeader true by default
   * @return
   */
  MatrixBuilder data(InputStream inputStream, String delimiter = ',', String stringQuote = '', boolean firstRowAsHeader = true, List<String> nullStrings=DEFAULT_NULL_STRINGS) {
    try (InputStreamReader reader = new InputStreamReader(inputStream)) {
      parseDelimitedRows(reader.readLines(), delimiter, stringQuote, firstRowAsHeader, nullStrings)
    }
    this
  }

  /**
   * Populate the data of the Matrix from a CSV string. This method is useful for reading
   * CSV strings that were created using Matrix.toCsvString(), especially when includeTypes is true.
   * The CSV string can include comment headers:
   * <ul>
   *   <li>#name: matrixName</li>
   *   <li>#types: String,Integer,BigDecimal</li>
   *   <li>#index: col1,col2 (creates an index via {@link Matrix#createIndex})</li>
   *   <li>#metadata.key: value</li>
   * </ul>
   *
   * <p><b>Comment-only input:</b> When {@code firstRowAsHeader} is {@code false}, a
   * {@code #types:} directive establishes the schema width and generates forward column
   * names ({@code c1}, {@code c2}, ...). A {@code #index:} directive names indexed columns
   * but does not establish the column set. If no {@code #types:} directive is present the
   * result has zero columns. A headerless {@code #index:} column that is not generated by
   * the schema is rejected with an {@code IllegalArgumentException}.</p>
   *
   * <p>When {@code firstRowAsHeader} is {@code true} and no data row is available to supply
   * a header, an {@code IllegalArgumentException} is thrown explaining that the header row
   * is missing.</p>
   *
   * <p><b>Metadata Parsing:</b> Metadata values are parsed and converted to the appropriate type:
   * <ul>
   *   <li>Boolean: true/false (case insensitive)</li>
   *   <li>Number: numeric strings are converted to Integer, Long, or BigDecimal</li>
   *   <li>LocalDate: ISO date format (yyyy-MM-dd)</li>
   *   <li>LocalDateTime: ISO datetime format (yyyy-MM-ddTHH:mm:ss)</li>
   *   <li>String: all other values</li>
   * </ul>
   *
   * Supports quoted embedded row delimiters. Cells are trimmed by default; Boolean
   * {@code trim: false} preserves header/value whitespace inside and outside quotes.
   * The trimmed value is still used for nullStrings matching, even when quoted.
   * Non-String/Object #types conversions receive trimmed text; String/Object values
   * retain whitespace. Index directives trim their names and require exact header
   * matches, so padded headers cannot be indexed using the current directive syntax.
   * With default or explicit LF record separators, structural CRLF is removed in
   * every splitting path. An unmatched CR at EOF remains data with trim disabled;
   * unlike matrix-csv's automatic CR record detection, CR-only detection is not added.
   * For example, {@code csvString('" name "\n" Alice "\n', [trim: false])}
   * preserves both the padded header and value. A stray field-start quote closed on a
   * later line can merge records indistinguishably from an intentional multiline cell.
   * File/Path/URL/InputStream data methods read physical lines and do not support multiline
   * quoted cells or comment directives; their default stringQuote is empty.
   * @param content the CSV string to parse
   * @param options optional parameters:
   *   - quoteString (String) string quote, default '"'
   *   - delimiter (String) column delimiter, default ','
   *   - rowDelimiter (String) row delimiter, default '\\n'
   *   - lineComment (String) comment prefix, default '#'
   *   - firstRowAsHeader (boolean) default true
   *   - trim (Boolean) default true; explicit null, Strings and numbers are rejected
   *   - nullStrings (List<String>) list of strings to treat as null
   * @return this builder
   * @throws IllegalArgumentException if trim is not a Boolean, the CSV content is empty,
   *         the header row is missing, or an index column does not exist in the resolved column names
   */
  MatrixBuilder csvString(String content, Map options = [:]) {
    if (content == null || content.isEmpty()) {
      throw new IllegalArgumentException('Empty CSV content')
    }
    if (options.containsKey(TRIM_OPTION) && !(options.trim instanceof Boolean)) {
      throw new IllegalArgumentException('trim must be a Boolean')
    }
    boolean trimValues = options.containsKey(TRIM_OPTION) ? (Boolean) options.trim : true
    String quoteString = options.containsKey('quoteString') ? options.quoteString as String : '"'
    String delimiter = options.containsKey('delimiter') ? options.delimiter as String : ','
    String rowDelimiter = options.containsKey('rowDelimiter')
        ? options.rowDelimiter as String
        : (options.rowdelimiter as String ?: '\n')
    String lineComment = options.containsKey('lineComment')
        ? options.lineComment as String
        : (options.linecomment as String ?: '#')
    boolean firstRowAsHeader = options.containsKey('firstRowAsHeader')
        ? options.firstRowAsHeader as boolean
        : true
    List<String> nullStrings = options.containsKey('nullStrings')
        ? options.nullStrings as List<String>
        : DEFAULT_NULL_STRINGS

    List<String> lines = CsvHelper.splitRecords(content, delimiter, rowDelimiter, quoteString, lineComment)
    while (!lines.isEmpty() && lines.last().isEmpty()) {
      lines.remove(lines.size() - 1)
    }
    parseDelimitedRows(lines, delimiter, quoteString, firstRowAsHeader, nullStrings, lineComment, trimValues)
  }

  /**
   * Populate the data of the Matrix from the system clipboard.
   *
   * <p>This method delegates to {@link #csvString(String, Map)}. If the clipboard is empty,
   * an {@code IllegalArgumentException} with a clipboard-specific message is thrown.</p>
   *
   * @param options optional parameters:
   *   - quoteString (String) string quote, default '"'
   *   - delimiter (String) column delimiter, default ','
   *   - rowDelimiter (String) row delimiter, default '\\n'
   *   - lineComment (String) comment prefix, default '#'
   *   - firstRowAsHeader (boolean) default true
   *   - trim (Boolean) default true; explicit null, Strings and numbers are rejected
   *   - nullStrings (List<String>) list of strings to treat as null
   * @return this builder
   * @throws IllegalArgumentException if the clipboard is empty or the CSV is malformed
   */
  MatrixBuilder clipboard(Map options = [:]) {
    String content = ClipboardUtil.readText()
    if (content == null || content.isEmpty()) {
      throw new IllegalArgumentException('Clipboard content is empty')
    }
    return csvString(content, options)
  }

  private MatrixBuilder parseDelimitedRows(List<String> lines, String delimiter, String stringQuote, boolean firstRowAsHeader, List<String> nullStrings) {
    parseDelimitedRows(lines, delimiter, stringQuote, firstRowAsHeader, nullStrings, null)
  }

  private MatrixBuilder parseDelimitedRows(List<String> lines, String delimiter, String stringQuote, boolean firstRowAsHeader, List<String> nullStrings, String lineComment, boolean trimValues = true) {
    Map parsed = readDelimitedContent(lines, delimiter, stringQuote, nullStrings, lineComment, trimValues)
    List<List> data = parsed.data as List<List>
    int maxCols = parsed.maxCols as int
    List<Class> parsedTypes = parsed.types as List<Class>
    String parsedName = parsed.name as String
    List<String> parsedIndex = parsed.index as List<String>
    Map<String, Object> parsedMetadata = parsed.metadata as Map<String, Object>

    List<String> headerNames = firstRowAsHeader ? extractHeader(data) : generatedColumnNames(data, maxCols, parsedTypes)
    validateParsedIndex(parsedIndex, headerNames)
    convertParsedTypes(data, parsedTypes)
    applyParsedContent(data, headerNames, parsedTypes, parsedName, parsedMetadata, parsedIndex)
    this
  }

  private static Map readDelimitedContent(List<String> lines, String delimiter, String stringQuote, List<String> nullStrings, String lineComment, boolean trimValues) {
    Map directives = [types: null, name: null, index: null, metadata: [:]]
    List<List> data = []
    int maxCols = 0
    lines.each { String line ->
      if (!parseCommentLine(line, lineComment, directives)) {
        List row = parseDelimitedDataRow(line, delimiter, stringQuote, nullStrings, trimValues)
        maxCols = Math.max(maxCols, row.size())
        data << row
      }
    }
    directives.data = data
    directives.maxCols = maxCols
    directives
  }

  private static boolean parseCommentLine(String line, String lineComment, Map directives) {
    if (lineComment == null || lineComment.isEmpty()) {
      return false
    }
    String trimmed = line.trim()
    if (!trimmed.startsWith(lineComment)) {
      return false
    }
    String after = trimmed.substring(lineComment.length()).trim()
    String lowerAfter = after.toLowerCase(Locale.ROOT)
    if (lowerAfter.startsWith(NAME_DIRECTIVE)) {
      String nameSpec = after.substring(NAME_DIRECTIVE.length()).trim()
      if (!nameSpec.isEmpty()) {
        directives.name = nameSpec
      }
    } else if (lowerAfter.startsWith(METADATA_DIRECTIVE)) {
      parseMetadataDirective(after.substring(METADATA_DIRECTIVE.length()), directives.metadata as Map<String, Object>)
    } else if (lowerAfter.startsWith(INDEX_DIRECTIVE)) {
      String indexSpec = after.substring(INDEX_DIRECTIVE.length()).trim()
      if (!indexSpec.isEmpty()) {
        directives.index = indexSpec.split(COMMA)*.trim().findAll { !it.isEmpty() } as List<String>
      }
    } else if (lowerAfter.startsWith(TYPES_DIRECTIVE)) {
      String typeSpec = after.substring(TYPES_DIRECTIVE.length()).trim()
      if (!typeSpec.isEmpty()) {
        directives.types = typeSpec.split(COMMA).collect { resolveTypeName(it) }
      }
    }
    true
  }

  private static void parseMetadataDirective(String metadataSpec, Map<String, Object> metadata) {
    int colonPos = metadataSpec.indexOf(':')
    if (colonPos > 0) {
      String key = metadataSpec.substring(0, colonPos).trim()
      String value = metadataSpec.substring(colonPos + 1).trim()
      metadata[key] = parseMetadataValue(value)
    }
  }

  private static List parseDelimitedDataRow(String line, String delimiter, String stringQuote, List<String> nullStrings, boolean trimValues) {
    splitDelimitedLine(line, delimiter, stringQuote).collect { String value ->
      String trimmed = value.trim()
      nullStrings.contains(trimmed) ? null : (trimValues ? trimmed : value)
    }
  }

  private static List<String> extractHeader(List<List> data) {
    if (data.isEmpty()) {
      throw new IllegalArgumentException('No data row available to use as header; CSV contained only comments or directives')
    }
    data.remove(0) as List<String>
  }

  private static List<String> generatedColumnNames(List<List> data, int maxCols, List<Class> parsedTypes) {
    int columnCount = data.isEmpty() && parsedTypes != null ? parsedTypes.size() : maxCols
    columnCount == 0 ? [] : (1..columnCount).collect { 'c' + it }
  }

  private static void validateParsedIndex(List<String> parsedIndex, List<String> headerNames) {
    if (parsedIndex == null) {
      return
    }
    List<String> missing = parsedIndex.findAll { !headerNames.contains(it) }
    if (!missing.isEmpty()) {
      throw new IllegalArgumentException(
          "Index column(s) do not exist in the resolved column names: ${missing.join(', ')}"
      )
    }
  }

  private static void convertParsedTypes(List<List> data, List<Class> parsedTypes) {
    if (parsedTypes == null) {
      return
    }
    data.each { List row ->
      int limit = Math.min(row.size(), parsedTypes.size())
      for (int i = 0; i < limit; i++) {
        Object value = row[i]
        Class type = parsedTypes[i]
        if (value instanceof String && type != String && type != Object) {
          value = value.trim()
        }
        row[i] = ValueConverter.convert(value, type)
      }
    }
  }

  private void applyParsedContent(List<List> data, List<String> headerNames, List<Class> parsedTypes,
                                  String parsedName, Map<String, Object> parsedMetadata, List<String> parsedIndex) {
    if (noColumnNames()) {
      columnNames(headerNames)
    }
    rows(data)
    if (parsedTypes != null) {
      if (parsedTypes.size() != headerNames.size()) {
        throw new IllegalArgumentException("number of types (${parsedTypes.size()}) differs from number of columns (${headerNames.size()})")
      }
      if (noDataTypes()) {
        types(parsedTypes)
      }
    } else if (noDataTypes()) {
      types([String] * headerNames.size())
    }
    if (parsedName != null && noName()) {
      matrixName(parsedName)
    }
    if (!parsedMetadata.isEmpty()) {
      metadata.putAll(parsedMetadata)
    }
    if (parsedIndex != null) {
      indexColumns = parsedIndex
    }
  }

  private static void validateRowWidths(List<List> rows) {
    int expectedSize = UNKNOWN_SIZE
    rows.eachWithIndex { List row, int index ->
      if (row == null) {
        throw new IllegalArgumentException("Row ${index} cannot be null")
      }
      if (expectedSize < 0) {
        expectedSize = row.size()
      } else if (row.size() != expectedSize) {
        throw new IllegalArgumentException(
            "Row ${index} has ${row.size()} elements but expected ${expectedSize}; all rows must have the same size"
        )
      }
    }
  }

  /**
   * Splits a delimited line respecting quoted fields.
   * An unclosed quote (odd number of quote characters) causes the rest of the line
   * to be treated as part of the current field — a warning is logged in that case.
   */
  private static List<String> splitDelimitedLine(String line, String delimiter, String quoteString) {
    CsvHelper.splitFields(line, delimiter, quoteString)
  }

  private static Class resolveTypeName(String rawName) {
    String name = rawName == null ? '' : rawName.trim()
    if (name.isEmpty()) {
      return String
    }
    Class knownType = TYPE_ALIASES[name]
    if (knownType != null) {
      return knownType
    }
    try {
      String qualifiedName = name.startsWith(ARRAY_PREFIX) || name.contains(DOT) ? name : "java.time.${name}"
      loadClassName(qualifiedName)
    } catch (ClassNotFoundException ignored) {
      throw new IllegalArgumentException("Unknown type '$name'. Use a fully qualified class name for non standard types.")
    }
  }

  private static Object parseMetadataValue(String value) {
    if (value == null || value.isEmpty()) {
      return null
    }

    // Try boolean
    if (value.equalsIgnoreCase(TRUE_TEXT)) {
      return true
    }
    if (value.equalsIgnoreCase(FALSE_TEXT)) {
      return false
    }

    // Try LocalDateTime (has 'T' in it)
    if (value.contains('T')) {
      try {
        return LocalDateTime.parse(value)
      } catch (Exception ignored) {
        // Not a datetime, continue
      }
    }

    // Try LocalDate (yyyy-MM-dd format)
    if (value.matches(/^\d{4}-\d{2}-\d{2}$/)) {
      try {
        return LocalDate.parse(value)
      } catch (Exception ignored) {
        // Not a date, continue
      }
    }

    // Try number
    try {
      // Check if it's an integer
      if (!value.contains(DOT)) {
        long longValue = Long.parseLong(value)
        if (longValue >= Integer.MIN_VALUE && longValue <= Integer.MAX_VALUE) {
          return (int) longValue
        }
        return longValue
      }
      return new BigDecimal(value)
    } catch (NumberFormatException ignored) {
      // Not a number, treat as string
    }

    // Default to string
    return value
  }

  private static Class loadClassName(String className) {
    if (!className.startsWith(ARRAY_PREFIX)) {
      return MatrixBuilder.classLoader.loadClass(className)
    }
    if (className.startsWith('[L') && className.endsWith(';')) {
      Class componentType = loadClassName(className.substring(ARRAY_CLASS_PREFIX_LENGTH, className.length() - 1))
      return ReflectArray.newInstance(componentType, 0).class
    }
    if (className.startsWith('[[')) {
      return ReflectArray.newInstance(loadClassName(className.substring(1)), 0).class
    }
    Class componentType = PRIMITIVE_ARRAY_COMPONENTS[className.substring(1)]
    if (componentType != null) {
      return ReflectArray.newInstance(componentType, 0).class
    }
    throw new ClassNotFoundException(className)
  }

  MatrixBuilder data(ResultSet rs) {
    ResultSetMetaData rsmd = rs.getMetaData()
    int ncols = rsmd.getColumnCount()
    List<String> headers = []
    List<Class> columnTypes = []
    for (int i = 1; i <= ncols; i++) {
      headers.add(rsmd.getColumnLabel(i))
      String columnClassName = rsmd.getColumnClassName(i)
      if (columnClassName == null || columnClassName.isBlank()) {
        columnTypes.add(mapTypeToJavaClass(rsmd.getColumnType(i)))
      } else {
        if (columnClassName == 'byte[]' || columnClassName == '[B') {
          columnTypes.add(byte[].class)
        } else {
          try {
            columnTypes.add(loadClassName(columnClassName))
          } catch (ClassNotFoundException e) {
            log.error("Failed to load class $columnClassName, setting type to Object: ${e.message}", e)
            columnTypes.add(Object)
          }
        }
      }
    }
    if (noColumnNames()) {
      columnNames(headers)
    }
    if (noDataTypes()) {
      types(columnTypes)
    }
    List<List<Object>> rows = []
    while (rs.next()) {
      List row = []
      for (int i = 1; i <= ncols; i++) {
        row.add(rs.getObject(i))
      }
      rows.add(row)
    }
    columns(rows.transpose())
  }

  /**
   * Set the "schema" for the Matrix from a Map of names and types.
   * The names are the column names and the types are the
   * data types of the columns.
   * This is equivalent to calling columnNames() and types() successively.
   *
   * @param namesAndTypes a map of names(String) and types(Class)
   * @return this builder
   */
  MatrixBuilder definition(Map<String, Class> namesAndTypes) {
    columnNames(namesAndTypes.keySet() as List)
    types(namesAndTypes.values() as List)
  }


  MatrixBuilder types(List<Class> types) {
    this.dataTypes = ClassUtils.convertPrimitivesToWrapper(types)
    this
  }

  @SafeVarargs
  final MatrixBuilder types(Class... dataTypes) {
    types(dataTypes as List<Class>)
  }

  @SafeVarargs
  final MatrixBuilder types(List<Class>... types) {
    if (types.length > 0) {
      this.dataTypes = ClassUtils.convertPrimitivesToWrapper(types[0])
    }
    this
  }

  MatrixBuilder types(Matrix template) {
    types(template.types())
  }

  private boolean noColumnNames() {
    headerList == null || headerList.isEmpty()
  }

  private boolean noDataTypes() {
    dataTypes == null || dataTypes.isEmpty()
  }

  private boolean noName() {
    matrixName == null || matrixName.isBlank()
  }

  static Class mapTypeToJavaClass(int jdbcType) {
    return switch (jdbcType) {
      case Types.BIT, Types.BOOLEAN -> Boolean
      case Types.TINYINT -> Byte
      case Types.SMALLINT -> Short
      case Types.INTEGER -> Integer
      case Types.BIGINT -> Long
      case Types.REAL -> Float
      case Types.FLOAT, Types.DOUBLE -> Double
      case Types.NUMERIC, Types.DECIMAL -> BigDecimal
      case Types.CHAR, Types.VARCHAR, Types.LONGVARCHAR, Types.NCHAR, Types.NVARCHAR, Types.LONGNVARCHAR -> String
      case Types.DATE -> Date
      case Types.TIME, Types.TIME_WITH_TIMEZONE -> Time
      case Types.TIMESTAMP, Types.TIMESTAMP_WITH_TIMEZONE -> Timestamp
      case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY -> byte[]
      case Types.ARRAY -> List
      case Types.CLOB, Types.NCLOB -> Clob
      case Types.BLOB -> Blob
      case Types.STRUCT -> Map
      default -> Object
    }
  }

}
