import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.util.CsvHelper

import java.time.LocalDate

class CsvPreservationTest {

  @Test
  void trimIsBooleanOnlyAndDefaultsToTrue() {
    String csv = '" name "\n" Alice "\n'
    [[:], [trim: true]].each { Map options ->
      Matrix matrix = Matrix.builder().csvString(csv, options).build()
      assertEquals(['name'], matrix.columnNames())
      assertEquals('Alice', matrix[0, 'name'])
    }
    [null, 'false', 'true', 0, 1, [], [:]].each { value ->
      assertEquals('trim must be a Boolean', assertThrows(IllegalArgumentException) {
        Matrix.builder().csvString(csv, [trim: value]).build()
      }.message)
    }
    Matrix preserved = Matrix.builder().csvString(csv, [trim: false]).build()
    assertEquals([' name '], preserved.columnNames())
    assertEquals(' Alice ', preserved[0, ' name '])
  }

  @Test
  void everyRecordSplittingPathRemovesOnlyStructuralCr() {
    [[:], [rowDelimiter: '\n'], [rowDelimiter: '\r\n']].each { Map separator ->
      ['', '"'].each { String quote ->
        [false, true].each { boolean trim ->
          Map options = separator + [trim: trim, quoteString: quote]
          Matrix matrix = Matrix.builder().csvString('a,b\r\n1,2\r\n\r\n', options).build()
          assertEquals(['a', 'b'], matrix.columnNames())
          assertEquals([['1', '2']], matrix.rows())
        }
      }
    }
    assertEquals(['a,b', '"x', 'y,2', ''],
        CsvHelper.splitRecords('a,b\r\n"x\r\ny,2\r\n', ',', '\n', '"', ''))
    Matrix recovered = Matrix.builder().csvString('a,b\r\nx,"2\r\n', [trim: false]).build()
    assertEquals(['a', 'b'], recovered.columnNames())
    assertEquals(['x', '2'], recovered.row(0))
  }

  @Test
  void quotedCrLfAndPaddedFinalFieldsSurvive() {
    Matrix matrix = Matrix.builder()
        .csvString('" a "," b "\r\n"x\r\ny"," 2 "\r\n', [trim: false]).build()
    assertEquals([' a ', ' b '], matrix.columnNames())
    assertEquals(['x\r\ny', ' 2 '], matrix.row(0))
    Matrix escaped = Matrix.builder().csvString('a,b\n"x,""y""", " z " \n', [trim: false]).build()
    assertEquals(['x,"y"', '  z  '], escaped.row(0))
    assertEquals(['a', ' b'], CsvHelper.splitFields('a, "b"', ',', '"'))
  }

  @Test
  void unmatchedTerminalCrIsDataAndCustomSeparatorsAreUnchanged() {
    ['', '"'].each { String quote ->
      ['\n', '\r\n'].each { String separator ->
        Matrix matrix = Matrix.builder().csvString("a,b${separator}1,2\r",
            [trim: false, quoteString: quote, rowDelimiter: separator]).build()
        assertEquals('2\r', matrix[0, 'b'])
      }
    }
    assertEquals('2\r', Matrix.builder().csvString('a\n"2\r"', [trim: false]).build()[0, 'a'])
    assertEquals('2\r', Matrix.builder().csvString('a,b\n1,"2\r', [trim: false]).build()[0, 'b'])
    assertEquals('2', Matrix.builder().csvString('a\n2\r').build()[0, 'a'])
    assertEquals(['x\r', 'y'], CsvHelper.splitFields('x\r,y', ',', ''))
    assertEquals(['a,b\r', '1,2\r'], CsvHelper.splitRecords('a,b\r|1,2\r', ',', '|', '', ''))
    assertThrows(IllegalArgumentException) {
      Matrix.builder().csvString('a,b\r\n1,2\r\n\r', [trim: false]).build()
    }
  }

  @Test
  void meaningfulTrailingRecordsAreNotDropped() {
    assertEquals(' \t ', Matrix.builder().csvString('a\r\n \t \r\n', [trim: false]).build()[0, 'a'])
    assertEquals('', Matrix.builder().csvString('a\r\n""\r\n', [trim: false]).build()[0, 'a'])
    assertEquals('\r', Matrix.builder().csvString('a\r\n"\r"\r\n', [trim: false]).build()[0, 'a'])
    assertEquals(2, Matrix.builder().csvString('a\n\nx\n', [trim: false]).build().rowCount())
  }

  @Test
  void nullMatchingStillUsesTrimmedTokens() {
    Matrix matrix = Matrix.builder().csvString('a,b,c,d\n" NA ", NULL ,"", padded \n', [trim: false]).build()
    assertNull(matrix[0, 'a'])
    assertNull(matrix[0, 'b'])
    assertEquals('', matrix[0, 'c'])
    assertEquals(' padded ', matrix[0, 'd'])
    assertNull(Matrix.builder().csvString('a\n" NONE "', [trim: false, nullStrings: ['NONE']]).build()[0, 'a'])
  }

  @Test
  void directivesTrimOnlyTypedNonStringValues() {
    Matrix matrix = Matrix.builder().csvString(
        '#types: Integer,String,Object,LocalDate\na,b,c,d\n 42 , text , object , 2026-12-27 \n', [trim: false]).build()
    assertEquals([42, ' text ', ' object ', LocalDate.of(2026, 12, 27)], matrix.row(0))
    assertEquals([Integer, String, Object, LocalDate], matrix.types())
    assertNull(Matrix.builder().csvString('#types: Integer\na\n invalid ', [trim: false]).build()[0, 'a'])
    assertThrows(IllegalArgumentException) {
      Matrix.builder().csvString('#types: Integer\na\n 999999999999999999999 ', [trim: false]).build()
    }
    assertNull(Matrix.builder().csvString('#types: Integer\na\n NA ', [trim: false]).build()[0, 'a'])
  }

  @Test
  void indexDirectivesMatchExactUnpaddedNames() {
    assertThrows(IllegalArgumentException) {
      Matrix.builder().csvString('#index: id\n id \n1', [trim: false]).build()
    }
    Matrix matrix = Matrix.builder().csvString('#index: id\nid, id \n1,2', [trim: false]).build()
    assertEquals(['id', ' id '], matrix.columnNames())
    assertEquals(['1', '2'], matrix.row(0))
    assertTrue(matrix.hasIndex())
  }
}
