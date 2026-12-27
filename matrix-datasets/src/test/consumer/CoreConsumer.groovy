package se.alipsa.matrix.datasets

import java.nio.file.Files

// Load the full runtime inventory before interpreting any probe failure.
['org.jsoup.Jsoup', 'se.alipsa.matrix.ext.NumberExtension',
 'org.apache.groovy.ginq.provider.collection.runtime.QueryableCollection'].each { name -> Class.forName(name) }
assert GroovySystem.version == '6.0.2'
assert Runtime.version().feature() == 21
assert ClassLoader.getSystemResources('META-INF/groovy/org.codehaus.groovy.runtime.ExtensionModule').hasMoreElements()

if (args[0] == 'old') {
  try {
    Dataset.fromUrl('file:/datasets-compatibility-must-not-be-opened.csv')
    throw new AssertionError('Expected old core to reject whitespace preservation')
  } catch (IllegalStateException failure) {
    assert failure.message.contains('matrix-core 4.0.0')
    println "Expected compatibility rejection: $failure.message"
  }
} else {
  CoreCsvCapability.requireSupport()
  def file = Files.createTempFile('datasets-consumer-', '.csv')
  try {
    Files.writeString(file, '" header "\r\n" value "\r\n')
    def data = Dataset.fromUrl(file.toUri().toString(), ',', '"')
    assert data.columnNames() == [' header ']
    assert data[0, ' header '] == ' value '
    println 'Supported core preserves exact CSV headers and values'
  } finally {
    Files.delete(file)
  }
}
