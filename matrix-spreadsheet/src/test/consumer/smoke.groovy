import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.spreadsheet.SpreadsheetImporter
import se.alipsa.matrix.spreadsheet.SpreadsheetWriter

File dir = File.createTempDir('matrix-consumer', 'smoke')
dir.deleteOnExit()

// XLSX create + read
Matrix data = Matrix.builder('sales').data(id: [1, 2], name: ['A', 'B']).build()
File xlsx = new File(dir, 'sales.xlsx')
List<String> names = SpreadsheetWriter.writeSheets([data], xlsx, ['sales'])
assert names == ['sales'] : "unexpected sheet names $names"
Matrix fromXlsx = SpreadsheetImporter.importSpreadsheet(xlsx, 'sales', 1, 3, 1, 2, true)
assert fromXlsx.columnNames() == ['id', 'name']
assert fromXlsx.rowCount() == 2
assert fromXlsx[1, 'name'] == 'B'

// XLSX append a sheet
SpreadsheetWriter.writeSheets([data], xlsx, ['copy'])
assert SpreadsheetImporter.importSpreadsheet(xlsx, 'copy').rowCount() == 2

// ODS create + read + append
File ods = new File(dir, 'sales.ods')
SpreadsheetWriter.writeSheets([data], ods, ['sales'])
Matrix fromOds = SpreadsheetImporter.importSpreadsheet(ods, 'sales', 1, 3, 1, 2, true)
assert fromOds.columnNames() == ['id', 'name']
assert fromOds.rowCount() == 2
SpreadsheetWriter.writeSheets([data], ods, ['copy'])
assert SpreadsheetImporter.importSpreadsheet(ods, 'copy').rowCount() == 2

println "smoke OK: xlsx+ods read/write/append verified in ${dir.absolutePath}"
dir.deleteDir()
