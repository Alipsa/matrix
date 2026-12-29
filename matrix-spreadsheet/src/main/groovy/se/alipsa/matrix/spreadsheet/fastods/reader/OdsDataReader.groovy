package se.alipsa.matrix.spreadsheet.fastods.reader

import static se.alipsa.matrix.spreadsheet.fastods.OdsXmlUtil.OPENDOCUMENT_MIMETYPE

import se.alipsa.matrix.spreadsheet.fastods.FastOdsException
import se.alipsa.matrix.spreadsheet.fastods.Sheet

import java.nio.charset.StandardCharsets

/**
 * Base class for reading sheet data from ODS files.
 */
abstract class OdsDataReader {

  protected static final String ENTRY_CONTENT_XML = 'content.xml'
  protected static final String ENTRY_MIMETYPE = 'mimetype'
  private static final String NO_CONTENT_XML = 'No content.xml found in the ODS file'

  /**
   * Create the default ODS data reader implementation.
   *
   * @return a stream-based ODS data reader
   */
  static OdsDataReader create() {
    new OdsStreamDataReader()
  }

  Sheet readOds(InputStream is, Object sheet, Integer startRow, Integer endRow, Integer startCol, Integer endCol) {
    try (Uncompressor unc = new Uncompressor(is)) {
      String entry = unc.nextFile()
      while (entry != null) {
        if (entry == ENTRY_CONTENT_XML) {
          return processContent(unc.inputStream, sheet, startRow, endRow, startCol, endCol)
        } else if (entry == ENTRY_MIMETYPE) {
          checkMimeType(unc)
        }
        entry = unc.nextFile()
      }
    }
    throw new FastOdsException(NO_CONTENT_XML)
  }

  private static void checkMimeType(Uncompressor uncompressor) throws IOException {
    byte[] expected = OPENDOCUMENT_MIMETYPE.getBytes(StandardCharsets.US_ASCII)
    byte[] buff = uncompressor.getInputStream().readNBytes(expected.length)
    String mimetype = new String(buff, StandardCharsets.US_ASCII)
    if (mimetype != OPENDOCUMENT_MIMETYPE) {
      throw new NotAnOdsException("This file doesn't look like an ODS file. Mimetype: $mimetype")
    }
  }

  abstract Sheet processContent(InputStream is, Object sheet, Integer startRow, Integer endRow, Integer startCol, Integer endCol)

  /**
   * Find the 1-indexed logical row number of the last row with any content in any column,
   * without materializing rows in memory.
   *
   * @param is the ODS file stream
   * @param sheet the sheet name or 1-indexed sheet number
   * @return the last content row number, or 0 when the sheet has no content
   */
  int readLastRow(InputStream is, Object sheet) {
    try (Uncompressor unc = new Uncompressor(is)) {
      String entry = unc.nextFile()
      while (entry != null) {
        if (entry == ENTRY_CONTENT_XML) {
          return processLastRow(unc.inputStream, sheet)
        } else if (entry == ENTRY_MIMETYPE) {
          checkMimeType(unc)
        }
        entry = unc.nextFile()
      }
    }
    throw new FastOdsException(NO_CONTENT_XML)
  }

  /**
   * Counting-only implementation of {@link #readLastRow}. The default implementation
   * delegates to {@link #processContent} so existing custom subclasses that only implement
   * {@code processContent} keep working; {@link OdsStreamDataReader} overrides it with a
   * non-materializing scan. Subclasses may override for a more memory-efficient scan.
   *
   * @param is the content.xml stream
   * @param sheet the sheet name or 1-indexed sheet number
   * @return the last content row number, or 0 when the sheet has no content
   */
  protected int processLastRow(InputStream is, Object sheet) {
    Sheet parsed = processContent(is, sheet, 1, Integer.MAX_VALUE, 1, Integer.MAX_VALUE)
    return parsed == null ? 0 : parsed.size()
  }

}
