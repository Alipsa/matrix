package se.alipsa.matrix.arff

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

import se.alipsa.matrix.core.Matrix

class MatrixArffReaderInternalsTest {

  @Test
  void relationalCopyPreservesZeroColumnRowsAndMetadata() {
    Matrix original = Matrix.builder('empty').rows([[], []]).build()
    original.metaData.description = [source: 'fixture']
    Matrix copy = MatrixArffReader.copyRelationalValue(original)
    assertEquals(2, original.rowCount())
    assertEquals(2, copy.rowCount())
    assertEquals(0, copy.columnCount())
    assertEquals('empty', copy.matrixName)
    assertEquals(original.metaData, copy.metaData)
    assertNotSame(original.metaData.description, copy.metaData.description)
  }

  @Test
  void relationalCopyRetainsTypesNamesAndIndex() {
    Matrix original = Matrix.builder('indexed').data(id: [1, 2], value: [new Date(0L), null])
        .types(Integer, Date).build()
    original.createIndex('id')
    Matrix copy = MatrixArffReader.copyRelationalValue(original)
    assertEquals(original.columnNames(), copy.columnNames())
    assertEquals(original.types(), copy.types())
    assertEquals(original.indexedColumns(), copy.indexedColumns())
    assertEquals(original.matrixName, copy.matrixName)
    assertNotSame(original[0, 'value'], copy[0, 'value'])
    assertNull(copy[1, 'value'])
  }
}
