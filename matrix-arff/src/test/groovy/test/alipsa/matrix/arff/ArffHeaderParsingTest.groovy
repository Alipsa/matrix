package test.alipsa.matrix.arff

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.arff.ArffReadOptions
import se.alipsa.matrix.arff.MatrixArffReader
import se.alipsa.matrix.core.Matrix

import java.time.Instant

class ArffHeaderParsingTest {

  private static String document(String type, String value = 'yes') {
    "@relation r\n@attribute a $type\n@data\n$value\n"
  }

  @Test
  void unknownTypePrefixesNeverBecomeNominal() {
    ['UNKNOWN {yes,no}', 'UNKNOWN {0.5}', 'numericx{0.5}', 'DATETIME'].each { String type ->
      Matrix lenient = MatrixArffReader.readString(document(type))
      assertEquals(String, lenient.type('a'))
      assertEquals('yes', lenient[0, 'a'])
      [new ArffReadOptions().strict(true), new ArffReadOptions().failOnUnknownAttributeType(true)].each { options ->
        def error = assertThrows(IllegalArgumentException) {
          MatrixArffReader.readString(document(type), options)
        }
        assertTrue(error.message.contains("Unknown @ATTRIBUTE type '$type'"), error.message)
        assertTrue(error.message.contains("line 2: @attribute a $type"), error.message)
      }
    }
  }

  @Test
  void everyAttributeTypeRetainsBigDecimalWeightSyntax() {
    ['0', '-1', '0.5', '1e400', '1e-400', '1e2147483648', '١٢'].each { String weight ->
      [true, false].each { boolean space ->
        String suffix = (space ? ' ' : '') + "{$weight}"
        ['numeric': '1.5', 'real': '1.5', 'integer': '1', 'string': 'yes', '{yes,no}': 'yes',
         'date': "'2020-01-01T00:00:00'"].each { String type, String value ->
          Matrix matrix = MatrixArffReader.readString(document(type + suffix, value),
              new ArffReadOptions().strict(true).instanceWeightColumn('w'))
          assertEquals(1, matrix.rowCount())
          assertEquals(1, matrix[0, 'w'])
          assertNotNull(matrix[0, 'a'])
        }
        String relational = "@relation r\n@attribute a relational$suffix\n" +
            "  @attribute value numeric\n@end a\n@data\n'5'\n"
        Matrix matrix = MatrixArffReader.readString(relational,
            new ArffReadOptions().strict(true).instanceWeightColumn('w'))
        assertEquals(Matrix, matrix.type('a'))
        assertEquals(5, matrix[0, 'a'][0, 'value'])
        assertEquals(1, matrix[0, 'a'][0, 'w'])
      }
    }
  }

  @Test
  void malformedWeightsAndNominalSuffixesAreHeaderErrorsInEveryMode() {
    ['yes,no', 'NaN', 'Infinity', '-Infinity', '', '1e2147483649'].each { String weight ->
      ['numeric', 'real', 'integer', 'string', 'date', 'relational', '{yes,no}'].each { String type ->
        [false, true].each { boolean strict ->
          String declaration = "$type {$weight}"
          def error = assertThrows(IllegalArgumentException) {
            MatrixArffReader.readString(document(declaration), new ArffReadOptions().strict(strict))
          }
          assertTrue(error.message.contains("line 2: @attribute a $declaration"), "$declaration: ${error.message}")
        }
      }
    }
    ['{yes,no} junk', '{yes,no} {1} {2}', 'numeric {1} junk', '{yes,no'].each { String type ->
      def error = assertThrows(IllegalArgumentException) { MatrixArffReader.readString(document(type)) }
      assertTrue(error.message.contains('line 2'), error.message)
    }
  }

  @Test
  void unexpectedTextAfterKnownTypesHasDeclarationDiagnosticsInEveryMode() {
    ['numeric junk', "string 'x'", 'real junk', 'integer junk', 'relational junk'].each { String type ->
      [false, true].each { boolean strict ->
        def error = assertThrows(IllegalArgumentException) {
          MatrixArffReader.readString(document(type), new ArffReadOptions().strict(strict))
        }
        assertTrue(error.message.contains('Invalid @ATTRIBUTE declaration (unexpected text after type)'), error.message)
        assertTrue(error.message.contains("line 2: @attribute a $type"), error.message)
      }
    }
  }

  @Test
  void nestedHeadersApplyTheSameTypeAndWeightRules() {
    ['UNKNOWN {yes,no}', 'NUMERIC {yes,no}', 'RELATIONAL {no}'].each { String type ->
      String text = "@relation r\n@attribute bag relational\n  @attribute a $type\n@end bag\n@data\n'yes'"
      def error = assertThrows(IllegalArgumentException) {
        MatrixArffReader.readString(text, new ArffReadOptions().strict(true))
      }
      assertTrue(error.message.contains("line 3: @attribute a $type"), error.message)
    }
  }

  @Test
  void dateFormatTokensOwnTheirBraces() {
    Map<String, String> formats = [
        'date yyyy{MM}': '2020{01}',
        'date yyyy{MM} {0.5}': '2020{01}',
        'date yyyy{MM}{0.5}': '2020{01}{0.5}',
        "date 'yyyy{MM}'{0.5}": '2020{01}',
        "date '{yyyy}-MM'": '{2020}-01',
        "date '{yyyy}-MM' {0.5}": '{2020}-01',
        'date yyyy-MM-dd': '2020-01-01'
    ]
    formats.each { String type, String value ->
      Matrix matrix = MatrixArffReader.readString(document(type, "'$value'"), new ArffReadOptions().strict(true))
      assertEquals(Date, matrix.type('a'))
      assertEquals(Date.from(Instant.parse('2020-01-01T00:00:00Z')), matrix[0, 'a'])
    }
    [false, true].each { boolean strict ->
      def error = assertThrows(IllegalArgumentException) {
        MatrixArffReader.readString(document('date {yyyy}-MM', "'{2020}-01'"), new ArffReadOptions().strict(strict))
      }
      assertTrue(error.message.contains('line 2: @attribute a date {yyyy}-MM'), error.message)
    }
  }

  @Test
  void nominalBracesInsideQuotedValuesAndAdjacentAttributeNameStillWork() {
    Matrix matrix = MatrixArffReader.readString("@relation r\n@attribute a{'{yes}',\"no}\"}{0.5}\n@data\n'{yes}'",
        new ArffReadOptions().strict(true))
    assertEquals('{yes}', matrix[0, 'a'])
  }
}
