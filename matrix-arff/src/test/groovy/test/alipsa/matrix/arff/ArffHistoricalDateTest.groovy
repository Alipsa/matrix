package test.alipsa.matrix.arff

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.arff.ArffDateMode
import se.alipsa.matrix.arff.ArffReadOptions
import se.alipsa.matrix.arff.ArffTypeDecl
import se.alipsa.matrix.arff.ArffWriteOptions
import se.alipsa.matrix.arff.MatrixArffReader
import se.alipsa.matrix.arff.MatrixArffWriter
import se.alipsa.matrix.core.Matrix

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class ArffHistoricalDateTest {
  @TempDir Path temporary

  private static Matrix dates(List values) {
    Matrix.builder('dates').data(d: values).types(values.first().class).build()
  }

  private static Instant utc(LocalDate date) {
    date.atStartOfDay(ZoneOffset.UTC).toInstant()
  }

  @Test
  void historicalUtcFieldsAndInstantsUseTheProlepticCalendar() {
    [LocalDate.of(1, 1, 1), LocalDate.of(1500, 1, 1), LocalDate.of(1582, 10, 4),
     LocalDate.of(1582, 10, 10), LocalDate.of(1582, 10, 15), LocalDate.of(2026, 3, 18)].each { LocalDate date ->
      Instant instant = utc(date)
      [date, date.atStartOfDay(), instant, Date.from(instant), new java.sql.Date(instant.toEpochMilli()),
       java.sql.Timestamp.from(instant)].each { value ->
        String text = MatrixArffWriter.writeString(dates([value]))
        assertTrue(text.contains("'${date}T00:00:00'"), text)
        assertEquals(instant, MatrixArffReader.readString(text)[0, 'd'].toInstant())
      }
    }
  }

  @Test
  void utcBceValuesRequireAnActualEraFieldAndRoundTripWhenPresent() {
    String era = new DateFormatSymbols(Locale.ROOT).eras[GregorianCalendar.BC]
    [0: '0001-01-01', (-5): '0006-03-01'].each { int year, String expected ->
      LocalDate date = LocalDate.of(year, year == 0 ? 1 : 3, 1)
      Instant instant = utc(date)
      [date, date.atStartOfDay(), instant, Date.from(instant)].each { value ->
        Matrix matrix = dates([value])
        assertNoOutput(matrix, new ArffWriteOptions(), temporary.resolve('bce.arff'))
        String text = MatrixArffWriter.writeString(matrix, new ArffWriteOptions().dateFormat('G yyyy-MM-dd'))
        assertTrue(text.contains("'$era $expected'"), text)
        assertEquals(instant, MatrixArffReader.readString(text)[0, 'd'].toInstant())
      }
    }
  }

  @Test
  void eraDetectionHandlesQuotedLiteralsAndDoubledApostrophes() {
    Matrix matrix = dates([LocalDate.of(-5, 3, 1)])
    ["yyyy-MM-dd 'G'", "yyyy-MM-dd 'it''s G'"].each { String pattern ->
      def error = assertThrows(IllegalArgumentException) {
        MatrixArffWriter.writeString(matrix, new ArffWriteOptions().dateFormat(pattern))
      }
      assertTrue(error.message.contains('unquoted G era field'), error.message)
    }
    ["G yyyy-MM-dd 'G'", "''G yyyy-MM-dd", "'it''s 'G yyyy-MM-dd"].each { String pattern ->
      String text = MatrixArffWriter.writeString(matrix, new ArffWriteOptions().dateFormat(pattern))
      assertEquals(utc(LocalDate.of(-5, 3, 1)), MatrixArffReader.readString(text)[0, 'd'].toInstant())
    }
  }

  @Test
  void resolvedColumnAndNestedFormatsControlEraValidation() {
    LocalDate value = LocalDate.of(-5, 3, 1)
    Matrix matrix = dates([value])
    assertThrows(IllegalArgumentException) {
      MatrixArffWriter.writeString(matrix, new ArffWriteOptions().dateFormat('G yyyy-MM-dd')
          .dateFormatsByColumn([d: 'yyyy-MM-dd']))
    }
    String text = MatrixArffWriter.writeString(matrix,
        new ArffWriteOptions().dateFormatsByColumn([d: 'G yyyy-MM-dd']))
    assertEquals(utc(value), MatrixArffReader.readString(text)[0, 'd'].toInstant())
    Matrix outer = Matrix.builder('outer').data(bag: [matrix]).types(Matrix).build()
    text = MatrixArffWriter.writeString(outer, new ArffWriteOptions().dateFormat('G yyyy-MM-dd'))
    assertEquals(utc(value), MatrixArffReader.readString(text)[0, 'bag'][0, 'd'].toInstant())
    assertNoOutput(outer, new ArffWriteOptions(), temporary.resolve('nested-bce.arff'))
  }

  @Test
  void forcedDateStringsUseStrictParsingIncludingEraAndLeapRules() {
    ['0000-01-01', '-0005-03-01', '1500-02-29', '2020-01-01 trailing'].each { String value ->
      assertThrows(IllegalArgumentException) {
        MatrixArffWriter.writeString(dates([value]), new ArffWriteOptions().dateFormat('yyyy-MM-dd')
            .attributeTypesByColumn([d: ArffTypeDecl.DATE]))
      }
    }
    ['0001-01-01', '1582-10-10', '1600-02-29'].each { String value ->
      String text = MatrixArffWriter.writeString(dates([value]), new ArffWriteOptions().dateFormat('yyyy-MM-dd')
          .attributeTypesByColumn([d: ArffTypeDecl.DATE]))
      assertEquals(utc(LocalDate.parse(value)), MatrixArffReader.readString(text)[0, 'd'].toInstant())
    }
    String era = new DateFormatSymbols(Locale.ROOT).eras[GregorianCalendar.BC]
    String text = MatrixArffWriter.writeString(dates(["$era 0006-03-01"]),
        new ArffWriteOptions().dateFormat('G yyyy-MM-dd').attributeTypesByColumn([d: ArffTypeDecl.DATE]))
    assertEquals(utc(LocalDate.of(-5, 3, 1)), MatrixArffReader.readString(text)[0, 'd'].toInstant())
    assertThrows(IllegalArgumentException) {
      MatrixArffReader.readString('@relation r\n@attribute d date yyyy-MM-dd\n@data\n1500-02-29')
    }
  }

  @Test
  void unsupportedDateCellsRetainTheirValueAndConversionAdvice() {
    Matrix matrix = Matrix.builder('mixed').data(d: [new Date(0L), 5]).types(Object).build()
    ArffDateMode.values().each { ArffDateMode mode ->
      def error = assertThrows(IllegalArgumentException) {
        MatrixArffWriter.writeString(matrix, new ArffWriteOptions().dateMode(mode)
            .attributeTypesByColumn([d: ArffTypeDecl.DATE]))
      }
      assertTrue(error.message.contains("Column 'd' row 1 cannot be written as DATE: 5;"), error.message)
      assertTrue(error.message.contains('use STRING or convert the column first'), error.message)
    }
  }

  @Test
  void allTemporalConversionsAreValidatedBeforeWritingRegardlessOfModeOrEra() {
    [LocalDate.MIN, LocalDate.MAX, LocalDateTime.MIN, LocalDateTime.MAX, Instant.MIN, Instant.MAX].each { value ->
      ArffDateMode.values().each { ArffDateMode mode ->
        [null, 'G yyyy-MM-dd'].each { String pattern ->
          assertNoOutput(dates([value]), new ArffWriteOptions().dateMode(mode).dateFormat(pattern),
              temporary.resolve('range.arff'))
        }
      }
    }
    Matrix outer = Matrix.builder('outer').data(bag: [dates([LocalDate.MAX])]).types(Matrix).build()
    assertNoOutput(outer, new ArffWriteOptions().dateFormat('G yyyy-MM-dd'), temporary.resolve('nested-range.arff'))
  }

  @Test
  @SuppressWarnings('LocaleSetDefault')
  void wekaKeepsItsLegacyCalendarLocaleZoneAndReadLeniency() {
    Locale savedLocale = Locale.getDefault(Locale.Category.FORMAT)
    TimeZone savedZone = TimeZone.default
    try {
      Locale.setDefault(Locale.Category.FORMAT, Locale.US)
      TimeZone.default = TimeZone.getTimeZone('Europe/Stockholm')
      String pattern = 'G yyyy-MM-dd HH:mm:ss'
      def reference = new SimpleDateFormat(pattern, Locale.getDefault(Locale.Category.FORMAT))
      reference.lenient = false
      [LocalDate.of(1500, 1, 1), LocalDate.of(1582, 10, 10), LocalDate.of(-5, 3, 1)].each { LocalDate date ->
        Date value = Date.from(utc(date))
        String text = MatrixArffWriter.writeString(dates([value]),
            new ArffWriteOptions().dateMode(ArffDateMode.WEKA).dateFormat(pattern))
        assertTrue(text.contains(reference.format(value)), text)
        assertEquals(value, MatrixArffReader.readString(text, new ArffReadOptions().dateMode(ArffDateMode.WEKA))[0, 'd'])
      }
      String header = '@relation r\n@attribute d date yyyy-MM-dd\n@data\n'
      assertThrows(IllegalArgumentException) {
        MatrixArffReader.readString(header + '1582-10-10', new ArffReadOptions().dateMode(ArffDateMode.WEKA))
      }
      def shortReference = new SimpleDateFormat('yyyy-MM-dd', Locale.getDefault(Locale.Category.FORMAT))
      shortReference.lenient = false
      assertEquals(shortReference.parse('2020-01-01 trailing'),
          MatrixArffReader.readString(header + "'2020-01-01 trailing'", new ArffReadOptions().dateMode(ArffDateMode.WEKA))[0, 'd'])
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, savedLocale)
      TimeZone.default = savedZone
    }
  }

  private static void assertNoOutput(Matrix matrix, ArffWriteOptions options, Path target) {
    def error = assertThrows(IllegalArgumentException) { MatrixArffWriter.writeString(matrix, options) }
    assertTrue(error.message.contains('Column'), error.message)
    assertTrue(error.message.contains('row 0'), error.message)
    assertNotNull(error.cause)
    StringWriter writer = new StringWriter()
    writer.write('sentinel')
    assertThrows(IllegalArgumentException) { MatrixArffWriter.write(matrix, writer, options) }
    assertEquals('sentinel', writer.toString())
    ByteArrayOutputStream bytes = new ByteArrayOutputStream()
    bytes.write('sentinel'.getBytes(StandardCharsets.UTF_8))
    assertThrows(IllegalArgumentException) { MatrixArffWriter.write(matrix, bytes, options) }
    assertEquals('sentinel', bytes.toString(StandardCharsets.UTF_8))
    Files.writeString(target, 'sentinel')
    assertThrows(IllegalArgumentException) { MatrixArffWriter.write(matrix, target, options) }
    assertEquals('sentinel', Files.readString(target))
  }
}
