package test.alipsa.matrix.gsheets

import static org.junit.jupiter.api.Assertions.*
import static se.alipsa.matrix.core.ListConverter.toLocalDates
import static se.alipsa.matrix.gsheets.GsUtil.*

import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.gsheets.GsAuthenticator
import se.alipsa.matrix.gsheets.GsConverter
import se.alipsa.matrix.gsheets.GsExporter
import se.alipsa.matrix.gsheets.GsUtil
import se.alipsa.matrix.gsheets.preflight.ExternalAuthRequirements

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.LongAccumulator
import java.util.concurrent.atomic.LongAdder

class GsUtilTest {

  @Test
  void testColumnCountForRange() {
    def range = 'Arkiv!B2:H100'
    def columns = columnCountForRange(range)
    //println "The number of columns in the range is: ${columns}"
    assertEquals(7, columns)

    // Example with a single-letter range
    def simpleRange = 'C:F'
    def simpleColumns = columnCountForRange(simpleRange)
    //println "The number of columns in the simple range is: ${simpleColumns}"
    assertEquals(4, simpleColumns)

    // Example with a multi-letter range
    def multiRange = 'A1:AB10'
    def multiColumns = columnCountForRange(multiRange)
    //println "The number of columns in the multi-letter range is: ${multiColumns}"
    assertEquals(28, multiColumns)

    range = "'Amorteringsfrihet '!A1:L16"
    columns = columnCountForRange(range)
    //println "The number of columns in the range is: ${columns}"
    assertEquals(12, columns)

    assertEquals(1, columnCountForRange('A1'))
    assertEquals(1, columnCountForRange('Sheet1!A1'))
    assertEquals(4, columnCountForRange('a1:d10'))
    assertEquals(2, columnCountForRange('Sheet1!b2:c2'))
    assertEquals(4, columnCountForRange('A:D'))
    assertEquals(4, columnCountForRange('A1:D'))
    assertEquals(2, columnCountForRange("'Q!A'!A1:B2"))
  }

  @Test
  @Tag('external')
  void testGetSheetNames() {
    GsAuthenticator.authenticate(ExternalAuthRequirements.scopes())
    // Create a test spreadsheet with multiple sheets
    def empData = Matrix.builder()
        .matrixName('Employee Data')
        .data(
            emp_id: 1..3,
            emp_name: ['Alice', 'Bob', 'Charlie'],
            salary: [50000, 60000, 70000],
            start_date: toLocalDates('2020-01-01', '2021-02-15', '2022-03-20')
        )
        .types([Integer, String, BigDecimal, LocalDate])
        .build()

    // Export creates spreadsheet with sheet named after matrix
    String spreadsheetId = GsExporter.exportSheet(empData)

    try {
      // Get sheet names from the spreadsheet
      List<String> sheetNames = getSheetNames(spreadsheetId)

      // Verify the method returns a list with at least one sheet
      assertNotNull(sheetNames, 'Sheet names list should not be null')
      assertFalse(sheetNames.isEmpty(), 'Sheet names list should not be empty')

      // Verify the first sheet name matches the exported data
      assertTrue(sheetNames.contains('Employee Data'),
          "Sheet names should contain 'Employee Data', got: ${sheetNames}")

      //println "Retrieved sheet names: ${sheetNames}"
    } finally {
      // Clean up
      deleteSheet(spreadsheetId)
    }
  }

  @Test
  @Tag('external')
  void testGetSheetNamesWithMultipleSheets() {
    GsAuthenticator.authenticate(ExternalAuthRequirements.scopes())
    // This test verifies getSheetNames works with spreadsheets containing multiple sheets
    // Note: Currently GsExporter creates one sheet per export
    // This test creates a spreadsheet and verifies at least one sheet is returned

    def testData = Matrix.builder()
        .matrixName('Test Sheet')
        .data(
            id: [1, 2, 3],
            value: ['A', 'B', 'C']
        )
        .types([Integer, String])
        .build()

    String spreadsheetId = GsExporter.exportSheet(testData)

    try {
      List<String> sheetNames = getSheetNames(spreadsheetId)

      // Verify basic functionality
      assertNotNull(sheetNames)
      assertTrue(sheetNames.size() >= 1, 'Should have at least one sheet')
      assertTrue(sheetNames.contains('Test Sheet'))

      //println "Spreadsheet contains sheets: ${sheetNames.join(', ')}"
    } finally {
      deleteSheet(spreadsheetId)
    }
  }

  // Error case tests
  @Test
  void testColumnCountForRangeWithNull() {
    assertThrows(IllegalArgumentException, () -> columnCountForRange(null))
  }

  @Test
  void testColumnCountForRangeWithEmpty() {
    assertThrows(IllegalArgumentException, () -> columnCountForRange(''))
    assertThrows(IllegalArgumentException, () -> columnCountForRange('  '))
  }

  @Test
  void testColumnCountForRangeWithInvalidFormat() {
    // Missing row number
    assertThrows(IllegalArgumentException, () -> columnCountForRange('A'))
    assertThrows(IllegalArgumentException, () -> columnCountForRange('Sheet1!A'))

    // Invalid format - too many colons
    assertThrows(IllegalArgumentException, () -> columnCountForRange('A1:B2:C3'))
    // Trailing/leading colons leave an empty endpoint
    assertThrows(IllegalArgumentException, () -> columnCountForRange('A1:'))
    assertThrows(IllegalArgumentException, () -> columnCountForRange(':A1'))
    ['Sheet1!1:5', 'A:1', 'A1:Bgarbage', 'A1:D10 junk', 'A1B:C2'].each { String range ->
      IllegalArgumentException exception = assertThrows(IllegalArgumentException, () -> columnCountForRange(range))
      assertTrue(exception.message.contains('Invalid range format'))
    }
  }

  @Test
  void testValidateRangeUsesFullA1Validation() {
    validateRange('a1:d10')
    validateRange("'My Sheet'!A1")
    assertThrows(IllegalArgumentException, () -> validateRange('hello B2 world'))
    assertThrows(IllegalArgumentException, () -> validateRange('Sheet1'))
    assertThrows(IllegalArgumentException, () -> validateRange('Sheet1!1:5'))
    assertThrows(IllegalArgumentException, () -> validateRange('A1:'))
  }

  @Test
  void testValidateWriteRangePermitsRowOnlyRanges() {
    // everything validateRange accepts
    validateWriteRange('a1:d10')
    validateWriteRange("'My Sheet'!A1")
    validateWriteRange('A:D')
    // row-only ranges are valid write targets
    validateWriteRange('Sheet1!1:5')
    validateWriteRange('1:5')
    validateWriteRange('Sheet1!3:3')
    // but malformed input and bare sheet names are still rejected
    assertThrows(IllegalArgumentException, () -> validateWriteRange('hello B2 world'))
    assertThrows(IllegalArgumentException, () -> validateWriteRange('Sheet1'))
    assertThrows(IllegalArgumentException, () -> validateWriteRange('Sheet1!3'))
    assertThrows(IllegalArgumentException, () -> validateWriteRange('A1:'))
    assertThrows(IllegalArgumentException, () -> validateWriteRange('A:1'))
    assertThrows(IllegalArgumentException, () -> validateWriteRange('A1:B2:C3'))
  }

  @Test
  void testSplitSheetAndCellsHonorsQuotedBangCharacters() {
    assertArrayEquals([null, 'A1:B2'] as String[], splitSheetAndCells('A1:B2'))
    assertArrayEquals(['Sheet1', 'A1'] as String[], splitSheetAndCells('Sheet1!A1'))
    assertArrayEquals(["'Q!A'", 'A1:B2'] as String[], splitSheetAndCells("'Q!A'!A1:B2"))
    assertArrayEquals(["'It''s!here'", 'A1'] as String[], splitSheetAndCells("'It''s!here'!A1"))
    assertThrows(IllegalArgumentException, () -> splitSheetAndCells("'unterminated!A1"))
  }

  @Test
  void testAsColumnNumberWithNull() {
    assertThrows(IllegalArgumentException, () -> asColumnNumber(null))
  }

  @Test
  void testAsColumnNumberWithEmpty() {
    assertThrows(IllegalArgumentException, () -> asColumnNumber(''))
    assertThrows(IllegalArgumentException, () -> asColumnNumber('  '))
  }

  @Test
  void testAsColumnNumberWithInvalidCharacters() {
    assertThrows(IllegalArgumentException, () -> asColumnNumber('A1'))
    assertThrows(IllegalArgumentException, () -> asColumnNumber('123'))
    assertThrows(IllegalArgumentException, () -> asColumnNumber('A-B'))
    assertThrows(IllegalArgumentException, () -> asColumnNumber('A$B'))
  }

  @Test
  void testDeleteSheetWithNull() {
    assertThrows(IllegalArgumentException, () -> deleteSheet(null))
  }

  @Test
  void testDeleteSheetWithEmpty() {
    assertThrows(IllegalArgumentException, () -> deleteSheet(''))
    assertThrows(IllegalArgumentException, () -> deleteSheet('  '))
  }

  @Test
  void testGetSheetNamesWithNull() {
    assertThrows(IllegalArgumentException, () -> getSheetNames(null))
  }

  @Test
  void testGetSheetNamesWithEmpty() {
    assertThrows(IllegalArgumentException, () -> getSheetNames(''))
    assertThrows(IllegalArgumentException, () -> getSheetNames('  '))
  }

  @Test
  void testSanitizeSheetNameRemovesInvalidCharacters() {
    // Google Sheets doesn't allow: : \ / ? * [ ]
    assertEquals('My Sheet Name', GsUtil.sanitizeSheetName('My:Sheet\\Name'))
    assertEquals('Data Report', GsUtil.sanitizeSheetName('Data/Report'))
    assertEquals('Query Results', GsUtil.sanitizeSheetName('Query?Results'))
    assertEquals('Array   Data', GsUtil.sanitizeSheetName('Array[*]Data'))  // [*] becomes 2 spaces
  }

  @Test
  void testSanitizeSheetNameTruncatesLongNames() {
    // Names longer than 100 characters should be truncated
    String longName = 'A' * 150
    String result = GsUtil.sanitizeSheetName(longName)
    assertEquals(100, result.length())
  }

  @Test
  void testSanitizeSheetNameHandlesEmptyString() {
    assertEquals('Sheet1', GsUtil.sanitizeSheetName(''))
    assertEquals('Sheet1', GsUtil.sanitizeSheetName('   '))
    assertEquals('Sheet1', GsUtil.sanitizeSheetName(null))
  }

  @Test
  void testSanitizeSheetNameHandlesOnlyInvalidCharacters() {
    // If the result would be empty after removing invalid chars, use 'Sheet1'
    assertEquals('Sheet1', GsUtil.sanitizeSheetName(':\\/?*[]'))
    assertEquals('Sheet1', GsUtil.sanitizeSheetName('///'))
  }

  @Test
  void testSanitizeSheetNamePreservesValidCharacters() {
    assertEquals('Employee Data 2024', GsUtil.sanitizeSheetName('Employee Data 2024'))
    assertEquals('Sales_Q1', GsUtil.sanitizeSheetName('Sales_Q1'))
    assertEquals('Report-Final', GsUtil.sanitizeSheetName('Report-Final'))
  }

  @Test
  void testQuoteSheetNamePlainName() {
    assertEquals("'Sheet1'", GsUtil.quoteSheetName('Sheet1'))
  }

  @Test
  void testQuoteSheetNameWithSpace() {
    assertEquals("'Employee Data'", GsUtil.quoteSheetName('Employee Data'))
  }

  @Test
  void testQuoteSheetNameWithEmbeddedQuote() {
    // Google requires embedded single quotes to be doubled
    assertEquals("'It''s a sheet'", GsUtil.quoteSheetName("It's a sheet"))
  }

  @Test
  void testToCellWithNull() {
    // Test null handling with convertNullsToEmptyString
    assertEquals('', GsUtil.toCell(null, true, false))
    assertNull(GsUtil.toCell(null, false, false))
  }

  @Test
  void testToCellWithNumbers() {
    assertEquals(42, GsUtil.toCell(42, true, false))
    assertEquals(3.14, GsUtil.toCell(3.14, true, false))
    assertEquals(123.45, GsUtil.toCell(123.45, true, false))
  }

  @Test
  void testToCellRejectsDecimalsChangedByDoubleConversion() {
    [1E-400, -1E-400, 1.23456789012345E-310, -1.23456789012345E-310,
     1.23456789012345678, -1.23456789012345678, 1E309 + 0.1].each { value ->
      def failure = assertThrows(IllegalArgumentException) { GsUtil.toCell(value, true, false) }
      assertTrue(failure.message.contains('cannot round-trip'))
      assertTrue(failure.message.contains('String'))
    }
    BigDecimal inexact = 1.23456789012345678
    assertThrows(IllegalArgumentException) { GsUtil.toCell(inexact.setScale(38), true, false) }
  }

  @Test
  void testToCellPreservesDecimalsWithExactShortestDoubleRoundTrip() {
    [123.450000000000000000, 0.5000000000000000, 1.2345678901234567,
     123456789012345.6, 1E-20, BigDecimal.valueOf(Double.MIN_NORMAL),
     BigDecimal.ZERO.setScale(38)].each { value ->
      Object actual = GsUtil.toCell(value, true, false)
      assertSame(value, actual)
      assertEquals(value.scale(), actual.scale())
    }
  }

  @Test
  void testToCellWithCompactLargeIntegerBigDecimalThrows() {
    // Precision alone is not enough: exponent notation can keep significant digits low
    // while the integer value is still outside double's exact integer range.
    BigDecimal tooLarge = new BigDecimal('999999999999999E10')
    assertEquals(15, tooLarge.precision())
    assertThrows(IllegalArgumentException, () -> GsUtil.toCell(tooLarge, true, false))
  }

  @Test
  void testToCellWithBoundaryPrecisionBigDecimalPasses() {
    // Exactly 15 significant digits is still safe
    BigDecimal boundary = new BigDecimal('123456789012345')
    assertEquals(boundary, GsUtil.toCell(boundary, true, false))
  }

  @Test
  void testToCellWithExactMaxDoubleIntegerBigDecimalPasses() {
    BigDecimal maxExactInteger = new BigDecimal('9007199254740992')
    assertEquals(maxExactInteger, GsUtil.toCell(maxExactInteger, true, false))
  }

  @Test
  void testToCellWithFirstUnsafeDoubleIntegerBigDecimalThrows() {
    BigDecimal firstUnsafeInteger = new BigDecimal('9007199254740993')
    assertThrows(IllegalArgumentException, () -> GsUtil.toCell(firstUnsafeInteger, true, false))
  }

  @Test
  void testToCellRejectsUnsafeIntegralNumbersAndUnwrapsAtomics() {
    assertEquals(2L ** 53, GsUtil.toCell(2L ** 53, true, false))
    assertThrows(IllegalArgumentException, () -> GsUtil.toCell((2L ** 53) + 1L, true, false))
    assertThrows(IllegalArgumentException, () -> GsUtil.toCell(BigInteger.ONE.shiftLeft(60), true, false))
    assertThrows(IllegalArgumentException, () -> GsUtil.toCell(Long.MIN_VALUE, true, false))

    [new AtomicLong(1L << 60), longAdder(1L << 60), longAccumulator(1L << 60)].each { value ->
      assertThrows(IllegalArgumentException, () -> GsUtil.toCell(value, true, false))
    }
    [new AtomicLong(42L), longAdder(42L), longAccumulator(42L)].each { value ->
      Object result = GsUtil.toCell(value, true, false)
      assertEquals(42L, result)
      assertTrue(result instanceof Long)
    }
  }

  private static LongAdder longAdder(long value) {
    LongAdder adder = new LongAdder()
    adder.add(value)
    adder
  }

  private static LongAccumulator longAccumulator(long value) {
    LongAccumulator accumulator = new LongAccumulator(Long::sum, 0L)
    accumulator.accumulate(value)
    accumulator
  }

  @Test
  void testToCellWithBoolean() {
    assertEquals(true, GsUtil.toCell(true, true, false))
    assertEquals(false, GsUtil.toCell(false, true, false))
  }

  @Test
  void testToCellWithString() {
    assertEquals('Hello, World!', GsUtil.toCell('Hello, World!', true, false))
    assertEquals('Test', GsUtil.toCell('Test', false, false))
  }

  @Test
  void testToCellWithLocalDateAsString() {
    def date = LocalDate.parse('2024-06-24')
    // Without date conversion, should return ISO string
    assertEquals('2024-06-24', GsUtil.toCell(date, true, false))
  }

  @Test
  void testToCellWithLocalDateAsSerial() {
    def date = LocalDate.parse('2024-06-24')
    // With date conversion, should return serial number
    def result = GsUtil.toCell(date, true, true)
    assertEquals(GsConverter.asSerial(date), result)
  }

  @Test
  void testToCellWithLocalDateTimeAsString() {
    def dateTime = LocalDateTime.parse('2022-01-14T12:33:20')
    // Without date conversion, should return ISO string
    assertEquals('2022-01-14T12:33:20', GsUtil.toCell(dateTime, true, false))
  }

  @Test
  void testToCellWithLocalDateTimeAsSerial() {
    def dateTime = LocalDateTime.parse('2022-01-14T12:33:20')
    // With date conversion, should return serial number
    def result = GsUtil.toCell(dateTime, true, true)
    assertEquals(GsConverter.asSerial(dateTime), result)
  }

  @Test
  void testToCellWithLocalTimeAsString() {
    def time = LocalTime.parse('18:25:44')
    // Without date conversion, should return ISO string
    assertEquals('18:25:44', GsUtil.toCell(time, true, false))
  }

  @Test
  void testToCellWithLocalTimeAsSerial() {
    def time = LocalTime.parse('18:25:44')
    // With date conversion, should return serial number
    def result = GsUtil.toCell(time, true, true)
    assertEquals(GsConverter.asSerial(time), result)
  }

  @Test
  void testToCellWithDateAsSerial() {
    def date = Date.from(LocalDateTime.parse('2022-01-14T12:33:20').atZone(java.time.ZoneId.systemDefault()).toInstant())
    // With date conversion, should return serial number
    def result = GsUtil.toCell(date, true, true)
    assertNotNull(result)
    assertTrue(result instanceof BigDecimal)
  }

  @Test
  void testAsColumnNumberValidInputs() {
    // Test valid column names
    assertEquals(1, asColumnNumber('A'))
    assertEquals(26, asColumnNumber('Z'))
    assertEquals(27, asColumnNumber('AA'))
    assertEquals(702, asColumnNumber('ZZ'))
    assertEquals(703, asColumnNumber('AAA'))

    // Test lowercase is converted to uppercase
    assertEquals(1, asColumnNumber('a'))
    assertEquals(26, asColumnNumber('z'))
    assertEquals(27, asColumnNumber('aa'))
  }

}
