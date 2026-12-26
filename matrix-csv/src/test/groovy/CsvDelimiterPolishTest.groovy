import static org.junit.jupiter.api.Assertions.*

import groovy.transform.CompileStatic

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.csv.CsvFormatProvider
import se.alipsa.matrix.csv.CsvReadOptions
import se.alipsa.matrix.csv.CsvReader
import se.alipsa.matrix.csv.CsvWriteOptions
import se.alipsa.matrix.csv.CsvWriter

import java.nio.file.Files
import java.nio.file.Path

class CsvDelimiterPolishTest {

  @TempDir
  Path tempDir

  @Test
  void explicitDelimitersWinAcrossPropertyFluentAndMapRoutes() {
    [',', ';'].each { String delimiter ->
      ['tsv', 'tab'].each { String extension ->
        Character character = delimiter.charAt(0)
        List<CsvReadOptions> reads = [
            new CsvReadOptions(delimiter: character),
            new CsvReadOptions().delimiter(character),
            CsvReadOptions.fromMap([delimiter: delimiter])
        ]
        CsvReadOptions assignedRead = new CsvReadOptions()
        assignedRead.delimiter = character
        reads << assignedRead
        CsvReadOptions setterRead = new CsvReadOptions()
        setterRead.setDelimiter(character)
        reads << setterRead

        List<CsvWriteOptions> writes = [
            new CsvWriteOptions(delimiter: character),
            new CsvWriteOptions().delimiter(character),
            CsvWriteOptions.fromMap([delimiter: delimiter])
        ]
        CsvWriteOptions assignedWrite = new CsvWriteOptions()
        assignedWrite.delimiter = character
        writes << assignedWrite
        CsvWriteOptions setterWrite = new CsvWriteOptions()
        setterWrite.setDelimiter(character)
        writes << setterWrite

        String content = "a${delimiter}b\n1${delimiter}2\n"
        File file = tempDir.resolve("input.${extension}").toFile()
        Files.writeString(file.toPath(), content)
        reads.each { CsvReadOptions options ->
          assertTrue(options.delimiterConfigured)
          assertEquals(character, options.toMap().delimiter)
          assertEquals(['a', 'b'], CsvReader.read(file, options).columnNames())
          assertEquals(['a', 'b'], CsvReader.read(file, CsvReadOptions.fromMap(options.toMap())).columnNames())
          assertEquals(['a', 'b'], new CsvFormatProvider().read(file, options.toMap()).columnNames())
        }
        Matrix matrix = Matrix.builder().columnNames(['a', 'b']).rows([['1', '2']]).build()
        writes.each { CsvWriteOptions options ->
          assertTrue(options.delimiterConfigured)
          assertEquals(character, options.toMap().delimiter)
          CsvWriter.write(matrix, file, options)
          assertEquals(content, Files.readString(file.toPath()))
          CsvWriter.write(matrix, file, CsvWriteOptions.fromMap(options.toMap()))
          assertEquals(content, Files.readString(file.toPath()))
          new CsvFormatProvider().write(matrix, file, options.toMap())
          assertEquals(content, Files.readString(file.toPath()))
        }
      }
    }
  }

  @Test
  void untouchedOptionsStillAutoDetectTab() {
    Matrix matrix = Matrix.builder().columnNames(['a', 'b']).rows([['1', '2']]).build()
    ['tsv', 'tab'].each { String extension ->
      File file = tempDir.resolve("default.${extension}").toFile()
      CsvWriteOptions write = new CsvWriteOptions()
      CsvReadOptions read = new CsvReadOptions()
      assertFalse(write.delimiterConfigured)
      assertFalse(read.delimiterConfigured)
      assertFalse(write.toMap().containsKey('delimiter'))
      assertFalse(read.toMap().containsKey('delimiter'))
      CsvWriter.write(matrix, file, write)
      assertEquals('a\tb\n1\t2\n', Files.readString(file.toPath()))
      assertEquals(['a', 'b'], CsvReader.read(file, read).columnNames())
    }
  }

  @Test
  void nullDelimitersAreRejectedImmediatelyAndSetterSignaturesArePreserved() {
    [
        { new CsvReadOptions(delimiter: null) },
        { new CsvWriteOptions(delimiter: null) },
        { new CsvReadOptions().delimiter = null },
        { new CsvWriteOptions().delimiter = null },
        { new CsvReadOptions().setDelimiter(null) },
        { new CsvWriteOptions().setDelimiter(null) }
    ].each { Closure action -> assertThrows(IllegalArgumentException) { action() } }
    [CsvReadOptions, CsvWriteOptions].each { Class type ->
      assertEquals(Void.TYPE, type.getDeclaredMethod('setDelimiter', Character).returnType)
      assertEquals(Character, type.getDeclaredMethod('getDelimiter').returnType)
    }
  }

  @Test
  @CompileStatic
  void staticallyCompiledPropertiesTrackExplicitCommas() {
    CsvReadOptions read = new CsvReadOptions(delimiter: ',' as Character)
    CsvWriteOptions write = new CsvWriteOptions()
    write.delimiter = ',' as Character
    assertTrue(read.delimiterConfigured)
    assertTrue(write.delimiterConfigured)
    assertEquals(',' as Character, read.toMap().get('delimiter'))
    assertEquals(',' as Character, write.toMap().get('delimiter'))
  }
}
