package se.alipsa.matrix.csv

import groovy.transform.PackageScope

import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter
import org.apache.commons.csv.QuoteMode
import org.apache.commons.io.output.CloseShieldWriter

import se.alipsa.matrix.core.Matrix

import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Path

/**
 * Writes Matrix data to CSV format using Apache Commons CSV.
 *
 * <p>Provides flexible CSV export with support for File, Path, Writer, PrintWriter
 * outputs, and String generation. Character-based format suitable for
 * human-readable data exchange.</p>
 *
 * <h3>Fluent API (recommended)</h3>
 * <pre>
 * // Write to file with defaults
 * CsvWriter.write(matrix).to(file)
 *
 * // Write to string
 * String csv = CsvWriter.write(matrix).asString()
 *
 * // Write with custom delimiter
 * CsvWriter.write(matrix).delimiter(';').to(file)
 *
 * // Write Excel CSV
 * CsvWriter.write(matrix).excel().to(file)
 * </pre>
 *
 * <p>I/O failures propagate as raw {@link IOException}, without checked throws declarations.
 * Java callers may catch {@code Exception} and inspect its type. Caller-owned writers stay open.
 * A directly supplied PrintWriter with a sticky error flag causes an IOException even if the error
 * predates the export. PrintWriter instances hidden inside other Writers cannot be checked.
 * File encoding replaces malformed and unmappable characters.</p>
 *
 * @see CsvReader
 */
class CsvWriter {

  private static final String SAFE_NAME_REPLACEMENT = '_'
  private static final String DEFAULT_MATRIX_FILE_NAME = 'matrix'

  // ──────────────────────────────────────────────────────────────
  // Fluent builder API (recommended)
  // ──────────────────────────────────────────────────────────────

  /**
   * Entry point for the fluent CSV writing API.
   *
   * <p>Returns a {@link WriteBuilder} that allows chaining format configuration
   * methods before triggering I/O with a terminal {@code to*()} or {@code asString()} method.</p>
   *
   * <pre>
   * CsvWriter.write(matrix).to(file)
   * CsvWriter.write(matrix).delimiter(';').to(file)
   * String csv = CsvWriter.write(matrix).asString()
   * </pre>
   *
   * @param matrix the matrix to write
   * @return a new {@link WriteBuilder}
   */
  static WriteBuilder write(Matrix matrix) {
    new WriteBuilder(matrix)
  }

  /**
   * Writes a Matrix to a File using typed CSV write options.
   *
   * <p>For {@code .tsv} and {@code .tab} targets, tab-delimited output is auto-selected
   * when the delimiter was not explicitly configured in the options.</p>
   *
   * @param matrix the matrix to write
   * @param out the destination file
   * @param options typed CSV write options
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static void write(Matrix matrix, File out, CsvWriteOptions options) {
    CsvWriteOptions writeOptions = requireWriteOptions(options)
    buildWriteBuilder(matrix, writeOptions, out.name).to(out, writeOptions.charset)
  }

  /**
   * Writes a Matrix to a Path using typed CSV write options.
   *
   * @param matrix the matrix to write
   * @param path the destination path
   * @param options typed CSV write options
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static void write(Matrix matrix, Path path, CsvWriteOptions options) {
    write(matrix, path.toFile(), options)
  }

  /**
   * Writes a Matrix to a Writer using typed CSV write options.
   *
   * <p>The charset option is ignored because the Writer already controls character encoding.</p>
   *
   * @param matrix the matrix to write
   * @param writer the destination writer
   * @param options typed CSV write options
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static void write(Matrix matrix, Writer writer, CsvWriteOptions options) {
    buildWriteBuilder(matrix, requireWriteOptions(options), null).to(writer)
  }

  /**
   * Writes a Matrix to an in-memory String using typed CSV write options.
   *
   * <p>The charset option is ignored because the result is already a Java String.</p>
   *
   * @param matrix the matrix to write
   * @param options typed CSV write options
   * @return the CSV string
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static String writeString(Matrix matrix, CsvWriteOptions options) {
    buildWriteBuilder(matrix, requireWriteOptions(options), null).asString()
  }

  // ──────────────────────────────────────────────────────────────
  // CSVFormat-based API (deprecated — use fluent API)
  // ──────────────────────────────────────────────────────────────

  /**
   * Write a Matrix to a CSV file.
   * The out File is normally the destination file but out could also be a directory,
   * in which case the file will be composed of the directory + the matrix name + .csv
   *
   * @param matrix the matrix to write
   * @param out the file to write to or a directory to write to
   * @param format CSVFormat configuration (default: CSVFormat.DEFAULT)
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails (no checked throws declaration; Java callers may catch Exception)
   * @deprecated Use {@code CsvWriter.write(matrix).to(file)} instead
   */
  @Deprecated
  static void write(Matrix matrix, File out, CSVFormat format = CSVFormat.DEFAULT, boolean withHeader = true) {
    CSVFormat writerFormat = exportFormat(matrix, format)
    writeFile(matrix, out, StandardCharsets.UTF_8, writerFormat, withHeader)
  }

  /**
   * Write a Matrix to a CSV file specified by Path.
   *
   * @param matrix the matrix to write
   * @param path the path to write to
   * @param format CSVFormat configuration (default: CSVFormat.DEFAULT)
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails (no checked throws declaration; Java callers may catch Exception)
   * @deprecated Use {@code CsvWriter.write(matrix).to(path)} instead
   */
  @Deprecated
  static void write(Matrix matrix, Path path, CSVFormat format = CSVFormat.DEFAULT, boolean withHeader = true) {
    write(matrix, path.toFile(), format, withHeader)
  }

  /**
   * Write a Matrix to a CSV file specified by String path.
   *
   * @param matrix the matrix to write
   * @param filePath the file path to write to
   * @param format CSVFormat configuration (default: CSVFormat.DEFAULT)
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails (no checked throws declaration; Java callers may catch Exception)
   * @deprecated Use {@code CsvWriter.write(matrix).toFile(filePath)} instead
   */
  @Deprecated
  static void write(Matrix matrix, String filePath, CSVFormat format = CSVFormat.DEFAULT, boolean withHeader = true) {
    write(matrix, new File(filePath), format, withHeader)
  }

  /**
   * Write a Matrix as a CSV to the Writer specified.
   * The writer is flushed before this method returns but remains open.
   *
   * @param matrix the matrix to write
   * @param writer the Writer to write to
   * @param format CSVFormat configuration (default: CSVFormat.DEFAULT)
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails (no checked throws declaration; Java callers may catch Exception)
   * @deprecated Use {@code CsvWriter.write(matrix).to(writer)} instead
   */
  @Deprecated
  static void write(Matrix matrix, Writer writer, CSVFormat format = CSVFormat.DEFAULT, boolean withHeader = true) {
    printRecords(matrix, writer, exportFormat(matrix, format), withHeader)
  }

  /**
   * Write a Matrix as a CSV to the PrintWriter specified.
   * The writer is flushed before this method returns but remains open.
   *
   * @param matrix the matrix to write
   * @param format CSVFormat configuration (default: CSVFormat.DEFAULT)
   * @param printWriter the PrintWriter to write to
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails (no checked throws declaration; Java callers may catch Exception)
   * @deprecated Use {@code CsvWriter.write(matrix).to(printWriter)} instead
   */
  @Deprecated
  static void write(Matrix matrix, CSVFormat format = CSVFormat.DEFAULT, PrintWriter printWriter, boolean withHeader = true) {
    write(matrix, (Writer) printWriter, format, withHeader)
  }

  /**
   * Write a Matrix as a CSV to the CSVPrinter specified.
   *
   * @param matrix the matrix to write
   * @param printer the CSVPrinter to use
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails (no checked throws declaration; Java callers may catch Exception)
   * @deprecated Prefer {@code CsvWriter.write(matrix).to(writer)} when a Writer is available.
   * Use this compatibility overload when an existing CSVPrinter must be reused. The caller
   * owns the printer and should construct it with {@code skipHeaderRecord(true)} when
   * {@code withHeader} must control all header output.
   */
  @Deprecated
  static void write(Matrix matrix, CSVPrinter printer, boolean withHeader = true) {
    validateMatrix(matrix)
    if (withHeader) {
      printer.printRecord(matrix.columnNames())
    }
    printer.printRecords(matrix.rows())
  }

  /**
   * Write a Matrix to a String in CSV format.
   *
   * @param matrix the matrix to write
   * @param format CSVFormat configuration (default: CSVFormat.DEFAULT)
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @return String containing the CSV data
   * @throws IOException if output fails (no checked throws declaration; Java callers may catch Exception)
   * @deprecated Use {@code CsvWriter.write(matrix).asString()} instead
   */
  @Deprecated
  static String writeString(Matrix matrix, CSVFormat format = CSVFormat.DEFAULT, boolean withHeader = true) {
    StringWriter stringWriter = new StringWriter()
    write(matrix, stringWriter, format, withHeader)
    stringWriter.toString()
  }

  // ──────────────────────────────────────────────────────────────
  // Convenience format methods
  // ──────────────────────────────────────────────────────────────

  /**
   * Write a Matrix to an Excel-compatible CSV file.
   *
   * <p>Uses the Excel CSV format which is compatible with Microsoft Excel.</p>
   *
   * @param matrix the matrix to write
   * @param out the file to write to or a directory to write to
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static void writeExcelCsv(Matrix matrix, File out, boolean withHeader = true) {
    write(matrix).excel().withHeader(withHeader).to(out)
  }

  /**
   * Write a Matrix to a String in Excel-compatible CSV format.
   *
   * @param matrix the matrix to write
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @return String containing the Excel CSV data
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static String writeExcelCsvString(Matrix matrix, boolean withHeader = true) {
    write(matrix).excel().withHeader(withHeader).asString()
  }

  /**
   * Write a Matrix to a Tab-Separated Values (TSV) file.
   *
   * <p>Uses tab characters as delimiters instead of commas.</p>
   *
   * @param matrix the matrix to write
   * @param out the file to write to or a directory to write to
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static void writeTsv(Matrix matrix, File out, boolean withHeader = true) {
    write(matrix).tsv().withHeader(withHeader).to(out)
  }

  /**
   * Write a Matrix to a String in Tab-Separated Values (TSV) format.
   *
   * @param matrix the matrix to write
   * @param withHeader whether to include the columns names in the first row (default: true)
   * @return String containing the TSV data
   * @throws IOException if output fails; Java callers may catch Exception
   */
  static String writeTsvString(Matrix matrix, boolean withHeader = true) {
    write(matrix).tsv().withHeader(withHeader).asString()
  }

  // ──────────────────────────────────────────────────────────────
  // Internal helper methods
  // ──────────────────────────────────────────────────────────────

  private static CSVFormat exportFormat(Matrix matrix, CSVFormat format) {
    validateMatrix(matrix)
    // Explicit flushing below avoids retrying a failed flush during printer close.
    CSVFormat.Builder.create(format).setSkipHeaderRecord(true).setAutoFlush(false).build()
  }

  private static void printRecords(Matrix matrix, Writer writer, CSVFormat format, boolean withHeader) {
    try (CSVPrinter printer = new CSVPrinter(CloseShieldWriter.wrap(writer), format)) {
      if (withHeader) {
        List<String> header = format.header != null && format.header.length == matrix.columnCount()
            ? format.header.toList()
            : matrix.columnNames()
        printer.printRecord(header)
      }
      printer.printRecords(matrix.rows())
      printer.flush()
      if (writer instanceof PrintWriter && writer.checkError()) {
        throw new IOException('PrintWriter reports an I/O error; the failure may predate this export')
      }
    }
  }

  private static void writeFile(Matrix matrix, File out, Charset charset, CSVFormat format, boolean withHeader) {
    if (charset == null) {
      throw new IllegalArgumentException('File charset must not be null')
    }
    if (!charset.canEncode()) {
      throw new IllegalArgumentException("File charset ${charset.name()} does not support encoding")
    }
    File target = ensureFileOutput(matrix, out)
    writeOwned(openFileWriter(target, charset)) { Writer writer ->
      printRecords(matrix, writer, format, withHeader)
    }
  }

  /**
   * Opens a file writer using the established replacement policy for encoding errors.
   *
   * @param file destination file, with parent directories already created
   * @param charset validated output charset
   * @return the owned writer
   */
  @PackageScope
  static Writer openFileWriter(File file, Charset charset) {
    def encoder = charset.newEncoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), encoder))
  }

  /**
   * Writes, flushes, and closes an owned writer, retaining suppressed close failures.
   *
   * @param writer the writer whose ownership is transferred to this method
   * @param action the write operation
   */
  @PackageScope
  static void writeOwned(Writer writer, Closure<?> action) {
    try (Writer output = writer) {
      action.call(output)
      output.flush()
    }
  }

  /**
   * Validate that the Matrix is not null and has columns.
   *
   * Note: This only checks for columns, not rows. Writing a matrix with columns but zero rows
   * is a valid use case (e.g., writing just headers).
   */
  private static void validateMatrix(Matrix matrix) {
    if (matrix == null) {
      throw new IllegalArgumentException('Matrix table cannot be null')
    }
    if (matrix.columnCount() == 0) {
      throw new IllegalArgumentException('Cannot export matrix with no columns')
    }
  }

  /**
   * Ensure the output File exists and is a regular file (not a directory).
   * If out is a directory, creates a file within it using the Matrix name.
   * Creates parent directories if they don't exist.
   */
  private static File ensureFileOutput(Matrix matrix, File out) {
    if (out.parentFile != null && !out.parentFile.exists()) {
      if (!out.parentFile.mkdirs()) {
        throw new IOException("Failed to create parent directory: ${out.parentFile.absolutePath}")
      }
    }
    if (out.isDirectory()) {
      String baseName = matrix.matrixName?.trim()
      if (!baseName) {
        baseName = DEFAULT_MATRIX_FILE_NAME
      }
      String safeName = baseName
          .replaceAll('[/\\\\]', SAFE_NAME_REPLACEMENT)
          .replaceAll('\\.{2,}', SAFE_NAME_REPLACEMENT)
      if (!safeName || safeName.matches("${SAFE_NAME_REPLACEMENT}+")) {
        safeName = DEFAULT_MATRIX_FILE_NAME
      }
      String fileName = safeName + '.csv'
      File target = new File(out, fileName)
      Path targetPath = target.toPath().normalize()
      Path dirPath = out.toPath().normalize()
      if (!targetPath.startsWith(dirPath)) {
        throw new IllegalArgumentException("Matrix name results in a path outside the target directory: ${matrix.matrixName}")
      }
      return target
    }
    out
  }

  private static WriteBuilder buildWriteBuilder(Matrix matrix, CsvWriteOptions options, String targetName) {
    CsvWriteOptions writeOptions = requireWriteOptions(options)
    WriteBuilder builder = write(matrix)
        .delimiter(resolveWriteDelimiter(writeOptions, targetName))
        .quoteCharacter(writeOptions.quote)
        .escapeCharacter(writeOptions.escape)
        .withHeader(writeOptions.withHeader)
        .trim(writeOptions.trim)
        .recordSeparator(writeOptions.recordSeparator)
        .nullString(writeOptions.nullString)
    builder
  }

  private static CsvWriteOptions requireWriteOptions(CsvWriteOptions options) {
    if (options == null) {
      throw new IllegalArgumentException('CsvWriteOptions must not be null')
    }
    options
  }

  private static char resolveWriteDelimiter(CsvWriteOptions options, String targetName) {
    if (!options.delimiterConfigured && CsvOptionUtil.isTsvFileName(targetName)) {
      return '\t' as char
    }
    options.delimiter as char
  }

  // ──────────────────────────────────────────────────────────────
  // WriteBuilder
  // ──────────────────────────────────────────────────────────────

  /**
   * Fluent builder for writing Matrix data to CSV format.
   *
   * <p>Obtained via {@link CsvWriter#write(Matrix)}. Chain format configuration methods
   * and finish with a terminal {@code to*()} or {@code asString()} method to trigger I/O.</p>
   *
   * <p>Preset-only format concerns such as Apache quote modes are intentionally
   * modeled through {@link #excel()}, {@link #tsv()}, and {@link #rfc4180()}
   * rather than standalone fluent setters.</p>
   *
   * <pre>
   * CsvWriter.write(matrix)
   *     .delimiter(';')
   *     .to(file)
   * </pre>
   */
  static class WriteBuilder {
    private final Matrix matrix
    private char delimiter = ',' as char
    private Character quoteCharacter = '"' as Character
    private Character escapeCharacter = null
    private String nullString = null
    private String recordSeparator = '\n'
    private QuoteMode quoteMode = null
    private boolean allowMissingColumnNames = false
    private boolean trimValue = true
    private boolean withHeaderValue = true
    private Charset charset = StandardCharsets.UTF_8

    private WriteBuilder(Matrix matrix) {
      this.matrix = matrix
    }

    // ── Format configuration methods ──────────────────────────

    /** Sets the field delimiter character. */
    WriteBuilder delimiter(char c) { delimiter = c; this }

    /** Sets the field delimiter as a single-character string. */
    WriteBuilder delimiter(String s) {
      if (s == null || s.length() != 1) {
        throw new IllegalArgumentException("Delimiter must be a single character string, got: ${s}")
      }
      delimiter = s.charAt(0)
      this
    }

    /** Sets the quote character for enclosing fields. */
    WriteBuilder quoteCharacter(Character c) { quoteCharacter = c; this }

    /** Sets the quote character as a single-character string, or {@code null}/empty to disable. */
    WriteBuilder quoteCharacter(String s) {
      if (s != null && s.length() > 1) {
        throw new IllegalArgumentException("Quote character must be a single character string, got: ${s}")
      }
      quoteCharacter = (s == null || s.isEmpty()) ? null : s.charAt(0)
      this
    }

    /** Sets the escape character. */
    WriteBuilder escapeCharacter(Character c) { escapeCharacter = c; this }

    /** Sets the escape character as a single-character string, or {@code null}/empty to disable. */
    WriteBuilder escapeCharacter(String s) {
      if (s != null && s.length() > 1) {
        throw new IllegalArgumentException("Escape character must be a single character string, got: ${s}")
      }
      escapeCharacter = (s == null || s.isEmpty()) ? null : s.charAt(0)
      this
    }

    /** Sets the string to interpret as null. */
    WriteBuilder nullString(String s) { nullString = s; this }

    /** Sets the record separator string. */
    WriteBuilder recordSeparator(String s) { recordSeparator = s; this }

    /**
     * Sets whether to trim whitespace from field values and headers (default: true).
     *
     * @param b whether to trim output values
     * @return this builder
     */
    WriteBuilder trim(boolean b) { trimValue = b; this }

    // ── Writer-specific methods ───────────────────────────────

    /** Sets whether to include column names in the first row (default: true). */
    WriteBuilder withHeader(boolean b) { withHeaderValue = b; this }

    /** Sets the character encoding for File and Path output. */
    WriteBuilder charset(Charset cs) { charset = cs; this }

    /** Sets the character encoding by name for File and Path output. */
    WriteBuilder charset(String cs) { charset = Charset.forName(cs); this }

    // ── Preset methods ────────────────────────────────────────

    /** Configures Apache Excel-compatible CSV format, including CRLF output and {@link QuoteMode#ALL_NON_NULL}. */
    WriteBuilder excel() { applyFormat(CsvFormat.EXCEL) }

    /** Configures tab-delimited format (TSV). */
    WriteBuilder tsv() { applyFormat(CsvFormat.TDF) }

    /** Configures RFC 4180 compliant format; see {@link CsvFormat#RFC4180} for its definition. */
    WriteBuilder rfc4180() { applyFormat(CsvFormat.RFC4180) }

    // ── Terminal operations ───────────────────────────────────

    /**
     * Writes CSV data to a File.
     *
     * @param out the file to write to (or a directory)
     * @throws IOException if output fails; Java callers may catch Exception
     */
    void to(File out) {
      to(out, charset)
    }

    /**
     * Writes CSV data to a Path.
     *
     * @param path the path to write to
     * @throws IOException if output fails; Java callers may catch Exception
     */
    void to(Path path) {
      to(path.toFile())
    }

    /**
     * Writes CSV data to a File using the specified character encoding.
     *
     * @param out the file to write to (or a directory)
     * @param charset the character encoding to use
     * @throws IOException if output fails; Java callers may catch Exception
     */
    void to(File out, Charset charset) {
      CSVFormat format = exportFormat(matrix, buildFormat().toCSVFormat())
      writeFile(matrix, out, charset, format, withHeaderValue)
    }

    /**
     * Writes CSV data to a Path using the specified character encoding.
     *
     * @param path the path to write to
     * @param charset the character encoding to use
     * @throws IOException if output fails; Java callers may catch Exception
     */
    void to(Path path, Charset charset) {
      to(path.toFile(), charset)
    }

    /**
     * Writes CSV data to a Writer. The writer is flushed before this method returns,
     * and the caller remains responsible for closing it.
     *
     * @param writer the Writer to write to
     * @throws IOException if output fails; Java callers may catch Exception
     */
    void to(Writer writer) {
      printRecords(matrix, writer, exportFormat(matrix, buildFormat().toCSVFormat()), withHeaderValue)
    }

    /**
     * Writes CSV data to a PrintWriter. The writer is flushed before this method returns,
     * and the caller remains responsible for closing it.
     *
     * @param printWriter the PrintWriter to write to
     * @throws IOException if the writer reports an I/O error, possibly from an earlier operation
     */
    void to(PrintWriter printWriter) {
      to((Writer) printWriter)
    }

    /**
     * Writes CSV data to a file specified by path string.
     *
     * @param filePath the file path to write to
     * @throws IOException if output fails; Java callers may catch Exception
     */
    void toFile(String filePath) {
      to(new File(filePath))
    }

    /**
     * Writes CSV data to a String.
     *
     * @return String containing the CSV data
     * @throws IOException if output fails; Java callers may catch Exception
     */
    String asString() {
      StringWriter stringWriter = new StringWriter()
      to(stringWriter)
      stringWriter.toString()
    }

    private CsvFormat buildFormat() {
      CsvFormat.builder()
          .delimiter(delimiter)
          .quoteCharacter(quoteCharacter)
          .escapeCharacter(escapeCharacter)
          .nullString(nullString)
          .recordSeparator(recordSeparator)
          .quoteMode(quoteMode)
          .trim(trimValue)
          .allowMissingColumnNames(allowMissingColumnNames)
          .build()
    }

    private WriteBuilder applyFormat(CsvFormat format) {
      delimiter = format.delimiter
      quoteCharacter = format.quoteCharacter
      escapeCharacter = format.escapeCharacter
      nullString = format.nullString
      recordSeparator = format.recordSeparator
      quoteMode = format.quoteMode
      trimValue = format.trim
      allowMissingColumnNames = format.allowMissingColumnNames
      this
    }
  }
}
