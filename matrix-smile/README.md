# Matrix-Smile

Integration between [Matrix](https://github.com/Alipsa/matrix) and [Smile](https://haifengl.github.io/) (Statistical Machine Intelligence and Learning Engine).

## Requirements

- **JDK 21.** Smile 4.x is published as Java 21 bytecode (class file major version 65),
  so it will not load on an older JDK. matrix-smile itself compiles with
  `options.release = 21`. The module is built and tested on JDK 21.
- **Groovy 6.0+** (matrix artifacts are compiled with Groovy 6 and require a Groovy 6 runtime).

## Installation

Add the dependency to your build.gradle:

```groovy
implementation 'org.apache.groovy:groovy:6.0.2'
implementation 'se.alipsa.matrix:matrix-core:4.0.0-SNAPSHOT'
implementation 'se.alipsa.matrix:matrix-smile:0.3.0-SNAPSHOT'
```

## Choosing the Smile version

matrix-smile 0.3.0-SNAPSHOT is built and tested against **Smile 4.4.2**, which it declares as an
`api` dependency, so you get Smile transitively:

```
se.alipsa.matrix:matrix-smile:0.3.0-SNAPSHOT
├── com.github.haifengl:smile-core:4.4.2
│   └── com.github.haifengl:smile-base:4.4.2   (smile.data, smile.stat, smile.math)
├── org.slf4j:slf4j-api:2.0.20                (runtime)
├── commons-io:commons-io:2.22.0             (runtime)
└── commons-codec:commons-codec:1.23.0       (runtime)
```

`smile-core` holds the model packages (`smile.classification`, `smile.clustering`,
`smile.regression`, ...), while `smile-base` holds `smile.data.DataFrame`,
`smile.data.type.*` and `smile.stat.*`. matrix-smile uses both, so if you manage Smile
yourself, keep the two artifacts on the same version.

### Supported versions

| Smile version | Status with matrix-smile 0.3.0-SNAPSHOT                                          |
|---------------|-------------------------------------------------------------------------|
| 4.4.2         | Built and tested against this version                                   |
| Other 4.x     | Expected to work, not tested                                            |
| 5.x and later | **Not supported** — requires Java 25 (class file major 69), and the API has changed across major versions |

### Overriding the version within 4.x

Gradle resolves conflicts by picking the **highest** version, so declaring a newer 4.x
release is enough to upgrade:

```groovy
implementation 'se.alipsa.matrix:matrix-smile:0.3.0-SNAPSHOT'
// any 4.x newer than 4.4.2 wins over the transitive version
implementation 'com.github.haifengl:smile-core:4.5.0'
```

Declaring an **older** version has no effect on its own — Gradle still resolves 4.4.2.
Downgrade with a strict version:

```groovy
implementation('com.github.haifengl:smile-core') {
  version { strictly '4.4.0' }
}
```

...or force it for every configuration:

```groovy
configurations.all {
  resolutionStrategy.force 'com.github.haifengl:smile-core:4.4.0'
}
```

Maven resolves by nearest definition, so a direct `<dependency>` wins in either direction:

```xml
<dependency>
  <groupId>com.github.haifengl</groupId>
  <artifactId>smile-core</artifactId>
  <version>4.4.0</version>
</dependency>
```

### Supplying Smile yourself

`smile-core` is licensed under **GPL-3.0** while matrix-smile is MIT. If you do not want
Smile pulled into your dependency graph implicitly, exclude it and add the version you
have vetted:

```groovy
implementation('se.alipsa.matrix:matrix-smile:0.3.0-SNAPSHOT') {
  exclude group: 'com.github.haifengl'
}
implementation 'com.github.haifengl:smile-core:4.4.2'
```

```xml
<dependency>
  <groupId>se.alipsa.matrix</groupId>
  <artifactId>matrix-smile</artifactId>
  <version>0.3.0-SNAPSHOT</version>
  <exclusions>
    <exclusion>
      <groupId>com.github.haifengl</groupId>
      <artifactId>smile-core</artifactId>
    </exclusion>
  </exclusions>
</dependency>
<dependency>
  <groupId>com.github.haifengl</groupId>
  <artifactId>smile-core</artifactId>
  <version>4.4.2</version>
</dependency>
```

matrix-smile's public API returns Smile types (`DataframeConverter.convert(Matrix)`
returns `smile.data.DataFrame`), so Smile must be on your compile classpath either way —
excluding it without adding it back fails with `NoClassDefFoundError` at first use.

For the same licensing reason, matrix-smile is excluded from `matrix-bom` and
`matrix-all` as of BOM 2.6.0; add it as a direct dependency.

## Design Principles

1. **Matrix-first API** - All methods accept and return Matrix where possible
2. **Type safety** - Use `@CompileStatic` throughout
3. **Consistency** - Follow patterns from matrix-tablesaw and matrix-stats
4. **Documentation** - Each class has usage examples
5. **Testability** - Comprehensive tests for each wrapper

## Usage

### Converting Between Matrix and Smile DataFrame

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.smile.DataframeConverter
import se.alipsa.matrix.smile.SmileUtil
import smile.data.DataFrame

// Create a Matrix
def matrix = Matrix.builder()
    .data(
        id: [1, 2, 3, 4, 5],
        name: ['Alice', 'Bob', 'Charlie', 'Diana', 'Eve'],
        salary: [50000.0, 60000.0, 55000.0, 70000.0, 65000.0]
    )
    .types([Integer, String, Double])
    .build()

// Convert Matrix to Smile DataFrame
DataFrame df = DataframeConverter.convert(matrix)
// or using SmileUtil
DataFrame df2 = SmileUtil.toDataFrame(matrix)

// Convert Smile DataFrame back to Matrix
Matrix result = DataframeConverter.convert(df)
// or using SmileUtil
Matrix result2 = SmileUtil.toMatrix(df)
```

### Statistical Summary

Get a pandas-like describe() summary of your data:

```groovy
import se.alipsa.matrix.smile.SmileUtil

def matrix = Matrix.builder()
    .data(
        age: [25, 30, 35, 40, 45, 50],
        income: [40000, 55000, 60000, 75000, 80000, 90000]
    )
    .types([Integer, Double])
    .build()

// Get statistical summary (count, mean, std, min, 25%, 50%, 75%, max)
Matrix summary = SmileUtil.describe(matrix)
println summary.content()
```

Output:
```
statistic   age      income
count       6        6
mean        37.5     66666.6667
std         9.354    18257.4188
min         25.0     40000.0
25%         28.75    51250.0
50%         37.5     67500.0
75%         46.25    82500.0
max         50.0     90000.0
```

### Column Information

Get detailed information about each column:

```groovy
Matrix info = SmileUtil.info(matrix)
println info.content()
```

Output:
```
column   type      non-null   null   unique
age      Integer   6          0      6
income   Double    6          0      6
```

### Frequency Tables

Analyze the distribution of categorical data:

```groovy
def matrix = Matrix.builder()
    .data(
        department: ['Sales', 'IT', 'Sales', 'HR', 'IT', 'IT', 'Sales']
    )
    .types([String])
    .build()

Matrix freq = SmileUtil.frequency(matrix, 'department')
println freq.content()
```

Output:
```
value    frequency   percent
IT       3           42.86
Sales    3           42.86
HR       1           14.29
```

### Sampling Data

Take random samples from your data:

```groovy
// Sample by count
Matrix sample = SmileUtil.sample(matrix, 10)

// Sample by fraction (e.g., 20% of rows)
Matrix sample = SmileUtil.sample(matrix, 0.2)

// Reproducible sampling with a seed
Matrix sample = SmileUtil.sample(matrix, 10, new Random(42))
```

### Head and Tail

View the first or last rows:

```groovy
// Get first 5 rows (default)
Matrix first5 = SmileUtil.head(matrix)

// Get first 10 rows
Matrix first10 = SmileUtil.head(matrix, 10)

// Get last 5 rows (default)
Matrix last5 = SmileUtil.tail(matrix)

// Get last 3 rows
Matrix last3 = SmileUtil.tail(matrix, 3)
```

### Null Detection

Check for null values in your data:

```groovy
// Check if any nulls exist
boolean hasNulls = SmileUtil.hasNulls(matrix.column('age'))

// Count null values
int nullCount = SmileUtil.countNulls(matrix.column('age'))
```

### Feature Engineering with SmileFeatures

```groovy
import se.alipsa.matrix.smile.data.SmileFeatures

// Standardization and normalization
Matrix standardized = SmileFeatures.standardize(features)
Matrix normalized = SmileFeatures.normalize(features)

// Categorical encoding (throws on null values)
Matrix oneHot = SmileFeatures.oneHotEncode(matrix, 'category')
Matrix labeled = SmileFeatures.labelEncode(matrix, 'category')

// Stateful encoders: fit on train, apply to test
def le = SmileFeatures.labelEncoder()
le.fit(train, 'color')
Matrix trainEncoded = le.transform(train, 'color')
Matrix testEncoded = le.transform(test, 'color')
String original = le.inverse(0)  // reverse lookup

def ohe = SmileFeatures.oneHotEncoder()
Matrix result = ohe.fitTransform(data, 'color')
// Columns: color_blue, color_green, color_red
```

### Groovy Extensions with Gsmile

```groovy
import se.alipsa.matrix.smile.Gsmile

// Matrix extensions
DataFrame df = Gsmile.toSmileDataFrame(matrix)
Matrix stats = Gsmile.smileDescribe(matrix)
// The following are convenience aliases that delegate to the matrix-core methods
// (Matrix.top, Matrix.bottom, Matrix.info, Stat.frequency, Matrix.sample)
Matrix head = Gsmile.smileHead(matrix, 3)
Matrix tail = Gsmile.smileTail(matrix, 3)
Matrix info = Gsmile.smileInfo(matrix)
Matrix freq = Gsmile.smileFrequency(matrix, 'category')
Matrix sample = Gsmile.smileSample(matrix, 10)

// DataFrame extensions
Matrix converted = Gsmile.toMatrix(df)
DataFrame filtered = Gsmile.filter(df) { row -> (row['age'] as Integer) > 30 }
```

### Statistical Analysis with SmileStats

```groovy
import se.alipsa.matrix.smile.stats.SmileStats

// Fit distributions from double[], List<Number>, or Matrix column
def dist = SmileStats.normalFit([1.2, 2.3, 1.8, 2.1, 1.9] as double[])
def dist2 = SmileStats.normalFit([1.2, null, 1.8, 2.1])  // nulls excluded
def dist3 = SmileStats.normalFit(matrix, 'values')         // from column

// Hypothesis tests
def tTest = SmileStats.tTestOneSample(data, 0.0)
def corr = SmileStats.correlation(x, y, CorrelationMethod.PEARSON)
```

## Supported Data Types

The converter supports the following data types:

| Matrix Type     | Smile Type        |
|-----------------|-------------------|
| Integer/int     | IntType           |
| Long/long       | LongType          |
| Double/double   | DoubleType        |
| Float/float     | FloatType         |
| Short/short     | ShortType         |
| Byte/byte       | ByteType          |
| Boolean/boolean | BooleanType       |
| Character/char  | CharType          |
| String          | StringType        |
| BigDecimal      | DecimalType       |
| LocalDate       | DateType          |
| LocalDateTime   | DateTimeType      |
| LocalTime       | TimeType          |
| Timestamp       | TimestampType     |
| Instant         | InstantType       |
| ZonedDateTime   | ZonedDateTimeType |
| OffsetTime      | OffsetTimeType    |
| Enum            | NominalType       |

## API Reference

### DataframeConverter

| Method                   | Description                       |
|--------------------------|-----------------------------------|
| `convert(DataFrame df)`  | Convert Smile DataFrame to Matrix |
| `convert(Matrix matrix)` | Convert Matrix to Smile DataFrame |
| `getType(DataType type)` | Get Java class for Smile DataType |

### SmileUtil

| Method                                    | Description                               |
|-------------------------------------------|-------------------------------------------|
| `toMatrix(DataFrame df)`                  | Convert Smile DataFrame to Matrix         |
| `toDataFrame(Matrix matrix)`              | Convert Matrix to Smile DataFrame         |
| `describe(Matrix matrix)`                 | Statistical summary of numeric columns              |
| `info(Matrix matrix)`                     | *(deprecated)* Use `Matrix.info()` instead           |
| `frequency(Matrix matrix, String column)` | *(deprecated)* Use `Stat.frequency()` instead        |
| `sample(Matrix matrix, int n)`            | *(deprecated)* Use `Matrix.sample()` instead         |
| `sample(Matrix matrix, double fraction)`  | *(deprecated)* Use `Matrix.sampleFraction()` instead |
| `head(Matrix matrix, int n)`              | *(deprecated)* Use `Matrix.top()` instead            |
| `tail(Matrix matrix, int n)`              | *(deprecated)* Use `Matrix.bottom()` instead         |
| `hasNulls(List values)`                   | Check if list contains nulls                         |
| `countNulls(List values)`                 | Count null values in list                            |

### SmileFeatures

| Method / Class | Description |
|----------------|-------------|
| `standardize(Matrix, List<String>)` | Z-score standardization (mean=0, std=1) |
| `normalize(Matrix, List<String>, min, max)` | Min-max normalization |
| `oneHotEncode(Matrix, String, boolean)` | One-hot encoding (throws on null) |
| `labelEncode(Matrix, String)` | Label encoding (throws on null) |
| `standardScaler()` | Create a reusable StandardScaler |
| `minMaxScaler()` | Create a reusable MinMaxScaler |
| `labelEncoder()` | Create a stateful LabelEncoder |
| `oneHotEncoder()` | Create a stateful OneHotEncoder |

### LabelEncoder

| Method | Description |
|--------|-------------|
| `fit(Matrix, String)` | Learn label mapping from column |
| `transform(Matrix, String)` | Apply mapping (throws on null/unseen) |
| `fitTransform(Matrix, String)` | Fit and transform in one step |
| `getLabels()` | Ordered list of labels |
| `inverse(int)` | Reverse lookup: index to label |

### OneHotEncoder

| Method | Description |
|--------|-------------|
| `fit(Matrix, String)` | Learn categories from column |
| `transform(Matrix, String, boolean)` | Produce binary columns (throws on null/unseen) |
| `fitTransform(Matrix, String, boolean)` | Fit and transform in one step |
| `getCategories()` | Ordered list of categories |

## License

This project is licensed under the MIT License. Note that Smile (`com.github.haifengl:smile-core`),
which matrix-smile depends on via an `api` dependency, is licensed under the GNU General Public
License v3.0 (GPL-3.0), not MIT. Distributing matrix-smile together with smile-core (e.g. as part
of an application) means distributing a combined work that includes GPL-3.0-licensed code, which
is subject to the GPL-3.0's terms. Consult a lawyer if you need advice on how this affects your
specific use case.

### Core compatibility

matrix-smile 0.3.0 requires matrix-core 4.0.0 or later. The development pair is
core 4.0.0-SNAPSHOT and smile 0.3.0-SNAPSHOT. Core is a published transitive API
dependency because Smile is intentionally excluded from matrix-bom. Maven users
who also declare core directly must select 4.0.0 or later: Maven nearest-wins
resolution can override the transitive version with an unsupported older core.
`SmileFeatures.fillna` and `dropna` delegate to core null operations while retaining
legacy declared-type behavior and returning results without index configuration.

To try the SNAPSHOT pair from source, run
`./gradlew :matrix-groovy-ext:publishToMavenLocal :matrix-core:publishToMavenLocal :matrix-smile:publishToMavenLocal`
from a Matrix checkout and add `repositories { mavenLocal(); mavenCentral() }`
to the consuming Gradle build. Maven consumers use the local repository automatically.
The [standalone consumer fixture](src/test/consumer/README.md) gives complete metadata
and runtime verification commands for both publication formats.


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

Runtime overrides align older Smile transitives with the shared catalog and are
published as direct dependencies for Maven consumers. Gradle compileClasspath
can still resolve upstream SLF4J 2.0.17; runtimeClasspath resolves 2.0.20. Native
JavaCPP/OpenBLAS/ARPACK-NG versions remain the Smile 4.4.2 stack; no new native
platform support is claimed. DuckDB's unused transitive I/O dependency is unchanged.

### Running tests and optional benchmarks

```sh
./gradlew :matrix-smile:test
./gradlew :matrix-smile:test -PrunSlowTests=true
./gradlew :matrix-smile:test --tests SmilePerformanceReviewTest -PrunSlowTests=true --rerun
```

Tests tagged `slow`, including timing benchmarks, are excluded by default.
`runSlowTests` is a boolean Gradle property defaulting to `false`; set it to `true`
to include them. The review performance benchmarks compare with statically
compiled sources from the stable release tag `matrix-smile-0.2.1`, including the
original silhouette implementation in `SmileCluster`. Fetch tags with
`git fetch --tags` before running in a shallow clone. Explicit benchmark runs fail
if Git or the release tag is unavailable. They warm both implementations, alternate execution order,
verify identical results on fractional data including exactly representable edges and on the
silhouette fixture, and report medians without timing
assertions. These are local measurements, not performance guarantees.
