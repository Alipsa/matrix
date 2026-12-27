import se.alipsa.matrix.datasets.Dataset
import se.alipsa.matrix.datasets.Rdatasets

assert GroovySystem.version == '6.0.2'
assert Runtime.version().feature() == 21
Class.forName('org.jsoup.Jsoup')
Class.forName('se.alipsa.matrix.ext.NumberExtension')
Class.forName('org.apache.groovy.ginq.provider.collection.runtime.QueryableCollection')
assert Dataset.cars().rowCount() == 50
assert Dataset.iris().rowCount() == 150
try {
  Rdatasets.fetchData(null, 'iris')
  throw new AssertionError('Expected invalid-name rejection without index retrieval')
} catch (IllegalArgumentException failure) {
  assert failure.message == 'Package name and item name cannot be null or blank'
}
println 'Released datasets 2.2.1/core 3.9.0 work with Groovy and GINQ 6.0.2'
