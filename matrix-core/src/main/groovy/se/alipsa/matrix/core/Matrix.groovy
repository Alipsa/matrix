package se.alipsa.matrix.core

import static se.alipsa.matrix.core.util.ClassUtils.*

import groovy.transform.CompileDynamic
import groovy.transform.PackageScope

import se.alipsa.matrix.core.spi.FormatRegistry
import se.alipsa.matrix.core.spi.MatrixFormatProvider
import se.alipsa.matrix.core.util.ClipboardUtil
import se.alipsa.matrix.core.util.ComparisonHelper
import se.alipsa.matrix.core.util.CompoundKeyUtil
import se.alipsa.matrix.core.util.CsvHelper
import se.alipsa.matrix.core.util.Grouping
import se.alipsa.matrix.core.util.Logger
import se.alipsa.matrix.core.util.MatrixPrinter
import se.alipsa.matrix.core.util.MetadataCopy
import se.alipsa.matrix.core.util.NumericKeyStrategy
import se.alipsa.matrix.core.util.RollingWindowHelper
import se.alipsa.matrix.core.util.RollingWindowOptions
import se.alipsa.matrix.core.util.RowComparator
import se.alipsa.matrix.core.util.TypeHelper
import se.alipsa.matrix.core.util.ValueComparison

import java.math.RoundingMode
import java.nio.file.Path
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * A Matrix is a 2 dimensional data structure.
 * It is essentially a Grid i.e. [][] (List<List>) but also has a header and a name
 * and several convenience methods to work with it.
 *
 * Use the Matrix.builder() to create a Matrix.
 * The builder takes either data in the form of a list of rows, a list of columns, a map of the columns with their
 * column name, a resultset etc.
 *
 * Matrix data can be accessed using the matrix[row, column] notation e.g. <code>myMatrix[1,3]</code>
 * for the 4:th variable of the second observation
 * or matrix[column] for the whole column e.g.
 * <code>myMatrix[1]</code> for the second column, or <code>myMatrix['foo']</code> for the column named foo.
 *
 * Similarly, you use the same notation to assign / change values e.g.
 * <code>myMatrix[0,1] = 23</code> to assign the value 23 to the second variable of the first observation
 * or to assign / create a column <code> myMatrix['bar'] = [1..12]</code> to assign the range 1 to 12 to the column bar
 */
@SuppressWarnings(['JavadocEmptyLastLine', 'ClassSize', 'UnnecessaryGString', 'UnnecessaryCollectCall', 'SpaceBeforeOpeningBrace', 'JavadocMissingParamDescription', 'JavadocEmptyReturnTag', 'JavadocEmptyFirstLine', 'UnnecessaryElseStatement', 'DuplicateListLiteral', 'DuplicateNumberLiteral', 'MethodCount'])
class Matrix implements Iterable<Row>, Cloneable {
  private static final String ANONYMOUS_COLUMN_PREFIX = 'c'
  private static final String FILE_CANNOT_BE_NULL = 'file cannot be null'
  private static final String PATH_CANNOT_BE_NULL = 'path cannot be null'
  private static final String CANNOT_SAMPLE_EMPTY = 'Cannot sample from an empty matrix'
  private static final String ROW_CANNOT_BE_NULL = 'Row cannot be null'
  private static final String COMMA = ','
  private static final String COMMA_SPACE = ', '
  private static final String MATRIX_NAME_SEPARATOR = '_'
  private static final String CSV_QUOTE_STRING_OPTION = 'quoteString'
  private static final String DELIMITER_OPTION = 'delimiter'
  private static final String CSV_ROW_DELIMITER_OPTION = 'rowDelimiter'
  private static final String CSV_ROW_DELIMITER_LEGACY_OPTION = 'rowdelimiter'
  private static final String CSV_LINE_COMMENT_OPTION = 'lineComment'
  private static final String CSV_LINE_COMMENT_LEGACY_OPTION = 'linecomment'
  private static final String INCLUDE_HEADER_OPTION = 'includeHeader'
  private static final String CSV_INCLUDE_TYPES_OPTION = 'includeTypes'
  private static final String CONTENT_INCLUDE_TITLE_OPTION = 'includeTitle'
  private static final String CONTENT_LINE_ENDING_OPTION = 'lineEnding'
  private static final String DEFAULT_ROW_DELIMITER = '\n'
  private static final String DEFAULT_LINE_COMMENT = '#'
  private static final String HTML_ATTRIBUTE_NAME = '[A-Za-z_][A-Za-z0-9_.:-]*'
  private static final Set<String> NON_HANDLER_ON_ATTRIBUTES = ['once', 'only', 'online'] as Set<String>
  private static final Set<String> HTML_ALIGNMENTS = ['left', 'right', 'center', 'justify'] as Set<String>
  private static final String MARKDOWN_LINE_BREAK = '<br>'
  private static final Logger log = Logger.getLogger(Matrix)

  private List<Column> mColumns
  private int mRowCount = 0
  private int structureVersion = 0

  /** Version of tracked positional changes; direct Column mutations are untracked. */
  @groovy.transform.PackageScope
  int structuralVersion() {
    structureVersion
  }
  private String mName
  public static final Boolean ASC = Boolean.FALSE
  public static final Boolean DESC = Boolean.TRUE
  private final Map<String, Object> metaData = [:]

  /** Column names over which an index has been created. Empty means no index. */
  private List<String> indexedColumnNames = []
  /** Internal lookup: compound key values → list of row positions. */
  private Map<List<?>, List<Integer>> indexMap = null
  /** Whether the index needs rebuilding before the next lookup. */
  private boolean indexDirty = false
  /** Key strategies selected when building the current index. */
  private List<NumericKeyStrategy> indexKeyStrategies = []

  static {
    int majorVersion = parseGroovyMajorVersion(GroovySystem.version)

    if (majorVersion < 6) {
      throw new IllegalStateException(
          'Unsupported Groovy version! This library requires Groovy 6.0.0 or higher. ' +
              "Current version: ${GroovySystem.version}"
      )
    }
  }

  /**
   * Reports integrity problems without modifying data, schema, indexes, or Row versions.
   * @param checkTypes false by default; true checks raw runtime assignability (nulls allowed)
   * @return issues ordered by column, then structural/name issues before ascending cell rows
   */
  List<MatrixValidationIssue> validate(boolean checkTypes = false) {
    List<MatrixValidationIssue> issues = []
    Set<String> seen = [] as Set<String>
    int expected = mColumns.isEmpty() ? 0 : mColumns[0].size()
    mColumns.eachWithIndex { Column column, int index ->
      if (column.size() != expected) {
        issues << new MatrixValidationIssue(code: MatrixValidationCode.UNEQUAL_COLUMN_LENGTH,
            columnIndex: index, columnName: column.name, expectedLength: expected, actualLength: column.size())
      }
      if (column.name == null || column.name.isBlank()) {
        issues << new MatrixValidationIssue(code: MatrixValidationCode.MISSING_COLUMN_NAME,
            columnIndex: index, columnName: column.name)
      } else if (!seen.add(column.name)) {
        issues << new MatrixValidationIssue(code: MatrixValidationCode.DUPLICATE_COLUMN_NAME,
            columnIndex: index, columnName: column.name)
      }
      Class declared = primitiveWrapper(column.type)
      if (checkTypes && declared != null && declared != Object) {
        column.eachWithIndex { Object value, int row ->
          if (!isCompatibleWith(declared, value)) {
            issues << new MatrixValidationIssue(code: MatrixValidationCode.INCOMPATIBLE_CELL_TYPE,
                columnIndex: index, columnName: column.name, rowIndex: row,
                expectedType: declared, actualType: value.getClass())
          }
        }
      }
    }
    issues
  }

  /**
   * Copies rows without any null cell. Blanks and nonfinite numbers remain present.
   * @return independent Matrix preserving name, schema, row order, and index configuration
   */
  Matrix withoutNullRows() {
    selectNonNullRows((0..<columnCount()).toList())
  }

  /**
   * Copies rows without nulls in the selected columns.
   * @param columns nonempty existing column names; only null counts as missing
   * @return independent Matrix preserving schema, name, order, and indexes
   * @throws IllegalArgumentException for null, empty, or unknown selection
   */
  Matrix withoutNullRows(List<String> columns) {
    selectNonNullRows(requireSelectedColumns(columns))
  }

  private List<Integer> requireSelectedColumns(List<String> columns) {
    if (columns == null || columns.isEmpty()) {
      throw new IllegalArgumentException('Select at least one existing column')
    }
    columns.collect { String name -> requireColumnIndex(name) }
  }

  private Matrix selectNonNullRows(List<Integer> columns) {
    List<Integer> retained = (0..<rowCount()).findAll { int row ->
      columns.every { int col -> mColumns[col].get(row) != null }
    }
    copySelectedRows(retained)
  }

  private Matrix copySelectedRows(List<Integer> retained) {
    Matrix result = buildSubset(retained.collect { int row ->
      mColumns.collect { Column column -> column.get(row) }
    })
    if (mColumns.isEmpty()) {
      result.setRowCount(retained.size())
    }
    result
  }

  /**
   * Copies this Matrix, filling only null cells with the supplied constants.
   * @param replacements existing column names to constants; null constants leave nulls;
   *                     an empty map returns an independent copy; null map is rejected
   * Numeric replacements are converted to the declared numeric type when lossless;
   * otherwise the original replacement is preserved and the type widened.
   * @return copy retaining schema unless actual replacements require widening; indexes are rebuilt lazily
   * @throws IllegalArgumentException for null map or unknown columns
   */
  Matrix fillNulls(Map<String, ?> replacements) {
    if (replacements == null) {
      throw new IllegalArgumentException('Replacement map must not be null')
    }
    replacements.keySet().each { String name -> requireColumnIndex(name) }
    Matrix result = clone()
    // Cloning sanitizes primitive declarations; filling preserves the original schema.
    mColumns.eachWithIndex { Column column, int index ->
      result.mColumns[index].type = column.type
    }
    replacements.each { String name, Object replacement ->
      Column column = result.column(name)
      if (replacement == null || !column.hasNulls()) {
        return
      }
      Object fillValue = replacement
      Class declaredType = primitiveWrapper(column.type)
      if (replacement instanceof Number && declaredType != null && Number.isAssignableFrom(declaredType)) {
        fillValue = ValueConverter.convertNumberLosslessly(replacement,
            declaredType as Class<? extends Number>)
      }
      column.replaceNulls(fillValue)
      if (declaredType != null && !declaredType.isInstance(fillValue)) {
        column.type = commonDeclaredType(column.type, fillValue.getClass())
      }
    }
    result.invalidateIndex()
    result
  }

  /**
   * Marks subsequent equal full rows, retaining the first occurrence.
   * @return mask in input order; finite numbers compare mathematically, nulls match nulls
   */
  List<Boolean> duplicated() {
    duplicateMask((0..<columnCount()).toList())
  }

  /**
   * Marks subsequent equal selected keys. NaNs match across Float/Double, signed infinities
   * are distinct categories; Strings and Characters retain types; other cells use equals/hashCode.
   * @param columns nonempty existing names
   * @return boolean mask, with false for each first occurrence
   * @throws IllegalArgumentException for null, empty, or unknown selection
   */
  List<Boolean> duplicated(List<String> columns) {
    duplicateMask(requireSelectedColumns(columns))
  }

  private List<Boolean> duplicateMask(List<Integer> columns) {
    Set<List<Object>> seen = [] as Set<List<Object>>
    (0..<rowCount()).collect { int row ->
      List<Object> key = columns.collect { int col -> duplicateKey(mColumns[col].get(row)) }
      !seen.add(key)
    }
  }

  private static Object duplicateKey(Object value) {
    if (ValueComparison.isNonFiniteFloatingPoint(value)) {
      double number = (value as Number).doubleValue()
      if (Double.isNaN(number)) {
        return NonfiniteDuplicateKey.NAN
      }
      return number > 0 ? NonfiniteDuplicateKey.POSITIVE_INFINITY : NonfiniteDuplicateKey.NEGATIVE_INFINITY
    }
    ValueComparison.normalizeKey(value)
  }

  private enum NonfiniteDuplicateKey { NAN, POSITIVE_INFINITY, NEGATIVE_INFINITY }

  /**
   * Copies the first occurrence of each full row in original order.
   * @return independent Matrix preserving schema, name, and index configuration
   */
  Matrix withoutDuplicateRows() {
    copyDistinctRows(duplicated())
  }

  /**
   * Copies the first occurrence of each selected key, using duplicated() equality policy.
   * @param columns nonempty existing column names
   * @return independent Matrix preserving schema, name, order, and index configuration
   * @throws IllegalArgumentException for null, empty, or unknown selection
   */
  Matrix withoutDuplicateRows(List<String> columns) {
    copyDistinctRows(duplicated(columns))
  }

  private Matrix copyDistinctRows(List<Boolean> mask) {
    copySelectedRows((0..<mask.size()).findAll { int row -> !mask[row] })
  }

  static MatrixBuilder builder() {
    new MatrixBuilder()
  }

  private static int parseGroovyMajorVersion(String version) {
    version.tokenize('.').first().toInteger()
  }

  static MatrixBuilder builder(String matrixName) {
    new MatrixBuilder(matrixName)
  }

  static MatrixBuilder builder(Map<String, ? extends List> columnData, List<Class> types, String name = null) {
    new MatrixBuilder(name).columns(columnData).types(types)
  }

  static List<String> anonymousHeader(List row) {
    (1..row.size()).collect { ANONYMOUS_COLUMN_PREFIX + it }
  }

  static List<String> anonymousHeader(int ncols) {
    if (ncols <= 0) {
      return []
    }
    (1..ncols).collect { ANONYMOUS_COLUMN_PREFIX + it }
  }

  // ──────────────────────────────────────────────────────────────
  // SPI-based read / write convenience methods
  // ──────────────────────────────────────────────────────────────

  /**
   * Read a Matrix from a file, auto-detecting the format by extension.
   *
   * <p>The appropriate format provider is resolved via {@link FormatRegistry}.
   * Add a format module (e.g. {@code matrix-csv}) to the classpath to enable
   * its extensions.</p>
   *
   * <pre>{@code
   * Matrix data = Matrix.read(new File('sales.csv'))
   * Matrix data = Matrix.read(delimiter: ';', new File('data.csv'))
   * }</pre>
   *
   * @param options format-specific options (may be empty)
   * @param file the file to read
   * @return the parsed Matrix
   * @throws IllegalArgumentException if no provider is found for the file extension
   */
  static Matrix read(Map options = [:], File file) {
    if (file == null) {
      throw new IllegalArgumentException(FILE_CANNOT_BE_NULL)
    }
    String ext = extensionFor(file.name, "file '${file.path}'")
    MatrixFormatProvider provider = resolveProvider(ext)
    provider.read(file, normalizeOptions(options))
  }

  /**
   * Read a Matrix from a Path, auto-detecting the format by extension.
   *
   * @param options format-specific options (may be empty)
   * @param path the path to read
   * @return the parsed Matrix
   * @throws IllegalArgumentException if no provider is found for the file extension
   */
  static Matrix read(Map options = [:], Path path) {
    if (path == null) {
      throw new IllegalArgumentException(PATH_CANNOT_BE_NULL)
    }
    String ext = extensionFor(pathName(path), "path '$path'")
    MatrixFormatProvider provider = resolveProvider(ext)
    provider.read(path, normalizeOptions(options))
  }

  /**
   * Read a Matrix from a URL, auto-detecting the format by the URL path extension.
   *
   * @param options format-specific options (may be empty)
   * @param url the URL to read from
   * @return the parsed Matrix
   * @throws IllegalArgumentException if no provider is found for the file extension
   */
  static Matrix read(Map options = [:], URL url) {
    if (url == null) {
      throw new IllegalArgumentException('url cannot be null')
    }
    String ext = extensionFor(url.path, "URL '$url'")
    MatrixFormatProvider provider = resolveProvider(ext)
    provider.read(url, normalizeOptions(options))
  }

  /**
   * Write this Matrix to a file, auto-detecting the format by extension.
   *
   * <pre>{@code
   * data.write(new File('output.json'))
   * data.write(indent: true, new File('output.json'))
   * }</pre>
   *
   * @param options format-specific options (may be empty)
   * @param file the target file
   * @throws IllegalArgumentException if no provider is found for the file extension
   */
  void write(Map options = [:], File file) {
    if (file == null) {
      throw new IllegalArgumentException(FILE_CANNOT_BE_NULL)
    }
    String ext = extensionFor(file.name, "file '${file.path}'")
    MatrixFormatProvider provider = resolveProvider(ext)
    provider.write(this, file, normalizeOptions(options))
  }

  /**
   * Write this Matrix to a Path, auto-detecting the format by extension.
   *
   * @param options format-specific options (may be empty)
   * @param path the target path
   * @throws IllegalArgumentException if no provider is found for the file extension
   */
  void write(Map options = [:], Path path) {
    if (path == null) {
      throw new IllegalArgumentException(PATH_CANNOT_BE_NULL)
    }
    String ext = extensionFor(pathName(path), "path '$path'")
    MatrixFormatProvider provider = resolveProvider(ext)
    provider.write(this, path, normalizeOptions(options))
  }

  /**
   * Returns a human-readable description of the read options available for the
   * given file extension.
   *
   * @param fileExtension the extension (e.g. {@code 'csv'}, {@code 'json'})
   * @return formatted option table, or a message if the extension is unknown
   */
  static String listReadOptions(String fileExtension) {
    FormatRegistry.instance.listReadOptions(fileExtension)
  }

  /**
   * Returns a human-readable description of the write options available for the
   * given file extension.
   *
   * @param fileExtension the extension (e.g. {@code 'csv'}, {@code 'json'})
   * @return formatted option table, or a message if the extension is unknown
   */
  static String listWriteOptions(String fileExtension) {
    FormatRegistry.instance.listWriteOptions(fileExtension)
  }

  private static Map<String, ?> normalizeOptions(Map options) {
    options ?: [:]
  }

  private static MatrixFormatProvider resolveProvider(String ext) {
    MatrixFormatProvider provider = FormatRegistry.instance.getProvider(ext)
    if (provider == null) {
      Set<String> available = FormatRegistry.instance.supportedExtensions()
      String suggestion = available.isEmpty()
          ? 'No format modules found on the classpath. Add a dependency like matrix-csv, matrix-json, etc.'
          : "Available extensions: ${available.join(COMMA_SPACE)}"
      throw new IllegalArgumentException(
          "No format provider found for extension '${ext}'. ${suggestion}")
    }
    provider
  }

  private static String extensionFor(String sourceName, String sourceDescription) {
    String ext = FormatRegistry.extractExtension(sourceName)
    if (!ext) {
      throw new IllegalArgumentException(
          "Cannot auto-detect format for ${sourceDescription}: no file extension was found")
    }
    ext
  }

  private static String pathName(Path path) {
    Path fileName = path.fileName
    fileName == null ? path.toString() : fileName.toString()
  }

  /**
   * Creates a new Matrix
   *
   * @param name the name of the Matrix
   * @param headerList the variable (column) names
   * @param columns the variable list (the data in columnar format)
   * @param dataTypes the data types (classes)
   */
  Matrix(String name, List<String> headerList, List<List> columns, List<Class> dataTypes) {
    if (dataTypes != null && headerList == null) {
      headerList = anonymousHeader(dataTypes)
    }

    if (columns == null) {
      int ncol = headerList == null ? (dataTypes == null ? 0 : dataTypes.size()) : headerList.size()
      columns = []
      for (int i = 0; i < ncol; i++) {
        columns << new Column()
      }
    } else {
      columns = new ArrayList<>(columns)
    }

    if (headerList == null) {
      if (columns.isEmpty()) {
        headerList = []
      } else {
        headerList = anonymousHeader(columns)
      }
    }

    dataTypes = dataTypes ?: []

    if (dataTypes.size() > columns.size()) {
      int dataRowCount = columns.isEmpty() ? 0 : columns[0].size()
      int missing = dataTypes.size() - columns.size()
      for (int i = 0; i < missing; i++) {
        columns.add(new ArrayList(Collections.nCopies(dataRowCount, null)))
      }
    }

    if (!columns.isEmpty()) {
      int expectedSize = columns[0].size()
      for (int i = 1; i < columns.size(); i++) {
        if (columns[i].size() != expectedSize) {
          throw new IllegalArgumentException(
              "Column $i has ${columns[i].size()} rows but column 0 has $expectedSize rows; all columns must have the same size"
          )
        }
      }
    }

    mName = name
    def mTypes = TypeHelper.sanitizeTypes(headerList, dataTypes)
    def mHeaders = headerList.collect { String.valueOf(it) }
    if (mHeaders.size() != mTypes.size()) {
      throw new IllegalArgumentException("Number of elements in the headerList (${headerList}) differs from number of datatypes (${dataTypes})")
    }
    mColumns = []
    columns.eachWithIndex { List column, int idx ->
      mColumns.add(new Column(mHeaders[idx], column, mTypes[idx]))
    }
  }

  /**
   * Add a column of the specified type, initialized with null values.
   *
   * @param name the name of the column
   * @param type the type (class) of the data
   * @return this matrix (mutated) to allow method chaining
   */
  Matrix addColumn(String name, Class type) {
    addColumn(name, type, [null]*rowCount())
  }

  /**
   * Add a column to the end of the matrix.
   *
   * @param name the name of the column
   * @param type the type (class) of the data
   * @param column the list of column values
   * @return this matrix (mutated) to allow method chaining
   */
  Matrix addColumn(String name, Class type = Object, List column) {
    if (columnNames().contains(name)) {
      throw new IllegalArgumentException("Column names must be unique, $name already exists at index ${columnIndex(name)}")
    }
    if (columnCount() > 0 && column.size() != rowCount()) {
      throw new IllegalArgumentException("Column size (${column.size()}) does not match row count (${rowCount()})")
    }
    mColumns << new Column(name, column, type)
    structureVersion++
    return this
  }

  /**
   * add (insert) a column into the specified location of the Matrix
   *
   * @param name the name of the column
   * @param column the list of column values
   * @param type the type (class) of the data
   * @param index where to put the column
   * @return a new Matrix with the column inserted
   */
  Matrix addColumn(String name, Class type = Object, Integer index, List column) {
    if (columnNames().contains(name)) {
      throw new IllegalArgumentException("Column names must be unique, $name already exists at index ${columnIndex(name)}")
    }
    if (columnCount() > 0 && column.size() != rowCount()) {
      throw new IllegalArgumentException("Column size (${column.size()}) does not match row count (${rowCount()})")
    }
    mColumns.add(index, new Column(name, column, type))
    structureVersion++
    return this
  }

  /**
   * Add the columns of the matrix supplied to this matrix. Note that the number of rows
   * must be the same.
   *
   * @param table the matrix to add
   * @param columns the columns of the table to add. If none supplied all columns will be added
   * @return mutates this matrix and returns it
   */
  Matrix addColumns(Matrix table, String... columns) {
    List<String> names
    if (columns.length > 0) {
      names = columns.toList()
    } else {
      names = table.columnNames()
    }
    List<List> cols = table.columns(names) as List<List>
    List<Class> types = table.types(names)
    return addColumns(names, cols, types)
  }

  /**
   * Add the provided column data, names and types to this matrix.
   *
   * @param names the column names to add in the order the columns appear
   * @param columns the column data lists to add
   * @param types the column types corresponding to the supplied columns
   * @return the mutated Matrix
   * @throws IllegalArgumentException if the number of supplied names, columns and types are not identical
   */
  Matrix addColumns(List<String> names, List<List> columns, List<Class> types) {
    int columnSize = columns.size()
    if (columnSize != names.size() || columnSize != types.size()) {
      throw new IllegalArgumentException("List sizes of columns, names and types must match")
    }
    if (columnCount() > 0) {
      columns.eachWithIndex { List col, int i ->
        if (col.size() != rowCount()) {
          throw new IllegalArgumentException("Column '${names[i]}' size (${col.size()}) does not match row count (${rowCount()})")
        }
      }
    }
    names.eachWithIndex { String name, int i ->
      addColumn(name, types[i], columns[i])
    }
    return this
  }

  /**
   * Add the specified columns from another matrix by index.
   *
   * @param table the matrix to add columns from
   * @param columns the column indices to add
   * @return this matrix (mutated) to allow method chaining
   */
  Matrix addColumns(Matrix table, List<Integer> columns) {
    columns.each {
      addColumn(
          table.columnName(it),
          table.type(it),
          table[it]
      )
    }
    this
  }

  /**
   * Appends a row to the current Matrix
   *
   * @param row a List containing the row to add
   * @return a reference to the this Matrix to allow method chaining
   */
  Matrix addRow(List row) {
    if (row == null) {
      throw new IllegalArgumentException(ROW_CANNOT_BE_NULL)
    }
    if (row.size() != columnCount()) {
      throw new IllegalArgumentException("The number of elements in the row (${row.size()}) does not match the number of columns (${columnCount()})")
    }
    for (int c = 0; c < row.size(); c++) {
      mColumns[c].add(row[c])
    }
    structureVersion++
    invalidateIndex()
    return this
  }

  /**
   * Insert a row i the specified position.
   *
   * @param position the row index to insert the row at
   * @param row the row data
   * @return the mutated Matrix
   */
  Matrix addRow(int position, List row) {
    if (row == null) {
      throw new IllegalArgumentException(ROW_CANNOT_BE_NULL)
    }
    int rows = rowCount()
    if (position < 0 || position > rows) {
      throw new IndexOutOfBoundsException("Row position $position is out of range [0, $rows]")
    }
    if (row.size() != columnCount()) {
      throw new IllegalArgumentException("The number of elements in the row (${row.size()}) does not match the number of columns (${columnCount()})")
    }
    for (int c = 0; c < row.size(); c++) {
      mColumns[c].add(position, row[c])
    }
    structureVersion++
    invalidateIndex()
    return this
  }

  /**
   * Adds several rows to the current Matrix
   *
   * @param rows a List<List containing the rows to add
   * @return a reference to the this Matrix to allow method chaining
   */
  Matrix addRows(List<List> rows) {
    if (rows == null) {
      throw new IllegalArgumentException(ROW_CANNOT_BE_NULL)
    }
    int expectedWidth = columnCount()
    rows.eachWithIndex { List row, int idx ->
      if (row == null) {
        throw new IllegalArgumentException("Row $idx cannot be null")
      }
      if (row.size() != expectedWidth) {
        throw new IllegalArgumentException("The number of elements in row $idx (${row.size()}) does not match the number of columns ($expectedWidth)")
      }
    }
    rows.each {
      addRow(it)
    }
    return this
  }

  /**
   * Mutable operation to append a column.
   *
   * @param column the column to append
   * @return this matrix (altered)
   *
   * @since 3.7.0 — previously {@code &} appended rows; use {@code addRow}/{@code addRows} for row operations.
   */
  Matrix and(Column column) {
    addColumn(column.name, column.type, column)
  }

  /**
   * Mutable operation to append multiple columns.
   *
   * @param columns the columns to append
   * @return this matrix (altered)
   *
   * @since 3.7.0
   */
  Matrix and(Collection<Column> columns) {
    for (def col : columns) {
      if (!(col instanceof Column)) {
        String typeName = col == null ? 'null' : col.class.name
        throw new IllegalArgumentException(
            "'&' now appends columns and expects Column instances. " +
            "If you intended to append rows, use '<<', addRow or addRows instead. " +
            "Found element of type ${typeName}."
        )
      }
      Column column = (Column) col
      addColumn(column.name, column.type, column)
    }
    this
  }

  /**
   * Mutable operation to append columns from another matrix.
   * This is not a join — columns are added as-is. If the specified matrix has more rows than this,
   * only a subset is added. If it is smaller, nulls fill the extra space.
   *
   * @param m the matrix containing the columns to add
   * @return this matrix (altered)
   *
   * @since 3.7.0 — previously {@code &} appended rows; use {@code addRow}/{@code addRows} for row operations.
   */
  Matrix and(Matrix m) {
    int nrow = rowCount()
    List<Column> cols = m.columns()
    for (int idx = 0; idx < cols.size(); idx++) {
      Column c = cols[idx]
      def col
      if (c.size() < nrow) {
        col = new ArrayList(c)
        col.addAll(Collections.nCopies(nrow - c.size(), null))
      } else if (c.size() > nrow) {
        col = c.subList(0, nrow)
      } else {
        col = c
      }
      addColumn(m.columnName(idx), m.type(idx), col)
    }
    this
  }

  /**
   * Mutable operation to append columns from a map of column name to values.
   *
   * @param columns a map where keys are column names and values are column data lists
   * @return this matrix (altered)
   *
   * @since 3.7.0 — previously {@code &} appended rows; use {@code addRow}/{@code addRows} for row operations.
   */
  Matrix and(Map<String, ? extends List> columns) {
    int targetWidth = columnCount() > 0 ? rowCount() : -1
    columns.each { String name, List list ->
      if (list != null) {
        if (targetWidth < 0) {
          targetWidth = list.size()
        } else if (list.size() != targetWidth) {
          throw new IllegalArgumentException(
              "Column '$name' has ${list.size()} rows but the target width is $targetWidth"
          )
        }
      }
    }
    if (targetWidth < 0) {
      targetWidth = 0
    }

    for (Map.Entry<String, ? extends List> entry : columns.entrySet()) {
      String name = entry.key
      List list = entry.value
      Class type = Object
      if (list != null && !list.isEmpty()) {
        for (def val : list) {
          if (val != null) {
            type = val.class
            break
          }
        }
      }
      List expanded = list == null ? new ArrayList(Collections.nCopies(targetWidth, null)) : list
      addColumn(name, type, expanded)
    }
    this
  }

  /**
   * Passes this matrix to the given transform closure and returns its result.
   *
   * <p>Useful for building readable left-to-right pipelines:</p>
   * <pre>
   * matrix.pipe { it.select('a', 'b') }
   *       .pipe { it.orderBy('a') }
   * </pre>
   *
   * @param transform a closure that receives this matrix and returns any value
   * @param <R> the return type inferred from the closure
   * @return the result of {@code transform.call(this)}
   */
  @CompileDynamic
  public <R> R pipe(Closure<R> transform) {
    transform.call(this)
  }

  /**
   * Apply executes a Closure on each value of the specified column
   *
   * @param columnName the column to apply to
   * @param function the closure to apply
   * @return this Matrix (mutated)
   */
  Matrix apply(String columnName, Closure function) {
    int idx = columnIndex(columnName)
    if (idx < 0) {
      throw new IllegalArgumentException("There is no column called $columnName in this matrix")
    }
    return apply(idx, function)
  }

  /**
   * Apply executes a Closure on each value of the specified column
   *
   * @param columnNumber the column to apply to
   * @param function the closure to apply
   * @return this Matrix (mutated)
   */
  Matrix apply(int columnNumber, Closure function) {
    int lastColIdx = mColumns.size() -1
    if (columnNumber < 0 || columnNumber > lastColIdx) {
      throw new IndexOutOfBoundsException("The column number must be within the available columns (0-${lastColIdx}) but was $columnNumber")
    }
    def col = new Column()
    Class updatedClass = null
    column(columnNumber).each { v ->
      def val = function.call(v)
      if (updatedClass == null && val != null) {
        updatedClass = val.class
      }
      col.add(val)
    }
    col.type = updatedClass ?: type(columnNumber) ?: Object
    col.name = columnName(columnNumber)
    mColumns[columnNumber] = col
    invalidateIndex()
    this
  }

  /**
   * Apply executes a Closure on each value of the specified column for the rows specified
   *
   * @param columnName the column to apply to
   * @param rows the rows to apply to
   * @param function the closure to apply
   * @return this Matrix (mutated)
   */
  Matrix apply(String columnName, List<Integer> rows, Closure function) {
    apply(requireColumnIndex(columnName), rows, function)
  }

  /**
   * Apply executes a Closure on each value of the specified column for the rows specified
   *
   * @param columnNumber the column to apply to
   * @param rows the rows to apply to
   * @param function the closure to apply
   * @return this Matrix (mutated)
   */
  Matrix apply(int columnNumber, List<Integer> rows, Closure function) {
    int lastColIdx = mColumns.size() -1
    if (columnNumber < 0 || columnNumber > lastColIdx) {
      throw new IndexOutOfBoundsException("The column number must be within the available columns (0-${lastColIdx}) but was $columnNumber")
    }
    Column col = mColumns[columnNumber]
    Class updatedClass = null
    for (int idx : rows) {
      def val = function(col.get(idx))
      if (updatedClass == null && val != null) {
        updatedClass = val.class
      }
      col.set(idx, val)
    }
    if (updatedClass != null) {
      col.type = updatedClass
    }
    invalidateIndex()
    this
  }

  /**
   * Apply executes a Closure on each value of the specified column if the criteria closure is true
   *
   * @param columnName the column to apply to
   * @param criteria the Closure determining the rows to apply to
   * @param function the closure to apply
   * @return this Matrix (mutated)
   */
  Matrix apply(String columnName, Closure<Boolean> criteria, Closure function) {
    apply(requireColumnIndex(columnName), criteria, function)
  }

  /**
   * Apply executes a Closure on each value of the specified column if the criteria closure is true
   *
   * @param columnNumber the column to apply to
   * @param criteria the Closure determining the rows to apply to
   * @param function the closure to apply
   * @return this Matrix (mutated)
   */
  Matrix apply(int columnNumber, Closure<Boolean> criteria, Closure function) {
    int lastColIdx = mColumns.size() - 1
    if (columnNumber < 0 || columnNumber > lastColIdx) {
      throw new IndexOutOfBoundsException("The column number must be within the available columns (0-${lastColIdx}) but was $columnNumber")
    }
    Column col = mColumns[columnNumber]
    Class updatedClass = null
    rows().eachWithIndex { row, idx ->
      if (criteria.call(row as List)) {
        def val = function.call(col.get(idx))
        if (updatedClass == null && val != null) {
          updatedClass = val.class
        }
        col.set(idx, val)
      }
    }
    if (updatedClass != null) {
      col.type = updatedClass
    }
    invalidateIndex()
    this
  }

  /**
   * Apply executes a Closure on each value of the specified column
   * but takes the entire row as the parameter which is different from the apply(columnName, function)
   * which only takes the column value as parameter
   *
   * @param columnName the column to apply to
   * @param function the closure taking the entire row as parameter
   * @return this Matrix (mutated)
   */
  Matrix applyRows(String columnName, Closure function) {
    this.rows().each { row ->
      row[columnName] = function.call(row)
    }
    invalidateIndex()
    this
  }

  /**
   * Create a trailing rolling view over this matrix.
   *
   * Equivalent to {@code rolling(window: window)}.
   *
   * Built-in numeric aggregations are applied to numeric columns while other
   * columns are preserved unchanged.
   *
   * @param window the rolling window size
   * @return a rolling view for chained aggregations
   */
  RollingMatrix rolling(int window) {
    new RollingMatrix(this, new RollingWindowOptions(window, window))
  }

  /**
   * Create a rolling view over this matrix.
   *
   * Supported options are:
   * {@code window} (required), {@code minPeriods} (defaults to {@code window}),
   * {@code center} (defaults to {@code false}), and {@code by} to sort window
   * evaluation by a column while restoring results to the original row order.
   *
   * Built-in numeric aggregations are applied to numeric columns only. Other
   * columns, and the {@code by} column when supplied, are preserved unchanged in
   * the result. Custom {@code apply {}} receives the raw window matrix.
   *
   * @param options rolling options
   * @return a rolling view for chained aggregations
   */
  RollingMatrix rolling(Map<String, ?> options) {
    new RollingMatrix(this, RollingWindowOptions.matrix(options))
  }

  /**
   * Compute the cumulative sum for each numeric column.
   *
   * <p>Non-numeric columns are preserved unchanged.</p>
   *
   * @return a new matrix with cumulative sums for numeric columns
   */
  Matrix cumsum() {
    applyToNumericColumns { Column col -> col.cumsum() }
  }

  /**
   * Compute the cumulative product for each numeric column.
   *
   * <p>Non-numeric columns are preserved unchanged.</p>
   *
   * @return a new matrix with cumulative products for numeric columns
   */
  Matrix cumprod() {
    applyToNumericColumns { Column col -> col.cumprod() }
  }

  /**
   * Compute the cumulative minimum for each column containing Comparable values.
   *
   * <p>Columns that do not contain Comparable values are preserved unchanged.
   * Columns whose non-null values are individually Comparable but not mutually
   * comparable are also preserved unchanged.</p>
   *
   * @return a new matrix with cumulative minima
   */
  Matrix cummin() {
    applyCumulativeToComparable { Column col -> col.cummin() }
  }

  /**
   * Compute the cumulative maximum for each column containing Comparable values.
   *
   * <p>Columns that do not contain Comparable values are preserved unchanged.
   * Columns whose non-null values are individually Comparable but not mutually
   * comparable are also preserved unchanged.</p>
   *
   * @return a new matrix with cumulative maxima
   */
  Matrix cummax() {
    applyCumulativeToComparable { Column col -> col.cummax() }
  }

  /**
   * Shift all columns by the given number of positions.
   *
   * <p>Positive periods shift forward (nulls pad the start).
   * Negative periods shift backward (nulls pad the end).</p>
   *
   * @param periods the number of positions to shift (default 1)
   * @return a new matrix with shifted columns
   */
  Matrix shift(int periods = 1) {
    applyToAllColumns { Column col -> col.shift(periods) }
  }

  /**
   * Lag all columns by {@code n} positions (look back).
   *
   * <p>Equivalent to {@code shift(n)}.</p>
   *
   * @param n the number of positions to lag (must be non-negative, default 1)
   * @return a new matrix with lagged columns
   */
  Matrix lag(int n = 1) {
    applyToAllColumns { Column col -> col.lag(n) }
  }

  /**
   * Lead all columns by {@code n} positions (look ahead).
   *
   * <p>Equivalent to {@code shift(-n)}.</p>
   *
   * @param n the number of positions to lead (must be non-negative, default 1)
   * @return a new matrix with led columns
   */
  Matrix lead(int n = 1) {
    applyToAllColumns { Column col -> col.lead(n) }
  }

  /**
   * Compute element-wise differences for each numeric column.
   *
   * <p>Non-numeric columns are preserved unchanged.</p>
   *
   * @param periods the lag distance for differencing (default 1)
   * @return a new matrix with differenced numeric columns
   */
  Matrix diff(int periods = 1) {
    applyToNumericColumns { Column col -> col.diff(periods) }
  }

  private Matrix applyToAllColumns(Closure<Column> operation) {
    Matrix result = this.clone()
    columnNames().eachWithIndex { String colName, int index ->
      Column col = column(index)
      Column transformed = operation.call(col)
      result.replace(colName, transformed.type, transformed)
    }
    result
  }

  private Matrix applyToNumericColumns(Closure<Column> operation) {
    Matrix result = this.clone()
    columnNames().eachWithIndex { String colName, int index ->
      Column col = column(index)
      if (RollingWindowHelper.isNumericColumn(col)) {
        Column cumCol = operation.call(col)
        result.replace(colName, cumCol.type, cumCol)
      }
    }
    result
  }

  private Matrix applyCumulativeToComparable(Closure<Column> operation) {
    Matrix result = this.clone()
    columnNames().eachWithIndex { String colName, int index ->
      Column col = column(index)
      List<?> presentValues = RollingWindowHelper.nonNullValues(col)
      if (!presentValues.isEmpty() && presentValues.every { it instanceof Comparable }) {
        try {
          Column cumCol = operation.call(col)
          result.replace(colName, cumCol.type, cumCol)
        } catch (IllegalArgumentException e) {
          // Preserve the original column when values are individually Comparable
          // but not mutually comparable for cumulative min/max.
          if (!(e.cause instanceof ClassCastException)) {
            throw e
          }
        }
      }
    }
    result
  }

  /**
   * Return the name of the column at the specified index.
   *
   * @param index the column index
   * @return the column name
   */
  String columnName(int index) {
    mColumns[index].name
  }

  /**
   * Return all column names in order.
   *
   * @return the list of column names
   */
  List<String> columnNames() {
    return mColumns.collect{it.name}
  }

  /**
   * Cast this matrix to other common types.
   *
   * Supported targets:
   * - Matrix (returns this)
   * - List/ArrayList (rows as List<List>)
   * - Map/LinkedHashMap (column name -> column values)
   * - Grid (matrix values only)
   *
   * @param type the target class
   * @return the matrix converted to the requested type
   */
  def asType(Class type) {
    if (type == null) {
      throw new IllegalArgumentException("Type cannot be null")
    }
    if (type == Matrix) {
      return this
    }
    if (type == List || type == ArrayList) {
      return rowList()
    }
    if (type == Map || type == LinkedHashMap) {
      Map map = [:]
      columns().each {
        map[it.name] = it.values
      }
      return map
    }
    if (type == Grid) {
      return grid()
    }
    throw new IllegalArgumentException("Cannot convert Matrix to type $type")
  }

  /**
   * Set the column name at the index specified
   * The column name will be converted to a String.
   *
   * @param index the position to rename
   * @param name the value to rename the column to
   * @return a reference to this matrix
   */
  Matrix columnName(int index, Object name) {
    rename(index, String.valueOf(name))
  }

  /**
   * Due to type erasure, we cannot guard against a list of something else
   * being passed as column names so we convert all items in the list to a String
   *
   * @param names
   * @return
   */
  Matrix columnNames(List<String> names) {
    if (columnCount() != names.size()) {
      throw new IllegalArgumentException("Number of column names (${names.size()}) does not match number of columns (${columnCount()}) in this matrix")
    }
    Map<Integer, String> changes = [:]
    names.eachWithIndex { Object name, int i -> changes[i] = name == null ? null : String.valueOf(name) }
    applyRenames(changes)
  }

  /**
   *
   * @param range
   * @return the column names corresponding to each index in the range
   */
  List<String> columnNames(IntRange range) {
    columns(range).collect {it.name}
  }

  /**
   * get all column names matching the type specified
   *
   * @param c the Class to look for, subclasses will also match
   * @return a list of all column names matching the type specified
   */
  List<String> columnNames(Class c) {
    List<String> names = []
    mColumns.eachWithIndex { Column col, int idx ->
      Class cls = col.type
      if (c.isAssignableFrom(cls)) {
        names << columnName(idx)
      }
    }
    names
  }

  /**
   * Convert all columns to the type specified
   *
   * @param type the class to convert all values to
   * @param dateTimeFormatter an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  <T> Matrix convert(Class<T> type, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    List<Class<T>> types = [type] * columnCount()
    convert(types, null, dateTimeFormat, numberFormat)
  }

  /**
   * Convert all columns to the type specified, substituting a value for nulls.
   *
   * @param type the class to convert all values to
   * @param valueIfNull the value to use when an element is null
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  <T> Matrix convert(Class<T> type, T valueIfNull, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    List<Class<T>> types = [type] * columnCount()
    convert(types, valueIfNull, dateTimeFormat, numberFormat)
  }


  /**
   * Convert columns in order to the classes specified.
   *
   * @param types a list of column types (classes) in column order
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  Matrix convert(List<Class> types, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    convert(types, null, dateTimeFormat, numberFormat)
  }

  /**
   * Convert the columns in the order of a list to the classes specified
   * @param types a list of column types (classes)
   * @param dateTimeFormatter an optional DateTimeFormatter
   * @param numberFormat an optional NumberFormat
   * @return this Matrix converted as specified
   */
  Matrix convert(List<Class> types, Object valueIfNull, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    if (types.size() > columnCount()) {
      throw new IllegalArgumentException("There are more column types specified (${types.size()}) than there are columns in this matrix (${columnCount()})")
    }
    Map<String, Class> columnTypeMap = [:]
    for (int i = 0; i < types.size(); i++) {
      columnTypeMap[columnName(i)] = convertPrimitiveToWrapper(types[i])
    }
    return convert(columnTypeMap, valueIfNull, dateTimeFormat, numberFormat)
  }

  /**
   * Convert named columns to the classes specified in the map.
   *
   * @param types a map of column name to target class
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  Matrix convert(Map<String, Class> types, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    convert(types, null, dateTimeFormat, numberFormat)
  }

  /**
   * Convert named columns to the classes specified in the map, substituting a value for nulls.
   *
   * @param types a map of column name to target class
   * @param valueIfNull the value to use when an element is null
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  Matrix convert(Map<String, Class> types, Object valueIfNull, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    List<Column> convertedColumns = []
    for (int i = 0; i < columnCount(); i++) {
      String colName = columnName(i)
      if (types[colName]) {
        convertedColumns.add(new Column(colName, ListConverter.convert(
            column(i),
            types[colName],
            valueIfNull,
            dateTimeFormat,
            numberFormat
        ), types[colName] as Class
        ))
      } else {
        convertedColumns.add(column(i))
      }
    }
    mColumns = convertedColumns
    invalidateIndex()
    this
  }

  /**
   * Convert a single column to the specified type.
   *
   * @param columnName the column name to convert
   * @param type the target class
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  <T> Matrix convert(String columnName, Class<T> type, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    return convert([(columnName): type], null, dateTimeFormat, numberFormat)
  }

  /**
   * Convert a single column to the specified type, substituting a value for nulls.
   *
   * @param columnName the column name to convert
   * @param type the target class
   * @param valueIfNull the value to use when an element is null
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  <T> Matrix convert(String columnName, Class<T> type, T valueIfNull, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    return convert([(columnName): type], valueIfNull, dateTimeFormat, numberFormat)
  }

  /**
   * Convert a single column by index to the specified type.
   *
   * @param columnIndex the column index to convert
   * @param type the target class
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  <T> Matrix convert(int columnIndex, Class<T> type, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    convert(columnIndex, type, null, dateTimeFormat, numberFormat)
  }

  /**
   * Convert a single column by index to the specified type, substituting a value for nulls.
   *
   * @param columnIndex the column index to convert
   * @param type the target class
   * @param valueIfNull the value to use when an element is null
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  <T> Matrix convert(int columnIndex, Class<T> type, T valueIfNull, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    convert(columnName(columnIndex), type, valueIfNull, dateTimeFormat, numberFormat)
  }

  /**
   * Convert a column using a custom converter closure.
   *
   * @param columnName the column name to convert
   * @param type the target class
   * @param converter a closure that converts each value
   * @return this Matrix converted as specified
   */
  Matrix convert(String columnName, Class type, Closure converter) {
    return convert(requireColumnIndex(columnName), type, converter)
  }

  /**
   * As this clashes with convert(List<Class>) we require an array as parameter. i.e.
   * You need to cast it with as Converter[] e.g.
   * <code>
   * convert([new Converter('id', Integer, {Integer.parseInt(it)})] as Converter[])
   * <code>
   *
   * @param converters an array of se.alipsa.matrix.core.Converter
   * @return this Matrix with the types and column values converted
   */
  Matrix convert(Converter... converters) {
    converters.each { Converter converter ->
      requireColumnIndex(converter.columnName)
    }

    List<Column> convertedColumns = []
    List<Class> convertedTypes = []

    List<String> columnNameList = []
    List<Class> columnTypeList = []
    List<Closure> converterList = []
    converters.each {
      columnNameList.add(it.columnName)
      columnTypeList.add(it.type)
      converterList.add(it.converter)
    }

    for (int i = 0; i < columnCount(); i++) {
      String colName = columnName(i)
      if (columnNameList.contains(colName)) {
        int index = columnNameList.indexOf(colName)
        def columnVals = new Column()
        def converter = converterList[index]
        for (def val in column(colName)) {
          columnVals.add(converter.call(val))
        }
        convertedTypes.add(columnTypeList[index])
        columnVals.name = colName
        columnVals.type = columnTypeList[index]
        convertedColumns.add(columnVals)
      } else {
        convertedColumns.add(column(i))
        convertedTypes.add(type(i))
      }
    }
    mColumns.clear()
    mColumns.addAll(convertedColumns)
    invalidateIndex()
    this
  }

  /**
   *
   * @param columnNumber the column index for the column to convert
   * @param columnType the class the column will be converted to
   * @param converter as closure converting each value in the designated column
   * @return a new Matrix
   */
  <T> Matrix convert(int columnNumber, Class<T> columnType, Closure<T> converter) {

    def col = new Column(columnName(columnNumber),columnType)
    Column column = mColumns[columnNumber]
    column.each {
       col << converter(it)
    }
    column.clear()
    column.addAll(col)
    column.type = columnType
    invalidateIndex()
    this
  }

  /**
   * Convert a range of columns to the specified type.
   *
   * @param columns the column index range to convert
   * @param type the target class
   * @param valueIfNull the value to use when an element is null
   * @param dateTimeFormat an optional formatter if you are converting to a date object (LocalDate, LocalDateTime etc)
   * @param numberFormat an optional number format if you are converting Strings to numbers
   * @return this Matrix converted as specified
   */
  <T> Matrix convert(IntRange columns, Class<T> type, T valueIfNull = null, String dateTimeFormat = null, NumberFormat numberFormat = null) {
    Map<String, Class> map = [:]
    columns.each {
      map.put((columnName(it)), type)
    }
    convert(map, valueIfNull, dateTimeFormat, numberFormat)
  }

  int columnCount() {
    return mColumns.size()
  }

  /**
   * @return the index of the last column (columnCount - 1)
   */
  int lastColumnIndex() {
    columnCount() - 1
  }

  /**
   *
   * @param columnName the column name to match
   * @return the index (position) of the columnName
   */
  int columnIndex(String columnName) {
    for (int i = 0; i < mColumns.size(); i++) {
      if (mColumns[i].name == columnName) {
        return i
      }
    }
    return Row.COLUMN_NOT_FOUND
  }

  /**
   * Finds the index of a partial column name. It
   * 1. ignores leading and trailing whitespace
   * 2. matches the first column that either starts with or endswith the columName supplied
   *
   * @param columnName a partial column name
   * @return the index of the first match or -1 if not found
   */
  int columnIndexFuzzy(String columnName) {
    String colName = columnName.trim()
    int i = 0
    for (String name in columnNames()) {
      String n = name.trim()
      if (n.startsWith(colName) || n.endsWith(colName)) {
        return i
      }
      i++
    }
    return Row.COLUMN_NOT_FOUND
  }

  List<Integer> columnIndices(List<String> columnNames) {
    List<Integer> colNums = []
    columnNames.each {
      colNums.add(columnIndex(it))
    }
    return colNums
  }

  /**
   * Resolve a column name to its index, throwing a clear exception if the name is missing.
   *
   * @param columnName the column name to resolve
   * @return the column index
   * @throws IllegalArgumentException if the column does not exist
   */
  private int requireColumnIndex(String columnName) {
    int idx = columnIndex(columnName)
    if (idx < 0) {
      throw new IllegalArgumentException("There is no column called $columnName in this matrix")
    }
    return idx
  }

  /**
   * Return the column with the specified name.
   *
   * @param columnName the column name to retrieve
   * @return the matching Column
   */
  Column column(String columnName) {
    int index = columnIndex(columnName)
    if (index == Row.COLUMN_NOT_FOUND) {
      throw new IndexOutOfBoundsException("The column '$columnName' does not exist in this matrix (${this.mName})")
    }
    mColumns.get(index)
  }

  /**
   * Return the column at the specified index.
   *
   * @param index the column index
   * @return the column at that index
   */
  Column column(int index) {
    return mColumns.get(index)
  }

  /**
   * Return all columns in order.
   *
   * @return the list of columns
   */
  List<Column> columns() {
    return mColumns
  }

  /**
   * Return the columns matching the supplied names.
   *
   * @param columnNames the column names to retrieve
   * @return the matching columns in the order supplied
   */
  List<Column> columns(String[] columnNames) {
    return columns(columnNames as List<String>)
  }

  /**
   * Return the columns matching the supplied names.
   *
   * @param columnNames the column names to retrieve
   * @return the matching columns in the order supplied
   */
  List<Column> columns(List<String> columnNames) {
    List<Column> cols = []
    for (String colName in columnNames) {
      cols.add(column(colName))
    }
    return cols
  }

  /**
   * Return the columns matching the supplied indices.
   *
   * @param indices the column indices to retrieve
   * @return the matching columns in the order supplied
   */
  List<Column> columns(Integer[] indices) {
    List<Column> cols = []
    for (int index in indices) {
      cols.add(column(index))
    }
    return cols
  }

  /**
   * Return the columns within the specified index range.
   *
   * @param range the column index range to retrieve
   * @return the matching columns in range order
   */
  List<Column> columns(IntRange range) {
    Integer[] arr = new Integer[range.size()]
    range.eachWithIndex { int entry, int i -> arr[i] = entry }
    columns(arr)
  }


  /**
   * Return the type for the column at the specified index.
   *
   * @param i the column index
   * @return the column type
   */
  Class type(int i) {
    return mColumns[i].type
  }


  /**
   * Return the type for the column with the specified name.
   *
   * @param columnName the column name
   * @return the column type
   */
  Class type(String columnName) {
    return mColumns[requireColumnIndex(columnName)].type
  }


  /**
   * Return the types for all columns in order.
   *
   * @return the list of column types
   */
  List<Class> types() {
    return mColumns.collect{it.type}
  }


  /**
   * Return the types for the specified column names.
   *
   * @param columnNames the column names
   * @return the matching column types in the order supplied
   */
  List<Class> types(List<String> columnNames) {
    List<Class> types = []
    for (name in columnNames) {
      types.add(type(name))
    }
    return types
  }


  /**
   * Return the types for columns in the specified index range.
   *
   * @param range the column index range
   * @return the matching column types in range order
   */
  List<Class> types(IntRange range) {
    return mColumns[range].collect {it.type}
  }


  /**
   * Return the type names for all columns in order.
   *
   * @return the list of column type names
   */

  List<String> typeNames() {
    return mColumns.collect {it.type.simpleName}
  }


  /**
   * Return the type name for the column at the specified index.
   *
   * @param idx the column index
   * @return the column type name
   */

  String typeName(Integer idx) {
    type(idx).simpleName
  }


  /**
   * Render the matrix as a delimited text table.
   *
   * @param includeHeader whether to include a header row with column names
   * @param includeTitle whether to include the matrix name as a title line
   * @param delimiter the column delimiter
   * @param lineEnding the line ending to use between rows
   * @param maxColumnLength the maximum width for each column in the output
   * @return the formatted text table
   */

  String content(boolean includeHeader = true, boolean includeTitle = true, String delimiter = '\t', String lineEnding = '\n', int maxColumnLength = 50) {
    String title = ''
    if (includeTitle) {
      title = toString() + lineEnding
    }
    return title + head(rowCount(), includeHeader, delimiter, lineEnding, maxColumnLength)
  }

  /**
   * Render a selected number of rows as a delimited text table.
   *
   * @param rows the maximum number of rows to include
   * @param fromHead whether to select rows from the beginning rather than the end
   * @return the formatted text table including the matrix title and header
   */
  String content(int rows, boolean fromHead) {
    toString() + DEFAULT_ROW_DELIMITER + (fromHead ? head(rows) : tail(rows))
  }


  /**
   * Render the matrix as a delimited text table using the supplied parameters.
   *
   * Supported params: includeHeader, includeTitle, delimiter, lineEnding, maxColumnLength.
   *
   * @param params the rendering parameters
   * @return the formatted text table
   */
  String content(Map params) {
    boolean includeTitle = params.getOrDefault(CONTENT_INCLUDE_TITLE_OPTION, true)
    boolean includeHeader = params.getOrDefault(INCLUDE_HEADER_OPTION, true)
    String delimiter = params.getOrDefault(DELIMITER_OPTION, '\t')
    String lineEnding = params.getOrDefault(CONTENT_LINE_ENDING_OPTION, DEFAULT_ROW_DELIMITER)
    int maxColumnLength = (int) params.getOrDefault('maxColumnLength', 50)
    return content(includeHeader, includeTitle, delimiter, lineEnding, maxColumnLength)
  }



  /**
   * Return a copy of this matrix.
   *
   * The clone contains copies of the columns and rows so changes to the clone
   * do not affect the original matrix.
   *
   * Acyclic standard mutable metadata Lists/Maps/Sets are recursively copied into
   * ArrayList/LinkedHashMap/LinkedHashSet instances, preserving encounter order and aliases.
   * Cyclic graphs, specialized collections (including Range, Column and Row), immutable
   * wrappers, Date, arrays and other values remain shared. Copied sorted collections
   * do not retain their comparators.
   * @return a deep copy of this matrix
   */
  @Override
  Matrix clone() {
    List<String> headers = []
    List<Class> types = []
    mColumns.each {
      headers << it.name
      types << it.type
    }
    Matrix copy = new Matrix(mName, headers, mColumns as List<List>, types)
    if (mColumns.isEmpty() && mRowCount > 0) {
      copy.setRowCount(mRowCount)
    }
    copyIndexTo(copy)
    MetadataCopy.copyInto(metaData, copy.metaData)
    copy
  }

  /**
   * Makes a copy of the matrix structure only (name, column names, types) but not the data.
   *
   * @return a new Matrix identical to this except for the content.
   */
  Matrix cloneEmpty() {
    List<String> headers = []
    List<Class> types = []
    mColumns.each {
      headers << it.name
      types << it.type
    }
    builder(mName).columnNames(headers).types(types).build()
  }


  /**
   * Compare this matrix with another and return a human-readable diff.
   *
   * @param other the matrix to compare with
   * @param forceRowComparing whether to compare row-by-row even if column names differ
   * @param allowedDiff the numeric tolerance when comparing numeric values
   * @return a diff string describing any differences, or an empty string if equal
   */
  @SuppressWarnings(['DuplicateStringLiteral', 'DuplicateNumberLiteral'])
  String diff(Matrix other, boolean forceRowComparing = false, BigDecimal allowedDiff = 0.0001) {
    StringBuilder sb = new StringBuilder()
    if (this.matrixName != other.matrixName) {
      sb.append("Names differ: \n\tthis: ${matrixName} \n\tthat: ${other.matrixName}\n")
    }
    if (this.columnNames() != other.columnNames()) {
      sb.append("Column Names differ: \n\tthis: ${columnNames().join(COMMA_SPACE)} \n\tthat: ${other.columnNames().join(COMMA_SPACE)}\n")
    }
    if (this.columnCount() != other.columnCount()) {
      sb.append("Number of columns differ: this: ${this.columnCount()}; that: ${other.columnCount()}\n")
    }
    if (this.rowCount() != other.rowCount()) {
      sb.append("Number of rows differ: this: ${this.rowCount()}; that: ${other.rowCount()}\n")
    }
    if (this.types() != other.types()) {
      sb.append("Column types differ: \n\tthis: ${typeNames().join(COMMA_SPACE)} \n\tthat: ${other.typeNames().join(COMMA_SPACE)}")
    }
    if (sb.length() == 0 || forceRowComparing) {
      def thisRow, thatRow
      int rowsToCompare = Math.min(rowCount(), other.rowCount())
      for (int i = 0; i < rowsToCompare; i++) {
        thisRow = row(i)
        thatRow = other.row(i)
        boolean valueDiff = false
        thisRow.eachWithIndex { Object entry, int c ->
          if (c < thatRow.size() && ValueComparison.valuesAreDifferent(entry, thatRow.get(c), allowedDiff)) {
            valueDiff = true
          }
        }
        if (valueDiff) {
          sb.append("Row ${i} differs: \n\tthis: ${thisRow.join(COMMA_SPACE)} \n\tthat: ${thatRow.join(COMMA_SPACE)}\n")
        }
      }
    }
    if (sb.length() > 0) {
      return sb.toString()
    } else {
      return ''
    }
  }

  /**
   * Drop all columns except the specified ones.
   *
   * @param columnNames the column names to keep
   * @return this modified matrix with only the specified columns
   */
  Matrix dropExcept(List<String> columnNames) {
    dropExcept(columnNames as String[])
  }

  /**
   * Drop all columns except the specified ones.
   *
   * @param columnNames the column names to keep
   * @return this modified matrix with only the specified columns
   */
  Matrix dropExcept(String... columnNames) {
    def retainColNames = columnNames.length > 0 ? columnNames as List : []
    if (!indexedColumnNames.isEmpty()) {
      for (String idxCol : indexedColumnNames) {
        if (!retainColNames.contains(idxCol)) {
          resetIndex()
          break
        }
      }
    }
    for (String columnName : this.columnNames()) {
      if (retainColNames.contains(columnName)) {
        continue
      }
      def colIdx = columnIndex(columnName)
      mColumns.remove(colIdx)
      structureVersion++
    }
    return this
  }

  /**
   * Drop all columns except the specified indices.
   *
   * @param columnIndices the column indices to keep
   * @return a matrix with only the specified columns
   */
  Matrix dropExcept(int ... columnIndices) {
    if (columnIndices.length == 0) {
      if (!mColumns.isEmpty()) {
        structureVersion++
      }
      mColumns.clear()
      resetIndex()
      return this
    }
    def retainColIndices = columnIndices as Set
    List<Column> columnsToKeep = []
    for (int i = 0; i < columnCount(); i++) {
      if (retainColIndices.contains(i)) {
        columnsToKeep.add(mColumns[i])
      }
    }
    if (!indexedColumnNames.isEmpty()) {
      Set<String> retainedNames = columnsToKeep.collect { it.name } as Set<String>
      for (String idxCol : indexedColumnNames) {
        if (!retainedNames.contains(idxCol)) {
          resetIndex()
          break
        }
      }
    }
    if (mColumns.size() != columnsToKeep.size()) {
      structureVersion++
    }
    mColumns.clear()
    mColumns.addAll(columnsToKeep)
    return this
  }

  /**
   * Drop the specified columns by name.
   *
   * @param columnNames the column names to remove
   * @return a matrix without the specified columns
   */
  Matrix drop(String... columnNames) {
    if (columnNames.length == 0) {
      log.info('No variables to drop specified, nothing to do')
      return this
    }
    List<Integer> idxs = columnIndices(columnNames as List<String>)
    if (idxs.contains(Row.COLUMN_NOT_FOUND)) {
      def colNames = this.columnNames()
      throw new IllegalArgumentException("Variables ${String.join(COMMA, columnNames)} does not match actual column names: ${String.join(COMMA, colNames)}")
    }
    drop(idxs)
  }

  /**
   * Drop the range of columns specified.
   *
   * @param columnIndices the range of columns to drop
   * @return this modified matrix
   */
  Matrix drop(IntRange columnIndices) {
    drop(columnIndices.toList())
  }

  /**
   * Drop the columns specified in the list of column indices.
   *
   * @param columnIndices the list of column indices to drop
   * @return this modified matrix
   */
  Matrix drop(List<Integer> columnIndices) {
    int columnCount = mColumns.size()
    Set<Integer> seen = new LinkedHashSet<>()
    for (int colIdx : columnIndices) {
      if (colIdx < 0 || colIdx >= columnCount) {
        throw new IndexOutOfBoundsException("Column index ${colIdx} out of range for matrix with ${columnCount} columns")
      }
      if (!seen.add(colIdx)) {
        throw new IllegalArgumentException("Duplicate column index ${colIdx} in drop(${columnIndices})")
      }
    }
    // Check if any indexed column is being dropped
    if (!indexedColumnNames.isEmpty()) {
      List<String> names = columnNames()
      for (int colIdx : columnIndices) {
        if (indexedColumnNames.contains(names[colIdx])) {
          resetIndex()
          break
        }
      }
    }
    List<Integer> sortedIndices = new ArrayList<>(columnIndices)
    Collections.sort(sortedIndices)
    sortedIndices.eachWithIndex { colIdx, idx ->
      // Each time we iterate and remove, all of the below will have one less item
      // so we need to adjust the colIdx to still match
      mColumns.remove(colIdx - idx)
      structureVersion++
    }
    return this
  }

  /**
   * Drop the columns for the indices specified.
   *
   * @param columnIndices the columns indices to drop
   * @return this modified matrix
   */
  Matrix drop(int ... columnIndices) {
    def columnsToDrop = columnIndices.length > 0 ? columnIndices as List<Integer> : []
    drop(columnsToDrop)
  }

  @Override
  boolean equals(Object o) {
    equals(o, true, true, false, BigDecimal.ZERO, false)
  }


  /**
   * Compare this matrix to another with configurable comparison rules.
   *
   * @param o the matrix to compare against
   * @param ignoreColumnNames whether to ignore column names when comparing
   * @param ignoreMatrixName whether to ignore the matrix name when comparing
   * @param ignoreTypes whether to ignore declared column types and non-numeric cell
   *        value types when comparing. Numeric cell values are always compared by
   *        mathematical value (within {@code allowedDiff}) regardless of this flag —
   *        e.g. {@code 5} and {@code 5L} are always considered equal cell values even
   *        with {@code ignoreTypes = false}. This lets {@link MatrixAssertions} compare
   *        computed {@code BigDecimal} results against plain {@code int}/{@code Integer}
   *        expected values in tests.
   * @param allowedDiff numeric tolerance for numeric values
   * @param throwException whether to throw on mismatch instead of returning false
   * @param message message prefix used when throwException is true
   * @return true if the matrices are considered equal, otherwise false
   */
  @SuppressWarnings('EqualsOverloaded')
  boolean equals(Object o, boolean ignoreColumnNames, boolean ignoreMatrixName, boolean ignoreTypes = true,
                 BigDecimal allowedDiff = 0.0001, boolean throwException = false, String message = '') {
    if (this.is(o)) {
      return true
    }
    if (!(o instanceof Matrix)) {
      return false
    }

    Matrix matrix = (Matrix) o
    if (!ignoreMatrixName && mName != matrix.mName) {
      ComparisonHelper.handleError("$message - Matrix.equals: names do not match", throwException)
      return false
    }
    if (mColumns.size() != matrix.columnCount()) {
      ComparisonHelper.handleError("$message - Matrix.equals: number of columns differ", throwException)
      return false
    }
    if (rowCount() != matrix.rowCount()) {
      ComparisonHelper.handleError("$message - Matrix.equals: number of rows differ", throwException)
      return false
    }
    if (!ignoreColumnNames && columnNames() != matrix.columnNames()) {
      ComparisonHelper.handleError("$message - Matrix.equals: column names differ", throwException)
      return false
    }
    if (!ignoreTypes && types() != matrix.types()) {
      ComparisonHelper.handleError("$message - Matrix.equals: column types differ", throwException)
      return false
    }
    List valueDiff = checkValues(matrix, allowedDiff, ignoreTypes)
    if (valueDiff.size() > 0) {
      ComparisonHelper.handleError("$message - Matrix.equals: value(s) differ: row ${valueDiff[0]}, column ${valueDiff[1]} expected ${valueDiff[2]} but was ${valueDiff[3]}", throwException)
      return false
    }

    return true
  }


  private List checkValues(Matrix matrix, BigDecimal allowedDiff, boolean ignoreTypes = false) {
    List valueDiff = []
    int i = 0
    for (List column in mColumns) {
      def thatCol = matrix.column(i)
      int r = 0
      for (entry in column) {
        def thatVal = thatCol[r]
        if (ValueComparison.valuesAreDifferent(entry, thatVal, allowedDiff)) {
          if (!ignoreTypes || String.valueOf(entry) != String.valueOf(thatVal)) {
            return [r, i, entry, thatVal]
          }
        }
        r++
      }
      i++
    }
    return valueDiff
  }

  /**
   * Searches for the first occurrence of the value in the column specified
   *
   * @param columnName the name of the column to search
   * @param value the value to search for
   * @return the first row where the column matches the value or null of no match found
   */
  Row findFirstRow(String columnName, Object value) {
    int rowIndex = column(columnName).findIndexOf { it == value }
    return rowIndex >= 0 ? row(rowIndex) : null
  }

  /**
   * Searches for the first occurrence of the value in the column specified
   *
   * @param columnIndex the index of the column to search
   * @param value the value to search for
   * @return the first row where the column matches the value or null of no match found
   */
  Row findFirstRow(Integer columnIndex, Object value) {
    int rowIndex = column(columnIndex).findIndexOf { it == value }
    return rowIndex >= 0 ? row(rowIndex) : null
  }

  /**
   * Get a raw value from the matrix at the specified row/column.
   *
   * @param row the row index
   * @param column the column index
   * @return the value at the specified coordinates
   */
  Object get(int row, int column) {
    return mColumns[column][row]
  }

  /**
   * @return the name of the matrix, or null if unnamed
   */
  String getMatrixName() {
    return mName
  }

  /**
   * Enable the use of square bracket to reference a column, e.g. table["salary"] for the salary column
   *
   * @return the column corresponding to the column name supplied
   */
  Column getAt(String columnName) {
    return column(columnName)
  }

  /**
   * Enable the use of square bracket to reference a range of columns, e.g. table[0..2] for the first 3 columns
   *
   * @return the column corresponding to the column name supplied
   */
  List<Column> getAt(IntRange range) {
    mColumns[range]
  }

  /**
   * Enable the use of square bracket to reference a column, e.g. table[2] for the 3:rd column
   *
   * @return the column corresponding to the column index supplied
   */
  Column getAt(int columnIndex) {
    return column(columnIndex)
  }

  /**
   * Enable the use of square bracket to reference a column, e.g. table[0, 1] for the 2:nd column of the first observation
   * @return the value corresponding to the row and column indexes supplied
   */
  <T> T getAt(Integer row, Integer column) {
    Class<T> type = type(column) as Class<T>
    def value = get(row, column)
    if (type != null) {
      return value == null ? null : value.asType(type)
    }
    return value as T
  }

  /**
   * Enable the use of square bracket to reference a column, e.g. table[0, "salary"] for the salary for the first observation
   *
   * @return the value corresponding to the row and column name supplied
   */
  <T> T getAt(Integer row, String columnName) {
    int columnIdx = requireColumnIndex(columnName)
    Class<T> type = type(columnIdx) as Class<T>
    def val = get(row, columnIdx)
    val == null ? null : val.asType(type)
  }

  /**
   * Enable the use of square bracket to reference a column, e.g. table["salary", BigDecimal] for the salary column
   * converted to the type specified (BigDecimal in this case)
   *
   * @return the column corresponding to the column name supplied converted to the type (using the ListConverter)
   */
  <T> List<T> getAt(String columnName, Class<T> type) {
    ListConverter.convert(column(columnName), type)
  }

  /**
   * get the variables in the range specified for a specific row
   * <code><pre>
   * def table = Matrix.builder()
   *  .columns(
   *    'firstname': ['Lorena', 'Marianne', 'Lotte'],
   *    'start': toLocalDates('2021-12-01', '2022-07-10', '2023-05-27'),
   *    'foo': [1, 2, 3])
   *  .types(String, LocalDate, int)
   *  .build()
   *
   * assert [asLocalDate('2021-12-01'), 1] == table[0, 1..2]
   * </pre></code>
   * @param rowIndex the observation to get
   * @param columns the variables to from the observation to include in the result
   * @return the variables (columns) in the range specified for a specific row
   */
  List getAt(int rowIndex, IntRange columns) {
    row(rowIndex)[columns]
  }

  /**
   * Get the observations in the range specified for a specific column
   * <code><pre>
   * def table = Matrix.builder()
   *  .columns(
   *    'firstname': ['Lorena', 'Marianne', 'Lotte'],
   *    'start': toLocalDates('2021-12-01', '2022-07-10', '2023-05-27'),
   *    'foo': [1, 2, 3])
   *  .types(String, LocalDate, int)
   *  .build()
   *
   * assert ['Marianne', 'Lotte'] == table[1..2, 0]
   * </pre></code>
   *
   * @param rows
   * @param colIndex
   * @return a number of observations (rows) of the variable (column) specified
   */
  List getAt(IntRange rows, int colIndex) {
    column(colIndex)[rows]
  }

  /**
   * Convenience method with built in type conversion
   * A LocalDate variable with the value LocalDate.of(2021, 12, 1)
   * in the first row, second column will have
   * assert '2021-12-01' == table[0, 1, String]. The ValueConverter is used
   * to convert the type.
   *
   * @param row the observation to get
   * @param column the variable to get
   * @param type the class that the value should be converted to
   * @return a value of the type specified
   */
  <T> T getAt(int row, int column, Class<T> type) {
    return ValueConverter.convert(get(row, column), type)
  }

  /**
   * Convenience method with built in type conversion
   * A LocalDate variable with the value LocalDate.of(2021, 12, 1)
   * in the first row, second column will have
   * assert '2021-12-01' == table[0, 1, String]. The ValueConverter is used
   * to convert the type.
   *
   * @param row the observation to get
   * @param columnName the variable to get
   * @param type the class that the value should be converted to
   * @return a value of the type specified
   */
  <T> T getAt(int row, String columnName, Class<T> type) {
    return ValueConverter.convert(get(row, requireColumnIndex(columnName)), type)
  }

  /**
   * Convenience method with built in type conversion
   * A LocalDate variable with the value LocalDate.of(2021, 12, 1)
   * in the first row, second column will have
   * assert '2021-12-01' == table[0, 1, String]. The ValueConverter is used
   * to convert the type.
   *
   * @param row the observation to get
   * @param column the variable to get
   * @param type the class that the value should be converted to
   * @param valIfNull value to replace a missing (null) value
   * @return a value of the type specified
   */
  <T> T getAt(int row, int column, Class<T> type, T valIfNull) {
    T value = getAt(row, column, type)
    value != null ? value : valIfNull
  }

  /**
   *
   * @param row the observation to get
   * @param columnName the variable to get
   * @param type the class that the value should be converted to
   * @param valIfNull value to replace a missing (null) value
   * @return
   */
  <T> T getAt(int row, String columnName, Class<T> type, T valIfNull) {
    T value = getAt(row, columnName, type)
    value != null ? value : valIfNull
  }

  /**
   * Generic override for getAt to enable access from statically compiled groovy.
   * Without this putAt expressions such as <code>matris[0,1] = null</code> would fail
   * with a compilation error.
   *
   * @param args matching any of the individual getAt methods
   * @return
   */
  @SuppressWarnings('DuplicateNumberLiteral')
  def getAt(List args) {
    if (args == null || args.size() == 0) {
      throw new IllegalArgumentException("No arguments supplied")
    }
    if (args.size() == 1) {
      def arg = args[0]
      if (arg instanceof String) {
        return this[arg as String]
      }
      if (arg instanceof IntRange) {
        return this[arg as IntRange]
      }
      if (arg instanceof Integer) {
        return this[arg as Integer]
      }
    }
    if (args.size() == 2) {
      def arg0 = args[0]
      def arg1 = args[1]
      if (arg0 instanceof Integer && arg1 instanceof Integer) {
        return getAt(arg0 as Integer, arg1 as Integer)
      }
      if (arg0 instanceof Integer && arg1 instanceof String) {
        return getAt(arg0 as Integer, arg1 as String)
      }
      if (arg0 instanceof Integer && arg1 instanceof IntRange) {
        return getAt(arg0 as Integer, arg1 as IntRange)
      }
      if (arg0 instanceof IntRange && arg1 instanceof Integer) {
        return getAt(arg0 as IntRange, arg1 as Integer)
      }
      if (arg0 instanceof String && arg1 instanceof Class) {
        return getAt(arg0 as String, arg1 as Class)
      }
    }
    if (args.size() == 3) {
      def arg0 = args[0]
      def arg1 = args[1]
      def arg2 = args[2]
      if (arg0 instanceof Integer && arg1 instanceof Integer && arg2 instanceof Class) {
        return getAt(arg0 as Integer, arg1 as Integer, arg2 as Class)
      }
      if (arg0 instanceof Integer && arg1 instanceof String && arg2 instanceof Class) {
        return getAt(arg0 as Integer, arg1 as String, arg2 as Class)
      }
    }
    if (args.size() == 4) {
      def arg0 = args[0]
      def arg1 = args[1]
      def arg2 = args[2]
      def arg3 = args[3]
      if (arg0 instanceof Integer && arg1 instanceof Integer && arg2 instanceof Class) {
        return getAt(arg0 as Integer, arg1 as Integer, arg2 as Class, arg3)
      }
      if (arg0 instanceof Integer && arg1 instanceof String && arg2 instanceof Class) {
        return getAt(arg0 as Integer, arg1 as String, arg2 as Class, arg3)
      }
    }
    throw new IllegalArgumentException("Unable to understand arguments supplied: $args")
  }


  /**
   * Intercept property access to return a column when the name matches.
   * Delegates to the metaClass for all other names, which provides standard
   * properties (e.g. metaClass, properties) and throws
   * {@link MissingPropertyException} for unknown names.
   *
   * @param name the property name
   * @return the matching Column, or the metaClass property value if not a column name
   */
  Object getProperty(String name) {
    if (columnIndex(name) >= 0) {
      return column(name)
    }
    getMetaClass().getProperty(this, name)
  }

  /**
   * This method is primarily meant for human viewíng of the content of the matrix
   *
   * @param rows the number of observations to include in the result
   * @param includeHeader optional, defaults to false
   * @param delimiter optional defaults to tab (\t)
   * @param lineEnding optional defaults to newline (\n)
   * @param maxColumnLength optional defaults to 50
   * @return a string representation of each observation up to the rows specified
   */
  String head(int rows, boolean includeHeader = true, String delimiter = '\t', String lineEnding = '\n', int maxColumnLength = 50) {
    MatrixPrinter.head(this, rows, includeHeader, delimiter, lineEnding, maxColumnLength)
  }

  /**
   * Computes a content-based hash using the same normalized value rules as default equality.
   * This operation visits every cell in the matrix.
   *
   * @return the hash code for this matrix
   */
  @Override
  int hashCode() {
    int result = 1
    if (mColumns != null) {
      for (Column col : mColumns) {
        int colHash = 1
        for (Object value : col) {
          colHash = 31 * colHash + ValueComparison.normalizedValueHash(value)
        }
        result = 31 * result + colHash
      }
    }
    result = 31 * result + types().hashCode()
    return result
  }

  /**
   * Convert this table into a Grid
   * @return a Grid corresponding to the data content of this table
   */
  Grid<Object> grid() {
    return new Grid<Object>(rows() as List<List<Object>>)
  }

  /**
   * Convert this table into a Grid
   *
   * <p>When {@code convertValues} is {@code false}, all matrix column types must
   * already be assignable to {@code type}. Use {@code convertValues = true} to
   * coerce the values before creating the typed grid.</p>
   *
   * @param type the target element type of the grid
   * @param convertValues whether to convert existing values to the target type before validation
   * @return a Grid corresponding to the data content of this table
   */
  <T> Grid<T> grid(Class<T> type, boolean convertValues = false) {
    List<List<T>> r
    if (convertValues) {
      r = convert(type).rows() as List<List<T>>
      return new Grid<T>(r, type)
    } else {
      validateGridTargetType(type)
      r = rows() as List<List<T>>
    }
    return new Grid<T>(r)
  }

  private <T> void validateGridTargetType(Class<T> type) {
    Class<?> targetType = convertPrimitiveToWrapper(type)
    columnNames().eachWithIndex { String colName, int index ->
      Class<?> columnType = convertPrimitiveToWrapper(this.type(index))
      if (columnType != null && targetType != Object && !targetType.isAssignableFrom(columnType)) {
        throw new IllegalArgumentException(
            "Cannot create Grid<${targetType.simpleName}> without conversion because column '${colName}' has type ${columnType.simpleName}"
        )
      }
    }
  }

  /**
   * Allows you to iterate over the rows in this Matrix
   * <pre><code>
   *   // a for loop usage example
   *   for (row in table) {
   *     //do stuff with the row
   *   }
   *
   *   // using each
   *   table.each {
   *     // "it" contains the row
   *   }
   * @return an Iterator iterating over the rows (observations) in this matrix
   */
  @Override
  Iterator<Row> iterator() {
    return rows().iterator()
  }

  /**
   * returns the longest content (number of characters) of the column specified
   *
   * @param columnName
   * @param includeHeader
   * @param maxColumnLength
   * @return
   */
  int maxContentLength(String columnName, boolean includeHeader, int maxColumnLength = 50) {
    int columnNameLength = columnName == null ? 0 : columnName.length()
    Integer maxLength = Math.min(includeHeader ? columnNameLength : 0, maxColumnLength)
    Integer length
    column(columnName).each {
      length = String.valueOf(it).length()
      if (length > maxLength) {
        if (length >= maxColumnLength) {
          maxLength = maxColumnLength
        } else {
          maxLength = length
        }
      }
    }
    maxLength
  }

  /**
   * move a row from one position to another
   *
   * @param from the index of the row to move
   * @param to the index where the rwo should be inserted
   * @return this Matrix reorganized as specified
   */
  Matrix moveRow(int from, int to) {
    if (from < 0 || from >= rowCount() || to < 0 || to >= rowCount()) {
      throw new IndexOutOfBoundsException("Row indices must be within [0, ${rowCount() - 1}] but was moveRow($from, $to)")
    }
    if (from == to) {
      return this
    }
    mColumns.each {
      it.add(to, it.remove(from))
    }
    structureVersion++
    invalidateIndex()
    this
  }

  /**
   * Move the named column to the index specified
   *
   * @param columnName the name of the volumn to move
   * @param index the index to move it to
   * @return this (mutated) matrix
   */
  Matrix moveColumn(String columnName, int index) {
    int currentIndex = requireColumnIndex(columnName)
    if (currentIndex == index) {
      return this
    }
    if (index < 0 || index >= mColumns.size()) {
      throw new IndexOutOfBoundsException("Destination column index $index is out of range [0, ${mColumns.size() - 1}]")
    }
    Column col = mColumns.remove(currentIndex)
    mColumns.add(index, col)
    structureVersion++
    return this
  }

  /**
   * Sort this table in ascending order by the columns specified
   *
   * @param columnNames the columns to sort by
   * @return this table (mutated), sorted in ascending order by the columns specified
   */
  @SuppressWarnings('ImplementationAsType')
  Matrix orderBy(List<String> columnNames) {
    LinkedHashMap<String, Boolean> columnsAndDirection = [:]
    for (colName in columnNames) {
      columnsAndDirection[colName] = ASC
    }
    return orderBy(columnsAndDirection)
  }

  /**
   * Sort this table in the order specified by the columns specified
   *
   * @param columnNames the columns to sort by
   * @return this table (mutated), sorted in the order specified by the columns specified
   */
  @SuppressWarnings('ImplementationAsType')
  Matrix orderBy(String columnName, Boolean descending = Boolean.FALSE) {
    if (columnName !in columnNames()) {
      throw new IllegalArgumentException("The column name ${columnName} does not exist is this table (${mName})")
    }
    LinkedHashMap<Integer, Boolean> sortCriteria = [(columnIndex(columnName)): descending]
    return orderBy(new RowComparator(sortCriteria))
  }


  /**
   * Sort rows using the supplied column ordering.
   *
   * The map key is the column name and the value indicates ascending ({@link #ASC})
   * or descending ({@link #DESC}) order. The map iteration order is respected.
   *
   * @param columnsAndDirection ordered map of column name to ascending flag
   * @return a matrix sorted according to the supplied columns
   */
  @SuppressWarnings('ImplementationAsType')
  Matrix orderBy(LinkedHashMap<String, Boolean> columnsAndDirection) {
    def colNames = columnsAndDirection.keySet() as List<String>
    def headers = columnNames()
    for (String columnName in colNames) {
      if (columnName !in headers) {
        throw new IllegalArgumentException("The column name ${columnName} does not exist is this table (${mName})")
      }
    }
    LinkedHashMap<Integer, Boolean> sortCriteria = [:]
    columnsAndDirection.each {
      sortCriteria[columnIndex(it.key)] = it.value
    }
    def comparator = new RowComparator(sortCriteria)
    return orderBy(comparator)
  }


  /**
   * Sort rows using the supplied comparator.
   *
   * The comparator receives row lists for comparison.
   *
   * @param comparator the comparator used to order rows
   * @return a matrix sorted according to the comparator
   */
  Matrix orderBy(Comparator comparator) {
    // copy all the rows
    List<Row> rows = this.rows()
    Collections.sort(rows, comparator)
    updateValues(rows)
    structureVersion++
    invalidateIndex()
    return this
  }

  /**
   * Append a row to a clone of this matrix.
   *
   * This differs from {@code leftShift(List)} ({@code <<}) which mutates this instance.
   *
   * @param row the row to append
   * @return a new matrix with the row appended to the end
   */
  Matrix plus(List row) {
    if (row == null) {
      return clone()
    }
    clone().addRow(row)
  }

  /**
   * Append all rows from another matrix to a clone of this one.
   *
   * This differs from {@code leftShift(Matrix)} ({@code <<}) which mutates this instance.
   *
   * @param table the matrix to append from
   * @return a new matrix containing the rows of the former and the new rows added
   */
  Matrix plus(Matrix table) {
    if (table == null) {
      return clone()
    }
    clone().addRows(table.rowList())
  }

  /**
   * Allows for "short form" manipulation of values e.g:
   * myMatrix[1,2] = 42
   * myMatrix[1,"Foo"] = 42
   */
  void putAt(List where, Object value) {
    def row = where[0]
    def col = where[1]
    if (!(row instanceof Number)) {
      throw new IllegalArgumentException("Unexpected row index type: ${row.class}, dont know what to do with that")
    }
    if (col instanceof String) {
      putAt(row as Number, col as String, value)
    } else if (col instanceof Number) {
      putAt(row as Number, col as Number, value)
    } else {
      throw new IllegalArgumentException("Unexpected column type: ${col.class}, dont know what to do with that")
    }
  }


  /** Validates an index without truncation or saturation. */
  private static int exactIndex(Number value, String label) {
    if (value instanceof Integer || value instanceof Short || value instanceof Byte) {
      return value.intValue()
    }
    BigDecimal decimal = ValueConverter.asBigDecimal(value)
    if (decimal == null || decimal.stripTrailingZeros().scale() > 0 ||
        decimal < Integer.MIN_VALUE || decimal > Integer.MAX_VALUE) {
      throw new IllegalArgumentException("$label must be a finite integer index: $value")
    }
    decimal.intValue()
  }


  /**
   * Set a value by row and column indices.
   *
   * This is the backing method for the square-bracket assignment syntax.
   * Appending at rowCount() pads every column; non-rectangular appends are rejected.
   * Indices must be finite integers.
   *
   * Example:
   * <pre>
   * matrix.putAt(0, 1, 42)
   * matrix[0, 1] = 42
   * </pre>
   *
   * @param rowIndex the row index
   * @param colIndex the column index
   * @param value the value to set
   */
  void putAt(Number rowIndex, Number colIndex, Object value) {
    int row = exactIndex(rowIndex, 'rowIndex')
    int col = exactIndex(colIndex, 'colIndex')
    if (col < 0) {
      col += columnCount()
    }
    Objects.checkIndex(col, columnCount())
    Column column = mColumns[col]
    if (row < 0 || row > rowCount()) {
      throw new IndexOutOfBoundsException("Row index ($rowIndex) is outside the size of the matrix ${rowCount()}")
    }
    if (row == column.size()) {
      if (row != rowCount() || !mColumns.every { it.size() == rowCount() }) {
        throw new IllegalArgumentException('Cannot append into a non-rectangular matrix')
      }
      mColumns.eachWithIndex { Column target, int index -> target.add(index == col ? value : null) }
      structureVersion++
    } else {
      column.set(row, value)
    }
    invalidateIndex()
  }


  /**
   * Set a value by row index and column name.
   *
   * This is the backing method for the square-bracket assignment syntax.
   *
   * Example:
   * <pre>
   * matrix.putAt(0, 'age', 42)
   * matrix[0, 'age'] = 42
   * </pre>
   *
   * @param rowIndex the row index
   * @param columnName the column name
   * @param value the value to set
   */
  void putAt(Number rowIndex, String columnName, Object value) {
    putAt(rowIndex, requireColumnIndex(columnName), value)
  }

  /**
   * Allows for "short form" manipulation of columns e.g:
   * myMatrix["yearMonth", YearMonth] = ListConverter.toYearMonth(myMatrix["start_date"])
   * If the column exists, the data will be replaced, otherwise a new column will be appended
   *
   * @param where a List of columnName (the name of the column to replace or add) and
   * type the class of the column data
   * @param column a list of the column values
   */
  @SuppressWarnings('DuplicateNumberLiteral')
  void putAt(List where, List column) {
    if (where.size() < 2) {
      throw new IllegalArgumentException("Insufficient number of arguments, specify at least columnName, type and the list of values")
    }
    if (where.size() == 2) {
      // special cases, when null is passed, the closest match is actually here so we need to redirect properly
      if (where[0] instanceof Number && column == null) {
        if (where[1] instanceof String) {
          putAt(where[0] as Number, where[1] as String, null as Object)
        } else if (where[1] instanceof Number) {
          putAt(where[0] as Number, where[1] as Number, null as Object)
        }
      } else {
        putAt(where[0] as String, where[1] as Class, column)
      }
    } else if (where.size() == 3) {
      putAt(where[0] as String, where[1] as Class, where[2] as Integer, column)
    } else {
      throw new IllegalArgumentException("Too many arguments ${where.size()}, putAt understands maximim 4")
    }
  }



  /**
   * Add the column to the end or at the index if specified
   * <code><pre>
   *   tbl["yearMonth", YearMonth] = toYearMonths(tbl.start_date)
   * </code>
   * Groovy semantics requires this to mutate, i.e. this does not work
   * <code>
   *   Matrix t2 = (table["yearMonth", YearMonth, 0] = toYearMonth(table["start_date"]))
   * </code>
   * thus, we return void to make that fact obvious.
   *
   * @param columnName the column name to add
   * @param type the class of the contents in the column list
   * @param index the position to insert it or null if append to the end
   * @param column the list of values to add
   */
  void putAt(String columnName, Class type, Integer index = null, List column) {
    if (columnCount() > 0 && column.size() != rowCount()) {
      throw new IllegalArgumentException("Number of column values (${column.size()}) does not match row count (${rowCount()}) in this matrix")
    }
    if (columnNames().contains(columnName)) {
      replace(columnName, type, column)
    } else {
      if (index == null) {
        mColumns << new Column(columnName, column, type)
      } else {
        mColumns.add(index, new Column(columnName, column, type))
      }
      structureVersion++
    }
  }

  /**
   * Assign or replace a column by name using the provided values.
   *
   * @param columnName the column name to add or replace
   * @param values the column values
   */
  void putAt(String columnName, List values) {
    upsertColumn(columnName, values)
  }

  /**
   * Assign or replace a column by index using the provided values.
   *
   * @param column the column index to add or replace
   * @param values the column values
   */
  void putAt(Integer column, List values) {
    upsertColumn(columnName(column), values)
  }

  /**
   * myMatrix[0..2] = otherMatrix[1..3]
   *
   * @param range
   * @param List
   */
  @SuppressWarnings('ExplicitCallToPutAtMethod')
  void putAt(IntRange range, List<List> columns) {
    if (range.size() != columns.size()) {
      throw new IllegalArgumentException("Size of range (${range.size()}) must be equal to the number of columns (${columns.size()})")
    }
    range.eachWithIndex { int it, int idx ->
      putAt(it, columns[idx])
    }
  }

  /**
   *
   * @return the index value of the last observation
   */
  int lastRowIndex() {
    rowCount() - 1
  }

  /**
   * Mutable operation to append a row.
   *
   * This differs from {@code plus(List)} which returns a new matrix without mutating this instance.
   *
   * @param row the row list to add
   * @return this matrix (altered)
   *
   * @since 3.7.0 — previously {@code <<} appended columns; use {@code addColumn} for column operations,
   * or the {@code &} operator.
   */
  Matrix leftShift(List row) {
    addRow(row)
  }

  /**
   * Mutable operation to append all rows from another matrix.
   *
   * This differs from {@code plus(Matrix)} which returns a new matrix without mutating this instance.
   *
   * @param m the matrix whose rows will be appended
   * @return this matrix (altered)
   *
   * @since 3.7.0 — previously {@code <<} appended columns; use {@code addColumn} for column operations,
   * or the {@code &} operator.
   */
  Matrix leftShift(Matrix m) {
    addRows(m.rowList())
  }

  /**
   * Pivot is a "partial transpose" i.e. it turns rows into columns for a particular column.
   * <code><pre>
   * Matrix orgMatrix = Matrix.builder('deposits').data(
   *   customerId: [1,1,2,2,2,3],
   *   amount: [100, 110, 100, 110, 120, 100],
   *   currency: ['SEK', 'DKK', 'SEK', 'USD', 'EUR', 'SEK'],
   *   name: ['Per', 'Per', 'Ian', 'Ian', 'Ian', 'John']
   * ).types(int, int, String, String)
   * .build()
   * Matrix pivotedMatrix = orgMatrix.pivot('customerId', 'currency', 'amount')
   * </pre></code>
   * The orgMatrix which looks like this
   * <pre>
   *   customerId	amount	currency	name
   *           1	   100	SEK     	Per
   *           1	   110	DKK     	Per
   *           2	   100	SEK     	Ian
   *           2	   110	USD     	Ian
   *           2	   120	EUR     	Ian
   *           3	   100	SEK     	John
   * </pre>
   * will in the pivotedMatrix be changed to the following:
   * <pre>
   *   customerId	name	SEK	 DKK	 USD	 EUR
   *           1	Per 	100	 110	null	null
   *           2	Ian 	100	null	 110	 120
   *           3	John	100	null	null	null
   * </pre>
   *
   * @param idColumn the first occurrence of the each value in the Id column will be used as a new row in the new matrix
   * @param columnNameColumn the column with the column names to create
   * @param valueColumn the value column to use to populate the new columns
   * @return a new Matrix with the additional columns for the values in the columnNameColumn
   */
  Matrix pivot(String idColumn, String columnNameColumn, String valueColumn) {
    def d = [:]
    List<Row> rows = []
    Set newColumns = new LinkedHashSet()
    this.each {
      def id = it[idColumn]
      def m = d[id]
      if (m == null) {
        d[id] = m = [:]
        rows.add(it)
      }
      def colName = String.valueOf(it[columnNameColumn])
      newColumns.add(colName)
      m[colName] = it[valueColumn]
    }

    Matrix pm = builder(matrixName).rowList(rows).build()
    def colType = type(valueColumn)
    newColumns.each {
      pm.addColumn(String.valueOf(it), colType)
    }
    d.eachWithIndex { Map.Entry it, int idx ->
      Map values = it.value as Map
      values.each { k, v ->
        pm.putAt(idx, String.valueOf(k), v)
      }
    }
    pm.drop(columnNameColumn, valueColumn)
  }

  /**
   * Renames the column and returns the table to allow for chaining.
   *
   * @param before the existing column name
   * @param after the new column name
   * @return the (mutated) table to allow for chaining
   */
  Matrix rename(String before, String after) {
    rename(requireColumnIndex(before), after)
    this
  }

  /**
   * Renames the column and returns the table to allow for chaining.
   *
   * @param columnIndex the index of the column to rename
   * @param after the new column name
   * @return this matrix (mutated) to allow for method chaining
   */
  Matrix rename(int columnIndex, String after) {
    applyRenames([(columnIndex): after])
  }

  /**
   * Renames columns simultaneously using their original names, supporting swaps.
   * Unknown names throw before any mutation; duplicate original names resolve to the first.
   * Example: {@code rename([a: 'b', b: 'a'])} swaps a and b while preserving indexes.
   *
   * @param nameMapping a map from existing column names to new column names
   * @return this matrix (mutated) to allow for method chaining
   */
  Matrix rename(Map<String, String> nameMapping) {
    Map<Integer, String> changes = [:]
    nameMapping.each { String before, String after -> changes[requireColumnIndex(before)] = after }
    applyRenames(changes)
  }

  // Duplicate names resolve to the first occurrence, as requireColumnIndex does.
  private Matrix applyRenames(Map<Integer, String> changes) {
    List<String> original = columnNames()
    List<Integer> positions = indexedColumnNames.collect { String name ->
      int position = original.indexOf(name)
      if (position < 0) {
        throw new IllegalStateException("Indexed column '$name' no longer exists")
      }
      position
    }
    changes.each { Integer position, String name -> mColumns[position].name = name }
    this.@indexedColumnNames = positions.collect { int position -> mColumns[position].name }
    this
  }

  /**
   * Replace all values in the entire matrix that matches the value
   *
   * @param from the value to search for
   * @param to the value to replace with
   * @return this matrix (mutated) to allow for method chaining
   */
  Matrix replaceAll(Object from, Object to) {
    columns().each {
      Collections.replaceAll(it as List<Object>, from, to)
    }
    invalidateIndex()
    this
  }

  /**
   * Replace all values in the specified column that matches the value
   *
   * @param columnName the name of the column to replace values in
   * @param from the value to search for
   * @param to the value to replace with
   * @return this matrix (mutated) to allow for method chaining
   */
  Matrix replace(String columnName, Object from, Object to) {
    Collections.replaceAll(column(columnName) as List<Object>, from, to)
    invalidateIndex()
    this
  }

  /**
   * Replace all values in the specified column that matches the value
   *
   * @param columnIndex the index of the column to replace values in
   * @param from the value to search for
   * @param to the value to replace with
   * @return this matrix (mutated) to allow for method chaining
   */
  Matrix replace(int columnIndex, Object from, Object to) {
    Collections.replaceAll(column(columnIndex) as List<Object>, from, to)
    invalidateIndex()
    this
  }


  /**
   * Replace the values in the column with the specified ones
   *
   * @param columnName the name of the column to replace values in
   * @param type the type of the new column
   * @param values the values to replace the old one with
   * @return this matrix (mutated) to allow for method chaining
   * @throws IllegalArgumentException if the column provided is null or of different size than the previous one
   */
  Matrix replace(String columnName, Class type = Object, List values) {
    def col = column(columnName)
    if (values == null) {
      throw new IllegalArgumentException('The list of values cannot be null')
    }
    if (col.size() != values.size()) {
      throw new IllegalArgumentException("The size of the column is ${col.size()} but values only contains ${values.size()} elements")
    }
    col.clear()
    col.addAll(values)
    col.type = type
    invalidateIndex()
    this
  }

  /**
   * Remove the row indexes specified from this Matrix.
   * This is the mutating equivalent to subset.
   *
   * @param indexes the row indexes to remove
   * @return this matrix (mutated) to allow for method chaining
   */
  Matrix removeRows(int ... indexes) {
    removeRows(indexes as List<Integer>)
  }

  /**
   * Remove the row indexes specified from this Matrix.
   * This is the mutating equivalent to subset.
   *
   * @param indexes the row indexes to remove
   * @return this matrix (mutated) to allow for method chaining
   */
  Matrix removeRows(List<Integer> indexes) {
    if (indexes == null || indexes.isEmpty()) {
      return this
    }
    int rows = rowCount()
    Set<Integer> seen = new LinkedHashSet<>()
    for (Integer idx : indexes) {
      if (idx == null) {
        throw new IllegalArgumentException('Row index cannot be null')
      }
      if (idx < 0 || idx >= rows) {
        throw new IndexOutOfBoundsException("Row index $idx is out of range [0, ${rows - 1}]")
      }
      seen.add(idx)
    }
    List<Integer> sortedIndexes = new ArrayList<>(seen)
    Collections.sort(sortedIndexes)
    mColumns.each { col ->
      sortedIndexes.eachWithIndex { Number idx, int count ->
        col.remove((int) idx - count)
      }
    }
    structureVersion++
    invalidateIndex()
    this
  }

  /**
   * Remove all rows with only null values and/or blank strings
   *
   * @return this matrix with the empty rows removed
   */
  Matrix removeEmptyRows() {
    removeRows(rowIndices { !ComparisonHelper.containsValues(it as Iterable) })
  }

  /**
   * Remove all columns with only null values and/or blank strings
   *
   * @return this matrix with the empty columns removed
   */
  Matrix dropEmptyColumns() {
    int i = 0
    List<Integer> columnsToRemove = []
    for (List col in mColumns) {
      if (!ComparisonHelper.containsValues(col)) {
        columnsToRemove.add(i as Integer)
      }
      i++
    }
    drop(columnsToRemove)
  }

  /**
   * Get a snapshot Row at the specified index. Reads remain cached after parent edits;
   * assignments write through unless a tracked positional change has invalidated the Row.
   * Direct Column mutations bypass tracking: fetch fresh Rows after those changes.
   *
   * @param index the index of the row
   * @return the row (@see Row) corresponding to the row index (starting with 0)
   */
  Row row(int index) {
    def data = []
    mColumns.each { col ->
      data << col[index]
    }
    return new Row(index, data, this)
  }

  /**
   * The Matrix should be uniform for this to work properly since
   * it returns the number of elements in the first column as the
   * row count.
   *
   * @return the number of rows in this matrix
   */
  @PackageScope
  void setRowCount(int rowCount) {
    this.mRowCount = rowCount
  }

  int rowCount() {
    if (mColumns == null) {
      return 0
    }
    if (mColumns.isEmpty()) {
      return mRowCount
    }
    return mColumns.get(0).size()
  }

  /**
   *
   * @return a detached list of rows where each row is a list of objects
   */
  List<List<Object>> rowList() {
    return mColumns.transpose()
  }


  /**
   * Return the rows for the specified indices.
   *
   * @param index the row indices
   * @return the matching rows in the order supplied
   */
  List<Row> rows(List<Integer> index) {
    List<Row> rows = []
    index.each {
      rows.add(row((int) it))
    }
    return rows
  }

  /**
   * Finding rows based on some criteria e.g:
   * <code>
   * def r = table.rows { row ->
   *   row['place'] == 2
   * }
   * </code>
   *
   * @param criteria a Closure returning true if the row should be included in the result or not.
   * @return a List of Rows that matched the criteria
   */
  List<Row> rows(Closure criteria) {
    List<Row> r = []
    this.each { row ->
      if (criteria(row)) {
        r.add(row as Row)
      }
    }
    return r
  }

  /**
   *
   * @return snapshot Rows sharing immutable metadata snapshots; assignments write through.
   * Parent edits do not refresh cached reads. Tracked positional mutations reject stale
   * writes; direct exposed Column mutations bypass version tracking.
   */
  List<Row> rows() {
    if (mColumns.isEmpty()) {
      return Collections.emptyList()
    }
    int nRows = mColumns[0].size()
    List<String> names = Collections.unmodifiableList(columnNames())
    List<Class> declaredTypes = Collections.unmodifiableList(types())
    List<Row> r = new ArrayList<>(nRows)
    for (int i = 0; i < nRows; i++) {
      r.add(new Row(i, this, names, declaredTypes))
    }
    mColumns.eachWithIndex { List column, int col ->
      for (int row = 0; row < nRows; row++) {
        r.get(row).addElement(column[row])
      }
    }
    r
  }



  /**
   * Select columns by name and return a new Matrix containing only those columns.
   *
   * @param columnNames the column names to include
   * @return a new Matrix with the selected columns
   * @deprecated use select(List) instead
   */
  @Deprecated(forRemoval = true, since = "3.8.0")
  Matrix selectColumns(List<String> columnNames) {
    select(columnNames as String[])
  }


  /**
   * Return a new matrix containing only the specified columns.
   *
   * @param columnNames the column names to include
   * @return a matrix with the selected columns
   * @deprecated use select(String...) instead
   */
  @Deprecated(forRemoval = true, since = "3.8.0")
  Matrix selectColumns(String... columnNames) {
    select(columnNames)
  }


  /**
   * Return a new matrix containing the columns in the specified index range.
   *
   * @param range the column index range to include
   * @return a matrix with the selected columns
   * @deprecated use select(IntRange) instead
   */
  @Deprecated(forRemoval = true, since = "3.8.0")
  Matrix selectColumns(IntRange range) {
    select(columnNames(range) as String[])
  }

  /**
   * Select columns by name and return a new Matrix containing only those columns.
   *
   * @param columnNames the column names to include
   * @return a new Matrix with the selected columns
   */
  Matrix select(List<String> columnNames) {
    select(columnNames as String[])
  }

  /**
   * Return a new matrix containing only the specified columns.
   *
   * @param columnNames the column names to include
   * @return a matrix with the selected columns
   */
  Matrix select(String... columnNames) {
    List<List> cols = []
    List<String> colNames = []
    List<Class> dataTypes = []
    for (name in columnNames) {
      cols.add(column(name))
      colNames.add(name)
      dataTypes.add(type(name))
    }
    Matrix result = builder()
        .matrixName(mName)
        .columnNames(colNames)
        .columns(cols)
        .types(dataTypes)
        .build()
    if (!indexedColumnNames.isEmpty()) {
      List<String> selectedNames = columnNames as List<String>
      if (indexedColumnNames.every { selectedNames.contains(it) }) {
        copyIndexTo(result)
      }
    }
    result
  }

  /**
   * Return a new matrix containing the columns in the specified index range.
   *
   * @param range the column index range to include
   * @return a matrix with the selected columns
   */
  Matrix select(IntRange range) {
    select(columnNames(range) as String[])
  }

  /**
   *
   * @param criteria takes a row (List) as parameter and returns true if the row should be included
   * @return a List of row indexes matching the criteria supplied
   */
  List<Integer> rowIndices(Closure criteria) {
    List<Integer> r = []
    rows().eachWithIndex { row, idx ->
      if (criteria(row)) {
        r.add(idx)
      }
    }
    return r
  }


  /**
   * Set the matrix name.
   *
   * @param name the new matrix name
   */
  void setMatrixName(String name) {
    mName = name
  }

  /**
   * Allow property-style assignment to add or replace a column when the value is a List.
   * For non-list values, this delegates to normal property assignment (e.g. matrixName).
   *
   * @param propertyName the column name to add or replace when the value is a List
   * @param newValue the column values (List) or a regular property value
   */
  @Override
  void setProperty(String propertyName, Object newValue) {
    if (newValue instanceof List) {
      upsertColumn(propertyName, newValue)
    } else {
      GroovyObject.super.setProperty(propertyName, newValue)
    }
  }

  /**
   * unPivot is a "partial transpose" i.e. it turns columns into rows for a set of columns.
   * <code><pre>
   * Matrix orgMatrix = Matrix.builder('deposits').data(
   *   customerId: [1,2,3],
   *   name: ['Per', 'Ian', 'John'],
   *   SEK: [100, 100, 100],
   *   DKK: [110, null, null],
   *   USD: [null, 110, null],
   *   EUR: [null, 120, null]
   * ).types(int, String, int, int, int, int)
   * .build()
   * Matrix unPivotedMatrix = orgMatrix.unPivot('amount', 'currency', ['SEK', 'DKK', 'USD', 'EUR'])
   * </pre></code>
   * The orgMatrix which looks like this
   * <pre>
   *   customerId	name	SEK	 DKK	 USD	 EUR
   *           1	Per 	100	 110	null	null
   *           2	Ian 	100	null	 110	 120
   *           3	John	100	null	null	null
   * </pre>
   * will in the unPivotedMatrix be changed to the following:
   * <pre>
   *   customerId	name	amount	currency
   *           1	Per 	   100	SEK
   *           1	Per 	   110	DKK
   *           2	Ian 	   100	SEK
   *           2	Ian 	   110	USD
   *           2	Ian 	   120	EUR
   *           3	John	   100	SEK
   * </pre>
   *
   * @param valueColumnName the name of the column where the values will be
   * @param categoryColumnName the column with name of each category (column name) from the list of column names
   * @param columnNames the column names to unPivot
   * @return a new Matrix with the additional rows for the values in the columnNames
   */
  Matrix unPivot(String valueColumnName, String categoryColumnName, List<String> columnNames) {
    def m = this.cloneEmpty()
    def colType = type(columnNames[0])
    columnNames.each { String it ->
      colType = findClosestCommonSuper(type(it), colType)
    }

    m.addColumn(valueColumnName, colType)
    m.addColumn(categoryColumnName, String)
    this.each { row ->
      columnNames.each {
        def value = row[it]
        if (value != null) {
          m.addRow(row + [value, it])
        }
      }
    }
    m.drop(columnNames as String[])
    m
  }

  private void upsertColumn(String propertyName, List values) {
    if (columnNames().contains(propertyName)) {
      def col = column(propertyName)
      if (values.size() != col.size()) {
        throw new IllegalArgumentException(
            "The list of values (${values.size()}) does not match the number of rows (${col.size()})"
        )
      }
      col.clear()
      col.addAll(values)
      invalidateIndex()
    } else {
      if (values.isEmpty()) {
        addColumn(propertyName, Object, values)
      } else {
        addColumn(propertyName, values[0]?.class ?: Object, values)
      }
    }
  }

  /**
   * Splits this matrix into chunks of approximately chunkSize rows.
   * The last chunk may contain fewer rows.
   *
   * @param chunkSize the maximum number of rows per chunk
   * @return a list of Matrix objects
   * @throws IllegalArgumentException if chunkSize is less than 1
   */
  List<Matrix> split(int chunkSize) {
    if (chunkSize <= 0) {
      throw new IllegalArgumentException("chunkSize must be greater than 0")
    }
    def rowChunks = this.collate(chunkSize)
    List<Matrix> chunks = []
    rowChunks.eachWithIndex { it, idx ->
      chunks << builder(matrixName + MATRIX_NAME_SEPARATOR + idx).rowList(it).build()
    }
    chunks
  }

  /**
   * split is used to create a map of matrices for each unique value in the column.
   * This is useful for e.g. countBy or sumBy (see Stat.countBy() and Stat.countBy())
   *
   * Numeric keys merge by mathematical value, including signed zero and decimal scale.
   * The returned plain map uses first-seen raw keys: if a key is Double 1.0, use
   * {@code parts.get(1.0d)}, not {@code parts.get(1)}. For normalized probes use groupBy().get().
   * @param columnName column to group by
   * @return a map of matrices keyed by the first-seen raw value
   */
  Map<?, Matrix> split(String columnName) {
    List col = column(columnName)
    Map<List<?>, List<Integer>> groups = Grouping.rowBuckets([col], col.size())
    Map<Object, Matrix> tables = [:]
    for (entry in groups) {
      tables.put(entry.key[0],
          builder()
              .matrixName(String.valueOf(entry.key[0]))
              .columnNames(columnNames())
              .rows(rows(entry.value) as List<List>)
              .types(types())
              .build()
      )
    }
    return tables
  }

  /**
   * Splits this matrix into a specified number of chunks.
   * Rows will be distributed as evenly as possible among the chunks.
   *
   * @param numChunks the number of chunks to split the matrix into (must be > 0 and <= rowCount())
   * @return a list of exactly numChunks Matrix objects
   * @throws IllegalArgumentException if numChunks is less than 1 or greater than rowCount()
   * @example if there are 30 rows and numChunks=4, you get 4 matrices:
   *          the first 2 have 8 rows each, the last 2 have 7 rows each (8+8+7+7=30)
   */
  List<Matrix> splitInto(int numChunks) {
    if (numChunks < 1) {
      throw new IllegalArgumentException("numChunks must be at least 1, got: $numChunks")
    }
    int totalRows = rowCount()
    if (numChunks > totalRows) {
      throw new IllegalArgumentException("numChunks ($numChunks) cannot be greater than rowCount() ($totalRows)")
    }

    // Calculate base size and remainder to distribute rows evenly
    int baseSize = totalRows.intdiv(numChunks)
    int remainder = totalRows % numChunks

    List<Matrix> chunks = []
    int startRow = 0
    List<Row> allRows = rows()

    for (int i = 0; i < numChunks; i++) {
      // First 'remainder' chunks get an extra row
      int chunkSize = (i < remainder) ? baseSize + 1 : baseSize
      int endRow = startRow + chunkSize

      chunks << builder(matrixName + MATRIX_NAME_SEPARATOR + i).rowList(allRows.subList(startRow, endRow)).build()

      startRow = endRow
    }

    return chunks
  }

  /**
   * <code><pre>
   * def table = Matrix.builder().data(
   *      'place': [1, 2, 3],
   *      'firstname': ['Lorena', 'Marianne', 'Lotte'],
   *      'start': ['2021-12-01', '2022-07-10', '2023-05-27'])
   *      .types(int, String, String)
   *      .build()
   *
   *  // This will select the second and third row and return it in a new Matrix
   *  Matrix subSet = table.subset('place', { it > 1 })
   *  </pre></code>
   *  The mutable version of this is removeRows.
   *
   * @param columnName the name of the column to use to select matches
   * @param condition a closure containing the condition for what to retain
   * @return the subset of the matrix (a new Matrix, the original one is unaffected)
   */
  Matrix subset(String columnName, Closure<Boolean> condition) {
    List<Integer> r = column(columnName).findIndexValues(condition) as List<Integer>
    buildSubset(this.rows(r) as List<List>)
  }

  private Matrix buildSubset(List<List> rowData) {
    Matrix result = builder()
        .rows(rowData)
        .matrixName(this.matrixName)
        .columnNames(this.columnNames())
        .types(this.types())
        .build()
    copyIndexTo(result)
    result
  }

  /**
   * Return a new Matrix containing only rows that match the supplied criteria.
   *
   * The criteria receives each row as a List-like Row and should return true to keep the row.
   * Example:
   * <code><pre>
   * def subset = table.subset { it[0] > 10 && it['status'] == 'ACTIVE' }
   * </pre></code>
   *
   * The mutable counterpart is {@code removeRows} or {@code dropRows}.
   *
   * @param criteria takes a row (List) as parameter and returns true if the row should be included
   * @return a new Matrix with the rows matching the criteria supplied retained
   */
  Matrix subset(Closure<Boolean> criteria) {
    buildSubset(rows(criteria) as List<List>)
  }

  /**
   * Alias for {@link #subset(groovy.lang.Closure)} using more common dataframe naming.
   *
   * <p>This method preserves the exact behavior of {@code subset(Closure)} and
   * exists for API familiarity. {@code subset(...)} remains the primary
   * backwards-compatible filtering API.</p>
   *
   * @param criteria takes a row (List) as parameter and returns true if the row should be included
   * @return a new Matrix with the rows matching the criteria supplied retained
   */
  Matrix filter(Closure<Boolean> criteria) {
    subset(criteria)
  }

  /**
   * Return a new Matrix containing only rows within the specified index range.
   *
   * @param rows the row index range to include
   * @return a new Matrix with the selected rows
   */
  Matrix subset(IntRange rows) {
    buildSubset(this.rows(rows) as List<List>)
  }

  /**
   * Return a new Matrix containing only the rows with the specified indices.
   *
   * @param rows the row indices to include
   * @return a new Matrix with the selected rows
   */
  Matrix subset(List<Integer> rows) {
    buildSubset(this.rows(rows) as List<List>)
  }

  /**
   * Return a new Matrix containing only the rows with the specified indices.
   *
   * @param rows the row indices to include
   * @return a new Matrix with the selected rows (or a clone if none supplied)
   */
  Matrix subset(Integer... rows) {
    if (rows == null || rows.length == 0) {
      return this.clone()
    }
    buildSubset(this.rows(rows as List) as List<List>)
  }

  /**
   * Filters the matrix to only include rows where the column has the specified value.
   *
   * @param columnName the column to match against
   * @param value the value to keep
   * @return a new matrix with the rows matching the value
   */
  Matrix subset(String columnName, Object value) {
    subset(columnName) {
      it == value
    }
  }

  /**
   * Return a textual representation of the last N rows in the matrix.
   *
   * @param rows number of rows to include from the end
   * @param includeHeader if true, include the header row
   * @param delimiter column delimiter
   * @param lineEnding line ending to use
   * @param maxColumnLength maximum column width for formatting
   * @return a formatted string containing the tail of the matrix
   */
  String tail(int rows, boolean includeHeader = true, String delimiter = '\t', String lineEnding = '\n', int maxColumnLength = 50) {
    MatrixPrinter.tail(this, rows, includeHeader, delimiter, lineEnding, maxColumnLength)
  }

  /**
   * Convert this matrix to a CSV formatted string.
   *
   * Defaults: quoteString = '\"', delimiter = ',', rowDelimiter = '\\n', includeHeader = true
   *
   * @return the matrix as a CSV string
   */
  String toCsvString() {
    toCsvString(includeHeader: true, includeTypes: true)
  }

  /**
   * Convert this matrix to a CSV formatted string.
   *
   * @param includeHeader if true, include the header row
   * @return the matrix as a CSV string
   */
  String toCsvString(boolean includeHeader) {
    toCsvString([includeHeader: includeHeader])
  }

  /**
   * Convert this matrix to a CSV formatted string.
   * If the matrix has a name, it will be included as a comment header.
   *
   * @param includeHeader if true, include the header row
   * @param includeTypes if true, include a types comment header
   * @return the matrix as a CSV string
   */
  String toCsvString(boolean includeHeader, boolean includeTypes) {
    toCsvString([includeHeader: includeHeader, includeTypes: includeTypes])
  }

  /**
   * Convert this matrix to a CSV formatted string.
   * If the matrix has a name, it will be included as a comment header (#name: matrixName).
   * If includeTypes is true, type information will be included as a comment header (#types: Integer, String, ...).
   * Metadata will be included as comment headers (#metadata.key: value).
   * If the matrix has an index (via {@link #createIndex}), it will be included as a comment header
   * (#index: col1,col2) so that the index can be restored on round-trip.
   * These comment headers can be read back using Matrix.builder().csvString().
   * Quoted embedded row delimiters and comment-prefixed cells are supported by csvString.
   * Reader limitations: cells are trimmed and configured NA/null literals become null even
   * when quoted. A stray field-start quote closed on a later line can merge records.
   * Stream/file data methods do not support multiline quoted cells or comment directives.
   * The Map overload defaults includeTypes to false; the no-arg overload passes true.
   * Example: {@code Matrix.builder().csvString(m.toCsvString()).build()}.
   *
   * <p><b>Metadata Constraints:</b> Only metadata values of the following types can be serialized and round-tripped:
   * <ul>
   *   <li>String</li>
   *   <li>Number (Integer, Long, BigDecimal, etc.)</li>
   *   <li>Boolean</li>
   *   <li>LocalDate</li>
   *   <li>LocalDateTime</li>
   * </ul>
   * Other types will be converted to String via toString() and will be read back as String values.
   *
   * @param options optional parameters:
   *   - quoteString (String) string quote, default '\"'
   *   - delimiter (String) column delimiter, default ','
   *   - rowDelimiter (String) row delimiter, default '\\n'
   *   - lineComment (String) comment prefix, default '#'
   *   - includeHeader (boolean) include header row, default true
   *   - includeTypes (boolean) include a types comment header, default false
   * @return the matrix as a CSV string
   */
  String toCsvString(Map options) {
    String quoteString = options.containsKey(CSV_QUOTE_STRING_OPTION) ? options.quoteString as String : '"'
    String delimiter = options.containsKey(DELIMITER_OPTION) ? options.delimiter as String : COMMA
    String rowDelimiter = options.containsKey(CSV_ROW_DELIMITER_OPTION)
      ? options.rowDelimiter as String
      : (options[CSV_ROW_DELIMITER_LEGACY_OPTION] as String ?: DEFAULT_ROW_DELIMITER)
    String lineComment = options.containsKey(CSV_LINE_COMMENT_OPTION)
      ? options.lineComment as String
      : (options[CSV_LINE_COMMENT_LEGACY_OPTION] as String ?: DEFAULT_LINE_COMMENT)
    boolean includeHeader = options.containsKey(INCLUDE_HEADER_OPTION) ? options.includeHeader as boolean : true
    boolean includeTypes = options.containsKey(CSV_INCLUDE_TYPES_OPTION) ? options.includeTypes as boolean : false
    boolean customQuoteString = options.containsKey(CSV_QUOTE_STRING_OPTION)

    StringBuilder sb = new StringBuilder()
    if (includeTypes || matrixName || !metaData.isEmpty() || !indexedColumnNames.isEmpty()) {
      if (lineComment == null || lineComment.isEmpty()) {
        lineComment = DEFAULT_LINE_COMMENT
      }
      if (matrixName) {
        sb.append(lineComment)
          .append('name: ')
          .append(matrixName)
          .append(rowDelimiter)
      }
      if (!metaData.isEmpty()) {
        metaData.each { key, value ->
          sb.append(lineComment)
            .append('metadata.')
            .append(key)
            .append(': ')
            .append(CsvHelper.serializeMetadataValue(value))
            .append(rowDelimiter)
        }
      }
      if (!indexedColumnNames.isEmpty()) {
        sb.append(lineComment)
          .append('index: ')
          .append(indexedColumnNames.join(COMMA))
          .append(rowDelimiter)
      }
      if (includeTypes) {
        sb.append(lineComment)
          .append('types: ')
          .append(types().collect { CsvHelper.typeLabel(it) }.join(COMMA))
          .append(rowDelimiter)
      }
    }

    boolean wroteHeader = false
    if (includeHeader) {
      sb.append(CsvHelper.buildCsvRow(columnNames(), quoteString, delimiter, rowDelimiter, null, customQuoteString, lineComment))
      wroteHeader = true
    }

    int rowCount = rowCount()
    List<Class> columnTypes = types()
    for (int i = 0; i < rowCount; i++) {
      if (wroteHeader || i > 0 || includeHeader) {
        sb.append(rowDelimiter)
      }
      sb.append(CsvHelper.buildCsvRow(row(i), quoteString, delimiter, rowDelimiter, columnTypes, customQuoteString, lineComment))
      wroteHeader = true
    }
    sb.toString()
  }

  /**
   * Copy this matrix to the system clipboard in CSV format.
   *
   * Defaults: quoteString = '\"', delimiter = ',', rowDelimiter = '\\n', includeHeader = true, includeTypes = true
   *
   * @param options optional parameters:
   *   - quoteString (String) string quote, default '\"'
   *   - delimiter (String) column delimiter, default ','
   *   - rowDelimiter (String) row delimiter, default '\\n'
   *   - lineComment (String) comment prefix, default '#'
   *   - includeHeader (boolean) include header row, default true
   *   - includeTypes (boolean) include a types comment header, default true
   */
  void toClipboard(Map options = [:]) {
    ClipboardUtil.writeText(toCsvString(clipboardOptions(options)))
  }

  /** Applies clipboard defaults to a copy, leaving caller options unchanged. */
  @groovy.transform.PackageScope
  static Map clipboardOptions(Map options) {
    options = new LinkedHashMap(options)
    if (!options.containsKey(CSV_INCLUDE_TYPES_OPTION)) {
      options.includeTypes = true
    }
    if (!options.containsKey(INCLUDE_HEADER_OPTION)) {
      options.includeHeader = true
    }
    options
  }


  @Override
  String toString() {
    return "${matrixName ?: 'a matrix with '}: ${rowCount()} obs * ${columnCount()} variables "
  }

  /**
   * Return the dimensions of the matrix as a map.
   *
   * @return a map with keys 'observations' (row count) and 'variables' (column count)
   */
  Map<String, Integer> dimensions() {
    ['observations': rowCount(), 'variables': columnCount()]
  }


  /**
   * Render a subset of rows as an HTML table.
   *
   * @param attr table attributes (e.g. id, class, align, caption)
   * @param numRows number of rows to render
   * @param fromHead if true, render from the start; otherwise from the end
   * @param autoAlign if true, right-align numeric columns unless overridden by align attribute
   * @return HTML table string
   */
  String toHtml(Map<String, String> attr = [:], Integer numRows, boolean fromHead = true, boolean autoAlign = true) {
    toHtml(attr, rowsForRender(numRows, fromHead), autoAlign)
  }

  /**
   * Render all rows as an HTML table.
   *
   * @param attr table attributes (e.g. id, class, align, caption)
   * @param autoAlign if true, right-align numeric columns unless overridden by align attribute
   * @return HTML table string
   */
  String toHtml(Map<String, String> attr = [:], boolean autoAlign=true) {
    toHtml(attr, rows(), autoAlign)
  }

  /**
   * There are some additional attributes added to the table: each th and td element will have the column name and
   * the simple type name added as classes. All attributes added a parameter becomes a table attribute except the
   * align attribute which is used to set alignment on the columns. Here is an example:
   * <code><pre>
   * def empData = Matrix.builder()
   *   .columns(
   *     emp_id: 1..3,
   *     emp_name: ["Rick", "Dan", "Michelle"],
   *     salary: [623.3, 515.2, 611.0, 729.0, 843.25],
   *     start_date: toLocalDates("2013-01-01", "2012-03-27", "2013-09-23"))
   *   .types(int, String, Number, LocalDate)
   *   .build()
   * println empData.toHtml(id: 'mytable', class: 'table', align: 'emp_id: center, salary: right, start_date: center')
   * </pre></code>
   * This will print
   * <pre>
   * <table id="mytable" class="table">
   * <thead>
   * <tr>
   * <th class='emp_id Integer' style='text-align: left'>emp_id</th>
   * <th class='emp_name String'>emp_name</th>
   * <th class='salary Number' style='text-align: right'>salary</th>
   * <th class='start_date LocalDate' style='text-align: center'>start_date</th>
   * </tr>
   * </thead>
   * <tbody>
   * <tr>
   * <td class='emp_id Integer' style='text-align: left'>1</td>
   * <td class='emp_name String'>Rick</td>
   * <td class='salary Number' style='text-align: right'>623.3</td>
   * <td class='start_date LocalDate' style='text-align: center'>2013-01-01</td>
   * </tr>
   * <tr>
   * <td class='emp_id Integer' style='text-align: left'>2</td>
   * <td class='emp_name String'>Dan</td>
   * <td class='salary Number' style='text-align: right'>515.2</td>
   * <td class='start_date LocalDate' style='text-align: center'>2012-03-27</td>
   * </tr>
   * <tr>
   * <td class='emp_id Integer' style='text-align: left'>3</td>
   * <td class='emp_name String'>Michelle</td>
   * <td class='salary Number' style='text-align: right'>611.0</td>
   * <td class='start_date LocalDate' style='text-align: center'>2013-09-23</td>
   * </tr>
   * <tbody>
   * </table>
   * </pre>
   *
   * @param attr attributes to add to the table element except the align attributes which will result in a
   * style attribute added to the th and td elements matching the column name (see example above)
   * @param autoAlign if true all numbers will be right aligned. If the align key is set in the map this setting has no effect
   * @return a xhtml representation of the table
   */
  @SuppressWarnings('DuplicateStringLiteral')
  String toHtml(Map<String, String> attr = [:], List<?> rows, boolean autoAlign=true) {
    Map<String, String> alignment = [:]
    String caption = null
    StringBuilder sb = new StringBuilder()
    sb.append('<table')
    if (attr.size() > 0) {
      attr.each {k,v ->
        if (k == 'align') {
          alignment.putAll(parseHtmlAlignments(v))
        } else if (k == 'caption') {
          caption = v
        } else {
          validateHtmlAttributeName(k as String)
          sb.append(' ').append(k).append('="').append(escapeHtml(v)).append('"')
        }
      }
    }
    if (alignment.isEmpty() && autoAlign) {
      columnNames().eachWithIndex { String colName, int idx ->
        if (Number.isAssignableFrom(primitiveWrapper(type(idx)))) {
          alignment.put(colName, 'right')
        }
      }
    }

    sb.append('>\n')
    if (caption != null) {
      sb.append('  <caption>').append(escapeHtml(caption)).append('</caption>\n')
    }
    if (mColumns.size() > 0) {
      sb.append('  <thead>\n')
      sb.append('    <tr>\n')

      columnNames().eachWithIndex { String colName, int idx ->
        String escaped = escapeHtml(colName)
        sb.append("      <th class='${escaped} ${typeName(idx)}'")
        if (alignment.containsKey(colName)) {
          sb.append(" style='text-align: ${escapeHtml(alignment[colName])}'")
        }
        sb.append('>').append(escaped).append('</th>\n')
      }
      sb.append('    </tr>\n  </thead>\n')
    }
    List<String> colNames = columnNames()
    List<String> typeNames = colNames.collect { typeName(columnIndex(it)) }
    StringBuilder rowBuilder = new StringBuilder()
    sb.append('  <tbody>\n')
    for (row in rows) {
      rowBuilder.setLength(0)
      sb.append('    <tr>\n')
      row.eachWithIndex { Object val, int i ->
        String escapedName = escapeHtml(colNames[i])
        rowBuilder.append("      <td class='${escapedName} ${typeNames[i]}'")
        if (alignment.containsKey(colNames[i])) {
          rowBuilder.append(" style='text-align: ${escapeHtml(alignment[colNames[i]])}'")
        }
        rowBuilder.append('>').append(escapeHtml(ValueConverter.asString(val))).append('</td>\n')
      }
      sb.append(rowBuilder).append('    </tr>\n')
    }
    sb.append('  </tbody>\n</table>\n')
    sb.toString()
  }

  @SuppressWarnings('DuplicateStringLiteral')
  private static Map<String, String> parseHtmlAlignments(String specification) {
    Map<String, String> alignment = [:]
    specification.split(COMMA).each { String item ->
      int separator = item.indexOf(':')
      if (separator < 0) {
        throw new IllegalArgumentException("Invalid HTML alignment entry: ${item.trim()}")
      }
      String key = item.substring(0, separator).trim()
      String value = item.substring(separator + 1).trim()
      if (!HTML_ALIGNMENTS.contains(value)) {
        throw new IllegalArgumentException("Invalid HTML alignment: ${value}")
      }
      alignment.put(key, value)
    }
    alignment
  }

  /**
   * Render the matrix as a Markdown table.
   *
   * Column alignment is derived from column types (numbers right-aligned, others left).
   *
   * @param attr table attributes (e.g. id, class) appended for Markdown/HTML renderers
   * @return the markdown formatted table
   */
  String toMarkdown(Map<String, String> attr = [:]) {
    return toMarkdown(attr, calculateAlignment())
  }


  /**
   * Render a subset of rows as a Markdown table.
   *
   * @param numRows the number of rows to include
   * @param fromHead true to include rows from the start, false to include from the end
   * @return the markdown formatted table
   */
  String toMarkdown(int numRows, boolean fromHead = true) {
    toMarkdown([:], numRows, fromHead)
  }


  /**
   * Render a subset of rows as a Markdown table with attributes.
   *
   * @param attr table attributes (e.g. id, class) appended for Markdown/HTML renderers
   * @param numRows the number of rows to include
   * @param fromHead true to include rows from the start, false to include from the end
   * @return the markdown formatted table
   */
  String toMarkdown(Map<String, String> attr, int numRows, boolean fromHead = true) {
    return toMarkdown(attr, calculateAlignment(), rowsForRender(numRows, fromHead))
  }


  /**
   * Render the matrix as a Markdown table using explicit alignment markers.
   *
   * @param attr table attributes (e.g. id, class) appended for Markdown/HTML renderers
   * @param alignment alignment markers per column (e.g. :---, :---:, ---:)
   * @return the markdown formatted table
   */
  String toMarkdown(Map<String, String> attr = [:], List<String> alignment) {
    toMarkdown(attr, alignment, rows())
  }

  /**
   * Render the provided rows as a Markdown table with explicit alignment.
   *
   * @param attr table attributes (e.g. id, class) appended for Markdown/HTML renderers
   * @param alignment alignment markers per column (e.g. :---, :---:, ---:)
   * @param rows the rows to render (Row or List instances)
   * @return the markdown formatted table
   */
  @SuppressWarnings('DuplicateStringLiteral')
  String toMarkdown(Map<String, String> attr = [:], List<String> alignment, List<?> rows) {
    if (alignment.size() != columnCount()) {
      throw new IllegalArgumentException("number of alignment markers (${alignment.size()}) differs from number of columns (${columnCount()})")
    }
    StringBuilder sb = new StringBuilder()
    sb.append('| ')
    sb.append(String.join(' | ', columnNames().collect { escapeMarkdownCell(it) })).append(' |\n')
    sb.append('| ').append(String.join(' | ', alignment)).append(' |\n')
    StringBuilder rowBuilder = new StringBuilder()
    for (row in rows) {
      rowBuilder.setLength(0)
      List<String> values = []
      for (val in row) {
        values << escapeMarkdownCell(ValueConverter.asString(val))
      }
      rowBuilder.append(String.join(' | ', values))
      sb.append('| ')
          .append(rowBuilder.toString()).append(' |\n')
    }
    if (attr.size() > 0) {
      sb.append("{")
      attr.each {
        validateHtmlAttributeName(it.key as String)
        sb.append(it.key).append('="').append(escapeHtml(it.value)).append('" ')
      }
      sb.append("}\n")
    }
    return sb.toString()
  }

  private List<String> calculateAlignment() {
    List<String> alignment = []
    for (type in types()) {
      if (Number.isAssignableFrom(primitiveWrapper(type))) {
        alignment.add('---:')
      } else {
        alignment.add('---')
      }
    }
    alignment
  }

  private static String escapeMarkdownCell(String value) {
    value?.replace('\\', '\\\\')?.replace('|', '\\|')?.replaceAll(/\r\n|\n|\r/, MARKDOWN_LINE_BREAK)
  }

  private static void validateHtmlAttributeName(String name) {
    String lower = name?.toLowerCase(Locale.ROOT)
    if (lower == null || !name.matches(HTML_ATTRIBUTE_NAME)
        || (lower.startsWith('on') && !NON_HANDLER_ON_ATTRIBUTES.contains(lower))) {
      throw new IllegalArgumentException("Invalid HTML attribute name: ${name}")
    }
  }

  private List<Row> rowsForRender(Integer numRows, boolean fromHead) {
    if (numRows == null) {
      return rows()
    }
    int rowsToRender = Math.max(0, Math.min(numRows, rowCount()))
    if (rowsToRender == 0) {
      return Collections.emptyList()
    }
    List<Integer> rowIndices = fromHead
        ? (0..<rowsToRender).toList()
        : ((rowCount() - rowsToRender)..<rowCount()).toList()
    rows(rowIndices)
  }

  /**
   * Transpose the matrix using a column as the new header row.
   *
   * The values in {@code columnNameAsHeader} become the column names of the transposed matrix.
   * If {@code includeHeaderAsRow} is true, the original column names are inserted as the first data row.
   *
   * @param columnNameAsHeader the column whose values should become the new column names
   * @param includeHeaderAsRow if true, include the original header as the first row
   * @return a new Matrix turned 90 degrees
   */
  Matrix transpose(String columnNameAsHeader, boolean includeHeaderAsRow = false) {
    List<String> header
    if (includeHeaderAsRow) {
      header = ['']
      header.addAll(ListConverter.toStrings(column(columnNameAsHeader)))
    } else {
      header = ListConverter.toStrings(column(columnNameAsHeader))
    }
    return transpose(header, TypeHelper.createObjectTypes(header), includeHeaderAsRow)
  }

  /**
   * Transpose the matrix using a column as the new header row with explicit data types.
   *
   * @param columnNameAsHeader the column whose values should become the new column names
   * @param dataTypes the data types for the transposed columns
   * @param includeHeaderAsRow if true, include the original header as the first row
   * @return a new Matrix turned 90 degrees
   */
  Matrix transpose(String columnNameAsHeader, List<Class> dataTypes, boolean includeHeaderAsRow = false) {
    List<String> header
    if (includeHeaderAsRow) {
      header = ['']
      header.addAll(ListConverter.toStrings(column(columnNameAsHeader)))
    } else {
      header = ListConverter.toStrings(column(columnNameAsHeader))
    }
    return transpose(header, dataTypes, includeHeaderAsRow)
  }

  /**
   *
   * @param header
   * @param includeHeaderAsRow
   * @return a new Matrix turned 90 degrees
   */
  Matrix transpose(List<String> header, boolean includeHeaderAsRow = false) {
    return transpose(header, TypeHelper.createObjectTypes(header), includeHeaderAsRow)
  }

  /**
   *
   * @param includeHeaderAsRow
   * @return a new Matrix turned 90 degrees
   */
  Matrix transpose(boolean includeHeaderAsRow = false) {
    def numCols = includeHeaderAsRow ? rowCount() + 1 : rowCount()

    return transpose(anonymousHeader(numCols), includeHeaderAsRow)
  }

  /**
   *
   * @param header
   * @param dataTypes
   * @param includeHeaderAsRow
   * @return a new Matrix turned 90 degrees
   */
  Matrix transpose(List<String> header, List<Class> dataTypes, boolean includeHeaderAsRow = false) {
    List<List> rows = new ArrayList<>(rowCount() + 1)
    if (includeHeaderAsRow) {
      rows.add(columnNames())
    }
    rows.addAll(mColumns.transpose() as List<List>)
    builder()
        .matrixName(mName)
        .columnNames(header)
        .columns(rows)
        .types(dataTypes)
        .build()
  }

  private void updateValues(List<Row> rows) {
    rows.eachWithIndex { Row row, int r ->
      row.eachWithIndex { Object value, int c ->
        mColumns[c].set(r, value)
      }
    }
  }

  /**
   * Apply a closure to each value in the specified column and return the resulting Column.
   *
   * @param columnName the column to apply the operation to
   * @param operation the closure to apply to each value
   * @return a Column containing the transformed values, preserving the source column's name and type
   */
  Column withColumn(String columnName, Closure operation) {
    Column src = column(columnName)
    Column result = new Column(src.name, [], src.type)
    src.each {
      result << operation.call(it)
    }
    result
  }

  /**
   * Apply a closure to each value in the specified column and return the resulting Column.
   *
   * @param columnIndex the column to apply the operation to
   * @param operation the closure to apply to each value
   * @return a Column containing the transformed values, preserving the source column's name and type
   */
  Column withColumn(int columnIndex, Closure operation) {
    withColumn(columnName(columnIndex), operation)
  }

  /**
   * Easy way to calculate and create a new column based on existing data.
   *
   * assuming two columns as follows:
   *  a: [1,2,3,4,5],
   *  b: [1.2,2.3,0.7,1.3,1.9]
   * The equivalent to
   * <code>
   * def m = []
   * columns(['a','b'].transpose().each {
   *  x, y -> m << x - y
   * }
   * </code>
   * ... can be done as follows:
   * <code>
   * def m = withColumns(['a', 'b']) { x, y -> x - y }
   * </code>
   * which will result in
   * <code>
   * [-0.2, -0.3, 2.3, 2.7, 3.1]
   * </code>
   *
   * @param columnNames the names of the columns to include
   * @param operation the closure operation doing the calculation
   * @return a Column (without name or type) with the result of the operations
   */
  Column withColumns(List<String> columnNames, Closure operation) {
    Column result = new Column()
    columns(columnNames).transpose().each {
      result << operation.call(it)
    }
    result
  }

  /**
   * @see #withColumns(List < String >, Closure)
   * @param colIndices the column indices to include
   * @param operation the closure operation doing the calculation
   * @return a Column (without name or type) with the result of the operations
   */
  Column withColumns(Number[] colIndices, Closure operation) {
    withColumns(colIndices as int[], operation)
  }

  /**
   * @see #withColumns(List < String >, Closure)
   * @param colIndices the column indices to include
   * @param operation the closure operation doing the calculation
   * @return a Column (without name or type) with the result of the operations
   */
  Column withColumns(int[] colIndices, Closure operation) {
    Column result = new Column()
    columns(colIndices as Integer[]).transpose().each {
      result << operation.call(it)
    }
    result
  }

  /**
   * @see #withColumns(List < String >, Closure)
   * @param colIndices the column index range to include
   * @param operation the closure operation doing the calculation
   * @return a Column (without name or type) with the result of the operations
   */
  Column withColumns(IntRange colIndices, Closure operation) {
    withColumns(colIndices as int[], operation)
  }

  /**
   * Sets the name of the table and return the table
   * @param name the name for the table
   * @return the table itself
   */
  Matrix withMatrixName(String name) {
    setMatrixName(name)
    return this
  }

  /**
   * metaData gives the ability to add useful meta data content to the matrix
   * e.g. creationDate, author etc.
   *
   * @return the metaData Map&lt;String,?&gt;
   */
  Map<String, Object> getMetaData() {
    return metaData
  }

  /**
   * Move a value within a row from one column to another.
   *
   * @param rowIndex the row index to update
   * @param fromColumn the source column index
   * @param toColumn the destination column index
   * @return this matrix (mutated) to allow method chaining
   */
  Matrix moveValue(int rowIndex, int fromColumn, int toColumn) {
    Row row = row(rowIndex)
    row.move(fromColumn, toColumn)
    this
  }

  /**
   * Move a value within a row from one column to another using column names.
   *
   * @param rowIndex the row index to update
   * @param fromColumn the source column name
   * @param toColumn the destination column name
   * @return this matrix (mutated) to allow method chaining
   */
  Matrix moveValue(int rowIndex, String fromColumn, String toColumn) {
    moveValue(rowIndex, requireColumnIndex(fromColumn), requireColumnIndex(toColumn))
  }

  /**
   * Move a value within a row from one column to another using a name/index mix.
   *
   * @param rowIndex the row index to update
   * @param fromColumn the source column index
   * @param toColumn the destination column name
   * @return this matrix (mutated) to allow method chaining
   */
  Matrix moveValue(int rowIndex, int fromColumn, String toColumn) {
    moveValue(rowIndex, fromColumn, requireColumnIndex(toColumn))
  }

  /**
   * Move a value within a row from one column to another using a name/index mix.
   *
   * @param rowIndex the row index to update
   * @param fromColumn the source column name
   * @param toColumn the destination column index
   * @return this matrix (mutated) to allow method chaining
   */
  Matrix moveValue(int rowIndex, String fromColumn, int toColumn) {
    moveValue(rowIndex, requireColumnIndex(fromColumn), toColumn)
  }

  // ---- Index API ----

  /**
   * Mark the internal index as dirty so it is rebuilt on the next {@link #lookup} call.
   * Called automatically by mutating operations.
   */
  private void invalidateIndex() {
    if (!indexedColumnNames.isEmpty()) {
      indexDirty = true
    }
  }

  /**
   * Manually mark the index as dirty so it is rebuilt on the next {@link #lookup} call.
   *
   * <p>This is needed when indexed column data is mutated directly through column references
   * (e.g. {@code matrix.column('country')[0] = 'UK'} or {@code matrix['country'][0] = 'UK'}),
   * since such mutations bypass Matrix's own mutating methods and cannot be detected
   * automatically.</p>
   *
   * <p>Has no effect if no index has been created.</p>
   */
  void markIndexDirty() {
    invalidateIndex()
  }

  /**
   * Copy index configuration from this matrix to another.
   * The target's index is marked dirty so it rebuilds on next lookup.
   */
  private void copyIndexTo(Matrix target) {
    if (!indexedColumnNames.isEmpty()) {
      target.@indexedColumnNames = new ArrayList<>(indexedColumnNames)
      target.@indexMap = null
      target.@indexDirty = true
    }
  }

  /**
   * Build (or rebuild) the internal index map from the current data.
   */
  private void buildIndex() {
    int nRows = rowCount()
    int nLevels = indexedColumnNames.size()
    int[] colIndices = new int[nLevels]
    for (int i = 0; i < nLevels; i++) {
      colIndices[i] = columnIndex(indexedColumnNames[i])
      if (colIndices[i] < 0) {
        throw new IllegalStateException("Indexed column '${indexedColumnNames[i]}' no longer exists in the matrix")
      }
    }
    List<List<?>> keyColumns = colIndices.collect { int col -> mColumns[col] as List<?> }
    indexKeyStrategies = keyColumns.collect { List<?> column -> new NumericKeyStrategy(column) }
    Map<List<?>, List<Integer>> map = [:]
    List<Object> probe = CompoundKeyUtil.createProbe(nLevels)
    for (int r = 0; r < nRows; r++) {
      for (int i = 0; i < nLevels; i++) {
        Object value = keyColumns[i].get(r)
        probe.set(i, value instanceof GString
            ? indexKeyStrategies[i].probeKey(value) : indexKeyStrategies[i].key(value))
      }
      CompoundKeyUtil.getOrCreateRowBucket(map, probe).add(r)
    }
    indexMap = map
    indexDirty = false
  }

  /**
   * Create an index over the specified columns for fast {@link #lookup} access.
   *
   * <p>The indexed columns remain normal data columns — they are fully visible in
   * iteration, {@code columnNames()}, printing, and CSV output. The index is an
   * internal lookup structure mapping compound key values to row positions.</p>
   *
   * <pre>{@code
   * matrix.createIndex('country', 'quarter')
   * matrix.lookup('USA', 'Q1')  // fast access
   * }</pre>
   *
   * @param columnNames the columns to index on
   * @return this matrix for chaining
   * @throws IllegalArgumentException if any column name does not exist
   */
  Matrix createIndex(String... columnNames) {
    if (columnNames.length == 0) {
      throw new IllegalArgumentException("At least one column name must be specified for createIndex")
    }
    List<String> names = this.columnNames()
    Set<String> seen = new LinkedHashSet<>()
    for (String col : columnNames) {
      if (!names.contains(col)) {
        throw new IllegalArgumentException("Column '${col}' does not exist in the matrix. Available columns: ${names}")
      }
      if (!seen.add(col)) {
        throw new IllegalArgumentException("Duplicate column name '${col}' in createIndex")
      }
    }
    this.@indexedColumnNames = new ArrayList<>(columnNames as List<String>)
    buildIndex()
    this
  }

  /**
   * Remove the index, clearing the internal lookup. Data columns are unaffected.
   *
   * @return this matrix for chaining
   */
  Matrix resetIndex() {
    this.@indexedColumnNames = []
    this.@indexMap = null
    this.@indexDirty = false
    this.@indexKeyStrategies = []
    this
  }

  /**
   * Return the names of the currently indexed columns.
   *
   * @return list of indexed column names (empty if no index)
   */
  List<String> indexedColumns() {
    Collections.unmodifiableList(new ArrayList<>(indexedColumnNames))
  }

  /**
   * Check whether an index is active.
   *
   * @return true if an index has been created
   */
  boolean hasIndex() {
    !indexedColumnNames.isEmpty()
  }

  /**
   * Look up rows by indexed column values and return a new Matrix.
   *
   * <p>The number of keys may be less than or equal to the number of indexed columns.
   * A partial key matches the first N levels.</p>
   *
   * <pre>{@code
   * matrix.createIndex('country', 'quarter')
   * matrix.lookup('USA')          // all rows where country='USA'
   * matrix.lookup('USA', 'Q1')    // rows where country='USA' AND quarter='Q1'
   * }</pre>
   *
   * @param keys the key values to match
   * @return a new Matrix containing the matching rows
   * @throws IllegalStateException if no index has been created
   * @throws IllegalArgumentException if no keys are provided or more keys than indexed columns are provided
   */
  Matrix lookup(Object... keys) {
    List<Integer> indices = lookupIndices(keys)
    if (indices.isEmpty()) {
      Matrix empty = builder()
          .matrixName(mName)
          .columnNames(columnNames())
          .types(types())
          .build()
      copyIndexTo(empty)
      return empty
    }
    Matrix result = builder()
        .matrixName(mName)
        .columnNames(columnNames())
        .rows(rows(indices) as List<List>)
        .types(types())
        .build()
    copyIndexTo(result)
    result
  }

  /**
   * Look up row indices by indexed column values.
   *
   * <p>Supports partial keys (matching the first N levels). Finite numeric keys match
   * by mathematical value across numeric types and decimal scales.</p>
   *
   * @param keys the key values to match
   * @return list of matching row indices
   * @throws IllegalStateException if no index has been created
   * @throws IllegalArgumentException if no keys are provided or more keys than indexed columns are provided
   */
  @SuppressWarnings('ExplicitCallToEqualsMethod') // Prefixes must use the same boxed equality as full map lookups.
  List<Integer> lookupIndices(Object... keys) {
    validateLookupKeys(keys)
    if (indexDirty) {
      buildIndex()
    }
    List<Object> normalizedKeys = CompoundKeyUtil.createProbe(keys.length)
    for (int i = 0; i < keys.length; i++) {
      normalizedKeys[i] = indexKeyStrategies[i].probeKey(keys[i])
    }
    int keyLen = keys.length
    if (keyLen == indexedColumnNames.size()) {
      // Full key — direct map lookup; return unmodifiable view to protect internal state
      List<Integer> result = indexMap[normalizedKeys]
      return result != null
          ? Collections.unmodifiableList(new ArrayList<>(result))
          : Collections.emptyList()
    }
    // Partial key — scan keys that match the prefix, sort to preserve original row order
    List<?> prefix = normalizedKeys
    List<Integer> result = []
    for (Map.Entry<List<?>, List<Integer>> entry : indexMap.entrySet()) {
      if (entry.key.subList(0, keyLen).equals((Object) prefix)) {
        result.addAll(entry.value)
      }
    }
    Collections.sort(result)
    Collections.unmodifiableList(result)
  }

  private void validateLookupKeys(Object... keys) {
    if (indexedColumnNames.isEmpty()) {
      throw new IllegalStateException("No index has been created. Call createIndex() first.")
    }
    if (keys.length == 0) {
      throw new IllegalArgumentException("At least one key value must be provided")
    }
    if (keys.length > indexedColumnNames.size()) {
      throw new IllegalArgumentException(
          "Too many keys: got ${keys.length} but index has ${indexedColumnNames.size()} level(s) (${indexedColumnNames})"
      )
    }
  }

  /**
   * Convenience method that delegates to {@link Stat#groupBy(Matrix, String...)}.
   *
   * @param columnNames the columns to group by
   * @return a GroupedMatrix with structured access to groups
   */
  GroupedMatrix groupBy(String... columnNames) {
    Stat.groupBy(this, columnNames)
  }

  /**
   * Convenience method that delegates to {@link Stat#groupBy(Matrix, List)}.
   *
   * @param columnNames the columns to group by
   * @return a GroupedMatrix with structured access to groups
   */
  GroupedMatrix groupBy(List<String> columnNames) {
    Stat.groupBy(this, columnNames)
  }

  /**
   * Joins this Matrix with explicit cardinality validation.
   * @param y right input
   * @param by shared key name(s) or paired x/y names
   * @param joinType required join type
   * @param cardinality required uniqueness policy; older overloads use MANY_TO_MANY
   * @return new joined Matrix
   * @throws IllegalArgumentException if uniqueness validation fails or a policy is null
   */
  Matrix merge(Matrix y, String by, JoinType joinType, JoinCardinality cardinality) {
    Joiner.merge(this, y, by, joinType, cardinality)
  }

  /**
   * Joins this Matrix with explicit cardinality validation.
   * @param y right input
   * @param by shared key name(s) or paired x/y names
   * @param joinType required join type
   * @param cardinality required uniqueness policy; older overloads use MANY_TO_MANY
   * @return new joined Matrix
   * @throws IllegalArgumentException if uniqueness validation fails or a policy is null
   */
  Matrix merge(Matrix y, List<String> by, JoinType joinType, JoinCardinality cardinality) {
    Joiner.merge(this, y, by, joinType, cardinality)
  }

  /**
   * Joins this Matrix with explicit cardinality validation.
   * @param y right input
   * @param by shared key name(s) or paired x/y names
   * @param joinType required join type
   * @param cardinality required uniqueness policy; older overloads use MANY_TO_MANY
   * @return new joined Matrix
   * @throws IllegalArgumentException if uniqueness validation fails or a policy is null
   */
  Matrix merge(Matrix y, Map<String, Object> by, JoinType joinType, JoinCardinality cardinality) {
    Joiner.merge(this, y, by, joinType, cardinality)
  }

  /**
   * Merge this matrix with another on a single column present in both.
   *
   * @param y the right-hand matrix
   * @param by the column name present in both matrices
   * @param joinType the type of join (default {@link JoinType#INNER})
   * @return a new Matrix with the joined rows
   * @see Joiner#merge(Matrix, Matrix, String, JoinType)
   */
  Matrix merge(Matrix y, String by, JoinType joinType = JoinType.INNER) {
    Joiner.merge(this, y, by, joinType)
  }

  /**
   * Merge this matrix with another using a key map or composite keys.
   *
   * @param y the right-hand matrix
   * @param by a map with keys {@code 'x'} and {@code 'y'} whose values are column name(s)
   * @param joinType the type of join (default {@link JoinType#INNER})
   * @return a new Matrix with the joined rows
   * @see Joiner#merge(Matrix, Matrix, Map, JoinType)
   */
  Matrix merge(Matrix y, Map<String, Object> by, JoinType joinType = JoinType.INNER) {
    Joiner.merge(this, y, by, joinType)
  }

  /**
   * Merge this matrix with another on multiple columns with the same names.
   *
   * @param y the right-hand matrix
   * @param by the column names present in both matrices
   * @param joinType the type of join
   * @return a new Matrix with the joined rows
   * @see Joiner#merge(Matrix, Matrix, List, JoinType)
   */
  Matrix merge(Matrix y, List<String> by, JoinType joinType) {
    Joiner.merge(this, y, by, joinType)
  }

  /**
   * Produce the Cartesian product of this matrix with another.
   *
   * @param y the right-hand matrix
   * @return a new Matrix with {@code this.rowCount() * y.rowCount()} rows
   * @see Joiner#crossJoin(Matrix, Matrix)
   */
  Matrix crossJoin(Matrix y) {
    Joiner.crossJoin(this, y)
  }

  /**
   * Return a new Matrix containing the first {@code n} rows.
   * If {@code n} exceeds the row count, all rows are returned.
   * Non-integer values are truncated before selecting rows.
   *
   * @param n the number of rows to include (default 5), truncated to an integer
   * @return a new Matrix with at most {@code n} rows
   * @see #head(int) head — returns a formatted String preview
   */
  Matrix top(Number n = 5) {
    int rows = rowCount()
    int count = clampedCount(n, rows)
    if (count <= 0) {
      return buildEmptyLike()
    }
    subset(0..(count - 1))
  }

  /**
   * Return a new Matrix containing the last {@code n} rows.
   * If {@code n} exceeds the row count, all rows are returned.
   * Non-integer values are truncated before selecting rows.
   *
   * @param n the number of rows to include (default 5), truncated to an integer
   * @return a new Matrix with at most {@code n} rows
   * @see #tail(int) tail — returns a formatted String preview
   */
  Matrix bottom(Number n = 5) {
    int rows = rowCount()
    int count = clampedCount(n, rows)
    if (count <= 0) {
      return buildEmptyLike()
    }
    subset((rows - count)..(rows - 1))
  }

  @SuppressWarnings('DuplicateStringLiteral')
  private static String escapeHtml(String text) {
    if (text == null) {
      return ''
    }
    text.replace('&', '&amp;')
        .replace('<', '&lt;')
        .replace('>', '&gt;')
        .replace("'", '&#39;')
        .replace('"', '&quot;')
  }

  private static void requireFiniteNumber(Number n, String label) {
    if (ValueComparison.isNonFiniteFloatingPoint(n)) {
      throw new IllegalArgumentException("$label must be finite: was $n")
    }
  }

  private int clampedCount(Number n, int rows) {
    if (n == null) {
      throw new IllegalArgumentException("n must not be null")
    }
    requireFiniteNumber(n, "n")
    if (n < 0) {
      throw new IllegalArgumentException("n must be non-negative: was $n")
    }
    BigDecimal bd = n instanceof BigDecimal ? (BigDecimal) n : new BigDecimal(n.toString())
    long longN = bd >= BigDecimal.valueOf(Long.MAX_VALUE) ? Long.MAX_VALUE : bd.longValue()
    [longN, (long) rows].min() as int
  }

  private Matrix buildEmptyLike() {
    Matrix empty = builder()
        .matrixName(mName)
        .columnNames(columnNames())
        .types(types())
        .build()
    copyIndexTo(empty)
    empty
  }

  /**
   * Return a metadata Matrix describing each column: name, type, non-null count,
   * null count, and count of distinct non-null values. Finite numbers count as one
   * value across numeric types and decimal scales.
   *
   * <p>The returned Matrix has columns: {@code column} (String), {@code type} (String),
   * {@code nonNullCount} (Integer), {@code nullCount} (Integer), {@code unique} (Integer).
   *
   * @return a Matrix named {@code <matrixName>.info} or {@code info}, with one row per column containing metadata
   */
  Matrix info() {
    List<String> colNames = []
    List<String> colTypes = []
    List<Integer> nonNullCounts = []
    List<Integer> nullCounts = []
    List<Integer> uniqueCounts = []

    List<Class> columnTypes = types()
    columnNames().eachWithIndex { name, i ->
      Column col = column(i)
      colNames << name
      colTypes << (columnTypes[i]?.simpleName ?: 'Object')
      NumericKeyStrategy strategy = new NumericKeyStrategy(col)
      Map<Object, Integer> groups = col.countBy { strategy.key(it) } as Map<Object, Integer>
      boolean hasNull = groups.containsKey(null)
      int nullCount = hasNull ? groups.get(null) : 0
      nonNullCounts << (col.size() - nullCount)
      nullCounts << nullCount
      uniqueCounts << (groups.size() - (hasNull ? 1 : 0))
    }

    String infoName = mName ? "${mName}.info" : 'info'
    builder(infoName)
        .data(
            column: colNames as List<Object>,
            type: colTypes as List<Object>,
            nonNullCount: nonNullCounts as List<Object>,
            nullCount: nullCounts as List<Object>,
            unique: uniqueCounts as List<Object>
        )
        .types([String, String, Integer, Integer, Integer])
        .build()
  }

  /**
   * Return a random sample of {@code n} rows without replacement.
   *
   * @param n the number of rows to sample
   * @param random the random number generator to use (default new Random())
   * @return a new Matrix with {@code n} randomly selected rows
   * @throws IllegalArgumentException if n &lt;= 0, the matrix is empty, or n &gt; rowCount()
   */
  Matrix sample(int n, Random random = new Random()) {
    if (n <= 0) {
      throw new IllegalArgumentException("Sample size must be positive: was $n")
    }
    int rows = rowCount()
    if (rows == 0) {
      throw new IllegalArgumentException(CANNOT_SAMPLE_EMPTY)
    }
    if (n > rows) {
      throw new IllegalArgumentException("Sample size ($n) exceeds row count ($rows)")
    }
    if (n < rows / 2) {
      Set<Integer> selected = new LinkedHashSet<>(n)
      while (selected.size() < n) {
        selected.add(random.nextInt(rows))
      }
      return subset(selected.toList())
    }
    List<Integer> indices = (0..<rows).toList()
    (0..<n).each { int i ->
      int j = i + random.nextInt(rows - i)
      int swap = indices[i]
      indices[i] = indices[j]
      indices[j] = swap
    }
    subset(indices.subList(0, n))
  }

  /**
   * Return a random sample of {@code n} rows without replacement.
   *
   * @param n the number of rows to sample, truncated to an integer
   * @param random the random number generator to use (default new Random())
   * @return a new Matrix with {@code n} randomly selected rows
   * @throws IllegalArgumentException if n &lt;= 0, the matrix is empty, or n &gt; rowCount()
   */
  Matrix sample(Number n, Random random = new Random()) {
    if (n == null) {
      throw new IllegalArgumentException("Sample size must not be null")
    }
    requireFiniteNumber(n, "Sample size")
    BigDecimal count = n instanceof BigDecimal ? (BigDecimal) n : new BigDecimal(n.toString())
    if (count <= 0) {
      throw new IllegalArgumentException("Sample size must be positive: was $n")
    }
    int rows = rowCount()
    if (rows == 0) {
      throw new IllegalArgumentException(CANNOT_SAMPLE_EMPTY)
    }
    int intCount = count >= BigDecimal.valueOf(Integer.MAX_VALUE)
        ? Integer.MAX_VALUE
        : count as int
    if (intCount <= 0) {
      throw new IllegalArgumentException("Sample size truncates to zero for value: $n")
    }
    if (intCount > rows) {
      throw new IllegalArgumentException("Sample size ($n) exceeds row count ($rows)")
    }
    sample(intCount, random)
  }

  /**
   * Return a random sample of rows as a fraction of the total row count, without replacement.
   *
   * <p>The computed row count is {@code round(fraction * rowCount())}, with a minimum floor of 1,
   * so very small fractions (e.g. 0.001 on a 10-row matrix) always return at least one row.
   *
   * @param fraction the fraction of rows to sample (0 &lt; fraction &lt;= 1.0)
   * @param random the random number generator to use (default new Random())
   * @return a new Matrix with the sampled rows; the row count is {@code round(fraction * rowCount())}, minimum 1
   * @throws IllegalArgumentException if fraction &lt;= 0 or fraction &gt; 1.0
   */
  Matrix sampleFraction(Number fraction, Random random = new Random()) {
    if (fraction == null) {
      throw new IllegalArgumentException("Fraction must not be null")
    }
    requireFiniteNumber(fraction, "Fraction")
    BigDecimal f = fraction instanceof BigDecimal ? (BigDecimal) fraction : new BigDecimal(fraction.toString())
    if (f <= 0) {
      throw new IllegalArgumentException("Fraction must be positive: was $fraction")
    }
    if (f > 1) {
      throw new IllegalArgumentException("Fraction must not exceed 1.0: was $fraction")
    }
    int rows = rowCount()
    if (rows == 0) {
      throw new IllegalArgumentException(CANNOT_SAMPLE_EMPTY)
    }
    int rounded = (f * rows).setScale(0, RoundingMode.HALF_UP) as int
    int n = rounded < 1 ? 1 : rounded
    sample(n, random)
  }

}
