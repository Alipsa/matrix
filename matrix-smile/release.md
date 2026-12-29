# Matrix-smile release history


## v0.3.0-SNAPSHOT (development)

### Bug Fixes
- Preserve mixed column class metadata under Groovy 6.0.1 generic inference.
- Feature preprocessing validates requested column names consistently, including
  scaler and encoder fits/transforms; chained one-hot selections still resolve
  each name against the preceding encoding's result.

- K-means predictions and PCA transforms bind features by training column names,
  accept reordered columns, ignore extra columns, and reject missing/null features.
- Classifier confusion matrices and evaluation retain all trained classes when
  test truth/predictions omit classes; absent-class support remains zero.
- One-hot encoding consistently uses Java category equality: BigDecimal values
  `1.0` and `1.00` generate separate, mutually exclusive columns.
- DataFrame filtering and empty slices preserve nominal/ordinal mappings,
  unused category levels, and nullable column schema.
- Scaler refits replace previous parameter maps. A failed refit, including a
  conversion failure after processing valid columns, preserves the previous fit.
- Silhouette singletons contribute zero; coincident points avoid division by
  zero. Distances are accumulated once per point pair instead of rescanning
  each cluster. Existing noise exclusion and single-cluster zero conventions remain.
- PCA by retained variance calculates the component count explicitly, avoiding
  Smile 4.4.2's off-by-one projection bug (including zero-component failures).
- Normality tests use a Lilliefors calibration with stable two-pass sample
  moments (ddof=1), including large-offset observations. Existing signatures
  remain deterministic with one sort/CDF pass, not a resampling default.
- Two-sample KS tests no longer sort either caller array in place.
- Train/test splitting rejects empty training partitions; both ordinary and
  stratified splitting reject NaN ratios (infinities remain rejected).
- Equal-width binning requires positive bin counts, finite values and at least
  one non-null value. Constant columns map to zero; nulls are retained, and the
  maximum is included in the last bin. All-null median filling fails clearly.
- Matrix Poisson fitting requires two non-null, finite, non-negative integer
  Numbers within the int range, rather than silently truncating fractions.
- Prediction/cluster annotation appends or replaces an unrelated output column
  with the correct type/position on a clone, preserving Matrix name/index metadata.
  Trained feature/target names are protected; cluster annotations and silhouette
  require the saved training row count and original row order.

- Equal-width binning uses primitive double arithmetic, scaling only overflowing
  ranges. This removes per-value BigDecimal work and correctly classifies
  subnormal midpoints and decimal bin edges while retaining finite-value/null/constant
  guards. Internal edges belong to the upper bin; adjacent lower values stay below it.
- Both Matrix normality overloads report the column name when fewer than five
  observations remain; all overloads share the same minimum-sample constant.
- Lilliefors calibration reads its probability grid from the packaged header and
  validates numeric values, row dimensions/order and asymptotic coefficient
  dimensions during loading, reporting malformed resources explicitly.

### Improvements
- Silhouette scoring maps row labels to primitive cluster indices once and
  reuses its distance-sums buffer, avoiding per-pair map lookups and per-point
  buffer allocation.
- Timing benchmarks tagged `slow` are excluded from ordinary tests. Include them
  explicitly with `-PrunSlowTests=true` (default false); performance comparison
  benchmarks use warmed runs with alternating execution order. Baseline comparisons
  use release tag `matrix-smile-0.2.1` and fail if Git or the tag is unavailable
  (fetch tags with `git fetch --tags`).
- Share constant null-filling with core via Column.replaceNulls on a single copied
  Matrix, and delegate dropna to withoutNullRows; retain legacy declared types,
  empty selected-column dropna behavior, and results without index configuration.
  `SmileFeatures.fillna(data, 'country', 'Unknown')` and
  `SmileFeatures.dropna(data, ['price'])` return new matrices without changing data.

- Add opt-in `ksTestNormality(double[], int resamples, long seed)` and
  `ksTestNormality(Matrix, String, int resamples, long seed)` simulation overloads.
  Both parameters are required; local RNG state is isolated. Cost is
  O(resamples * n log n); p=(exceedances+1)/(resamples+1).

### Dependencies
- Align runtime SLF4J API 2.0.17 → 2.0.20, Commons IO 2.20.0 → 2.22.0, and
  Commons Codec 1.19.0 → 1.23.0 with the shared catalog. Direct runtime
  declarations carry these baselines to POM-only consumers; Gradle compile
  classpaths can retain the upstream versions. These are version-alignment
  changes, not claims of security fixes.
- Retain Smile 4.4.2, JavaCPP 1.5.12, OpenBLAS 0.3.30-1.5.12, ARPACK-NG
  3.9.1-1.5.12 and DuckDB JDBC 1.4.0.0. Native upgrade candidates were not adopted
  without the required platform validation; unused DuckDB I/O remains outside scope.
- Package statsmodels 0.14.6 BSD-licensed Lilliefors table/asymptotic data and
  attribution at `META-INF/statsmodels-LICENSE.txt`; no Python runtime dependency.

### Compatibility
- Built with Groovy 6.0.2. A Groovy 6 runtime is required; on Groovy 5 loading Matrix
  fails with IllegalStateException, or other paths can fail with NoSuchMethodError.
- Requires matrix-core 4.0.0 or later (development dependency 4.0.0-SNAPSHOT), now
  published as an API dependency because Smile is excluded from matrix-bom.
  Direct Maven core declarations must select 4.0.0+ to avoid nearest-wins downgrades.
- Unknown columns in fillna, fillnaMean, fillnaMedian, binning, scaler fits,
  LabelEncoder/OneHotEncoder fit/transform, and labelEncode/oneHotEncode now throw
  IllegalArgumentException instead of IndexOutOfBoundsException. Update catch
  clauses accordingly. Required null column lists/names also fail explicitly;
  standardize, ordinary normalize, and scaler fits retain their default selection.

- Normality tests now require five finite, nonconstant observations after Matrix
  null/NaN compaction. Their result method labels identify Lilliefors approximation
  or simulation. Corrected p-values can change significance decisions.
- The approximation's statsmodels table fallback has a **0.990 p-value ceiling**;
  unlike R's lillie.test it does not return 1. The small-p formula still permits
  values below 0.001. The opt-in simulation overload is not capped at 0.990.
- Matrix Poisson fitting rejects numeric strings such as `'3'` previously accepted
  by Groovy coercion; explicitly convert the column to Number values first.
- `predict()` rejects models whose trained feature or target is named `prediction`;
  use predictLabels/predictClasses/predictValues instead. `addClusterColumn()`
  rejects a trained `cluster` feature; retrieve labels separately. Neither path
  silently overwrites model inputs. An unrelated old annotation can be replaced.

## v0.2.1, 2026-09-22
- Use the centrally configured static compilation and remove redundant annotations.
- Resolve CodeNarc violations without changing the public API.

## v0.2.0, 2026-05-23
Bug fixes and API improvements.

### Bug Fixes
- **tTestTwoSample**: `equalVariance` parameter is now properly wired to Smile's pooled-variance t-test instead of being ignored
- **tTestTwoSample(Matrix, ...)**: `equalVariance` parameter was missing from the Matrix overload; it now accepts `equalVariance` (default `false`) matching the array overload
- **MinMaxScaler**: Added missing `transform()` method for fit-then-transform workflows; calling `transform()` before `fit()` now throws `IllegalStateException`
- **SmileClassifier.randomForest**: `ntrees` parameter was silently ignored — the model always used Smile's defaults; now correctly passed via `RandomForest.Options(ntrees)`
- **SmileClassifier.randomForest**: `ntrees <= 0` now throws `IllegalArgumentException` instead of silently producing an invalid model
- **SmileFeatures.dropna(columns)**: Unknown column names now throw `IllegalArgumentException` naming the bad column instead of `IndexOutOfBoundsException`
- **SmileFeatures.fillnaMean**: All-null column no longer silently fills with `NaN`; throws `IllegalArgumentException`
- **SmileFeatures.binning(edges)**: Values outside the edge range now throw `IllegalArgumentException` instead of silently producing `null` entries
- **SmileFeatures.normalize(columns, min, max)**: `min >= max` now throws `IllegalArgumentException` instead of producing nonsensical output
- **SmileFeatures.logTransform**: Values ≤ −1 now throw `IllegalArgumentException` with the column name and row index for easier diagnosis
- **SmileFeatures.sqrtTransform**: Negative values now throw `IllegalArgumentException` with the column name and row index instead of a context-free `ArithmeticException`
- **SmileData.bootstrap**: `sampleSize` values that are neither `−1` (full size) nor a positive integer (e.g. `0`, `−2`) now throw `IllegalArgumentException`

### API Improvements
- **CorrelationMethod enum**: Added `PEARSON`, `SPEARMAN`, `KENDALL` enum for type-safe correlation method selection
- **Correlation convenience overloads**: `correlationMatrix(matrix, CorrelationMethod)`, `pValueMatrix(matrix, CorrelationMethod)`, and `correlationWithSignificance(matrix, CorrelationMethod)` — no need to pass `null` for columns when selecting a method
- **String overloads**: `correlationMatrix`, `pValueMatrix`, and `correlationWithSignificance` retain backward-compatible `String` overloads (`"pearson"`, `"spearman"`, `"kendall"`) that delegate to the enum
- **powerTransform**: Parameter changed from `double` to `Number` for better Groovy ergonomics; passing `null` now throws `IllegalArgumentException`
- **SmileClassifier.getModel()**: New getter exposes the underlying Smile `DataFrameClassifier` model

### Documentation
- **README**: Updated dependency versions (groovy 5.0.6, matrix-core 3.7.1, matrix-smile 0.2.0)
- **release.md**: Corrected v0.1.0 feature list to reflect only shipped functionality

---

## v0.1.0, 2026-01-31
Initial release providing integration between Matrix and Smile (Statistical Machine Intelligence and Learning Engine).

### Core Features
- **DataframeConverter**: Bidirectional conversion between Matrix and Smile DataFrame with support for 18 data types
- **SmileUtil**: Pandas-like utility functions for data exploration and manipulation
  - Statistical summary (describe), column information (info), frequency tables
  - Sampling (random, by count, by fraction, with seed)
  - Head/tail operations, null detection and counting
- **Gsmile Extension Module**: Natural Groovy syntax extensions for Matrix and DataFrame
  - Matrix extensions: toSmileDataFrame(), smileDescribe(), smileSample()
  - DataFrame extensions: toMatrix(), subscript operators (getAt), filtering, iteration
  - Comprehensive test coverage (24 extension method tests)

### Machine Learning Wrappers
- **SmileClassifier**: Wrappers for classification algorithms
  - Decision Trees, Random Forest
  - Model training, prediction, and evaluation with confusion matrices
- **SmileRegression**: Wrappers for regression algorithms
  - Linear Regression (OLS), Ridge Regression, LASSO, Elastic Net
  - Model fitting, prediction, and evaluation metrics (R², MSE, RMSE, MAE)
- **SmileCluster**: Wrappers for clustering algorithms
  - K-Means, DBSCAN
  - Cluster assignment and centroids calculation
- **SmileDimensionality**: Dimensionality reduction techniques
  - PCA (Principal Component Analysis)

### Statistical Analysis (SmileStats)
- **Probability Distributions**:
  - Discrete: Binomial, Geometric, Poisson
  - Continuous: Normal, Exponential, Gamma, Beta, Chi-Squared, T, F, Log-Normal, Weibull
  - PDF, CDF, quantile, and random sample generation
- **Hypothesis Testing**:
  - t-tests (one-sample, two-sample with pooled or Welch's variance, paired)
  - Chi-squared test, F-test, Kolmogorov-Smirnov test
  - Correlation tests (Pearson, Spearman, Kendall) with significance testing
- **Correlation Analysis**:
  - Correlation matrices with p-values
  - Support for Pearson, Spearman, and Kendall correlation methods
- **Random Sampling**: Generate random samples from various distributions

### Feature Engineering (SmileFeatures)
- **Feature Scaling**:
  - StandardScaler (z-score normalization with fit/transform workflow)
  - MinMaxScaler (range normalization with fit/transform workflow)
- **Feature Encoding**:
  - One-hot encoding for categorical variables
  - Label encoding for ordinal variables
- **Transformations**: Log, square root, and power transformations
- **Binning**: Equal-width and custom edge binning
- **Imputation**: Missing value handling with mean, median, or constant strategies
- **Data Cleaning**: dropna for null-containing rows

### Code Quality
- Comprehensive @CompileStatic annotation throughout for type safety and performance
- Modern Groovy 5.0+ switch expression syntax (arrow operators)
- Extensive GroovyDoc documentation
- Comprehensive test coverage (274+ tests across 10 test files)
- Idiomatic Groovy code (as double instead of .doubleValue(), NumberExtension usage)

### Dependencies
- com.github.haifengl:smile-core 4.4.2
- Requires Java 21 (Smile 4.x not compatible with Java 22+)
- Requires Groovy 5.0+ (for modern switch expression syntax)
