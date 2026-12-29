# Matrix-Smile Cookbook

Recipes for Smile ML integration: data conversion, feature engineering, statistical analysis, and machine learning.

## Data Conversion

### Matrix to Smile DataFrame and back

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.SmileUtil
import smile.data.DataFrame

Matrix matrix = Matrix.builder()
    .data(name: ['Alice', 'Bob'], age: [25, 30], salary: [50000.0, 60000.0])
    .types([String, Integer, Double])
    .build()

DataFrame df = SmileUtil.toDataFrame(matrix)
Matrix back = SmileUtil.toMatrix(df)
```

## Exploratory Data Analysis

> **Note:** Except for `SmileUtil.describe()`, the methods in this section are provided by matrix-core and work without the matrix-smile dependency.

### Statistical summary

```groovy
Matrix stats = SmileUtil.describe(matrix)
println stats.content()
// Prints count, mean, std, min, 25%, 50%, 75%, max for each numeric column
```

### Column metadata

```groovy
Matrix info = matrix.info()
println info.content()
// Prints column name, type, non-null count, null count, unique count
```

### Frequency tables

```groovy
import se.alipsa.matrix.core.Stat

Matrix freq = Stat.frequency(matrix, 'department')
println freq.content()
// Prints value, frequency, percent sorted by frequency descending
```

### Sampling and slicing

```groovy
Matrix first5 = matrix.top()          // first 5 rows as Matrix
Matrix last3 = matrix.bottom(3)       // last 3 rows as Matrix
Matrix sample = matrix.sample(10)     // 10 random rows without replacement
Matrix frac = matrix.sampleFraction(0.2)  // 20% of rows
```

## Feature Engineering

### Standardization and normalization

```groovy
import se.alipsa.matrix.smile.data.SmileFeatures

// Z-score standardization (mean=0, std=1)
Matrix zScored = SmileFeatures.standardize(features)

// Min-max normalization to [0, 1]
Matrix normalized = SmileFeatures.normalize(features)

// Reusable scaler (fit on train, transform test with same parameters)
def scaler = SmileFeatures.standardScaler()
Matrix trainScaled = scaler.fitTransform(trainFeatures)
Matrix testScaled = scaler.transform(testFeatures)
```

### Categorical encoding — stateless

```groovy
// One-hot encoding (throws on null values)
Matrix oneHot = SmileFeatures.oneHotEncode(matrix, 'category')

// Label encoding (throws on null values)
Matrix labeled = SmileFeatures.labelEncode(matrix, 'category')
```

### Categorical encoding — stateful (fit on train, transform test)

```groovy
// LabelEncoder
def le = SmileFeatures.labelEncoder()
le.fit(train, 'color')              // learn mapping: blue=0, green=1, red=2
Matrix trainEncoded = le.transform(train, 'color')
Matrix testEncoded = le.transform(test, 'color')
String original = le.inverse(0)     // -> 'blue'

// OneHotEncoder
def ohe = SmileFeatures.oneHotEncoder()
Matrix result = ohe.fitTransform(train, 'color')
// Produces columns: color_blue, color_green, color_red

// Or fit and transform separately
ohe.fit(train, 'color')
Matrix testResult = ohe.transform(test, 'color')

// Keep original column alongside one-hot columns
Matrix withOriginal = ohe.transform(test, 'color', false)
```

### Transformations and binning

```groovy
Matrix logged = SmileFeatures.logTransform(features, 'income')
Matrix sqrted = SmileFeatures.sqrtTransform(features, ['value'])
Matrix binned = SmileFeatures.binning(features, 'age', 5)  // 5 equal-width bins
```

### Missing value handling

```groovy
Matrix filled = SmileFeatures.fillnaMean(data, 'value')     // fill with column mean
Matrix dropped = SmileFeatures.dropna(data)                  // drop rows with any null
```

## Distribution Fitting

```groovy
import se.alipsa.matrix.smile.stats.SmileStats

// From double[]
def dist = SmileStats.normalFit([1.2, 2.3, 1.8, 2.1] as double[])

// From List<Number> (nulls excluded automatically)
def dist2 = SmileStats.normalFit([1.2, null, 1.8, 2.1])

// From Matrix column (nulls excluded automatically)
def dist3 = SmileStats.normalFit(matrix, 'values')

// Available: normalFit, exponentialFit, gammaFit, betaFit, logNormalFit
```

## Machine Learning Quick-Start

### Classification

```groovy
import se.alipsa.matrix.smile.ml.SmileClassifier
import se.alipsa.matrix.smile.data.SmileData

def (train, test) = SmileData.stratifiedSplit(data, 'Species', 0.2, 42)
def model = SmileClassifier.randomForest(train, 'Species')
Matrix predictions = model.predict(test)
double accuracy = model.accuracy(test)
```

### Regression

```groovy
import se.alipsa.matrix.smile.ml.SmileRegression

def model = SmileRegression.ols(train, 'price')
Matrix predictions = model.predict(test)
```

### Clustering

```groovy
import se.alipsa.matrix.smile.ml.SmileCluster

def result = SmileCluster.kmeans(features, 3)  // 3 clusters
Matrix labeled = result.addClusterColumn(features)
```


### Calibrated normality tests (v0.3.0)

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.stats.SmileStats

double[] values = [0.2d, -0.5d, 1.1d, 0.8d, -1.0d] as double[]
def approximate = SmileStats.ksTestNormality(values)
def simulated = SmileStats.ksTestNormality(values, 999, 42L)
Matrix observations = Matrix.builder().data(value: values.toList()).types(Double).build()
def fromColumn = SmileStats.ksTestNormality(observations, 'value', 999, 42L)
println "D=${approximate.d()}, approximate p=${approximate.pvalue()}"
println "Simulated p=${simulated.pvalue()}, Matrix p=${fromColumn.pvalue()}"
```

The array overload requires at least five finite, nonconstant values. Matrix
column overloads discard null/NaN first, then apply that minimum; infinities are
rejected. All normality paths use stable sample variance with denominator n−1.
The ordinary overloads perform one sort and CDF pass (O(n log n)) and use the
Dallal–Wilkinson small-tail approximation with statsmodels 0.14.6 table calibration
otherwise. Approximate p-values are capped at **0.990**, with no 0.001 floor;
the reported method identifies the Lilliefors calibration. Both arrays passed
to `ksTestTwoSample` and arrays passed to normality tests remain unchanged.

Simulation is opt-in. `resamples` is a required positive integer with no default;
`seed` is a required local `long` seed with no default. It simulates standard
normals with refitted sample moments, costs O(resamples * n log n), and returns
(exceedances+1)/(resamples+1). Its probability resolution is 1/(resamples+1),
Monte Carlo uncertainty decreases with more resamples, and it can return 1.
It does not change Smile's global random state. Different calibration methods
can produce slightly different probabilities, particularly near a significance
threshold. The packaged table attribution is in `META-INF/statsmodels-LICENSE.txt`.


### Preprocessing and model contracts (v0.3.0)

- Unknown columns in feature transforms, fills, binning, scaler and encoder
  fits/transforms now throw `IllegalArgumentException`; update catches that
  previously expected `IndexOutOfBoundsException`. Required null selections are
  rejected. Standardize, ordinary normalize and scaler fits retain their default
  numeric selection. Chained one-hot selections resolve names after each step.
- A successful scaler refit replaces the old selection/statistics. A failed
  refit preserves the last successful fit. One-hot categories follow Java equality;
  BigDecimal `1.0` and `1.00` remain distinct.
- Equal-width binning requires `bins >= 1`, finite non-null values and at least
  one observation. Nulls remain null; constant columns map to bin 0; the maximum
  belongs to the last bin. Median/mean filling reject columns without observations.
- Matrix Poisson fitting requires at least two non-null integer Number values
  in `[0, Integer.MAX_VALUE]`. Fractions, numeric strings and non-finite values
  are rejected; convert string columns explicitly before fitting.
- DataFrame filtering, including an empty result, preserves the complete Smile
  schema and category mappings, including unused levels.
- K-means prediction and all PCA transforms select required columns by name in
  training order and ignore unrelated extras. Missing/null required features fail
  explicitly. PCA-by-variance selects at least one component.
- `predict()` and `addClusterColumn()` return clones, preserving names and index
  metadata. They append their output column or replace an unrelated existing
  annotation in its original position with the correct type. `prediction` cannot
  be a trained feature/target for `predict()`; use the corresponding value-only
  method instead. `cluster` cannot be a trained feature for `addClusterColumn()`;
  use `getLabels()` separately. Training itself still accepts those names.
- Cluster annotation and silhouette require exactly the training rows in original
  order. Matching row count cannot establish row identity. Column order can differ
  for silhouette. Singletons contribute zero; noise is excluded; fewer than two
  non-noise clusters return zero. Scoring accumulates distances in O(n²*d + n*k)
  time without an n-by-n distance matrix.
