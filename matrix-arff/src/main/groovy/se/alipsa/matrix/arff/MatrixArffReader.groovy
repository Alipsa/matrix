package se.alipsa.matrix.arff

import groovy.transform.PackageScope

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.util.Logger

import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import java.text.ParseException
import java.text.SimpleDateFormat

/**
 * Reads ARFF (Attribute-Relation File Format) files into Matrix objects.
 *
 * ARFF format specification:
 * - Comments start with %
 * - @RELATION defines the dataset name
 * - @ATTRIBUTE name type defines columns (NUMERIC, REAL, INTEGER, STRING, DATE, or {nominal values})
 * - @DATA marks the start of data rows
 * - Data rows are comma-separated values
 */
class MatrixArffReader {

  private static final String EMPTY_NOMINAL = 'Nominal attribute must declare at least one value'
  private static final String FILE_NULL = 'File cannot be null'
  private static final Logger log = Logger.getLogger(MatrixArffReader)
  private static final String INVALID_DATE_FORMAT = 'Invalid @ATTRIBUTE DATE format'
  private static final String DEFAULT_MATRIX_NAME = 'ArffMatrix'
  private static final String RELATION_KEYWORD = '@RELATION'
  private static final String ATTRIBUTE_KEYWORD = '@ATTRIBUTE'
  private static final String END_KEYWORD = '@END'
  private static final String DATA_KEYWORD = '@DATA'
  private static final String INVALID_ATTRIBUTE_LINE = 'Invalid @ATTRIBUTE line'
  private static final String INVALID_RELATION_LINE = 'Invalid @RELATION line'
  private static final char BACKSLASH_CHAR = '\\'
  private static final char COMMA_CHAR = ','
  private static final char OPEN_BRACE_CHAR = '{'
  private static final char CLOSE_BRACE_CHAR = '}'
  private static final char PERCENT_CHAR = '%'
  private static final char SPACE_CHAR = ' '
  private static final String ROW_DELIMITERS = ',\t '
  private static final String INVALID_QUOTED = 'Invalid quoted'
  private static final String QUOTE_MUST_BEGIN_TOKEN = ' (quote must begin a token)'
  private static final String DOT = '.'
  private static final String SLASH = '/'
  private static final String OPEN_BRACE = '{'
  private static final String CLOSE_BRACE = '}'
  /** Marks a STRING cell omitted from a sparse row until {@link #resolveOmittedValues} resolves it. */
  private static final Object OMITTED = new Object()

  /** Read from an Arff file. */
  static Matrix read(File file) {
    read(file, new ArffReadOptions())
  }

  /** Read from an Arff file with typed options. */
  static Matrix read(File file, ArffReadOptions options) {
    if (file == null) {
      throw new IllegalArgumentException(FILE_NULL)
    }
    read(file.toPath(), options)
  }

  /** Read from an Arff file. */
  static Matrix read(Path path) {
    read(path, new ArffReadOptions())
  }

  /** Read from an Arff file with typed options. */
  static Matrix read(Path path, ArffReadOptions options) {
    if (path == null) {
      throw new IllegalArgumentException('Path cannot be null')
    }
    validatePath(path)
    Files.newInputStream(path).withCloseable { InputStream input ->
      read(input, fallbackName(defaultName(path), options), options)
    }
  }

  /**
   * Read arff from an InputStream. Stream will be closed by caller if needed.
   *
   * @param input the input stream containing ARFF content
   * @param defaultName fallback name if no @RELATION is present
   * @return a Matrix containing the parsed data
   */
  static Matrix read(InputStream input, String defaultName = DEFAULT_MATRIX_NAME) {
    read(input, defaultName, new ArffReadOptions())
  }

  /** Read arff from an InputStream with typed options. */
  static Matrix read(InputStream input, ArffReadOptions options) {
    read(input, DEFAULT_MATRIX_NAME, options)
  }

  /**
   * Read arff from an InputStream with typed options. Stream will be closed by caller if needed.
   *
   * @param input the input stream containing ARFF content
   * @param defaultName fallback name if no @RELATION is present
   * @param options typed read options
   * @return a Matrix containing the parsed data
   */
  static Matrix read(InputStream input, String defaultName, ArffReadOptions options) {
    if (input == null) {
      throw new IllegalArgumentException('InputStream cannot be null')
    }
    ArffReadOptions resolved = options ?: new ArffReadOptions()
    BufferedReader reader = new BufferedReader(new InputStreamReader(input,
        resolved.charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)))
    try {
      parseArff(reader, fallbackName(defaultName, resolved), resolved)
    } catch (CharacterCodingException e) {
      throw new IllegalArgumentException(
          "ARFF input is not valid ${resolved.charset.name()}; set ArffReadOptions.charset(...) to the file's encoding", e)
    }
  }

  /**
   * Read arff from a Reader. Reader will be closed by caller if needed.
   *
   * @param reader the reader containing ARFF content
   * @param defaultName fallback name if no @RELATION is present
   * @return a Matrix containing the parsed data
   */
  static Matrix read(Reader reader, String defaultName = DEFAULT_MATRIX_NAME) {
    read(reader, defaultName, new ArffReadOptions())
  }

  /** Read arff from a Reader with typed options. */
  static Matrix read(Reader reader, ArffReadOptions options) {
    read(reader, DEFAULT_MATRIX_NAME, options)
  }

  /**
   * Read arff from a Reader with typed options. Reader will be closed by caller if needed.
   *
   * @param reader the reader containing ARFF content
   * @param defaultName fallback name if no @RELATION is present
   * @param options typed read options
   * @return a Matrix containing the parsed data
   */
  static Matrix read(Reader reader, String defaultName, ArffReadOptions options) {
    if (reader == null) {
      throw new IllegalArgumentException('Reader cannot be null')
    }
    BufferedReader buffered = reader instanceof BufferedReader ? (BufferedReader) reader : new BufferedReader(reader)
    parseArff(buffered, fallbackName(defaultName, options), options ?: new ArffReadOptions())
  }

  /**
   * Read arff from a file path string.
   *
   * @param filePath path to the ARFF file
   * @return a Matrix containing the parsed data
   */
  static Matrix readFile(String filePath) {
    if (filePath == null) {
      throw new IllegalArgumentException('File path cannot be null')
    }
    read(new File(filePath))
  }

  /**
   * Read arff content from a String.
   *
   * @param arffContent ARFF content as a string
   * @param defaultName fallback name if no @RELATION is present
   * @return a Matrix containing the parsed data
   */
  static Matrix readString(String arffContent, String defaultName = DEFAULT_MATRIX_NAME) {
    readString(arffContent, defaultName, new ArffReadOptions())
  }

  /** Read arff content from a String with typed options. */
  static Matrix readString(String arffContent, ArffReadOptions options) {
    readString(arffContent, DEFAULT_MATRIX_NAME, options)
  }

  /**
   * Read arff content from a String with typed options.
   *
   * @param arffContent ARFF content as a string
   * @param defaultName fallback name if no @RELATION is present
   * @param options typed read options
   * @return a Matrix containing the parsed data
   */
  static Matrix readString(String arffContent, String defaultName, ArffReadOptions options) {
    if (arffContent == null) {
      throw new IllegalArgumentException('ARFF content cannot be null')
    }
    read(new StringReader(arffContent), defaultName, options)
  }

  /** Read from a URL. */
  static Matrix read(URL url) {
    read(url, new ArffReadOptions())
  }

  /** Read from a URL with typed options. */
  static Matrix read(URL url, ArffReadOptions options) {
    if (url == null) {
      throw new IllegalArgumentException('URL cannot be null')
    }
    url.openStream().withCloseable { InputStream is ->
      read(is, fallbackName(defaultName(url), options), options)
    }
  }

  /**
   * Read arff from a URL string.
   *
   * @param urlString URL string pointing to ARFF content
   * @return a Matrix containing the parsed data
   */
  static Matrix readUrl(String urlString) {
    if (urlString == null) {
      throw new IllegalArgumentException('URL string cannot be null')
    }
    try {
      return read(new URI(urlString).toURL())
    } catch (URISyntaxException | MalformedURLException e) {
      throw new IllegalArgumentException("Invalid URL string: $urlString", e)
    }
  }

  private static Matrix parseArff(BufferedReader reader, String defaultName, ArffReadOptions options) {
    String relationName = defaultName
    List<AttributeScope> scopes = [new AttributeScope(null)]
    List<ArffAttribute> attributes = scopes[0].attributes
    List<List<Object>> rows = []
    List<BigDecimal> weights = []
    RowLengthMismatches mismatches = new RowLengthMismatches()
    boolean sawHeader = false
    boolean inDataSection = false
    int lineNumber = 0

    String rawLine
    String lastRawLine
    while ((rawLine = reader.readLine()) != null) {
      lineNumber++
      if (lineNumber == 1 && rawLine.startsWith('\uFEFF')) {
        rawLine = rawLine.substring(1)
      }
      lastRawLine = rawLine
      String line = stripComment(rawLine).trim()

      if (line.isEmpty()) {
        continue
      }

      if (inDataSection) {
        DataLine dataLine = splitInstanceWeight(line)
        rows.add(parseDataRow(dataLine.content, attributes, options, lineNumber, rawLine, mismatches))
        weights.add(dataLine.weight)
        continue
      }

      String upperLine = line.toUpperCase(Locale.ROOT)
      if (startsWithKeyword(upperLine, RELATION_KEYWORD)) {
        sawHeader = true
        relationName = parseRelationName(line, lineNumber, rawLine)
      } else if (startsWithKeyword(upperLine, ATTRIBUTE_KEYWORD)) {
        sawHeader = true
        ArffAttribute attr = parseAttribute(line, options, lineNumber, rawLine)
        if (attr.type == ArffType.RELATIONAL) {
          scopes.add(new AttributeScope(attr.name))
        } else {
          addAttribute(scopes.last(), attr, lineNumber, rawLine)
        }
      } else if (startsWithKeyword(upperLine, END_KEYWORD)) {
        closeRelationalScope(line, scopes, options, lineNumber, rawLine)
      } else if (startsWithKeyword(upperLine, DATA_KEYWORD)) {
        if (scopes.size() > 1) {
          throw unterminatedRelationalError(scopes.last().name, lineNumber, rawLine)
        }
        rejectInstanceWeightAttribute(scopes[0], relationName, options)
        inDataSection = true
      } else if (line.startsWith('@')) {
        int split = indexOfWhitespace(line)
        String firstToken = split < 0 ? line : line.substring(0, split)
        throw parseError("Unknown header keyword '$firstToken'", lineNumber, rawLine)
      } else {
        throw parseError('Unexpected content before @DATA', lineNumber, rawLine)
      }
    }

    if (mismatches.count > 0) {
      log.warn("${mismatches.count} data rows (including nested relational rows) had a different number of values than declared " +
          "(first at line ${mismatches.firstLine}); extra values were dropped and missing values set to null. " +
          'Use ArffReadOptions.failOnRowLengthMismatch(true) to fail instead.')
    }
    if (scopes.size() > 1) {
      throw unterminatedRelationalError(scopes.last().name, lineNumber, lastRawLine)
    }
    if (!inDataSection && sawHeader) {
      throw parseError('Invalid ARFF: missing @DATA section', lineNumber, lastRawLine)
    }
    rejectInstanceWeightAttribute(scopes[0], relationName, options)
    buildMatrix(relationName, attributes, rows, weights, options)
  }

  private static boolean startsWithKeyword(String line, String keyword) {
    if (!line.startsWith(keyword)) {
      return false
    }
    if (line.length() == keyword.length()) {
      return true
    }
    char next = line.charAt(keyword.length())
    Character.isWhitespace(next) || ArffScanner.isQuoteChar(next) || next == OPEN_BRACE_CHAR
  }

  private static Number integerZero(Class type) {
    if (type == Long) {
      return 0L
    }
    if (type == BigDecimal) {
      return BigDecimal.ZERO
    }
    0
  }

  private static Number integerValue(String value, Class type) {
    BigDecimal number = new BigDecimal(value)
    if (type == Integer) {
      return number.intValueExact()
    }
    if (type == Long) {
      return number.longValueExact()
    }
    number
  }

  private static class RowLengthMismatches {
    int count
    int firstLine
  }

  private static IllegalArgumentException unterminatedRelationalError(String scopeName, int lineNumber, String rawLine) {
    parseError("Relational attribute '$scopeName' is not terminated by @END before @DATA", lineNumber, rawLine)
  }

  private static void addAttribute(AttributeScope scope, ArffAttribute attr, int lineNumber, String rawLine) {
    if (!scope.names.add(attr.name)) {
      throw parseError("Duplicate @ATTRIBUTE name '${attr.name}'", lineNumber, rawLine)
    }
    scope.attributes.add(attr)
  }

  private static void closeRelationalScope(String line, List<AttributeScope> scopes, ArffReadOptions options,
                                           int lineNumber, String rawLine) {
    if (scopes.size() == 1) {
      throw parseError('@END without an open relational attribute', lineNumber, rawLine)
    }
    String endName = parseQuotedName(line, END_KEYWORD.length(), 'Invalid @END line', lineNumber, rawLine)
    AttributeScope scope = scopes.removeLast()
    if (!endName.equalsIgnoreCase(scope.name)) {
      throw parseError("Relational attribute '${scope.name}' must be terminated by @END ${scope.name} but found @END $endName",
          lineNumber, rawLine)
    }
    if (scope.attributes.isEmpty()) {
      throw parseError("Relational attribute '${scope.name}' declares no attributes", lineNumber, rawLine)
    }
    rejectInstanceWeightAttribute(scope, scope.name, options)
    ArffAttribute attr = new ArffAttribute(scope.name, ArffType.RELATIONAL, Matrix, null, null, scope.attributes)
    addAttribute(scopes.last(), attr, lineNumber, rawLine)
  }

  /**
   * The instance-weight column name is reserved in every relation: an {@code @ATTRIBUTE} of that name would otherwise
   * be silently merged with the weights that {@link #buildMatrix} appends.
   */
  private static void rejectInstanceWeightAttribute(AttributeScope scope, String relationName, ArffReadOptions options) {
    String weightColumn = options.instanceWeightColumn
    if (weightColumn != null && scope.names.contains(weightColumn)) {
      throw new IllegalArgumentException(instanceWeightClashMessage(weightColumn, relationName))
    }
  }

  private static String instanceWeightClashMessage(String weightColumn, String relationName) {
    "instanceWeightColumn '$weightColumn' clashes with an @ATTRIBUTE of the same name in relation '$relationName'"
  }

  private static Matrix buildMatrix(String name, List<ArffAttribute> attributes, List<List<Object>> rows,
                                    List<BigDecimal> weights, ArffReadOptions options) {
    resolveOmittedValues(rows, attributes, options.omittedStringFallback)
    List<String> columnNames = attributes*.name
    List<Class> types = attributes*.javaType
    List<List<Object>> columns = []
    for (int i = 0; i < attributes.size(); i++) {
      List<Object> col = []
      for (List<Object> row : rows) {
        col.add(row[i])
      }
      columns.add(col)
    }
    String weightColumn = options.instanceWeightColumn
    if (weightColumn != null) {
      if (columnNames.contains(weightColumn)) {
        throw new IllegalArgumentException(instanceWeightClashMessage(weightColumn, name))
      }
      columnNames.add(weightColumn)
      types.add(BigDecimal)
      // weight == null means "no {w} on the row" (ARFF: weight 1); an explicit {0} must stay 0, so no ?: here
      columns.add(weights.collect { BigDecimal weight -> (Object) (weight == null ? BigDecimal.ONE : weight) })
    }
    Matrix.builder(name)
        .columnNames(columnNames)
        .columns(columns)
        .types(types)
        .build()
  }

  /**
   * Split a trailing instance weight {@code {w}} off a data line: {@code a,b,{2}} or {@code {0 a}, {2}}. The braces must
   * be the last top-level brace group, must not be the sparse row itself, and must enclose a number; otherwise the line
   * is returned unchanged (Weka quietly ignores a non-numeric group too).
   */
  private static DataLine splitInstanceWeight(String line) {
    if (!line.endsWith(CLOSE_BRACE)) {
      return new DataLine(line, null)
    }
    int lastOpen = ArffScanner.lastIndexOfOutsideQuotes(line, OPEN_BRACE_CHAR)
    if (lastOpen <= 0) {
      return new DataLine(line, null)
    }
    BigDecimal weight
    try {
      weight = new BigDecimal(line.substring(lastOpen + 1, line.length() - 1).trim())
    } catch (NumberFormatException ignored) {
      return new DataLine(line, null)
    }
    String content = line.substring(0, lastOpen).trim()
    if (!content.isEmpty() && content.charAt(content.length() - 1) == COMMA_CHAR) {
      content = content.substring(0, content.length() - 1).trim()
    }
    new DataLine(content, weight)
  }

  /** Cut the line at the first {@code %} that is outside a quoted token, as Weka's tokenizer treats it as a comment. */
  private static String stripComment(String line) {
    int comment = ArffScanner.indexOfOutsideQuotes(line, PERCENT_CHAR, 0)
    comment < 0 ? line : line.substring(0, comment)
  }

  private static String parseRelationName(String line, int lineNumber, String rawLine) {
    parseQuotedName(line, RELATION_KEYWORD.length(), INVALID_RELATION_LINE, lineNumber, rawLine)
  }

  /** Parse the (optionally quoted) name that follows a keyword of {@code prefixLength} characters. */
  private static String parseQuotedName(String line, int prefixLength, String invalidMessage, int lineNumber, String rawLine) {
    if (line.length() < prefixLength) {
      throw parseError(invalidMessage, lineNumber, rawLine)
    }
    String name = line.substring(prefixLength).trim()
    if (name.isEmpty() || !ArffScanner.isQuoteChar(name.charAt(0))) {
      return name
    }
    ArffScanner.QuotedToken token = ArffScanner.readQuotedToken(name, 0)
    if (token == null) {
      throw parseError("$invalidMessage (missing closing quote)", lineNumber, rawLine)
    }
    if (!name.substring(token.end).trim().isEmpty()) {
      throw parseError("$invalidMessage (unexpected text after quoted name)", lineNumber, rawLine)
    }
    token.value
  }

  private static ArffAttribute parseAttribute(String line, ArffReadOptions options, int lineNumber, String rawLine) {
    String trimmed = line.trim()
    String spec = trimmed.substring(ATTRIBUTE_KEYWORD.length()).trim()
    if (spec.isEmpty()) {
      throw parseError(INVALID_ATTRIBUTE_LINE, lineNumber, rawLine)
    }

    String name
    String typeSpec
    char first = spec.charAt(0)
    if (ArffScanner.isQuoteChar(first)) {
      ArffScanner.QuotedToken token = ArffScanner.readQuotedToken(spec, 0)
      if (token == null) {
        throw parseError("$INVALID_ATTRIBUTE_LINE (missing closing quote)", lineNumber, rawLine)
      }
      name = token.value
      typeSpec = spec.substring(token.end).trim()
      if (typeSpec.isEmpty()) {
        throw parseError("$INVALID_ATTRIBUTE_LINE (missing type)", lineNumber, rawLine)
      }
    } else {
      int splitIndex = -1
      for (int i = 0; i < spec.length(); i++) {
        if (Character.isWhitespace(spec.charAt(i)) || spec.charAt(i) == OPEN_BRACE_CHAR) {
          splitIndex = i
          break
        }
      }
      if (splitIndex < 0) {
        throw parseError(INVALID_ATTRIBUTE_LINE, lineNumber, rawLine)
      }
      name = spec.substring(0, splitIndex)
      typeSpec = spec.substring(splitIndex).trim()
    }

    parseAttributeType(name, typeSpec, options, lineNumber, rawLine)
  }

  private static ArffAttribute parseAttributeType(String name, String typeSpec, ArffReadOptions options, int lineNumber, String rawLine) {
    if (typeSpec.startsWith(OPEN_BRACE)) {
      int close = ArffScanner.indexOfOutsideQuotes(typeSpec, CLOSE_BRACE_CHAR, 1)
      if (close < 0) {
        throw parseError('Invalid nominal declaration (missing closing brace)', lineNumber, rawLine)
      }
      validateAttributeWeight(typeSpec.substring(close + 1).trim(), lineNumber, rawLine)
      List<String> nominalValues = parseNominalValues(typeSpec.substring(1, close), lineNumber, rawLine)
      return new ArffAttribute(name, ArffType.NOMINAL, String, nominalValues)
    }

    int whitespace = ArffScanner.indexOfWhitespaceOutsideQuotes(typeSpec)
    int brace = ArffScanner.indexOfOutsideQuotes(typeSpec, OPEN_BRACE_CHAR, 0)
    Integer first = [whitespace, brace].findAll { int index -> index >= 0 }.min()
    int end = first == null ? typeSpec.length() : first
    String keyword = typeSpec.substring(0, end).toUpperCase(Locale.ROOT)
    String suffix = typeSpec.substring(end).trim()
    ArffType type = switch (keyword) {
      case 'NUMERIC', 'REAL' -> ArffType.NUMERIC
      case 'INTEGER' -> ArffType.INTEGER
      case 'STRING' -> ArffType.STRING
      case 'DATE' -> ArffType.DATE
      case 'RELATIONAL' -> ArffType.RELATIONAL
      default -> (ArffType) null
    }
    if (type == null) {
      if (options.failOnUnknownAttributeType) {
        throw parseError("Unknown @ATTRIBUTE type '$typeSpec'", lineNumber, rawLine)
      }
      return new ArffAttribute(name, ArffType.STRING, String)
    }
    if (type == ArffType.DATE) {
      return new ArffAttribute(name, type, Date, null, parseDateFormat(suffix, lineNumber, rawLine))
    }
    if (!suffix.isEmpty() && !suffix.startsWith(OPEN_BRACE)) {
      throw parseError('Invalid @ATTRIBUTE declaration (unexpected text after type)', lineNumber, rawLine)
    }
    validateAttributeWeight(suffix, lineNumber, rawLine)
    Class javaType = switch (type) {
      case ArffType.NUMERIC -> BigDecimal
      case ArffType.INTEGER -> options.integerType
      case ArffType.RELATIONAL -> Matrix
      default -> String
    }
    new ArffAttribute(name, type, javaType)
  }

  /** Validate one optional, discarded BigDecimal attribute weight without changing the attribute's type. */
  private static void validateAttributeWeight(String suffix, int lineNumber, String rawLine,
                                               String message = 'Invalid @ATTRIBUTE weight') {
    if (suffix.isEmpty()) {
      return
    }
    int close = ArffScanner.indexOfOutsideQuotes(suffix, CLOSE_BRACE_CHAR, 1)
    if (!suffix.startsWith(OPEN_BRACE) || close != suffix.length() - 1) {
      throw parseError(message, lineNumber, rawLine)
    }
    try {
      new BigDecimal(suffix.substring(1, close).trim())
    } catch (NumberFormatException e) {
      throw parseError("$message (expected one numeric weight)", lineNumber, rawLine, e)
    }
  }

  /** A DATE format is one quoted or whitespace-delimited token; a leading brace denotes a default-format weight. */
  private static String parseDateFormat(String spec, int lineNumber, String rawLine) {
    if (spec.isEmpty() || spec.startsWith(OPEN_BRACE)) {
      validateAttributeWeight(spec, lineNumber, rawLine, INVALID_DATE_FORMAT)
      return null
    }
    if (ArffScanner.isQuoteChar(spec.charAt(0))) {
      ArffScanner.QuotedToken token = ArffScanner.readQuotedToken(spec, 0)
      if (token == null) {
        throw parseError("$INVALID_DATE_FORMAT (missing closing quote)", lineNumber, rawLine)
      }
      validateAttributeWeight(spec.substring(token.end).trim(), lineNumber, rawLine, INVALID_DATE_FORMAT)
      return token.value
    }
    int split = indexOfWhitespace(spec)
    String format = split < 0 ? spec : spec.substring(0, split)
    validateAttributeWeight(split < 0 ? '' : spec.substring(split).trim(), lineNumber, rawLine, INVALID_DATE_FORMAT)
    format
  }

  private static List<String> parseNominalValues(String valuesStr, int lineNumber, String rawLine) {
    Set<String> values = [] as LinkedHashSet<String>
    parseDelimitedLine(valuesStr, ROW_DELIMITERS, lineNumber, rawLine, 'nominal declaration').each { ParsedToken token ->
      if (token.quoted || !token.value.isEmpty()) {
        if (!values.add(token.value)) {
          throw parseError("Duplicate nominal value '${token.value}'", lineNumber, rawLine)
        }
      }
    }
    if (values.isEmpty()) {
      throw parseError(EMPTY_NOMINAL, lineNumber, rawLine)
    }
    values as List<String>
  }

  private static List<Object> parseDataRow(String line, List<ArffAttribute> attributes, ArffReadOptions options,
                                           int lineNumber, String rawLine, RowLengthMismatches mismatches) {
    if (line.startsWith(OPEN_BRACE)) {
      return parseSparseDataRow(line, attributes, options, lineNumber, rawLine, mismatches)
    }

    List<ParsedToken> values = parseDelimitedLine(line, ROW_DELIMITERS, lineNumber, rawLine, 'data row')
    if (options.failOnRowLengthMismatch && values.size() != attributes.size()) {
      throw parseError(
          "Row length mismatch: expected ${attributes.size()} values but found ${values.size()}",
          lineNumber,
          rawLine
      )
    }

    if (values.size() != attributes.size()) {
      mismatches.count++
      if (mismatches.firstLine == 0) {
        mismatches.firstLine = lineNumber
      }
    }
    List<Object> row = []
    for (int i = 0; i < attributes.size(); i++) {
      ParsedToken token = i < values.size() ? values[i] : new ParsedToken(null, false)
      String value = token.value
      if (value != null && !token.quoted) {
        value = value.trim()
      }
      row.add(convertValue(value, attributes[i], token.quoted, options, lineNumber, rawLine, mismatches))
    }
    row
  }

  /** Parse a sparse ARFF row in `{index value, ...}` format. */
  private static List<Object> parseSparseDataRow(String line, List<ArffAttribute> attributes, ArffReadOptions options,
                                                 int lineNumber, String rawLine, RowLengthMismatches mismatches) {
    if (!line.endsWith(CLOSE_BRACE)) {
      throw parseError('Invalid sparse ARFF row (missing closing brace)', lineNumber, rawLine)
    }
    List<Object> row = attributes.collect { ArffAttribute attr -> sparseDefaultValue(attr) }
    String body = line.substring(1, line.length() - 1).trim()
    if (body.isEmpty()) {
      return row
    }

    Set<Integer> assignedIndices = [] as Set<Integer>
    splitSparseEntries(body, lineNumber, rawLine).each { String entry ->
      entry = entry?.trim()
      if (entry == null || entry.isEmpty()) {
        throw parseError('Invalid sparse ARFF row (empty entry)', lineNumber, rawLine)
      }

      int splitIndex = indexOfWhitespace(entry)
      if (splitIndex < 0) {
        throw parseError("Invalid sparse ARFF sparse entry '$entry'", lineNumber, rawLine)
      }

      String indexPart = entry.substring(0, splitIndex).trim()
      String valuePart = entry.substring(splitIndex).trim()
      if (valuePart.isEmpty()) {
        throw parseError("Invalid sparse ARFF sparse entry '$entry'", lineNumber, rawLine)
      }

      int attributeIndex
      try {
        attributeIndex = Integer.parseInt(indexPart)
      } catch (NumberFormatException e) {
        throw parseError("Invalid sparse ARFF attribute index '$indexPart'", lineNumber, rawLine, e)
      }

      if (attributeIndex < 0 || attributeIndex >= attributes.size()) {
        throw parseError(
            "Sparse ARFF attribute index $attributeIndex is out of bounds for ${attributes.size()} attributes",
            lineNumber,
            rawLine
        )
      }
      if (!assignedIndices.add(attributeIndex)) {
        throw parseError("Duplicate sparse ARFF attribute index $attributeIndex", lineNumber, rawLine)
      }

      ParsedToken valueToken = parseSparseValue(valuePart, lineNumber, rawLine)
      String value = valueToken.value
      if (value != null && !valueToken.quoted) {
        value = value.trim()
      }
      row[attributeIndex] = convertValue(value, attributes[attributeIndex], valueToken.quoted, options, lineNumber, rawLine, mismatches)
    }

    row
  }

  /**
   * The value an attribute has when a sparse row omits it. ARFF defines it as {@code 0}: numeric zero, the first
   * declared nominal value and the epoch for DATE. STRING cells get a marker that {@link #resolveOmittedValues} replaces
   * once the whole data section is known, because Weka resolves {@code 0} through a dictionary filled while reading.
   */
  private static Object sparseDefaultValue(ArffAttribute attr) {
    switch (attr.type) {
      case ArffType.NUMERIC -> BigDecimal.ZERO
      case ArffType.INTEGER -> integerZero(attr.javaType)
      case ArffType.NOMINAL -> attr.nominalValues[0]
      case ArffType.DATE -> new Date(0L)
      default -> OMITTED
    }
  }

  /**
   * Resolve STRING cells omitted from sparse rows the way Weka does: value index 0 of the attribute's dictionary, i.e.
   * the first explicit value read for that attribute anywhere in the data. When the attribute never has an explicit
   * value there is nothing index 0 can denote and the cell becomes {@code fallback} (null unless
   * {@code ArffReadOptions.omittedStringFallback} is set).
   */
  private static void resolveOmittedValues(List<List<Object>> rows, List<ArffAttribute> attributes, String fallback) {
    for (int col = 0; col < attributes.size(); col++) {
      ArffType type = attributes[col].type
      if (type != ArffType.STRING && type != ArffType.RELATIONAL) {
        continue
      }
      Object replacement = type == ArffType.STRING ? fallback : null
      for (List<Object> row : rows) {
        Object value = row[col]
        if (value != null && !OMITTED.is(value)) {
          replacement = value
          break
        }
      }
      for (List<Object> row : rows) {
        if (OMITTED.is(row[col])) {
          row[col] = replacement instanceof Matrix ? copyRelationalValue(replacement as Matrix) : replacement
        }
      }
    }
  }

  /** Copies mutable relation contents while retaining Matrix container, schema, and metadata handling. */
  @PackageScope
  static Matrix copyRelationalValue(Matrix original) {
    Matrix copy = original.clone()
    (0..<original.rowCount()).each { int row ->
      (0..<original.columnCount()).each { int col ->
        Object value = original[row, col]
        if (value instanceof Matrix) {
          copy[row, col] = copyRelationalValue(value)
        } else if (value instanceof Date) {
          copy[row, col] = value.clone()
        }
      }
    }
    copy
  }

  private static List<String> splitSparseEntries(String body, int lineNumber, String rawLine) {
    if (ArffScanner.hasUnterminatedQuote(body)) {
      throw parseError('Unterminated quoted sparse value', lineNumber, rawLine)
    }
    List<String> entries = []
    int start = 0
    for (int comma : ArffScanner.indexesOutsideQuotes(body, COMMA_CHAR)) {
      entries.add(body.substring(start, comma))
      start = comma + 1
    }
    entries.add(body.substring(start))
    entries
  }

  private static int indexOfWhitespace(String text) {
    for (int i = 0; i < text.length(); i++) {
      if (Character.isWhitespace(text.charAt(i))) {
        return i
      }
    }
    -1
  }

  private static ParsedToken parseSparseValue(String valuePart, int lineNumber, String rawLine) {
    String value = valuePart.trim()
    if (value.isEmpty()) {
      throw parseError("Invalid sparse ARFF value '$valuePart'", lineNumber, rawLine)
    }

    char first = value.charAt(0)
    if (!ArffScanner.isQuoteChar(first)) {
      return new ParsedToken(value, false)
    }
    ArffScanner.QuotedToken token = ArffScanner.readQuotedToken(value, 0)
    if (token == null || !value.substring(token.end).trim().isEmpty()) {
      throw parseError("Invalid sparse ARFF value '$valuePart'", lineNumber, rawLine)
    }
    new ParsedToken(token.value, true)
  }

  /**
   * Split a dense data row or a nominal declaration body into tokens. A run of delimiters and blanks is one separator
   * (plus one empty field per extra comma, see {@link #skipDelimiterRun}); a quote must begin a token and only blanks
   * may follow its closing quote before the next delimiter.
   */
  private static List<ParsedToken> parseDelimitedLine(String line, String delimiters, int lineNumber, String rawLine, String context) {
    List<ParsedToken> values = []
    StringBuilder current = new StringBuilder()
    boolean inQuote = false
    char quoteChar = 0
    boolean tokenQuoted = false
    boolean escape = false
    boolean afterQuotedToken = false

    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i)

      if (inQuote) {
        if (escape) {
          current.append(ArffEscapes.unescape(c))
          escape = false
          continue
        }
        if (c == BACKSLASH_CHAR) {
          escape = true
          continue
        }
        if (c == quoteChar) {
          inQuote = false
          afterQuotedToken = true
          continue
        }
        current.append(c)
        continue
      }

      if (delimiters.indexOf((int) c) >= 0) {
        values.add(new ParsedToken(current.toString(), tokenQuoted))
        current = new StringBuilder()
        tokenQuoted = false
        afterQuotedToken = false
        i = skipDelimiterRun(line, i, delimiters, values)
        continue
      }
      if (afterQuotedToken) {
        if (c <= SPACE_CHAR) {
          continue
        }
        throw delimitedLineError(INVALID_QUOTED, QUOTE_MUST_BEGIN_TOKEN, context, lineNumber, rawLine)
      }
      if (ArffScanner.isQuoteChar(c)) {
        if (!current.toString().trim().isEmpty()) {
          throw delimitedLineError(INVALID_QUOTED, QUOTE_MUST_BEGIN_TOKEN, context, lineNumber, rawLine)
        }
        current.setLength(0)
        inQuote = true
        quoteChar = c
        tokenQuoted = true
        continue
      }
      current.append(c)
    }

    if (inQuote) {
      throw delimitedLineError('Unterminated quoted', '', context, lineNumber, rawLine)
    }
    values.add(new ParsedToken(current.toString(), tokenQuoted))
    values
  }

  private static IllegalArgumentException delimitedLineError(String problem, String suffix, String context,
                                                             int lineNumber, String rawLine) {
    String detail = "$problem ${context ?: 'value'}$suffix"
    lineNumber > 0 ? parseError(detail, lineNumber, rawLine) : new IllegalArgumentException(detail)
  }

  /**
   * Consume the run of delimiters and blanks (characters {@code <= ' '}) that starts with the delimiter at
   * {@code start}. Weka's tokenizer collapses such a run into a single separator; this reader additionally keeps the
   * lenient reading of {@code 1,,3} as an empty (missing) field, so every comma after the first one in the run adds
   * one empty token, while tabs and spaces never do.
   *
   * @return the index of the last character consumed
   */
  private static int skipDelimiterRun(String line, int start, String delimiters, List<ParsedToken> values) {
    int commas = line.charAt(start) == COMMA_CHAR ? 1 : 0
    int i = start + 1
    while (i < line.length()) {
      char c = line.charAt(i)
      boolean isDelimiter = delimiters.indexOf((int) c) >= 0
      if (!isDelimiter && c > SPACE_CHAR) {
        break
      }
      if (c == COMMA_CHAR) {
        commas++
      }
      i++
    }
    for (int extra = 1; extra < commas; extra++) {
      values.add(new ParsedToken('', false))
    }
    i - 1
  }

  private static Object convertValue(String value, ArffAttribute attr, boolean quoted, ArffReadOptions options,
                                     int lineNumber, String rawLine, RowLengthMismatches mismatches) {
    if (value == null) {
      return null
    }
    if (!quoted && (value.isEmpty() || value == '?')) {
      return null
    }

    try {
      return switch (attr.type) {
        case ArffType.NUMERIC -> new BigDecimal(value)
        case ArffType.INTEGER -> integerValue(value, attr.javaType)
        case ArffType.STRING -> value
        case ArffType.NOMINAL -> {
          if (options.failOnUndeclaredNominalValue && !attr.containsNominalValue(value)) {
            throw parseError("Undeclared nominal value '$value' for attribute '${attr.name}' (declared: ${attr.nominalValues})",
                lineNumber, rawLine)
          }
          yield value
        }
        case ArffType.DATE -> parseDate(value, attr, options.dateMode)
        case ArffType.RELATIONAL -> parseRelationalValue(value, attr, options, lineNumber, rawLine, mismatches)
        default -> value
      }
    } catch (NumberFormatException | ArithmeticException e) {
      String hint = attr.type == ArffType.INTEGER
          ? ' (use ArffReadOptions.integerType(Long) or integerType(BigDecimal) to read such values)' : ''
      throw parseError("Invalid ${attr.type} value '$value' for attribute '${attr.name}'$hint", lineNumber, rawLine, e)
    } catch (ParseException e) {
      throw parseError("Invalid DATE value '$value' for attribute '${attr.name}'", lineNumber, rawLine, e)
    }
  }

  /**
   * Parse a relational cell: the (unescaped) token holds the nested rows, one per line, dense or sparse, optionally
   * weighted, exactly like a @DATA section for the sub-relation.
   */
  private static Matrix parseRelationalValue(String value, ArffAttribute attr, ArffReadOptions options,
                                             int lineNumber, String rawLine, RowLengthMismatches mismatches) {
    List<List<Object>> rows = []
    List<BigDecimal> weights = []
    value.readLines().each { String nestedLine ->
      String content = stripComment(nestedLine).trim()
      if (content.isEmpty()) {
        return
      }
      DataLine dataLine = splitInstanceWeight(content)
      rows.add(parseDataRow(dataLine.content, attr.relationalAttributes, options, lineNumber, rawLine, mismatches))
      weights.add(dataLine.weight)
    }
    buildMatrix(attr.name, attr.relationalAttributes, rows, weights, options)
  }

  private static Date parseDate(String value, ArffAttribute attr, ArffDateMode mode) throws ParseException {
    ArffDateFormats.parse(attr.dateFormatter(mode), value, mode)
  }

  private static void validatePath(Path file) {
    if (file == null) {
      throw new IllegalArgumentException(FILE_NULL)
    }
    if (!Files.exists(file)) {
      throw new IllegalArgumentException("File does not exist: ${file.toAbsolutePath()}")
    }
    if (Files.isDirectory(file)) {
      throw new IllegalArgumentException("Expected a file but got a directory: ${file.toAbsolutePath()}")
    }
  }

  private static String defaultName(Path file) {
    String name = file.fileName?.toString() ?: DEFAULT_MATRIX_NAME
    if (name.contains(DOT)) {
      name = name.substring(0, name.lastIndexOf(DOT))
    }
    name
  }

  private static String defaultName(URL url) {
    String name = url.getPath()
    if (name == null || name.isEmpty()) {
      name = url.getFile()
    }
    if (name == null || name.isEmpty()) {
      return DEFAULT_MATRIX_NAME
    }
    if (name.contains(SLASH)) {
      name = name.substring(name.lastIndexOf(SLASH) + 1)
    }
    if (name.contains(DOT)) {
      name = name.substring(0, name.lastIndexOf(DOT))
    }
    name ?: DEFAULT_MATRIX_NAME
  }

  private static String fallbackName(String defaultName, ArffReadOptions options) {
    options?.fallbackMatrixName ?: defaultName
  }

  private static IllegalArgumentException parseError(String message, int lineNumber, String rawLine) {
    new IllegalArgumentException("$message at line $lineNumber: ${rawLine?.trim()}")
  }

  private static IllegalArgumentException parseError(String message, int lineNumber, String rawLine, Throwable cause) {
    new IllegalArgumentException("$message at line $lineNumber: ${rawLine?.trim()}", cause)
  }

  /** Attributes declared in one scope: the top level, or an open relational declaration named {@code name}. */
  private static final class AttributeScope {
    final String name
    final List<ArffAttribute> attributes = []
    final Set<String> names = [] as Set<String>

    AttributeScope(String name) {
      this.name = name
    }
  }

  /** A data line with its trailing instance weight removed; {@code weight} is null when the line declared none. */
  private static final class DataLine {
    final String content
    final BigDecimal weight

    DataLine(String content, BigDecimal weight) {
      this.content = content
      this.weight = weight
    }
  }

  private static final class ParsedToken {
    final String value
    final boolean quoted

    ParsedToken(String value, boolean quoted) {
      this.value = value
      this.quoted = quoted
    }
  }
}

/** Enum representing ARFF attribute types. */
enum ArffType {
  NUMERIC,
  INTEGER,
  STRING,
  NOMINAL,
  DATE,
  RELATIONAL
}

/** Class representing an ARFF attribute definition. */
class ArffAttribute {
  String name
  ArffType type
  Class javaType
  List<String> nominalValues
  String dateFormat
  /** Declarations of the sub-relation for a RELATIONAL attribute, otherwise null. */
  List<ArffAttribute> relationalAttributes

  ArffAttribute(String name, ArffType type, Class javaType,
                List<String> nominalValues = null, String dateFormat = null, List<ArffAttribute> relationalAttributes = null) {
    this.name = name
    this.type = type
    this.javaType = javaType
    this.nominalValues = nominalValues
    this.dateFormat = dateFormat
    this.relationalAttributes = relationalAttributes
  }

  private SimpleDateFormat dateFormatter
  private ArffDateMode dateFormatterMode
  private Set<String> nominalValueSet

  /** Whether this NOMINAL declaration contains {@code value}, using a lazily cached membership set. */
  boolean containsNominalValue(String value) {
    if (type == ArffType.NOMINAL && nominalValueSet == null) {
      nominalValueSet = nominalValues as LinkedHashSet<String>
    }
    nominalValueSet?.contains(value) ?: false
  }

  /** The formatter for this attribute's DATE pattern in the default {@link ArffDateMode#UTC}; see {@link #dateFormatter(ArffDateMode)}. */
  SimpleDateFormat dateFormatter() {
    dateFormatter(ArffDateMode.UTC)
  }

  /**
   * The formatter for this attribute's DATE pattern (or the default pattern) in the given mode, created on first
   * use and cached until a different mode is requested.
   *
   * @return the formatter, or null when this is not a DATE attribute
   */
  SimpleDateFormat dateFormatter(ArffDateMode mode) {
    if (type == ArffType.DATE && (dateFormatter == null || dateFormatterMode != mode)) {
      dateFormatter = ArffDateFormats.create(dateFormat ?: ArffDateFormats.DEFAULT_PATTERN, mode)
      dateFormatterMode = mode
    }
    dateFormatter
  }
}
