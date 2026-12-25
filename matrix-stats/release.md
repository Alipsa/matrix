# Matrix stats release history

## v3.0.0 (unreleased)
- Preserve t-test statistics and p-values across small measurement units with significant-precision moments and standard errors. Unrounded means may print differently (for example `2` instead of `2.000000000000000`); explicitly rounded accessors retain their formatting.
- Paired-test `sd` now reports the sample standard deviation of complete-pair differences instead of its standard error. Use `result.standardError` (or `getStandardError(decimals)` for display) to obtain the previous quantity; it uses the count of complete pairs after dropping incomplete ones.
- Correct PCA centering and sample-SD scaling at tiny scales, and avoid explained-variance ratio overflow/underflow at extreme scales. Cumulative variance uses exact prefix sums and ends at exactly one for nondegenerate data; the SVD itself remains double precision.
- Preserve small-scale R², mean/z-score normalization, direct BigDecimal t-test helpers and decision-tree leaf predictions/training R² when using older compatible matrix-core versions.
- Make `FitResult` array getters return defensive snapshots. Mutating a returned array no longer changes the fit. Read an array once into a local variable before looping to avoid copying the entire array on every element access.
- Enforce Nelder-Mead's `maxEvaluations` as a hard upper bound across intermediate simplex operations, returning the best evaluated point when exhausted. Iterations count evaluated reflections, including partially completed iterations; budget-limited results can change.
- Reject non-finite Student/Welch observations and non-finite one-sample comparison means with named `IllegalArgumentException` errors; null observations and incomplete pairs are still omitted. NaN and infinity are rejected even in a pair whose other observation is null.
- Give decimal/list `TDistribution` t-test overloads consistent named errors for null samples, indexed null observations, samples with fewer than two observations, and essentially constant data with zero standard error.
- Reject PCA scaling with fewer than two rows descriptively. Scaling always uses centered sample SD, including when `center=false`; uncentered scaling does not switch to root mean square.
- Make all-null normalization result typing explicit for Groovy 6.0.1.

- Built with Groovy 6.0.1. A Groovy 6 runtime is now required; on Groovy 5 it fails with `IllegalStateException` (when `Matrix` is loaded) or `NoSuchMethodError`.
- Correct Shapiro-Wilk, Shapiro-Francia, Lilliefors, Cramér-von Mises and D'Agostino K² statistics and p-values. K² count products no longer overflow at n ≥ 211.
- Preserve extreme normal, t, F and chi-squared tails and allow large-shape incomplete-gamma computations to converge. Add survival probability APIs and use them in hypothesis tests.
- Correct exact two-sample KS to include the observed statistic in its upper tail. Estimated-normal KS now uses the sample standard deviation; its p-values remain conservative, so use Lilliefors for fitted-normal inference.
- Prevent count-product overflow in CMH, Cochran-Armitage and large-sample Ljung-Box statistics; tighten Granger's minimum sample-size guard.
- Use Householder QR for OLS, rectangular time-series solves and DF/ADF-GLS regressions. Rank checks are relative to each predictor and preserve column order. Linear models return aliased coefficients and standard errors as NaN in primitive arrays and null in list accessors.
- Fit polynomial regression in a centered, scaled basis for stable predictions at large predictor offsets. Raw-power coefficients remain available. Rank-deficient polynomial fits retain independent terms in input order.
- Correct factor coding when a no-intercept or interaction-only formula requires full indicators. Existing interaction-only models can now return additional columns.
- Correct CCM causal direction and add an optional random seed for reproducible libraries.
- Omit null observations in t-tests and incomplete pairs in paired tests; reject constant samples descriptively. Preserve Welch degrees of freedom for tiny samples and extreme t-test p-values.
- Treat NaN as missing in formula data and auxiliary vectors. Reject non-finite fit input descriptively. Use relative variation checks and condition-based matrix singularity detection.
- Change loess defaults from released 2.5.3's degree 1/direct surface to degree 2/interpolate, with span 0.75 and cell 0.2. Correct local weights; accept finite span in (0,1]. Use `new LoessOptions(0.75, 2, 'direct')` for direct evaluation/extrapolation. Interpolated prediction returns null outside the retained training-x range, including zero-weight rows in that range.
- Correct the slope sign in logistic-regression output and remove Randomize's internal Groovy annotation dependency.

- Fisher now returns the conditional maximum-likelihood odds ratio and exact confidence interval; `sampleOddsRatio` preserves the corrected sample estimate. All overloads accept `confidenceLevel` (default 0.95); infinite estimates/endpoints are represented by positive Double infinity. Matrix cells must be non-negative integers.
- Correct Barnard's pooled statistic for each possible table. Barnard and Boschloo precompute table probabilities and refine the nuisance-parameter maximum; bounded optimization replaces repeated factorial/Fisher calculations.
- Ellipses match ggplot2: `norm` uses classical sample covariance and the finite-sample F radius, `t` uses robust MASS-style covariance, and `euclid` uses the requested level as its radius. Correct vertical-major-axis orientation and validate at least four points, three segments, and supported types. Chart ellipse statistics share this implementation.
- K-means defaults to squared Euclidean distance; explicit L1 clustering uses coordinate medians and reports absolute-distance cost. Add reproducible facade seeds and a 300-step per-restart limit; small elbow searches return their last candidate.
- Normalize scalar methods return `Number`; integral inputs now produce fractional BigDecimal results. Non-finite scaling inputs yield missing values; Tablesaw preserves missing results. Float/Double types are preserved; singleton standard-score normalization returns null.
- Scott KDE bandwidth matches R `bw.nrd`; all kernels have unit variance. Validate positive finite bandwidth/adjustment and at least two observations. Compact-kernel support and density curves change accordingly.
- DF/ADF use MacKinnon response-surface critical values; ADF-GLS uses ERS values and Ng–Perron MAIC on a common sample. Granger AIC also compares lags on a common sample; automatic lag choices may change.
- Formula columns follow R's term degree and first-appearance order, including factor-fastest interaction expansion; positional coefficient access can change.
- Add exact one-sample KS for untied samples below 100 observations and explicit `exact`/`alternative` controls. Exact matrix powers rescale to avoid overflow for larger forced-exact samples. Large-sample one-sample KS follows R's asymptotics.
- Johansen residualization avoids observation-square projection matrices; decision-tree split evaluation uses sorted running sums.
- Give descriptive failures for empty/degenerate ANOVA and non-finite correlation inputs.
- Add design-aware Durbin–Watson exact Pan inference (automatic for n<100) and normal approximation, with greater/less/two.sided alternatives. Use `test(response, predictorRows, options)` or `testModel(frame, options)`. Remove the misleading `test(residuals, alternative)` overload; `test(residuals)` still computes only DW and needs at least three observations. Saturated/perfect fits have null statistic/p-value; one residual degree of freedom retains DW with null p-value. The response-aware perfect-fit guard deliberately treats rounding-scale noise as unresolvable.
- Replace dense quantile simplex storage with Barrodale–Roberts; add row-oriented multi-predictor `QuantileRegression.fit`, `predictRow`/`predictRows`, immutable names/results, and formula/DSL `rq` (`tau=0.5`). Existing single-predictor constructors and batch `predict(List)` remain. Non-unique solutions can have different coefficient vertices. Formula rq has empty standard errors, NaN R² and a descriptive R² accessor error; weights/offsets and rank-deficient designs are rejected.
- Replace released 2.5.3's natural-spline/identity-ridge GAM with Gaussian curvature-penalized cr/tp regression splines and safeguarded Newton smoothing selection: REML by default, GCV.Cp optional. Bare `s(x)` now means k=10, bs="tp"; cr is explicit. Legacy positional df maps to k=df+1 (minimum k=3 with one normalization warning). `s(x,6)` therefore becomes `s(x,k=7,bs="tp")`; it does not preserve the old basis. The standalone public SplineBasisExpander utility retains both legacy overloads.
- `GamOptions.lambda` is now nullable BigDecimal: no-arg/auto means automatic smoothing, replacing fixed 1.0; audit primitive unboxing. `new GamOptions(number)`/`fixed(number, method)` skip selection. A fixed scalar multiplies every raw curvature penalty without S.scale normalization; its strength depends on predictor units and basis, and may penalize different terms unevenly. Zero disables penalization, but nonpositive residual degrees of freedom are rejected. No per-smooth fixed list is supported.
- GAM diagnostics distinguish residual scale RSS/(n-total EDF) from profiled REML scale Dp/(n-Mp), with EDF-aware Bayesian standard errors, per-smooth EDF, smoothing parameters and scores. Thin-plate knots above 2000 unique values use deterministic order statistics, differing from R's seeded sampling. normalizedSp uses this implementation's unconstrained basis normalization; tp eigenvector conventions need not reproduce mgcv sp.
- Add immutable fitted prediction state for lm/rq/GAM/loess. New batches preserve training factors, transforms, knots and column order; unknown factor levels and aliased lm coefficients are rejected descriptively. Manual six-argument FitResult construction remains supported but has no prediction state. lm, rq, loess and DurbinWatson.testModel reject smooth terms; use gam instead of implicit unpenalized spline fits.
- String formulas now accept case-insensitive s/smooth aliases and named k/bs options with quoted string literals. Parsing preserves spelling; normalization emits canonical `s(x, k=10, bs="tp")`. The DSL supports `smooth(x, k:10, bs:'cr')` through Groovy named-map syntax.

## v2.5.3, 2026-09-22
- Add PCA dimensionality reduction through `Pca.fit(...)`, including compact SVD storage for scalable tall-matrix analysis, projections, loadings, and explained-variance accessors.
- `SvdResult.sigma()` is now sized `U.columns × Vt.rows` so `reconstruct()` works for compact (thin) decompositions; hand-built results with a non-square `U` now get a `k × k` Sigma instead of `m × n`.
- Fix basic `KMeansPlusPlus` initialization so it no longer mutates observations; seeded `pp(false)` centroids, assignments, and WCSS can change because clustering now uses the original data.
- Return defensive snapshots from `KMeansPlusPlus` assignment and centroid accessors so callers cannot mutate input or fitted-model arrays through results.
- Fix Kendall tau-b denominator overflow for large samples.
- Correct `Accuracy.r2()` for constant actual values: perfect predictions return `1`, while imperfect predictions return `0`.
- Restrict aggregate `UnitRoot` tests to `drift` and `trend`; standalone DF and ADF tests continue supporting `none`.
- Make null or zero `UnitRoot` lags use bounded ADF-GLS modified-AIC selection shared by ADF and ADF-GLS instead of forcing lag zero.
- Honor explicit KPSS lags in `0 <= lags < n`, including zero and values above `n.intdiv(3)`; reject negative lags and values at least as large as the sample instead of silently clamping them.
- Give direct KPSS calls descriptive failures for non-finite input, constant or perfectly trending data, and non-finite variance or statistic calculations instead of leaking numeric-conversion exceptions.
- Prevent KPSS statistic-denominator overflow for samples of at least 46,341 observations.
- Reject non-finite and constant data at the aggregate `UnitRoot` boundary before running component tests; component validation failures still abort the all-or-nothing aggregate result.
- Reject non-finite data consistently in direct DF, ADF, and ADF-GLS calls with `IllegalArgumentException('Data contains non-finite values')` instead of allowing undefined statistics or downstream numeric failures.
- Avoid a discarded ADF-GLS fit during automatic aggregate lag selection and clarify that null or zero selects automatically while explicit lags start at one.
- Make `ClusteredPoint` coordinate access truly immutable and cache immutable K-means assignment views, avoiding repeated deep copies while retaining defensive result boundaries.
- Reject null coordinates passed to the public `ClusteredPoint` constructors with a descriptive `IllegalArgumentException` instead of retaining null or leaking a utility-level `NullPointerException`.
- Add allocation-free `ClusteredPoint.dimensions` and `coordinate(index)` access for callers that need to traverse coordinates without requesting a defensive point-array copy.
- Validate referenced formula-environment vectors against the original matrix row count while ignoring unused environment entries.
- Include variables nested in unary, arithmetic, and grouped formula expressions in validation, subset filtering, and NA handling. With `NaAction.OMIT`, affected matrix rows are now omitted instead of failing later during expression evaluation.
- Hoist Grid row views in numeric conversion loops to avoid repeated checked-view allocations without changing conversion results.
- CodeNarc cleanup across the formula, contingency, and cluster packages without behavioral changes.
- Fix `CategoricalEncoder.levels()` null handling and share string-based level ordering with `encode()`.
- String-based ordering can change the treatment-contrast reference level for numeric-valued categorical columns.
- Null categorical values are now encoded as their own `"null"` level instead of throwing.

## v2.5.2, 2026-07-06
- Dependency update: org.ejml:ejml-simple 0.43.1 -> 0.46.0
- Fix `Correlation.corKendall()` so zero-variance inputs return `null` instead of throwing.
- Fix `Normalize` handling of `BigInteger` inputs so min-max, mean, and standard-score normalization preserve fractional results instead of truncating back to integers.
- Fix `Student.tTest(..., equalVariance = null)` auto-detection to use the documented variance ratio rule instead of an absolute variance difference.

## v2.5.1, 2026-07-02
- Add toString to GoalSeek.Result for easier debugging and logging.
- Fix `LinearRegression.summary()` matrix orientation so coefficient labels, estimates, and standard errors align with their column names.
- Fix `Normalize.logNorm()` so negative values return `null` instead of throwing, matching the documented invalid-input behavior.
- Fix confidence ellipses with `type = 't'` to use the finite-sample F-distribution scale instead of the normal chi-squared scale.
- Fix Pearson and Spearman correlation for zero-variance inputs by returning `null` for undefined correlations instead of `0`.
- Fix `Normalize.meanNorm()` null-sentinel handling so Integer and Long inputs match `minMaxNorm()`.
- Add explicit `Normalize.MissingValueType` support for min-max and mean normalization, defaulting undefined results to `null` while allowing callers such as `matrix-tablesaw` to opt into `Float.NaN` or `Double.NaN`.

## v2.5.0, 2026-06-14
- `GoalSeek.solve()` now returns a typed `GoalSeek.Result` with BigDecimal accessors for the computed value, result, and difference. Existing callers that need the previous map-shaped value can use `GoalSeek.solve(...) as Map`.
- Add Groovy-friendly `Number` overloads for `GoalSeek` target, bracket, threshold, and max-iteration arguments.
- Add convenience accessors to `FitResult` for coefficients, standard errors, fitted values, residuals, and `rSquared`.
- Fix `LinearProgramSolver` infeasible equality-form handling so contradictory constraints fail with a clear `IllegalStateException`.
- Validate `Fisher.test(...)` alternatives and reject unsupported values instead of treating them as two-sided tests.
- Avoid integer overflow in Fisher odds-ratio and confidence-interval calculations for large contingency tables.
- Fix matrix-level normalization so numeric columns are selected consistently, nonnumeric columns are preserved, and transformed numeric column metadata is updated.
- Improve `LinearRegression` validation for empty, mismatched, underdetermined, and constant-predictor inputs.
- Correct Brent-Dekker interpolation acceptance in `BrentSolver`, improving `GoalSeek` iteration behavior.

## v2.4.0, 2026-04-23
- Remove Apache Commons Math from the runtime dependency surface; native implementations now cover the distributions, solvers, optimizers, and linear algebra paths that previously needed it.
- Add `se.alipsa.matrix.stats.linalg.Linalg` for dense matrix operations, including inverse, determinant, linear solves, real eigenvalues, and SVD, with Matrix/Grid-friendly return types.
- Add `se.alipsa.matrix.stats.interpolation.Interpolation` for linear interpolation over explicit series, evenly spaced series, Matrix columns, and Grid data.
- Add R-style formula parsing, `ModelFrame`, and a Groovy formula DSL for design-matrix construction, including categorical encoding, dot expansion, NA handling, subsets, weights, offsets, interactions, `poly(...)`, and smooth terms.
- Add formula-based fitting APIs through `FitRegistry`, `FitResult`, and `FitDsl`, with built-in `lm`, `loess`, and `gam` methods.
- Add native `NormalDistribution`, `ChiSquaredDistribution`, and `HypergeometricDistribution`; extend the T and F distribution APIs with Groovy-facing `Number` inputs and `BigDecimal` scalar results.
- Add native `BrentSolver`, `NelderMeadOptimizer`, and `LinearProgramSolver`; `GoalSeek` now uses the native Brent-Dekker solver.
- Move public numeric APIs toward `Number` inputs and `BigDecimal` results, with typed compatibility entry points for Johansen and F-distribution ANOVA helpers where generic overload dispatch was unsafe.
- Improve time-series error handling for singular matrices and unsupported Johansen critical-value dimensions.
- Reject non-integral CCM library-size values instead of silently truncating them.

## v2.3.0, 2026-01-30
**Major expansion with 26+ new statistical tests and comprehensive refactoring**

### New Statistical Tests

#### Contingency Table Tests (6 tests)
- **Fisher's Exact Test**: exact p-values for 2×2 contingency tables
- **Chi-Squared Test**: Pearson, G-test, and Yates' continuity correction
- **Cochran-Armitage Test**: trend test for ordered categorical data (280 lines, 17 tests)
- **Cochran-Mantel-Haenszel Test**: stratified 2×2 tables (255 lines, 17 tests)
- **Barnard's Test**: unconditional exact test (309 lines, 19 tests)
- **Boschloo's Test**: exact unconditional test (311 lines, 21 tests)

#### Normality Tests (8 tests)
- **Shapiro-Wilk Test**: gold standard normality test
- **Shapiro-Francia Test**: variant for large samples (261 lines, 22 tests)
- **Kolmogorov-Smirnov Test**: one-sample and two-sample tests
- **Lilliefors Test**: K-S test with estimated parameters (211 lines, 9 tests)
- **Jarque-Bera Test**: skewness and kurtosis based
- **Anderson-Darling Test**: weighted K-S variant (194 lines, 8 tests)
- **Cramér-von Mises Test**: goodness-of-fit (254 lines, 18 tests)
- **D'Agostino's K² Test**: omnibus normality (248 lines, 19 tests)

#### Time Series Tests (12 tests)
- **Augmented Dickey-Fuller (ADF)**: unit root test (314 lines, 12 tests)
- **ADF-GLS Test**: efficient ADF variant (474 lines, 19 tests)
- **Dickey-Fuller Test**: original unit root test (393 lines, 16 tests)
- **KPSS Test**: stationarity test (243 lines, 12 tests)
- **Durbin-Watson Test**: autocorrelation detection (170 lines, 11 tests)
- **Ljung-Box Test**: autocorrelation in residuals (Portmanteau: 244 lines, 16 tests)
- **Chow Test**: structural breaks (329 lines, 16 tests)
- **Granger Causality Test**: time series causation (366 lines, 15 tests)
- **Johansen Test**: cointegration test (300 lines, 15 tests)
- **Convergent Cross Mapping (CCM)**: nonlinear causality (399 lines, 19 tests)
- **Turning Point Test**: randomness test (193 lines, 21 tests)
- **Unit Root Test**: stationarity testing (289 lines, 20 tests)

#### Regression Enhancements
- **Quantile Regression**: Barrodale-Roberts simplex algorithm (408 lines, 18 tests)
- **Polynomial Regression**: using commons-math3 for polynomial fitting (177 lines)
- **Logistic Regression**: binary classification (443 lines, 12 tests)
- **Decision Tree**: complete implementation (691 lines, 29 tests)
- **RegressionUtils**: diagnostics and standard error calculations

#### Kernel Density Estimation
- **KernelDensity**: Gaussian, Epanechnikov, uniform, triangular kernels (466 lines)
- **BandwidthSelector**: Silverman's rule of thumb, Scott's rule (131 lines)
- **Kernel**: factory for all kernel types (191 lines)

#### Statistical Distributions
- **TDistribution**: native implementation with CDF, p-values (150 lines, 17 tests)
- **FDistribution**: F-distribution for ANOVA (153 lines, 17 tests)
- **SpecialFunctions**: incomplete beta, log gamma (155 lines, 14 tests, 1e-10 accuracy)
- **Ellipse**: confidence ellipses for bivariate normal data (126 lines, 13 tests)

### Code Quality Improvements

#### BigDecimal Consistency
- refactored Student.groovy to use BigDecimal.sqrt() instead of Math.sqrt() (eliminated precision loss)
- refactored Correlation.groovy to use BigDecimal throughout (corPearson, corSpearman, corKendall)
- migrated most statistical calculations to BigDecimal (still some usage of commons math though)

#### DRY Refactoring
- refactored Normalize.groovy: consolidated 4 functions × 6-7 overloads from 800+ lines to ~350 lines
- extracted common normalization logic for logNorm, minMaxNorm, meanNorm, stdScaleNorm variants
- note: logNorm(List) now returns mixed non-numeric lists unchanged, aligning it with minMaxNorm(List), meanNorm(List), and stdScaleNorm(List)
- simplified Result class getters across Student.groovy

#### Performance & Type Safety
- add @CompileStatic to all 51+ classes for type safety and performance
- optimized KMeansPlusPlus: replaced O(m) linear search with O(log m) binary search

### Bug Fixes
- **Critical**: fix incorrect corSpearman implementation (was calculating Pearson, not Spearman)
- fix ChowTest flaky test by using seeded random (was non-deterministic)
- fix division by zero risk in GgStat quantile method
- increase numerical accuracy of distribution tests from 1e-3 to 1e-10 (Apache Commons Math level)

### API Enhancements
- add comprehensive input validation to all statistical tests
- add missing Randomize and Sampler utility classes
- add GroupEstimator for cluster analysis
- add Accuracy enhancements for model evaluation

### Test Coverage
- increased from 14 test files (~27% coverage) to comprehensive test suite
- 450+ total tests across all packages (100% package coverage)

### Documentation
- enhanced documentation for all new statistical tests
- fixed MAE/RMSE documentation in Accuracy.groovy
- added usage examples for all kernel density methods
- added comprehensive GroovyDoc for all new classes

### Dependencies
- add org.apache.commons:commons-math3 for polynomial regression and special functions

## v2.2.0, 2025-06-02
- Ensure that all methods in Normalize can handle all zeroes as input
- Add KMeans clustering
  Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-stats/2.2.0/matrix-stats-2.2.0.jar)

## v2.1.0, 2025-04-01
Jar available at [maven central](https://repo1.maven.org/maven2/se/alipsa/matrix/matrix-stats/2.1.0/matrix-stats-2.1.0.jar)
- add temp implementation of one way anova using commons math.

## v2.0.0, 2025-03-12
- Require JDK 21
- overload Normalize methods with a way to normalize an entire matrix

## v1.1.0, 2025-01-06
- adapt to Matrix 2.2.0

## v1.0.2, 2024-10-31
- adapt to matrix 2.0.0
- Implement GoalSeek

## v1.0.1, 2024-07-04
- Implement Accuracy.evaluatePredictions
- Add DecisionTree and Randomize to support LineCharts

## v1.0.0, 2023-08-06
- initial version able to handle correlations,
- normalization, linear regression, and t-tests
