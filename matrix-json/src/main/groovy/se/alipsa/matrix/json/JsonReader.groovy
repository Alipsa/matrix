package se.alipsa.matrix.json

import tools.jackson.core.JsonParser
import tools.jackson.core.JsonToken
import tools.jackson.core.StreamReadFeature
import tools.jackson.core.exc.StreamReadException
import tools.jackson.core.json.JsonFactory
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.json.JsonMapper

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.util.SourceNameUtil

import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/**
 * Reads JSON arrays into Matrix format using Jackson streaming API.
 *
 * <p>Processes one row at a time without materializing the entire JSON document. Memory
 * grows with the resulting Matrix and the largest parsed/flattened row. Each array element must
 * be a JSON object; null and non-object elements are rejected. Content after the closing array is
 * also rejected.</p>
 *
 * <h3>Basic Usage</h3>
 * <pre>
 * // Read JSON string
 * Matrix m = JsonReader.read('[{"id":1,"name":"Alice"},{"id":2,"name":"Bob"}]')
 *
 * // Read from file
 * Matrix m = JsonReader.read(new File("data.json"))
 *
 * // Read from file path
 * Matrix m = JsonReader.readFile("/path/to/data.json")
 *
 * // Read from URL
 * Matrix m = JsonReader.readUrl("https://example.com/data.json")
 * </pre>
 *
 * <h3>Nested Structure Handling</h3>
 * <p>Nested objects are automatically flattened to dot-notation keys:</p>
 * <ul>
 *   <li><code>{"a": {"b": 1}}</code> becomes <code>{"a.b": 1}</code></li>
 *   <li><code>{"arr": [1, 2]}</code> becomes <code>{"arr[0]": 1, "arr[1]": 2}</code></li>
 * </ul>
 *
 * <h3>Duplicate Key Detection</h3>
 * <p>Throws {@link IllegalArgumentException} if keys collide after flattening:</p>
 * <pre>
 * // This will throw: "a.b" literal vs "a": {"b": ...} flattened
 * {"a.b": 1, "a": {"b": 2}}
 * </pre>
 *
 * <p>Byte inputs use the configured charset (UTF-8 by default), rejecting malformed or
 * unmappable input with a contextual IllegalArgumentException. Caller-supplied streams
 * and readers are closed, including on failure. One leading decoded U+FEFF is removed;
 * String input retains the direct String parser. Duplicate JSON property names are rejected
 * with StreamReadException unless allowDuplicateProperties is true; flattened-path collisions
 * always use IllegalArgumentException. Null charsets are rejected before opening a source.</p>
 *
 * @see JsonWriter
 */
class JsonReader {

  private static final JsonFactory FACTORY = JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
  private static final JsonFactory TRUSTED_FACTORY = JsonFactory.builder().build()
  private static final JsonMapper MAPPER = JsonMapper.builder(FACTORY)
      .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
      // readValue parses one array element at a time; trailing content is checked explicitly below.
      .disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .build()
  private static final String DOT = '.'
  private static final String NULL_CHARSET = 'charset cannot be null'
  private static final String SCHEME_SEPARATOR = ':'

  private JsonReader() {
    // Only static methods
  }

  /**
   * Read a JSON string containing an array of objects into a Matrix.
   *
   * @param str a JSON string containing a list of rows (JSON objects)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   */
  static Matrix read(String str, boolean allowDuplicateProperties = false) {
    parseSource({ 'String' }, null) {
      factory(allowDuplicateProperties).createParser(str.startsWith('\uFEFF') ? str.substring(1) : str)
    }
  }

  /**
   * Read JSON from an InputStream into a Matrix.
   *
   * @param is the input stream containing JSON array
   * @param charset non-null character encoding (default UTF-8)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   */
  static Matrix read(InputStream is, Charset charset = StandardCharsets.UTF_8, boolean allowDuplicateProperties = false) {
    Objects.requireNonNull(charset, NULL_CHARSET)
    readBytes(is, charset, { 'InputStream' }, allowDuplicateProperties)
  }

  /**
   * Read JSON from a File into a Matrix.
   *
   * @param file the file containing JSON array
   * @param charset non-null character encoding (default UTF-8)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   */
  static Matrix read(File file, Charset charset = StandardCharsets.UTF_8, boolean allowDuplicateProperties = false) {
    Objects.requireNonNull(charset, NULL_CHARSET)
    Matrix result = readBytes(new FileInputStream(file), charset, { file.toString() }, allowDuplicateProperties)
    result.matrixName = SourceNameUtil.matrixName(file)
    result
  }

  /**
   * Read JSON from a Reader into a Matrix.
   *
   * @param reader the reader providing JSON content
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   */
  static Matrix read(Reader reader, boolean allowDuplicateProperties = false) {
    readCharacters(reader, null, { 'Reader' }, allowDuplicateProperties)
  }

  /**
   * Read JSON from a URL into a Matrix.
   *
   * @param url URL pointing to JSON content
   * @param charset non-null character encoding (default UTF-8)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   * @throws IOException if reading the URL fails
   */
  static Matrix read(URL url, Charset charset = StandardCharsets.UTF_8, boolean allowDuplicateProperties = false) {
    Objects.requireNonNull(charset, NULL_CHARSET)
    URLConnection connection = url.openConnection()
    if (connection instanceof JarURLConnection) {
      connection.useCaches = false
    }
    Matrix result = readBytes(connection.inputStream, charset, { urlSource(url) }, allowDuplicateProperties)
    result.matrixName = SourceNameUtil.matrixName(url)
    result
  }

  /**
   * Read JSON from a URL string into a Matrix.
   *
   * @param urlString String URL pointing to JSON content
   * @param charset non-null character encoding (default UTF-8)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   * @throws IOException if reading the URL fails or URL is invalid
   */
  static Matrix readUrl(String urlString, Charset charset = StandardCharsets.UTF_8, boolean allowDuplicateProperties = false) {
    read(new URI(urlString).toURL(), charset, allowDuplicateProperties)
  }

  /**
   * Read JSON from a Path into a Matrix.
   *
   * @param path Path to the file containing JSON array
   * @param charset non-null character encoding (default UTF-8)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   * @throws IOException if reading the file fails
   */
  static Matrix read(Path path, Charset charset = StandardCharsets.UTF_8, boolean allowDuplicateProperties = false) {
    Objects.requireNonNull(charset, NULL_CHARSET)
    Matrix result = readBytes(Files.newInputStream(path), charset, { path.toString() }, allowDuplicateProperties)
    result.matrixName = SourceNameUtil.stripExtension(path.fileName.toString())
    result
  }

  /**
   * Read JSON from a file path string (convenience method).
   *
   * <p>This method provides a convenient way to read JSON using a String file path
   * instead of creating a File object. It uses default UTF-8 encoding.</p>
   *
   * @param filePath path to the JSON file as a String
   * @param charset non-null character encoding (default UTF-8)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @return Matrix containing the parsed data
   * @throws IOException if reading the file fails or file not found
   */
  static Matrix readFile(String filePath, Charset charset = StandardCharsets.UTF_8, boolean allowDuplicateProperties = false) {
    read(new File(filePath), charset, allowDuplicateProperties)
  }

  /**
   * Read a JSON string containing an array of objects into a Matrix.
   *
   * <p>This is an alias for {@link #read(String)} provided for API symmetry
   * with other format readers (e.g. CsvReader.readString).</p>
   *
   * @param jsonContent a JSON string containing a list of rows (JSON objects)
   * @param allowDuplicateProperties true to skip duplicate detection for trusted input; last value wins (default false)
   * @throws IllegalArgumentException for invalid row shapes, flattened collisions, or decoding errors
   * @throws StreamReadException for JSON syntax errors or duplicate property names
   * @return a Matrix with columns derived from JSON keys
   */
  static Matrix readString(String jsonContent, boolean allowDuplicateProperties = false) {
    read(jsonContent, allowDuplicateProperties)
  }

  private static JsonFactory factory(boolean allowDuplicateProperties) {
    allowDuplicateProperties ? TRUSTED_FACTORY : FACTORY
  }

  private static String urlSource(URL url) {
    String path = url.path ?: ''
    String prefix = url.protocol + SCHEME_SEPARATOR
    if (url.protocol == 'jar') {
      // getFile retains nested-URL queries before !/; none of that location is a safe label.
      String file = url.file ?: ''
      String separator = '!/'
      // Match JarURLConnection: later !/ sequences may belong to entry paths or queries.
      int entry = file.indexOf(separator)
      path = entry < 0 ? '' : file.substring(entry + separator.length())
    } else {
      String authority = url.authority
      if (authority) {
        prefix += '//' + authority.substring(authority.lastIndexOf('@') + 1)
      }
    }
    // URL accessors preserve raw escaping and also support paths rejected by URI parsing.
    prefix + path.split('[?#]', 2)[0]
  }

  private static Matrix readBytes(InputStream input, Charset charset, Closure<String> source, boolean allowDuplicateProperties) {
    Reader reader = new InputStreamReader(input, charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT))
    readCharacters(reader, charset, source, allowDuplicateProperties)
  }

  private static Matrix readCharacters(Reader reader, Charset charset, Closure<String> source, boolean allowDuplicateProperties) {
    // Own the wrapper even if look-ahead or parser construction fails.
    PushbackReader input = new PushbackReader(reader, 1)
    input.withCloseable {
      parseSource(source, charset) {
        int first = input.read()
        if (first != -1 && first != 0xFEFF) {
          input.unread(first)
        }
        factory(allowDuplicateProperties).createParser(input)
      }
    }
  }

  private static Matrix parseSource(Closure<String> source, Charset charset, Closure<JsonParser> createParser) {
    try {
      createParser.call().withCloseable { JsonParser parser -> parseStream(parser) }
    } catch (Exception failure) {
      Throwable cause = failure
      while (cause != null) {
        if (cause instanceof CharacterCodingException) {
          String encoding = charset == null ? 'unknown (caller-supplied Reader)' : charset.name()
          throw new IllegalArgumentException("Cannot decode JSON from ${source.call()} using charset ${encoding}", failure)
        }
        cause = cause.cause
      }
      throw failure
    }
  }

  /**
   * Stream-parse a JSON array into a Matrix.
   * Uses single-pass algorithm with dynamic column creation.
   * Memory usage is O(columns * rows) for the final Matrix only,
   * not O(rows) for intermediate parsed objects.
   */
  private static Matrix parseStream(JsonParser parser) {
    // Column tracking - maps column name to column index
    Map<String, Integer> columnIndex = [:]
    List<String> columnNames = []
    List<List<Object>> columns = []
    int rowCount = 0

    // Expect array start
    JsonToken token = parser.nextToken()
    if (token != JsonToken.START_ARRAY) {
      throw new IllegalArgumentException("Expected JSON array, got ${token}")
    }

    // Process each object in the array
    while (true) {
      token = parser.nextToken()
      if (token == JsonToken.END_ARRAY) {
        break
      }
      if (token == JsonToken.VALUE_NULL) {
        throw new IllegalArgumentException("JSON array element ${rowCount} is null; expected an object")
      }
      if (token != JsonToken.START_OBJECT) {
        throw new IllegalArgumentException("JSON array element ${rowCount} is ${token}; expected an object")
      }
      // Read single object as Map (this is the only object in memory at a time)
      Map<String, Object> rowObj = MAPPER.readValue(parser, Map)

      // Flatten nested structures to dot-notation keys
      Map<String, Object> flatRow = [:]
      flatten('', rowObj, flatRow, true)

      // Track which columns received values in this row
      Set<Integer> columnsUpdated = [] as Set<Integer>

      // Process each key-value pair
      for (Map.Entry<String, Object> entry : flatRow.entrySet()) {
        String key = entry.getKey()
        Object value = entry.getValue()

        Integer colIdx = columnIndex.get(key)
        if (colIdx == null) {
          // New column discovered - create it and backfill with nulls
          colIdx = columnNames.size()
          columnIndex.put(key, colIdx)
          columnNames.add(key)
          List<Object> newColumn = []
          // Backfill nulls for previous rows
          for (int i = 0; i < rowCount; i++) {
            newColumn.add(null)
          }
          columns.add(newColumn)
        }
        columns.get(colIdx).add(value)
        columnsUpdated.add(colIdx)
      }

      // Fill nulls for columns not present in this row
      for (int colIdx = 0; colIdx < columnNames.size(); colIdx++) {
        if (!columnsUpdated.contains(colIdx)) {
          // This column wasn't in the current row, add null
          columns.get(colIdx).add(null)
        }
      }

      rowCount++
    }

    JsonToken trailing
    try {
      trailing = parser.nextToken()
    } catch (StreamReadException e) {
      throw new IllegalArgumentException("Unexpected content after JSON array: ${e.originalMessage}", e)
    }
    if (trailing != null) {
      throw new IllegalArgumentException("Unexpected content after JSON array: ${trailing}")
    }

    if (rowCount == 0) {
      return Matrix.builder().build()
    }

    if (columnNames.isEmpty()) {
      // Every row flattened to zero key/value pairs (e.g. [{}], or objects containing only
      // empty nested arrays/objects). Preserve the row count via MatrixBuilder's degenerate
      // all-empty-rows handling instead of silently losing the rows.
      List<List> emptyRows = (0..<rowCount).collect { [] }
      return Matrix.builder().rows(emptyRows).build()
    }

    Matrix.builder()
        .columnNames(columnNames)
        .columns(columns)
        .build()
  }

  /**
   * Flatten a nested structure into dot-notation keys.
   *
   * <p><b>Examples:</b></p>
   * <ul>
   *   <li>Objects: <code>{"a": {"b": 1}}</code> → <code>{"a.b": 1}</code></li>
   *   <li>Arrays: <code>{"arr": [1, 2]}</code> → <code>{"arr[0]": 1, "arr[1]": 2}</code></li>
   *   <li>Deep nesting: <code>{"x": {"y": {"z": 3}}}</code> → <code>{"x.y.z": 3}</code></li>
   *   <li>Mixed: <code>{"a": [{"b": 1}, {"b": 2}]}</code> → <code>{"a[0].b": 1, "a[1].b": 2}</code></li>
   * </ul>
   *
   * <p><b>Collision Detection:</b></p>
   * <p>Throws {@link IllegalArgumentException} if a literal key collides with a flattened path:</p>
   * <pre>
   * // Error: Both flatten to "a.b"
   * {"a.b": 1, "a": {"b": 2}}
   * </pre>
   *
   * @param prefix the current path prefix (empty string at root level)
   * @param node the current node to flatten (Map, List, or leaf value)
   * @param result output map collecting flattened key-value pairs
   * @param root true only for the document row object (default false)
   * @throws IllegalArgumentException if duplicate keys are detected after flattening
   */
  private static void flatten(String prefix, Object node, Map<String, Object> result, boolean root = false) {
    if (node instanceof Map) {
      Map<String, Object> mapNode = (Map<String, Object>) node
      String pathPrefix = root ? '' : prefix + DOT
      for (Map.Entry<String, Object> entry : mapNode.entrySet()) {
        flatten(pathPrefix + entry.getKey(), entry.getValue(), result)
      }
    } else if (node instanceof List) {
      List listNode = (List) node
      int size = listNode.size()
      for (int idx = 0; idx < size; idx++) {
        flatten(prefix + '[' + idx + ']', listNode.get(idx), result)
      }
    } else {
      // Check for duplicate keys before inserting
      if (result.containsKey(prefix)) {
        throw new IllegalArgumentException(
            "Duplicate key detected after flattening: '${prefix}'. " +
            'This can occur when JSON contains both a literal key and a nested structure ' +
            'that flatten to the same path (e.g., {"a.b": 1, "a": {"b": 2}}). ' +
            "Previous value: ${result.get(prefix)}, New value: ${node}"
        )
      }
      result.put(prefix, node)
    }
  }
}
