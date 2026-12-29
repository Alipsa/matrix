package se.alipsa.matrix.spreadsheet

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.regex.Pattern

/**
 * Common spreadsheet utilities
 */
class SpreadsheetUtil {

   public static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern('yyyy-MM-dd HH:mm:ss.SSS')

   /**
    * Legacy name for {@link #DATE_TIME_FORMATTER}.
    *
    * @deprecated Use {@link #DATE_TIME_FORMATTER}.
    */
   @Deprecated
   @SuppressWarnings('FieldName')
   public static final DateTimeFormatter dateTimeFormatter = DATE_TIME_FORMATTER

   private static final int RADIX = 26
   private static final int MAX_SHEET_NAME_LENGTH = 31

   private SpreadsheetUtil() {
      // prevent instantiation
   }

   /**
    * Convert a column name to its equivalent index
    * @param name the column name to convert e.g. "A"
    * @return the column number (1 indexed) corresponding to the name (A == 1, N == 14 etc.)
    */
   static int asColumnNumber(String name) {
      if (name == null) {
         return 0
      }
      String colName = name.toUpperCase()
      int number = 0
      for (int i = 0; i < colName.length(); i++) {
         number = number * RADIX + ((int) colName.charAt(i) - (int) ('A' as char)) + 1
      }
      return number
   }

   /**
    * Convert a column number to its equivalent name
    * @param number the 1 indexed number to convert
    * @return the corresponding name of the index (1 == A, 14 == N etc.)
    */
   static String asColumnName(int number) {
      StringBuilder sb = new StringBuilder()
      while (number > 0) {
         number--
         sb.append(('A' as char + (number % RADIX)) as char)
         number = (number / RADIX) as int
      }
      sb.reverse().toString()
   }

   static String createValidSheetName(String suggestion) {
      return createSafeSheetName(suggestion)
   }

   /**
    * Create unique sheet names from a list, handling collision after sanitization.
    * If two names become identical after sanitization (e.g., "A/B" and "A?B" both become "A B"),
    * numeric suffixes are appended to ensure uniqueness. Names are compared case-insensitively,
    * as Excel and LibreOffice do. Every truncation is surrogate-safe, and the apostrophe
    * boundary rule is reapplied after truncation used to reserve suffix room.
    *
    * @param names the proposed sheet names
    * @return list of unique sanitized sheet names in the same order
    */
   static List<String> createUniqueSheetNames(List<String> names) {
      List<String> result = []
      Set<String> usedNames = [] as Set
      for (String name : names) {
         String safeName = createValidSheetName(name)
         String uniqueName = safeName
         int suffix = 1
         while (usedNames.contains(uniqueName.toLowerCase(Locale.ROOT))) {
            String suffixText = String.valueOf(suffix)
            // Reserve room for the suffix within the limit, without splitting a surrogate pair
            String candidate = truncateSheetName(safeName, MAX_SHEET_NAME_LENGTH - suffixText.length()) + suffixText
            uniqueName = repairSheetNameBoundary(candidate)
            suffix++
         }
         usedNames.add(uniqueName.toLowerCase(Locale.ROOT))
         result.add(uniqueName)
      }
      result
   }

   static List<String> createColumnNames(int startCol, int endCol) {
      createColumnNames(endCol - startCol + 1)
   }

   static List<String> createColumnNames(int nCols) {
      List<String> header = []
      for (int i = 1; i <= nCols; i++) {
         header.add("c$i".toString())
      }
      header
   }

   /**
    * Normalize a header row to the requested selection width: missing or blank names
    * are replaced with relative generated names ({@code c1}, {@code c2}, ... numbered
    * from the first selected column) and all names are made unique. Explicit non-blank
    * header names are never renamed: generated names and duplicate suffixes skip names
    * that a real header already uses.
    *
    * @param header the explicit header names read from the sheet, may be null and may contain nulls
    * @param width the number of columns in the selected range
    * @return unique column names of size {@code width}
    */
   static List<String> normalizeHeaderNames(List<String> header, int width) {
      Set<String> reserved = new LinkedHashSet<>()
      if (header != null) {
         for (String name : header) {
            if (name != null && !name.isBlank()) {
               reserved.add(name)
            }
         }
      }
      Set<String> used = new LinkedHashSet<>()
      List<String> result = []
      for (int i = 0; i < width; i++) {
         String name = header != null && i < header.size() ? header.get(i) : null
         if (name == null || name.isBlank()) {
            int candidateIndex = i + 1
            String candidate = "c${candidateIndex}"
            while (reserved.contains(candidate) || used.contains(candidate)) {
               candidateIndex++
               candidate = "c${candidateIndex}"
            }
            used.add(candidate)
            result.add(candidate)
         } else {
            String uniqueName = name
            int suffix = 1
            while (used.contains(uniqueName) || (uniqueName != name && reserved.contains(uniqueName))) {
               uniqueName = "$name$suffix".toString()
               suffix++
            }
            used.add(uniqueName)
            result.add(uniqueName)
         }
      }
      result
   }

   /**
    * Make column names unique by appending a numeric suffix to later duplicates.
    *
    * @param names proposed column names
    * @return unique column names in their original order
    */
   static List<String> createUniqueColumnNames(List<String> names) {
      List<String> result = []
      Set<String> usedNames = [] as Set
      names.each { String name ->
         String uniqueName = name
         int suffix = 1
         while (usedNames.contains(uniqueName)) {
            uniqueName = "$name$suffix".toString()
            suffix++
         }
         usedNames.add(uniqueName)
         result.add(uniqueName)
      }
      result
   }

   /**
    * Convert a date, including SQL date/time subclasses, to a local date-time in the system default zone.
    *
    * @param date the date to convert, may be null
    * @return the local date-time or null
    */
   static LocalDateTime toLocalDateTime(Date date) {
      if (date == null) {
         return null
      }
      Instant.ofEpochMilli(date.time).atZone(ZoneId.systemDefault()).toLocalDateTime()
   }

   /**
    * @deprecated Use {@link #rejectLegacyXls(File)} instead. Will be removed in v3.0.
    */
   @Deprecated
   static void ensureXlsx(File file) {
      rejectLegacyXls(file)
   }

   /**
    * @deprecated Use {@link #rejectLegacyXls(String)} instead. Will be removed in v3.0.
    */
   @Deprecated
   static void ensureXlsx(String fileName) {
      rejectLegacyXls(fileName)
   }

   /**
    * Reject legacy .xls Excel files; only .xlsx is supported.
    *
    * @param file the file to validate
    */
   static void rejectLegacyXls(File file) {
      if (file == null) {
         return
      }
      rejectLegacyXls(file.getName())
   }

   /**
    * Reject legacy .xls Excel files; only .xlsx is supported.
    *
    * @param fileName the file name or path to validate
    */
   static void rejectLegacyXls(String fileName) {
      if (fileName != null && fileName.toLowerCase().endsWith('.xls')) {
         throw new IllegalArgumentException('Unsupported Excel format .xls. Only .xlsx is supported.')
      }
   }

   /**
    * Parse a cell reference like "B3" into row and column numbers (1-indexed).
    *
    * @param position the cell reference to parse
    * @return the parsed cell position
    */
   static CellPosition parseCellPosition(String position) {
      if (position == null) {
         throw new IllegalArgumentException('Start position cannot be null')
      }
      String trimmed = position.trim()
      Pattern pattern = ~/^([A-Z]+)(\d+)$/
      def matcher = pattern.matcher(trimmed.toUpperCase())
      if (!matcher.matches()) {
         throw new IllegalArgumentException("Invalid start position '${position}', expected format like 'A1' or 'B3'")
      }
      int column = asColumnNumber(matcher.group(1))
      int row = Integer.parseInt(matcher.group(2))
      if (row < 1 || column < 1) {
         throw new IllegalArgumentException("Invalid start position '${position}', row and column must be >= 1")
      }
      return new CellPosition(row, column)
   }

   /**
    * Represents a parsed cell position (1-indexed).
    */
   static class CellPosition {

      final int row
      final int column

      CellPosition(int row, int column) {
         this.row = row
         this.column = column
      }

   }

   /**
    * Normalize a sheet name proposal for storage in a workbook, in this order:
    * <ol>
    *   <li>Drop every XML 1.0-forbidden character (control characters other than
    *   tab, newline and carriage return, plus U+FFFE/U+FFFF)</li>
    *   <li>Replace characters disallowed in sheet names ({@code : / \ ? * ] [}) with a space</li>
    *   <li>Use {@code empty} when nothing remains (whitespace-only names are kept)</li>
    *   <li>Truncate to 31 UTF-16 code units without splitting a surrogate pair</li>
    *   <li>Replace a first or last apostrophe with a space</li>
    * </ol>
    *
    * @param nameProposal the proposed name, may be null
    * @return the normalized name
    */
   private static String createSafeSheetName(final String nameProposal) {
      if (nameProposal == null) {
         return 'null'
      }
      final StringBuilder result = new StringBuilder(dropForbiddenXmlChars(nameProposal))
      for (int i = 0; i < result.length(); i++) {
         switch (result.charAt(i)) {
            case ':', '/', '\\', '?', '*', ']', '[' -> result.setCharAt(i, ' ' as char)
            default -> {}
         }
      }
      if (result.length() == 0) {
         return 'empty'
      }
      repairSheetNameBoundary(truncateSheetName(result.toString(), MAX_SHEET_NAME_LENGTH))
   }

   /**
    * Replace a first or last apostrophe with a space so the final stored name never
    * has an apostrophe at either end, whether exposed by control removal or truncation.
    */
   private static String repairSheetNameBoundary(String name) {
      StringBuilder result = new StringBuilder(name)
      int last = result.length() - 1
      if (result.charAt(0) == ('\'' as char)) {
         result.setCharAt(0, ' ' as char)
      }
      if (last > 0 && result.charAt(last) == ('\'' as char)) {
         result.setCharAt(last, ' ' as char)
      }
      result.toString()
   }

   /**
    * Truncate to at most {@code maxCodeUnits} UTF-16 code units without splitting
    * a surrogate pair: when the cut point falls just after a high surrogate, step back
    * so the pair is either complete or absent. A low surrogate at the cut point means
    * its high surrogate partner is kept, so the pair stays complete.
    */
   private static String truncateSheetName(String name, int maxCodeUnits) {
      if (name.length() <= maxCodeUnits) {
         return name
      }
      int end = maxCodeUnits
      if (end > 0 && Character.isHighSurrogate(name.charAt(end - 1))) {
         end--
      }
      name.substring(0, end)
   }

   /**
    * Drop every XML 1.0-forbidden character from the given text: control characters other
    * than tab, newline and carriage return, U+FFFE/U+FFFF, and unpaired UTF-16 surrogates
    * (a lone surrogate half is not a valid XML character). Complete surrogate pairs
    * (supplementary characters such as emoji) are kept.
    *
    * @param text the text to clean, may be null
    * @return the cleaned text, or null when the input was null
    */
   static String dropForbiddenXmlChars(String text) {
      if (text == null) {
         return null
      }
      boolean clean = true
      for (int i = 0; i < text.length(); i++) {
         char ch = text.charAt(i)
         if (isForbiddenXmlChar(ch) || Character.isSurrogate(ch)) {
            clean = false
            break
         }
      }
      if (clean) {
         return text
      }
      StringBuilder sb = new StringBuilder(text.length())
      int i = 0
      while (i < text.length()) {
         char ch = text.charAt(i)
         if (Character.isHighSurrogate(ch)) {
            if (i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
               sb.append(ch).append(text.charAt(i + 1))
               i++
               i++
            } else {
               i++ // unpaired high surrogate: drop
            }
            continue
         }
         if (Character.isLowSurrogate(ch)) {
            i++ // unpaired low surrogate: drop
            continue
         }
         if (!isForbiddenXmlChar(ch)) {
            sb.append(ch)
         }
         i++
      }
      sb.toString()
   }

   private static boolean isForbiddenXmlChar(char ch) {
      (ch < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') || ch == '\uFFFE' || ch == '\uFFFF'
   }

}
