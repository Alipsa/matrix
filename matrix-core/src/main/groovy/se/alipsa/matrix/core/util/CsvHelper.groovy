package se.alipsa.matrix.core.util

import static se.alipsa.matrix.core.util.ClassUtils.primitiveWrapper

import se.alipsa.matrix.core.ValueConverter

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Internal helper for CSV formatting operations.
 */
class CsvHelper {

  private static final String LF = '\n'
  private static final int PRESERVE_EMPTY_FIELDS = -1
  private static final Logger log = Logger.getLogger(CsvHelper)

  /**
   * Splits CSV records without splitting quoted cells. Comment lines ignore quotes.
   * Unclosed quoted records recover to physical lines with a warning.
   * @param content CSV text
   * @param delimiter field separator
   * @param rowDelimiter record separator
   * @param quoteString quote token; null/empty disables quoting
   * @param lineComment comment prefix; null/empty disables comments
   * @return records retaining field quotes
   */
  static List<String> splitRecords(String content, String delimiter, String rowDelimiter,
                                   String quoteString, String lineComment) {
    scan(content, rowDelimiter, delimiter, quoteString, lineComment, true)
  }

  /**
   * Splits fields with field-start quotes, doubled escapes and literal mid-field quotes.
   * @param line one logical record
   * @param delimiter field separator
   * @param quoteString quote token; null/empty disables quoting
   * @return unquoted fields; an unclosed quote logs a warning
   */
  static List<String> splitFields(String line, String delimiter, String quoteString) {
    scan(line, delimiter, delimiter, quoteString, null, false)
  }

  private static List<String> scan(String text, String separator, String delimiter,
                                    String quote, String comment, boolean records) {
    if (!separator || !delimiter) {
      throw new IllegalArgumentException('CSV delimiters must not be empty')
    }
    if (!quote) {
      return splitUnquoted(text, separator, records)
    }
    List<String> result = []
    StringBuilder current = new StringBuilder()
    boolean inQuotes = false
    boolean fieldStart = true
    boolean commentLine = false
    boolean commentCandidate = true
    int recordStart = 0
    int i = 0
    while (i < text.length()) {
      if (records && !inQuotes && comment && commentCandidate && text.startsWith(comment, i)) {
        commentLine = true
      }
      if (!inQuotes && text.startsWith(separator, i)) {
        if (records && separator == LF && !current.isEmpty() && current.charAt(current.length() - 1) == ('\r' as char)) {
          current.setLength(current.length() - 1)
        }
        result.add(current.toString())
        current.setLength(0)
        fieldStart = true
        commentLine = false
        commentCandidate = true
        i += separator.length()
        recordStart = i
      } else if (!commentLine && text.startsWith(quote, i) && (inQuotes || fieldStart)) {
        commentCandidate = false
        int next = i + quote.length()
        if (inQuotes && text.startsWith(quote, next)) {
          current.append(quote)
          if (records) {
            current.append(quote)
          }
          i = next + quote.length()
        } else {
          inQuotes = !inQuotes
          fieldStart = false
          if (records) {
            current.append(quote)
          }
          i = next
        }
      } else if (!inQuotes && text.startsWith(delimiter, i)) {
        commentCandidate = false
        current.append(delimiter)
        fieldStart = true
        i += delimiter.length()
      } else {
        char character = text.charAt(i++)
        current.append(character)
        if (!Character.isWhitespace(character)) {
          fieldStart = false
          commentCandidate = false
        }
      }
    }
    if (inQuotes) {
      log.warn('Unclosed quote in CSV input; recovering physical lines')
      if (records) {
        result.addAll(splitUnquoted(text.substring(recordStart), separator, records))
        return result
      }
    }
    result.add(current.toString())
    result
  }

  private static List<String> splitUnquoted(String text, String separator, boolean records) {
    String pattern = records && separator == LF ? '\r?\n' : java.util.regex.Pattern.quote(separator)
    text.split(pattern, PRESERVE_EMPTY_FIELDS) as List<String>
  }

  static String buildCsvRow(List<?> values, String quoteString, String delimiter, String rowDelimiter, List<Class> types, boolean customQuoteString, String lineComment = '#') {
    StringBuilder rowBuilder = new StringBuilder()
    int max = values.size()
    for (int i = 0; i < max; i++) {
      Class type = (types != null && i < types.size()) ? types[i] : null
      rowBuilder.append(escapeCsvValue(values[i], quoteString, delimiter, rowDelimiter, type, customQuoteString, lineComment))
      if (i < max - 1) {
        rowBuilder.append(delimiter)
      }
    }
    rowBuilder.toString()
  }

  static String escapeCsvValue(Object value, String quoteString, String delimiter, String rowDelimiter, Class type, boolean customQuoteString, String lineComment = '#') {
    String stringValue = ValueConverter.asString(value) ?: ''
    if (quoteString == null || quoteString.isEmpty()) {
      return stringValue
    }

    boolean shouldQuote = false

    if (customQuoteString && type == String && stringValue && !stringValue.isBlank()) {
      shouldQuote = true
    }

    if ((lineComment && stringValue.trim().startsWith(lineComment)) || stringValue.contains(quoteString) ||
        (delimiter != null && stringValue.contains(delimiter)) ||
        (rowDelimiter != null && stringValue.contains(rowDelimiter)) ||
        stringValue.contains(LF) ||
        stringValue.contains('\r')) {
      shouldQuote = true
    }

    if (!shouldQuote) {
      return stringValue
    }
    String escaped = stringValue.replace(quoteString, quoteString + quoteString)
    "${quoteString}${escaped}${quoteString}"
  }

  static String typeLabel(Class type) {
    if (type == null) {
      return 'Object'
    }
    if (type.isPrimitive()) {
      return primitiveWrapper(type).simpleName
    }
    if (type == String || type == BigDecimal || type == BigInteger || type == Number || type == Object) {
      return type.simpleName
    }
    String pkg = type.package?.name ?: ''
    if (pkg.startsWith('java.lang') || pkg.startsWith('java.math') || pkg.startsWith('java.time') || pkg.startsWith('java.util') || pkg.startsWith('java.io') || pkg.startsWith('java.net')) {
      return type.simpleName
    }
    type.name
  }

  static String serializeMetadataValue(Object value) {
    if (value == null) {
      return ''
    }
    if (value instanceof LocalDate) {
      return value.toString()
    }
    if (value instanceof LocalDateTime) {
      return value.toString()
    }
    value.toString()
  }

}
