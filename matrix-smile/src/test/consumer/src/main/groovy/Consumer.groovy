import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Stat
import se.alipsa.matrix.core.JoinType
import se.alipsa.matrix.core.JoinCardinality
import se.alipsa.matrix.smile.data.SmileFeatures

def data = Matrix.builder().data(a: [null, 2]).types(Integer).build()
assert SmileFeatures.fillna(data, 'a', 1)['a'] == [1, 2]
assert SmileFeatures.dropna(data)['a'] == [2]
assert SmileFeatures.dropna(data, ['a'])['a'] == [2]
def amounts = Matrix.builder().data(amount: [null, 1.25]).types(BigDecimal).build()
assert amounts.fillNulls([amount: 0]).column('amount').get(0) instanceof BigDecimal
assert SmileFeatures.fillna(amounts, 'amount', 0).column('amount').get(0) instanceof Integer
try {
  Stat.min([[200], ['A']], [0])
  assert false
} catch (IllegalArgumentException expected) {
  assert expected.message.contains('String')
}
def duplicates = Matrix.builder().data(id: [10, 10]).types(Integer).build()
try {
  duplicates.merge(duplicates, 'id', JoinType.INNER, JoinCardinality.ONE_TO_ONE)
  assert false
} catch (IllegalArgumentException expected) {
  assert expected.message == 'Duplicate key [10] on left input violates ONE_TO_ONE'
}
int i = 2
assert Stat.max(['a', "b$i"]) == "b$i"
def jdbcDate = new java.sql.Timestamp(1000)
assert Stat.max([new Date(0), jdbcDate]).is(jdbcDate)
println 'Published dependency fillna/dropna and review regression smoke tests passed'

// Exercise ML and packaged statistical resources through the published graph.
def features = Matrix.builder().data(x: [0d, 0.1d, 0.2d, 10d, 10.1d, 10.2d],
    y: [10d, 10.2d, 10.1d, 0d, 0.1d, 0.2d]).types(Double, Double).build()
def clustering = se.alipsa.matrix.smile.ml.SmileCluster.kmeans(features, 2)
assert clustering.predict(features).toList() == clustering.predict(features.select('y', 'x')).toList()
assert se.alipsa.matrix.smile.ml.SmileDimensionality.pcaByVariance(features, 0.9d).numComponents == 1
def normality = se.alipsa.matrix.smile.stats.SmileStats.ksTestNormality([1d, 4d, 3d, 2d, 7d] as double[])
assert normality.pvalue() > 0 && normality.pvalue() <= 0.99d
assert normality.method() == 'Lilliefors approximation'
assert se.alipsa.matrix.smile.stats.SmileStats.getResource('/META-INF/statsmodels-LICENSE.txt') != null
println 'Published Smile ML, resource and dependency smoke tests passed'
