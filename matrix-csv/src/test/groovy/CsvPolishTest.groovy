import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.csv.CsvExporter
import se.alipsa.matrix.csv.CsvFailureWriter
import se.alipsa.matrix.csv.CsvFormatProvider
import se.alipsa.matrix.csv.CsvReader
import se.alipsa.matrix.csv.CsvWriteOptions
import se.alipsa.matrix.csv.CsvWriter

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

import javax.tools.ToolProvider

class CsvPolishTest {

  @TempDir
  Path tempDir

  private final Matrix matrix = Matrix.builder().columnNames(['a', 'b']).rows([['1', '2']]).build()

  @Test
  void ordinaryWritersPropagateWriteAndFlushFailures() {
    [true, false].each { boolean failWrite ->
      writerRoutes().each { Closure route ->
        IOException failure = new IOException('output failure')
        CsvFailureWriter writer = new CsvFailureWriter()
        if (failWrite) {
          writer.writeFailure = failure
        } else {
          writer.flushFailure = failure
        }
        assertSame(failure, assertThrows(IOException) { route(writer) })
        assertFalse(writer.closed)
      }
    }
  }

  @Test
  void printWriterFlagsAreCheckedRegardlessOfDeclaredType() {
    [true, false].each { boolean failWrite ->
      writerRoutes().each { Closure route ->
        CsvFailureWriter output = new CsvFailureWriter()
        if (failWrite) {
          output.writeFailure = new IOException('write failed')
        } else {
          output.flushFailure = new IOException('flush failed')
        }
        PrintWriter writer = new PrintWriter(output)
        IOException observed = assertThrows(IOException) { route(writer) }
        assertTrue(observed.message.contains('may predate this export'))
        assertNull(observed.cause)
        assertFalse(output.closed)
      }
    }
    PrintWriter writer = new PrintWriter(new CsvFailureWriter(writeFailure: new IOException('failed')))
    assertThrows(IOException) { CsvWriter.write(matrix, CSVFormat.DEFAULT, writer, true) }
  }

  @Test
  void autoFlushFormatsKeepTheOriginalFailureAndRemainUnchanged() {
    CSVFormat format = CSVFormat.Builder.create().setAutoFlush(true).build()
    IOException failure = new IOException('flush failure')
    CsvFailureWriter writer = new CsvFailureWriter(flushFailure: failure)
    assertSame(failure, assertThrows(IOException) { CsvWriter.write(matrix, writer, format, true) })
    assertTrue(format.autoFlush)
    assertFalse(writer.closed)
  }

  @Test
  @CompileStatic
  void printWriterReferencedAsWriterStillReportsItsFlag() {
    CsvFailureWriter output = new CsvFailureWriter(writeFailure: new IOException('write failure'))
    Writer writer = new PrintWriter(output)
    assertThrows(IOException) { CsvWriter.write(matrix).to(writer) }
    assertThrows(IOException) { CsvWriter.write(matrix, writer, new CsvWriteOptions()) }
    assertThrows(IOException) { CsvWriter.write(matrix, writer, CSVFormat.DEFAULT, true) }
    assertFalse(output.closed)
  }

  @Test
  void stickyPrintWriterFailureIsNotAttributedToCurrentExport() {
    CsvFailureWriter output = new CsvFailureWriter(writeFailure: new IOException('earlier error'))
    PrintWriter writer = new PrintWriter(output)
    writer.write('earlier data')
    output.writeFailure = null
    IOException observed = assertThrows(IOException) { CsvWriter.write(matrix).to(writer) }
    assertTrue(observed.message.contains('may predate this export'))
    assertTrue(writer.checkError())
    assertFalse(output.closed)
  }

  @Test
  void existingFileAndParentCreationFailuresRemainRawIoExceptions() {
    File parentFile = tempDir.resolve('regular-file').toFile()
    Files.writeString(parentFile.toPath(), 'data')
    List<File> targets = [new File(parentFile, 'output.csv'), new File(parentFile, 'nested/output.csv')]
    targets.each { File target ->
      fileRoutes().each { Closure route ->
        boolean caught = false
        try {
          route(target)
        } catch (IOException expected) {
          caught = true
        }
        assertTrue(caught)
      }
    }
    CsvFailureWriter writer = new CsvFailureWriter(writeFailure: new IOException('printer failed'))
    CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)
    assertSame(writer.writeFailure, assertThrows(IOException) { CsvWriter.write(matrix, printer) })
    assertFalse(writer.closed)
  }

  @Test
  void invalidFormatsPreserveExistingBytesAndAvoidCreatingDirectories() {
    [true, false].each { boolean conflictQuote ->
      File existing = tempDir.resolve("existing-${conflictQuote}.csv").toFile()
      Files.writeString(existing.toPath(), 'valuable original data')
      File absent = tempDir.resolve("absent-${conflictQuote}/nested/output.csv").toFile()
      [existing, absent].each { File file ->
        List<Closure> routes = [
            { CsvWriter.write(matrix).delimiter('"').to(file) },
            { CsvWriter.write(matrix).delimiter('"').to(file.toPath()) },
            { CsvWriter.write(matrix, file, new CsvWriteOptions().delimiter('"')) },
            { new CsvFormatProvider().write(matrix, file, [delimiter: '"']) }
        ]
        if (!conflictQuote) {
          routes = [
              { CsvWriter.write(matrix).escapeCharacter(',').to(file) },
              { CsvWriter.write(matrix).escapeCharacter(',').to(file.toPath()) },
              { CsvWriter.write(matrix, file, new CsvWriteOptions().escape(',')) },
              { new CsvFormatProvider().write(matrix, file, [escape: ',']) }
          ]
        }
        routes.each { Closure route ->
          assertThrows(IllegalArgumentException) { route() }
          if (file == existing) {
            assertEquals('valuable original data', Files.readString(file.toPath()))
          } else {
            assertFalse(file.parentFile.parentFile.exists())
          }
        }
      }
    }
    StringWriter output = new StringWriter()
    assertThrows(IllegalArgumentException) { CsvWriter.write(matrix).delimiter('"').to(output) }
    assertEquals('', output.toString())
  }

  @Test
  void nullFileCharsetsAreRejectedBeforeSideEffectsButIgnoredForStrings() {
    File existing = tempDir.resolve('original.csv').toFile()
    Files.writeString(existing.toPath(), 'original')
    File absent = tempDir.resolve('absent/target.csv').toFile()
    [existing, absent].each { File file ->
      [
          { CsvWriter.write(matrix).charset((Charset) null).to(file) },
          { CsvWriter.write(matrix).to(file, (Charset) null) },
          { CsvWriter.write(matrix, file, new CsvWriteOptions().charset((Charset) null)) }
      ].each { Closure route -> assertThrows(IllegalArgumentException) { route() } }
    }
    assertEquals('original', Files.readString(existing.toPath()))
    assertFalse(absent.parentFile.exists())
    assertEquals('a,b\n1,2\n', CsvWriter.writeString(matrix, new CsvWriteOptions().charset((Charset) null)))
  }

  @Test
  void decodeOnlyCharsetsAreRejectedBeforeFilesystemSideEffects() {
    Charset charset = Charset.forName('x-JISAutoDetect')
    assertFalse(charset.canEncode())
    File existing = tempDir.resolve('original.csv').toFile()
    Files.writeString(existing.toPath(), 'original')
    File absent = tempDir.resolve('absent/nested/target.csv').toFile()
    [existing, absent].each { File file ->
      [
          { CsvWriter.write(matrix).charset(charset).to(file) },
          { CsvWriter.write(matrix).to(file.toPath(), charset) },
          { CsvWriter.write(matrix, file, new CsvWriteOptions().charset(charset)) },
          { new CsvFormatProvider().write(matrix, file, [charset: charset]) }
      ].each { Closure route ->
        IllegalArgumentException failure = assertThrows(IllegalArgumentException) { route() }
        assertEquals("File charset ${charset.name()} does not support encoding", failure.message)
        assertEquals('original', Files.readString(existing.toPath()))
        assertFalse(absent.parentFile.parentFile.exists())
      }
    }
    assertEquals('a,b\n1,2\n', CsvWriter.writeString(matrix, new CsvWriteOptions().charset(charset)))
  }

  @Test
  void deprecatedWritersValidateMatricesBeforeAnyOutput() {
    [null, Matrix.builder().build()].each { Matrix invalid ->
      StringWriter output = new StringWriter()
      assertThrows(IllegalArgumentException) { CsvWriter.write(invalid, output) }
      assertThrows(IllegalArgumentException) {
        CsvWriter.write(invalid, CSVFormat.DEFAULT, new PrintWriter(output), true)
      }
      assertEquals('', output.toString())
    }
    Matrix headerOnly = Matrix.builder().columnNames(['a', 'b']).build()
    assertEquals('a,b\r\n', CsvWriter.writeString(headerOnly))
  }

  @Test
  void presetsPreserveWhitespaceAndRoundTripExactHeadersAndValues() {
    Matrix padded = Matrix.builder().columnNames([' name ', '\tvalue\t', 'other'])
        .rows([[' Alice ', '\t x \t', ' a,b '], ['   ', '\t', null]]).build()
    String rfc = CsvWriter.write(padded).rfc4180().nullString('NULL').asString()
    String excel = CsvWriter.write(padded).excel().nullString('NULL').asString()
    assertEquals('" name ","\tvalue\t",other\r\n" Alice ","\t x \t"," a,b "\r\n"   ","\t",NULL\r\n', rfc)
    assertEquals('" name ","\tvalue\t","other"\r\n" Alice ","\t x \t"," a,b "\r\n"   ","\t",NULL\r\n', excel)
    [CsvReader.read().rfc4180().nullString('NULL').fromString(rfc),
        CsvReader.read().excel().nullString('NULL').fromString(excel)].each { Matrix read ->
      assertEquals(padded.columnNames(), read.columnNames())
      assertEquals(padded.rows(), read.rows())
    }
    assertEquals(CsvWriter.write(padded).excel().asString(), CsvWriter.writeExcelCsvString(padded))
    File file = tempDir.resolve('excel.csv').toFile()
    CsvWriter.writeExcelCsv(padded, file)
    assertEquals(CsvWriter.writeExcelCsvString(padded), Files.readString(file.toPath()))
    assertEquals(rfc.split('\r\n', 2)[1], CsvWriter.write(padded).rfc4180().nullString('NULL').withHeader(false).asString())
  }

  @Test
  void defaultTrimAndPresetOrderingRemainExplicit() {
    Matrix padded = Matrix.builder().columnNames([' name ']).rows([[' Alice ']]).build()
    assertEquals('name\nAlice\n', CsvWriter.write(padded).asString())
    assertEquals('name\nAlice\n', CsvWriter.writeString(padded, new CsvWriteOptions()))
    File file = tempDir.resolve('spi.csv').toFile()
    new CsvFormatProvider().write(padded, file, [:])
    assertEquals('name\nAlice\n', Files.readString(file.toPath()))
    assertEquals('" name "\r\n" Alice "\r\n', CsvWriter.writeString(padded))
    assertEquals('name\nAlice\n', CsvWriter.write(padded).rfc4180().tsv().asString())
    assertEquals('" name "\r\n" Alice "\r\n', CsvWriter.write(padded).excel().delimiter(';').asString())
  }

  @Test
  void fileEncodingKeepsReplacementForMalformedAndUnmappableCharacters() {
    String malformed = new String([0xD800 as char] as char[])
    Matrix invalid = Matrix.builder().columnNames(['a']).rows([[malformed]]).build()
    File legacy = tempDir.resolve('legacy.csv').toFile()
    File fluent = tempDir.resolve('fluent.csv').toFile()
    CsvWriter.write(invalid, legacy)
    CsvWriter.write(invalid).to(fluent)
    assertArrayEquals("a\r\n${malformed}\r\n".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(legacy.toPath()))
    assertArrayEquals("a\n${malformed}\n".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(fluent.toPath()))
    Matrix euro = Matrix.builder().columnNames(['a']).rows([['€']]).build()
    CsvWriter.write(euro).charset(StandardCharsets.ISO_8859_1).to(fluent)
    CsvWriter.write(euro, legacy, new CsvWriteOptions().charset(StandardCharsets.ISO_8859_1))
    [fluent, legacy].each { File file -> assertArrayEquals('a\n?\n'.bytes, Files.readAllBytes(file.toPath())) }
  }

  @Test
  void javaCallersKeepSourceCompatibilityAndCanCatchException() {
    Path source = tempDir.resolve('CsvJavaCaller.java')
    Files.writeString(source, '''
import java.io.*;
import se.alipsa.matrix.core.Matrix;
import se.alipsa.matrix.csv.CsvWriter;
public class CsvJavaCaller {
  public static void uncaught(Matrix matrix, Writer writer) { CsvWriter.write(matrix).to(writer); }
  public static boolean caught(Matrix matrix, Writer writer) {
    try { CsvWriter.write(matrix).to(writer); return false; }
    catch (Exception e) { return e instanceof IOException; }
  }
}
''')
    String classpath = [CsvWriter, Matrix, GroovyObject].collect {
      new File(it.protectionDomain.codeSource.location.toURI()).path
    }.join(File.pathSeparator)
    ByteArrayOutputStream errors = new ByteArrayOutputStream()
    int result = ToolProvider.systemJavaCompiler.run(null, null, errors,
        '-classpath', classpath, '-d', tempDir.toString(), source.toString())
    assertEquals(0, result, errors.toString())
  }

  private List<Closure> writerRoutes() {
    [
        { Writer writer -> CsvWriter.write(matrix).to(writer) },
        { Writer writer -> CsvWriter.write(matrix, writer, new CsvWriteOptions()) },
        { Writer writer -> CsvWriter.write(matrix, writer, CSVFormat.DEFAULT, true) },
        { Writer writer -> CsvExporter.exportToCsv(matrix, CSVFormat.DEFAULT, writer, true) },
        { Writer writer ->
          if (writer instanceof PrintWriter) {
            CsvWriter.write(matrix, CSVFormat.DEFAULT, writer, true)
          } else {
            CsvWriter.write(matrix, writer)
          }
        }
    ]
  }

  private List<Closure> fileRoutes() {
    [
        { File file -> CsvWriter.write(matrix).to(file) },
        { File file -> CsvWriter.write(matrix, file) },
        { File file -> CsvWriter.write(matrix, file.toPath()) },
        { File file -> CsvWriter.write(matrix, file.path) },
        { File file -> CsvExporter.exportToCsv(matrix, file) },
        { File file -> CsvExporter.exportToCsv(matrix, CSVFormat.DEFAULT, file) },
        { File file -> new CsvFormatProvider().write(matrix, file, [:]) }
    ]
  }
}
