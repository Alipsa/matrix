[![Maven Central](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-stats/badge.svg)](https://maven-badges.sml.io/maven-central/se.alipsa.matrix/matrix-stats)
[![javadoc](https://javadoc.io/badge2/se.alipsa.matrix/matrix-stats/javadoc.svg)](https://javadoc.io/doc/se.alipsa.matrix/matrix-stats)
# matrix-stats

For changes in 3.0.0 and runnable migration examples, see [the 3.0.0 usage guide](../docs/tutorial/matrix-stats-3.0.md).

`matrix-stats` adds statistical analysis to Matrix data: correlation, normalization, regression,
formula/model-frame workflows, linear algebra, interpolation, hypothesis tests, time-series
diagnostics, normality tests, native distributions, numerical solvers, and clustering.

## Using the dependency

The recommended setup is to import the Matrix BOM and then declare only the modules you use.
`matrix-stats` publishes Groovy as `compileOnly`, so consumers must add their preferred Groovy
runtime/compiler dependency explicitly.

Gradle:

```groovy
dependencies {
  implementation "org.apache.groovy:groovy:GROOVY_VERSION"
  implementation platform("se.alipsa.matrix:matrix-bom:MATRIX_VERSION")
  implementation "se.alipsa.matrix:matrix-core"
  implementation "se.alipsa.matrix:matrix-stats"
}
```

Maven:

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>se.alipsa.matrix</groupId>
      <artifactId>matrix-bom</artifactId>
      <version>MATRIX_VERSION</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
  <dependency>
    <groupId>org.apache.groovy</groupId>
    <artifactId>groovy</artifactId>
    <version>GROOVY_VERSION</version>
  </dependency>
  <dependency>
    <groupId>se.alipsa.matrix</groupId>
    <artifactId>matrix-core</artifactId>
  </dependency>
  <dependency>
    <groupId>se.alipsa.matrix</groupId>
    <artifactId>matrix-stats</artifactId>
  </dependency>
</dependencies>
```

`matrix-stats` no longer brings in Apache Commons Math at runtime. `commons-math3` is kept as a
test-only dependency to validate the native implementations, so consumers do not need to declare it
unless they use that library directly in their own code.

The public linear algebra facade uses EJML internally via an `implementation` dependency. Consumers
do not need to declare EJML unless they want to use EJML APIs directly in their own code.

## Numeric API Direction

`matrix-stats` is in the middle of an idiomatic Groovy numeric cleanup. Existing APIs still expose
some `double`, `double[]`, and `double[][]` signatures, but the intended public direction is:

- use `Number` in public method parameters
- return `BigDecimal` for public scalar numeric results
- prefer `List<BigDecimal>` and `Grid<BigDecimal>` for public numeric collections
- keep primitive numeric computation only in small internal Java utilities when benchmark results
  justify that implementation detail

## Correlation

```groovy
import static se.alipsa.matrix.stats.Correlation.*
import java.math.RoundingMode

assert 0.95346258924559 == cor([15, 18, 21, 24, 27], [25, 25, 27, 31, 32])
    .setScale(14, RoundingMode.HALF_EVEN)

assert 0.45643546458764 == cor([15, 18, 21, 15, 21], [25, 25, 27, 27, 27], SPEARMAN)
    .setScale(14, RoundingMode.HALF_EVEN)

assert -0.47140452079103173 == cor([12, 2, 1, 12, 2], [1, 4, 7, 1, 0], KENDALL)
```

## Normalization

```groovy
import se.alipsa.matrix.core.ListConverter
import se.alipsa.matrix.stats.Normalize

List<BigDecimal> values = ListConverter.toBigDecimals([1200, 34567, 3456, 12, 3456, 985, 1211])

assert [-0.1508444, 0.8147756, -0.0855572, -0.1852244, -0.0855572, -0.1570664, -0.1505261] ==
    Normalize.meanNorm(values, 7)
```

## Linear Regression

```groovy
import se.alipsa.matrix.stats.regression.LinearRegression

def x = [2.7, 3, 5, 7, 9, 11, 14]
def y = [4, 5, 7, 10.8, 15, 20, 40]
def model = new LinearRegression(x, y)

assert -6.23971066 == model.getIntercept(8)
assert 2.81388732 == model.getSlope(8)
assert 30.34082454 == model.predict(13, 8)
```

## Linear Algebra

`matrix-stats` exposes a public dense linear algebra facade in `se.alipsa.matrix.stats.linalg.Linalg`.
The facade accepts `Matrix`, `Grid`, and list-backed numeric vectors, performs computations in
`double` precision internally, and returns:

- `Matrix` for inverse results from `Matrix` inputs
- `Grid<BigDecimal>` for inverse results from `Grid` inputs
- `BigDecimal` for scalar results such as `det(...)`
- `List<BigDecimal>` for vector results such as `solve(A, b)` and `eigenvalues(...)`
- `SvdResult` for singular value decomposition from `Matrix` and `Grid` inputs

Matrix-shaped computed outputs use synthetic column names (`c0`, `c1`, ...) because inverse and
decomposition result spaces do not preserve the semantics of the original input column labels.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.core.Grid
import se.alipsa.matrix.stats.linalg.Linalg

Matrix source = Matrix.builder()
    .columnNames(['x', 'y'])
    .rows([
        [4.0, 7.0],
        [2.0, 6.0]
    ])
    .types([Double, Double])
    .build()

List<BigDecimal> coefficients = Linalg.solve(source, [1.0, 0.0])
assert [0.6, -0.2] == coefficients

BigDecimal determinant = Linalg.det(source)
assert determinant == 10.0

Matrix inverse = Linalg.inverse(source)
assert ['c0', 'c1'] == inverse.columnNames()
assert Math.abs((inverse[0, 0] as double) - 0.6d) < 1e-9

Grid<Number> grid = new Grid<Number>([
    [4.0, 7.0],
    [2.0, 6.0]
])
Grid<BigDecimal> inverseGrid = Linalg.inverse(grid)
assert inverseGrid[0, 0] == 0.6

def svd = Linalg.svd(grid)
assert svd.singularValues.size() == 2
assert svd.reconstruct()[0, 0] == 3.0
```

For matrices with many more rows than columns, `Linalg.compactSvd(...)` retains only the
singular vectors needed for reconstruction and avoids allocating complete orthogonal bases.

## Principal Component Analysis

`Pca` reduces numeric Matrix columns to ordered, uncorrelated principal components. Fit once,
then use `project(...)` for fitted or new data, `scores(...)` for one fitted component,
`loadings()` for feature weights, and `explainedVariance()` to select a component count.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.dimred.Pca

Matrix measurements = Matrix.builder('measurements')
    .columnNames(['height', 'weight', 'age'])
    .rows([
        [170.0, 65.0, 30.0],
        [180.0, 80.0, 45.0],
        [160.0, 55.0, 25.0],
        [175.0, 72.0, 35.0]
    ])
    .types([Double, Double, Double])
    .build()

// columns defaults to all columns; center defaults to true; scale defaults to false.
Pca pca = Pca.fit(measurements)
Matrix firstTwoComponents = pca.project(2)
assert ['PC1', 'PC2'] == firstTwoComponents.columnNames()

// Scale is useful when source columns use different units.
Pca scaled = Pca.fit(measurements, ['height', 'weight', 'age'], true, true)
List<BigDecimal> variance = scaled.explainedVariance()
Matrix loadings = scaled.loadings()

Matrix futureMeasurements = measurements.subset(0..1)
Matrix projectedFuture = scaled.project(2, futureMeasurements)
```

`fit(matrix, columns = null, center = true, scale = false)` requires non-empty numeric,
finite selected columns. `scale = true` rejects constant columns because their standard
deviation is zero. The model has `min(rowCount, selectedColumnCount)` components; with
centering, at most `min(rowCount - 1, selectedColumnCount)` have non-zero variance. A
degenerate unscaled input returns zero explained variance for every component.

## Interpolation

`matrix-stats` exposes public linear interpolation utilities in
`se.alipsa.matrix.stats.interpolation.Interpolation`.

The current v2.4.0 scope is intentionally narrow:

- linear interpolation only
- idiomatic Groovy numeric inputs with `BigDecimal` scalar results
- explicit `(x, y, targetX)` interpolation as the primitive operation
- convenience overloads for evenly spaced numeric series and Matrix/Grid-backed columns
- no extrapolation: target positions outside the supported domain are rejected

The public `SplineBasisExpander.naturalCubicSplineBasis` utility retains its legacy df semantics.
Formula GAM smooths use separate fitted cr/tp bases; the utility is not their implementation.

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.interpolation.Interpolation

assert 5.0 == Interpolation.linear(
    [0.0, 2.0, 4.0],
    [0.0, 10.0, 20.0],
    1.0
)

assert 30.0 == Interpolation.linear([10.0, 20.0, 40.0], 1.5)

Matrix points = Matrix.builder()
    .columnNames(['time', 'value'])
    .rows([
        [1.0, 3.0],
        [2.0, 6.0],
        [4.0, 12.0]
    ])
    .types([Double, Double])
    .build()

assert 9.0 == Interpolation.linear(points, 'time', 'value', 3.0)
```

## Formula Models

The formula pipeline supports a focused R-style subset for model-frame evaluation and
fit-method dispatch:

- additive terms and intercept control: `y ~ x + z`, `y ~ 0 + x`
- interactions and shorthand expansion: `:`, `*`, `^`, `/`
- quoted identifiers: `` `gross margin` ~ `unit price` ``
- transformed numeric terms: `log(x)`, `sqrt(x)`, `exp(x)`, `I(x + 1)`
- polynomial terms: `poly(x, 3)`
- smooth terms for GAMs: `s(x)` (k=10, tp), `s(x, k=7, bs="cr")`, and legacy positional `s(x, 6)` (k=7, tp)

The Groovy-native closure DSL, `Formula.build { y | x + group }`, relies on dynamic
`propertyMissing` lookup for bare column names and is not supported inside `@CompileStatic`
callers; use string formulas or a `@CompileDynamic` helper there. In that DSL, write
intercept removal as `noIntercept + x` rather than `0 + x`.

Example:

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.formula.NaAction
import se.alipsa.matrix.stats.regression.FitRegistry

Matrix data = Matrix.builder()
    .columnNames(['y', 'x', 'group'])
    .rows([
        [1.0, 1.0, 'A'],
        [2.0, 2.0, 'B'],
        [3.0, 3.0, 'A'],
        [4.0, 4.0, 'B']
    ])
    .types([BigDecimal, BigDecimal, String])
    .build()

def frame = ModelFrame.of('y ~ x + group', data)
    .naAction(NaAction.OMIT)
    .evaluate()

def lm = FitRegistry.instance().get('lm').fit(frame)
assert lm.fittedValues.length == data.rowCount()
assert lm.fittedList.size() == data.rowCount()

// Environment vectors are aligned with the original data rows, before subset and NA handling.
def externalFrame = ModelFrame.of('y ~ I(exposure + adjustment)', data)
    .environment([
        exposure: [1.0, 2.0, 3.0, 4.0],
        adjustment: [0.1, 0.2, 0.3, 0.4]
    ])
    .evaluate()
assert externalFrame.data.rowCount() == data.rowCount()
```

Every environment variable referenced by the formula must provide exactly one value per original
data row. This also applies inside unary, arithmetic, grouped, and transformed expressions. Extra
environment entries that the formula does not reference are ignored.

Supported fit methods through `FitRegistry`:

- `lm` for ordinary least squares
- `rq` for quantile regression (`tau=0.5`)
- `loess` for univariate local regression (degree 2, interpolated surface)
- `gam` for additive models using `s(...)` smooth terms

Current limitations:

- transformed responses on the left-hand side are not supported
- `na.action` supports only `OMIT` and `FAIL`
- `loess` supports only a single predictor
- `lm`, `rq`, `loess`, and `gam` reject unsupported frame metadata rather than silently ignoring it:
  `lm`, `rq`, and `gam` reject weights and offsets; `loess` rejects offsets
- smooth terms cannot be used inside interactions such as `s(x):z` or `s(x) * z`

## Groovy Formula DSL

The string formula parser and the Groovy operator DSL cover the same supported model-frame subset.
Use string formulas when you want explicit R-style source text, or the Groovy DSL when you want
direct column references and operator syntax.

```groovy
def stringFrame = ModelFrame.of('y ~ x + group + x:group', data).evaluate()

def dslFrame = ModelFrame.of(data) {
    y | x + group + (x % group)
}.evaluate()
```

The Groovy DSL uses deferred syntax in two places:

- `|` instead of `~`
- `noIntercept` instead of `0 +`

```groovy
def frame = ModelFrame.of(data) {
    y | noIntercept + x + group
}
```

The operator DSL is intentionally dynamic. Bare names such as `y`, `x`, and `group` are resolved
through `propertyMissing`, and the infix formula syntax relies on Groovy operator dispatch. That is
what keeps the DSL compact, but it also means it should live in dynamic Groovy code. In
`@CompileStatic` callers, prefer string formulas or isolate the DSL inside a `@CompileDynamic`
helper.

`I { ... }` has a deliberately narrow arithmetic scope that matches the existing supported string
formula subset. Inside `I { ... }`, use only:

- numeric literals
- unary minus
- `+`, `-`, `*`, `/`, and `**`
- transform helpers already supported by the formula parser, such as `log(x)`, `sqrt(x)`, and `exp(x)`

```groovy
def transformedFrame = ModelFrame.of(data) {
    y | x + I { (x + 1) * z }
}.evaluate()
```

For model fitting, you can either go through `FitRegistry` or use the Groovy convenience entry
points in `FitDsl`:

```groovy
import static se.alipsa.matrix.stats.regression.FitDsl.gam
import static se.alipsa.matrix.stats.regression.FitDsl.lm
import static se.alipsa.matrix.stats.regression.FitDsl.loess

def lmFit = lm(data) {
    y | x + group + interaction(x, group)
}

def loessFit = loess(data) {
    y | x
}

def gamFit = gam(data) {
    y | smooth(time, 6) + group
}
```

## T-tests

Use `Welch` for the default unequal-variance two-sample test, and `Student` when you explicitly want
the equal-variance or paired formulations.

```groovy
import se.alipsa.matrix.stats.ttest.Student
import se.alipsa.matrix.stats.ttest.Welch

def sample1 = [1.2, 1.4, 1.5, 1.3, 1.6]
def sample2 = [2.1, 1.9, 2.0, 2.2, 2.1]

def welch = Welch.tTest(sample1, sample2)
def student = Student.tTest(sample1, sample2, true)
def paired = Student.pairedTTest([85, 78, 92, 91], [88, 80, 93, 94])

assert welch.pVal < 0.05
assert student.df == sample1.size() + sample2.size() - 2
assert paired.n1 == 4
```

## Time Series Stationarity

```groovy
import se.alipsa.matrix.stats.timeseries.UnitRoot

def series = [1.2, 1.5, 1.3, 1.6, 1.4, 1.7, 1.5, 1.8, 1.6, 1.9, 1.7, 2.0]
def result = UnitRoot.test(series, 'drift', 0)

println(result.summary())
println(result.isStationary() ? 'Stationary' : 'Needs differencing')

// A positive lag is used exactly by both ADF and ADF-GLS.
def fixedLagResult = UnitRoot.test(series, 'trend', 1)
assert fixedLagResult.adfResult.lag == 1
assert fixedLagResult.adfGlsResult.lags == 1
```

`UnitRoot.test(data, type = 'drift', lags = 0)` accepts `drift` or `trend`. A null or zero lag
selects a bounded lag with ADF-GLS modified AIC and applies it to both augmented tests; a positive
lag from 1 through the sample-specific ADF bound is used exactly. KPSS selects its bandwidth
independently. Input must be finite and non-constant. The composite result is all-or-nothing: if
any component regression or stationarity statistic is undefined for the series, its
`IllegalArgumentException` is propagated rather than returning a partial result. Component
messages can contain lower-level regression diagnostics such as a singular-matrix location.

## Native Distributions

`matrix-stats` now ships native probability distribution implementations for the module's runtime
needs. Public Groovy-facing APIs include `NormalDistribution`, `TDistribution`,
`FDistribution`, `ChiSquaredDistribution`, and `HypergeometricDistribution`.

```groovy
import se.alipsa.matrix.stats.distribution.HypergeometricDistribution
import se.alipsa.matrix.stats.distribution.NormalDistribution

def normal = new NormalDistribution(2, 1.5)
assert 0.5 == normal.cumulativeProbability(2)
assert 2.0 == normal.inverseCumulativeProbability(0.5)

def hyper = new HypergeometricDistribution(37, 21, 17)
assert hyper.supportLowerBound == 1
assert hyper.supportUpperBound == 17
assert hyper.probability(10) > 0
```

## Numerical Solvers

`matrix-stats` also exposes low-level native solvers for common numerical tasks:

- `BrentSolver` for one-dimensional root finding
- `GoalSeek` for spreadsheet-style goal seeking on top of Brent
- `NelderMeadOptimizer` for derivative-free multivariate optimization
- `LinearProgramSolver` for equality-form linear programs with non-negative variables

```groovy
import se.alipsa.matrix.stats.solver.BrentSolver
import se.alipsa.matrix.stats.solver.GoalSeek
import se.alipsa.matrix.stats.solver.LinearProgramSolver
import se.alipsa.matrix.stats.solver.UnivariateObjective

def root = BrentSolver.solve(
    { double x -> x * x - 2.0d } as UnivariateObjective,
    0.0,
    2.0,
    1.0e-12,
    1.0e-12,
    100
)
assert Math.abs((root.rootValue as double) - Math.sqrt(2.0d)) < 1e-10

def goal = GoalSeek.solve(27000, 0, 100) { value ->
    value * 100_000
}
assert (goal.computedValue - 0.27G).abs() < 1e-8G

def solution = LinearProgramSolver.minimize([1.0, 2.0], [[1.0, 1.0]], [1.0])
assert [1.0, 0.0] == solution.pointValues
assert solution.objectiveValue == 1.0
```

## Clustering

```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.Normalize
import se.alipsa.matrix.stats.cluster.KMeans

Matrix data = Matrix.builder('points').data(
  x: [1.0, 1.1, 0.9, 5.0, 5.1, 4.9],
  y: [1.0, 0.9, 1.1, 5.0, 5.2, 4.8]
).types(Double, Double).build()

Matrix normalized = Normalize.minMaxNorm(data)
Matrix clustered = new KMeans(normalized).fit(['x', 'y'], 2, 20, 'cluster', false)

assert clustered.columnNames().contains('cluster')
```

The lower-level `KMeansPlusPlus` API copies input observations and returns defensive assignment and
centroid snapshots. Mutating those returned arrays does not change the input or fitted model.

## More Documentation

- [Tutorial](../docs/tutorial/3-matrix-stats.md)
- [Cookbook](../docs/cookbook/matrix-stats.md)
- [Correlation tests](https://github.com/Alipsa/matrix/blob/main/matrix-stats/src/test/groovy/CorrelationTest.groovy)
- [Normalization tests](https://github.com/Alipsa/matrix/blob/main/matrix-stats/src/test/groovy/NormalizeTest.groovy)
- [Time series tests](https://github.com/Alipsa/matrix/tree/main/matrix-stats/src/test/groovy/timeseries)

## Regression and residual inference in 3.0

The examples below run with Java 21 and matrix-stats 3.0.0 on the Groovy classpath.
For this checkout, run `./gradlew :matrix-stats:test --tests regression.DocumentationExamplesTest`
from the repository root to execute the documented workflows; no R installation is needed.
Applications should depend on `se.alipsa.matrix:matrix-stats:3.0.0` once released
(or publish this checkout to Maven local during development).

<!-- stats3-example: basic -->
```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.regression.*
import se.alipsa.matrix.stats.timeseries.DurbinWatson

Matrix data = Matrix.builder('Example')
    .columns(x: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12],
        y: [3.2, 4.8, 7.3, 8.7, 11.2, 12.9, 15.4, 16.8, 19.1, 20.7, 23.3, 24.9])
    .types(Integer, BigDecimal)
    .build()

def frame = ModelFrame.of('y ~ x', data).evaluate()
def dw = DurbinWatson.testModel(frame)
assert dw.pValue != null

def qr = QuantileRegression.fit((1..12).collect { [it] }, data['y'], 0.5)
def prediction = qr.predictRow([13])
assert prediction instanceof BigDecimal

def rqResult = FitDsl.rq(data, new QuantileOptions(0.5)) { y | x }
def interpolated = FitDsl.loess(data) { y | x }
def direct = FitDsl.loess(data, new LoessOptions(0.75, 2, 'direct', 0.2)) { y | x }
Matrix future = Matrix.builder().columns(x: [13]).types(Integer).build()
assert rqResult.predict(future).size() == 1
assert interpolated.predict(future) == [null]
assert direct.predict(future)[0] != null
```
<!-- /stats3-example -->

`QuantileRegression.fit` takes rectangular predictor **rows**, an aligned response, required
`tau` in (0,1), and `includeIntercept=true` by default. Names are `x1..xp`; the response is
`Y`. Legacy list constructors label their one predictor `X`; Matrix constructors retain column
names. Names and coefficients are immutable snapshots. `predictRow` predicts one row and
`predictRows` predicts multiple rows. Existing `predict(Number)` and `predict(List)` still mean
one scalar predictor and a batch of scalar predictors, respectively; slope/intercept convenience
accessors reject models where that quantity is unavailable. Formula rq uses expanded names in
coefficient order, including `(Intercept)` when present. Its standard errors/list are empty,
`rSquared` is NaN, and `getRSquaredValue()` explains that quantile R² is undefined. Non-unique
solutions can yield different coefficient vertices with the same loss. Weights/offsets and
rank-deficient designs are rejected.

| Options | Defaults and meaning | Validation |
|---|---|---|
| `QuantileOptions(tau)` | tau=0.5, conditional median | finite 0<tau<1 |
| `DurbinWatsonOptions(alternative, exact, includeIntercept)` | greater tests positive autocorrelation; exact=null uses Pan at n<100, normal otherwise; includeIntercept=null uses the frame or true for raw rows | alternative is greater, less, or two.sided; true requests exact (above 1000 observations, warns and uses approximation); false forces approximation; a frame-intercept conflict is an error |
| `LoessOptions(span, degree, surface, cell)` | 0.75, 2, interpolate, 0.2; cell controls grid refinement | finite 0<span<=1, degree 1/2, interpolate/direct, finite cell>0; direct ignores cell |
| `GamOptions()` / `auto(method)` | null lambda selects automatic per-smooth smoothing; method=REML | REML or GCV.Cp only |
| `GamOptions(number)` / `fixed(lambda, method)` | one shared raw multiplier; method=REML evaluates that criterion without selection | finite lambda>=0; explicit null is invalid; no fixed per-smooth list |
| `s(x, k, bs)` | k=10 before constraints, bs="tp"; "cr" is available | k>=3 and <=unique retained x; tp also k<=2000; univariate only |

For raw DW inference, call `DurbinWatson.test(response, predictorRows, options)` with rows
omitting the intercept. Empty rows permit an intercept-only model; empty rows with
`includeIntercept=false` are rejected. Rank-deficient designs are rejected. A saturated or
perfect fit returns null statistic/p-value; one residual degree of freedom retains DW with
null p-value. The response-aware perfect-fit guard is `100*n*epsilon*norm(y)` and deliberately
cannot distinguish genuine noise below that scale. Residuals-only `test(residuals)` needs at
least three observations, has no p-value, and flags only exactly all-zero residuals because y
is unavailable. The old residuals/alternative overload was removed.

Interpolated loess returns null outside the inclusive x range after ModelFrame subset/NA
filtering; retained zero-weight rows count towards that range. The internal kd-tree box is
slightly wider, but does not permit public extrapolation. Local regression uses tricube
weights and `min(n, floor(n*span+1e-5))` neighbors. The grid target is `floor(n*span*cell)`;
zero targets split until singleton/tied leaves or the R-compatible cell/vertex caps, rather
than inventing a cell size of one. Tiny cells may hit a cap and log a warning. Direct mode
fits each query and allows extrapolation. Both modes retain their training x/y/weights and
options; prediction never refits from a new batch. All-constant x, all-zero weights and a
local neighborhood with no usable width/effective weight are rejected descriptively.

### Gaussian GAM, fitted prediction, and migration

For the following complete example, work in the `matrix-stats` directory of this checkout.
The checked-in mcycle fixture comes from MASS and requires no runtime R package.

<!-- stats3-example: gam -->
```groovy
import se.alipsa.matrix.core.Matrix
import se.alipsa.matrix.stats.formula.Formula
import se.alipsa.matrix.stats.formula.ModelFrame
import se.alipsa.matrix.stats.formula.SplineBasisExpander
import se.alipsa.matrix.stats.regression.*

def rows = new File('src/test/resources/r-reference/mcycle.csv').readLines('UTF-8')
    .drop(1).collect { line -> line.split(',').collect { it.toBigDecimal() } }
Matrix mcycle = Matrix.builder('mcycle').columnNames('times', 'accel')
    .rows(rows).types(BigDecimal, BigDecimal).build()
def gam = FitRegistry.instance().get('gam')
def defaultFrame = ModelFrame.of('accel ~ s(times)', mcycle).evaluate()
def fit = gam.fit(defaultFrame)
GamDiagnostics diagnostics = fit.diagnostics as GamDiagnostics
assert diagnostics.criterion == 'REML'
assert diagnostics.edf > 1             // total EDF includes the intercept
assert diagnostics.smoothEdf.size() == 1
assert diagnostics.scale > 0           // RSS / (n - total EDF)
assert diagnostics.remlScale > 0       // profiled Dp / (n - Mp), used by REML
Matrix query = Matrix.builder().columns(times: [5, 20, 40]).types(Integer).build()
assert fit.predict(query).size() == 3

def crFrame = ModelFrame.of('accel ~ s(times, k=10, bs="cr")', mcycle).evaluate()
def cr = gam.fit(crFrame)
def gcv = gam.fit(crFrame, GamOptions.auto('GCV.Cp'))
def fixed = gam.fit(crFrame, GamOptions.fixed(1.0))
assert gcv.diagnostics.remlScale == null
assert fixed.diagnostics.optimizer == 'fixed'
assert fixed.diagnostics.iterations == 0
assert new GamOptions().lambda == null

Matrix linearData = Matrix.builder().columns(
    x: (1..30).toList(), y: (1..30).collect { 2 * it + 1 }).types(Integer, Integer).build()
def linearFrame = ModelFrame.of('y ~ s(x)', linearData).evaluate()
def fixedLinear = gam.fit(linearFrame, GamOptions.fixed(1.0))
assert fixedLinear.predict(linearData).size() == 30
assert fixedLinear.diagnostics.score == null
assert fixedLinear.diagnostics.reml == null
assert fixedLinear.diagnostics.remlScale == null

assert Formula.normalize('accel ~ S(times, 6)').asFormulaString() ==
    'accel ~ 1 + s(times, k=7, bs="tp")'
double[][] legacy = SplineBasisExpander.naturalCubicSplineBasis(mcycle['times'], 6)
assert legacy[0].length == 6
```
<!-- /stats3-example -->

GAM supports Gaussian responses with identity link, one-dimensional tp/cr smooths and ordinary
parametric/factor terms. The solver uses augmented QR, curvature penalties and safeguarded
outer Newton selection. Bayesian standard errors use residual scale and total EDF.
Newton regularization replaces each Hessian eigenvalue by its absolute magnitude, floored at
`max(1e-7, 1e-7 * largestAbsoluteEigenvalue)` (using score-normalized derivatives for GCV).
Selection is local, so different optimizers can reach different criterion minima.
Automatic REML selection rejects exact or near-exact fits with a specific error because the
profiled residual scale is undefined at zero. The test compares residual and response norms
using a relative tolerance of `100 * n * ulp(1.0)`, matching Durbin–Watson's perfect-fit policy.
Fixed-penalty fits still return coefficients, predictions, residual scale, standard errors and
EDF: use `gam.fit(frame, GamOptions.fixed(1.0))` (REML is the default criterion). For negligible
residuals, its `score`, `reml` and `remlScale` diagnostics are null; no criterion selection is
needed to obtain the fit.
Automatic GCV selection normalizes its Newton calculations so changing response units
preserves the selected EDF. On exact or near-linear data, a failed line search can converge
when its predicted improvement is below the larger of `1e-10 * abs(score)` and the score
uncertainty from response-minus-fitted cancellation. This uncertainty uses the same relative
roundoff scale as the perfect-fit check. For scores below residual precision or a decreasing
flat direction, the upper log-smoothing bound (rho=30) is used if its score agrees within that
uncertainty. For REML, a failed line search converges at the current point when the predicted
decrease is below the larger of `1e-10 * max(1, abs(score))` and the residual-cancellation
uncertainty propagated through its profiled log-variance score. An interior minimum is retained.
Both criteria report this as convergence at numerical precision. Search failures distinguish an
exhausted evaluation budget, an iteration limit, a failed line search, and an inadmissible starting
criterion.
`remlScale` profiles `(RSS + beta' S_lambda beta)/(n-Mp)` independently; it is not mgcv's
jointly estimated `reml.scale`. Diagnostics include total `edf`, per-smooth `smoothEdf`, raw
`smoothingParameters`, `normalizedSp`, `scale`, nullable `remlScale`, `score`, `gcv`/`reml`,
`adjustedRSquared`, `devianceExplained`, structural `penaltyRank`/`penaltyNullity`, evaluation/
iteration counts, optimizer, convergence and active bounds. Maps/lists are immutable.
Outward gradients within `1e-6` of either log-smoothing bound (`-20`, `30`) are treated as
active; diagnostics use the same tolerance.
The `smoothEdf`, `smoothingParameters` and `normalizedSp` maps iterate in formula/penalty order,
so their keys and values remain aligned and reproducible across JVM runs.
`normalizedSp` uses the pre-constraint matrix one/infinity norm normalization of this
implementation's unconstrained basis; tp eigenvector conventions can make its values differ
from mgcv sp while preserving fits and scores. Above 2000 unique tp values, deterministic
order-statistic knots replace R's seeded sampling, so exact R parity is not promised there.

Fixed lambda multiplies the **raw** curvature penalty, shared across every smooth. It has a
different meaning from the released 2.5.3 identity-ridge parameter. Predictor units and basis
parameterization affect its strength; fixed(1.0) is not equivalent across differently scaled
covariates or cr/tp bases. Automatic selection adapts each smooth independently. Zero is legal
only with positive residual DF; every public fit requires `n-total EDF > 100*n*epsilon`, and
otherwise fails before constructing scale/SEs. `GamOptions.lambda` is now nullable BigDecimal;
audit old primitive unboxing. No-argument options now select REML instead of fixed lambda=1.

String `s`/`smooth` aliases are case-insensitive. Parsing preserves `S` or `smooth`; normalization
serializes canonical lowercase `s(x, k=10, bs="tp")`, fills defaults and maps positional df to
k=df+1. k below three is raised with one warning per normalization; canonical re-normalization
and basis construction are silent. `s(x,1)` therefore becomes k=3. The DSL named form is
`smooth(times, k:10, bs:'cr')`. Released `SplineBasisExpander.naturalCubicSplineBasis` overloads
remain supported with their original df semantics. Formula lm/rq/loess and DW testModel reject
smooth terms: migrate old implicit unpenalized spline fits to gam. Smooth interactions,
multivariate smooths, GAM weights/offsets, and tensor products are unsupported.

Built-in lm/rq/GAM/loess results predict using frozen training factors/transforms/bases and
coefficient order. No response column is required in new data. Unknown factor levels fail;
aliased lm coefficients also fail descriptively before numeric conversion, including aliases
from expanded interactions. `x+s(x)` removes the already represented linear null direction.
Manual legacy six-argument FitResult construction remains supported but has no prediction state.
The loess breaking changes relative to released 2.5.3 are degree 1→2 and direct→interpolate;
use explicit `new LoessOptions(0.75, 2, 'direct')` when that surface is needed.
