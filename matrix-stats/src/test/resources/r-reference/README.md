# R reference values

These scripts regenerate the expected values used by the statistical regression tests.
The reference environment is R 4.6.1. Tests read literals or CSV fixtures from the
classpath and never run R or require R packages at build time.

From the repository root, run:

```sh
Rscript matrix-stats/src/test/resources/r-reference/distributions.R
Rscript matrix-stats/src/test/resources/r-reference/normality.R
Rscript matrix-stats/src/test/resources/r-reference/contingency.R
Rscript matrix-stats/src/test/resources/r-reference/formula.R
Rscript matrix-stats/src/test/resources/r-reference/regression.R
Rscript matrix-stats/src/test/resources/r-reference/timeseries.R
```

`distributions.R` uses base R. `normality.R` requires nortest 1.0.4, installed
in your R library (`install.packages('nortest')`), and prints its version.
The scripts have no parameters and print results to standard output.

`timeseries.R` requires urca 1.3.4 (`install.packages('urca')`) and
regenerates `rw200.csv` in place from `set.seed(42); cumsum(rnorm(200))`.
Run it from the repository root. `regression.R` also uses MASS for robust ellipse covariance.

Additional references:

```sh
Rscript matrix-stats/src/test/resources/r-reference/kde.R
Rscript matrix-stats/src/test/resources/r-reference/ks.R
```

`ks.R` regenerates the 150-observation uniform fixture in place. `timeseries.R`
also regenerates `ar2-200.csv` and prints the direct Ng–Perron MAIC reference.
`contingency.R` requires Exact 3.3 and prints precise Fisher conditional roots.
`normality.R` additionally requires fBasics 4052.98 for D'Agostino references.

## 3.0.0 plan reference check

Run this additional, reference-only probe from the repository root:

```sh
Rscript --vanilla matrix-stats/src/test/resources/r-reference/v3.0.0-plan-check.R
```

It requires lmtest, quantreg, mgcv and MASS in the selected R library. The local
verification used R 4.6.2, lmtest 0.9.40, quantreg 6.1, mgcv 1.9.5 and MASS 7.3.66.
The script has no parameters, prints versions/numeric results and selected installed
R function bodies, and writes no files. `--vanilla` disables user/site profiles and restored
workspaces; the script explicitly sets `RNGkind("Mersenne-Twister", "Inversion", "Rejection")`
before its seeded data generation. Seeds and model options are explicit in the script. It probes DW/Pan, quantreg quartiles and seeded large inputs, loess surfaces
and zero-cell/subset/NA/zero-weight domain behavior, and GAM cr/tp references, actual cr
knots, unconstrained penalty scaling, structural-rank/log-determinant checks at rho=-20/0/30,
and residual versus profiled REML scale/score. The scale reference assertions are separate from
the score comparison: score agreement alone cannot verify which scale an implementation uses. The DW probes include exact-line, offset and
constant-response residual norms and lmtest DW/p-values. The six-row
loess probe intentionally emits trace/residual-scale warnings. The 3000-knot GAM
probe performs a full reference fit; none of these probes runs during Gradle tests.

See [the recorded evidence](../../../../req/v3.0.0-reference-evidence.md) for
values, the training-range prediction-domain correction, and remaining source,
fixture and Java-implementation checks. This environment differs from the inherited
R 4.6.1/mgcv 1.9.4 references and is recorded separately rather than silently
relabeling their provenance.
