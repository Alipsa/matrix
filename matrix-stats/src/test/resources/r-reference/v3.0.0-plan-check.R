# Reference-only probes for req/v3.0.0-plan.md; no files are generated or overwritten.
# Run with Rscript --vanilla from the repository root with the packages below installed.
options(digits = 17, warn = 1)
for (pkg in c('lmtest', 'quantreg', 'mgcv', 'MASS')) {
  if (!requireNamespace(pkg, quietly = TRUE)) stop(paste('Required package:', pkg))
}
cat(R.version.string, '\n', R.version$platform, '\n')
for (pkg in c('lmtest', 'quantreg', 'mgcv', 'MASS')) {
  cat(pkg, as.character(packageVersion(pkg)), '\n')
}
RNGkind('Mersenne-Twister', 'Inversion', 'Rejection')
cat('RNGkind:', RNGkind(), '\n')
section <- function(label) cat('\n###', label, '\n')
compare <- function(label, actual, expected, tolerance) {
  delta <- max(abs(as.numeric(actual) - expected))
  cat(label, if (is.finite(delta) && delta <= tolerance) 'PASS' else 'DIFF',
      'max absolute difference:', delta, 'tolerance:', tolerance, '\n')
  if (length(actual) <= 10) print(actual)
  stopifnot(is.finite(delta), delta <= tolerance)
}
section('DW: mtcars exact and approximate, alternatives greater/two.sided/less')
for (form in list(mpg ~ wt, mpg ~ wt + hp)) {
  cat(deparse(form), '\n')
  for (exact in c(TRUE, FALSE)) {
    values <- sapply(c('greater', 'two.sided', 'less'), function(a) {
      fit <- lmtest::dwtest(form, data = mtcars, alternative = a, exact = exact)
      c(DW = unname(fit$statistic), p = fit$p.value)
    })
    cat('exact:', exact, '\n'); print(values)
  }
}
y <- c(5.2, 5.8, 6.9, 7.1, 7.8, 8.9, 9.2, 9.6, 10.9, 11.3,
       11.6, 12.9, 13.4, 13.8, 14.9, 15.5, 15.6, 16.9, 17.6, 18.4)
year <- 1:20
print(lmtest::dwtest(y ~ year))
section('DW: no-intercept eigenvalue filter')
x <- (1:8) - 4.5; y <- c(1.3, -0.8, 0.9, 2.1, -0.4, 1.7, -1.2, 0.6)
X <- matrix(x, ncol = 1); A <- crossprod(diff(diag(8)))
M <- diag(8) - X %*% solve(crossprod(X), t(X))
ev <- Re(eigen(M %*% A)$values)[1:7]
print(ev)
filtered <- ev[ev > 1e-10]
stopifnot(length(filtered) == 6L)
dw <- unname(lmtest::dwtest(y ~ 0 + x)$statistic)
pan <- function(d, eigenvalues) {
  .Fortran('pan', as.double(c(d, eigenvalues)), as.integer(length(eigenvalues)),
           as.double(0), as.integer(15), x = double(1), PACKAGE = 'lmtest')$x
}
compare('filtered Pan', pan(dw, filtered), 0.649541878, 1e-9)
compare('unfiltered Pan', pan(dw, ev), 0.807904798, 1e-9)
section('DW: Pan exact maximum and degeneracies (lmtest behavior, not planned policy)')
ev <- sort(2 - 2*cos(pi*(1:4)/5), decreasing = TRUE)
print(c(atMax = pan(max(ev), ev), belowMax = pan(max(ev)-1e-12, ev), middle = pan(2, ev)))
stopifnot(is.nan(pan(max(ev), ev)), pan(max(ev)-1e-12, ev) == 1, abs(pan(2, ev)-0.5) < 1e-12)
perfect_fit_probe <- function(label, x, y) {
  cat(label, '\n')
  fit <- lm(y ~ x)
  print(c(n = length(y), residualNorm = sqrt(sum(residuals(fit)^2)),
          threshold = 100*length(y)*.Machine$double.eps*sqrt(sum(y^2))))
  result <- lmtest::dwtest(y ~ x)
  print(c(DW = unname(result$statistic), p = result$p.value))
}
x <- 1:6
perfect_fit_probe('exact line: y=2+3*x', x, 2+3*x)
for (offset in c(1e4, 1e6, 1e8)) {
  perfect_fit_probe(paste('offset:', offset), x, offset+3*x)
}
perfect_fit_probe('constant y=3', x, rep(3, length(x)))
x <- 1:50
perfect_fit_probe('n=50 offset=1e6', x, 1e6+3*x)
print(lmtest::dwtest(dist ~ speed, data = cars[1:3, ]))
print(lmtest::dwtest(mpg ~ wt + hp, data = mtcars[1:4, ]))
x <- 1:20; y <- 2 + 3*x + 2e-4*sin(x)
print(lmtest::dwtest(y ~ x))
section('Quantreg: mtcars and stackloss vertices')
for (tau in c(0.25, 0.5, 0.75)) {
  cat('tau:', tau, '\n')
  q <- quantreg::rq(mpg ~ wt, data = mtcars, tau = tau, method = 'br')
  print(coef(q)); cat('check loss:', sum(residuals(q)*(tau-(residuals(q)<0))), '\n')
  print(coef(quantreg::rq(stack.loss ~ ., data = stackloss, tau = tau, method = 'br')))
}
section('Quantreg: 20000 and first 2000 rows (never run dense Java solver here)')
set.seed(11); n <- 20000; x <- runif(n, 0, 10); y <- 2 + 3*x + rt(n, 3)
for (count in c(20000, 2000)) {
  cat('n:', count, '\n')
  print(coef(quantreg::rq(y[1:count] ~ x[1:count], tau = 0.5, method = 'br')))
}
section('Loess: seeded direct/interpolated reference')
set.seed(3); n <- 2000; x <- sort(runif(n, 0, 10)); y <- sin(x) + rnorm(n, sd = 0.3)
interp <- loess(y ~ x, span = 0.3, degree = 2)
direct <- loess(y ~ x, span = 0.3, degree = 2, control = loess.control(surface = 'direct'))
compare('interpolated at 5', predict(interp, data.frame(x = 5)), -0.94456083, 1e-8)
compare('direct at 5', predict(direct, data.frame(x = 5)), -0.94569100, 1e-8)
print(c(maxFittedDifference = max(abs(fitted(interp)-fitted(direct)))))
section('Loess: zero-cell, bounding box, and outside-domain runtime probes')
x <- 1:6; y <- c(3.2, 4.8, 7.3, 8.7, 11.2, 12.9)
for (cell in c(0.2, 1/1000)) {
  cat('cell:', cell, 'floor(n*span*cell):', floor(length(x)*0.75*cell), '\n')
  fit <- loess(y ~ x, span = 0.75, degree = 2, control = loess.control(cell = cell))
  print(fit$kd)
  predictions <- predict(fit, data.frame(x = c(0.974, 0.975, 1, 6, 6.025, 6.026)))
  print(predictions)
  stopifnot(all(is.na(predictions[c(1, 2, 5, 6)])), all(is.finite(predictions[c(3, 4)])))
}
section('Loess: fitted domain after subset/NA filtering, including zero-weight rows')
domain_data <- data.frame(x = -2:24)
domain_data$y <- sin(domain_data$x/4) + 0.1*cos(domain_data$x)
domain_data$w <- ifelse(domain_data$x %in% c(0, 22), 0, 1)
domain_data$y[domain_data$x %in% c(-1, 23)] <- NA_real_
domain_fit <- loess(y ~ x, data = domain_data, weights = w,
                    subset = x >= -1 & x <= 23, na.action = na.omit,
                    span = 0.75, degree = 2)
fitted_range <- range(domain_fit$x)
positive_weight_range <- range(domain_fit$x[domain_fit$weights > 0])
print(list(fittedRange = fitted_range, positiveWeightRange = positive_weight_range,
           fittedRows = nrow(domain_fit$x)))
stopifnot(identical(as.numeric(fitted_range), c(0, 22)),
          identical(as.numeric(positive_weight_range), c(1, 21)))
domain_predictions <- predict(domain_fit, data.frame(x = c(-1, 0, 0.5, 1, 21, 21.5, 22, 23)))
print(domain_predictions)
stopifnot(all(is.na(domain_predictions[c(1, 8)])), all(is.finite(domain_predictions[2:7])))
section('GAM: mcycle cr and tp reference, including S.scale')
report_gam <- function(fit, newdata = NULL) {
  print(list(smoothEdf = vapply(fit$smooth, function(sm) sum(fit$edf[sm$first.para:sm$last.para]), 0.0),
             totalEdf = sum(fit$edf), sp = fit$sp, scale = fit$sig2, mgcv.reml.scale = fit$reml.scale,
             score = fit$gcv.ubre, outer = fit$outer.info[c('conv', 'iter')],
             S.scale = lapply(fit$smooth, function(sm) sm$S.scale)))
  if (!is.null(newdata)) print(predict(fit, newdata))
}
for (bs in c('cr', 'tp')) {
  for (k in if (bs == 'cr') 10 else c(5, 10, 20)) {
    for (method in if (bs == 'tp' && k == 10) c('REML', 'GCV.Cp') else 'REML') {
      cat('basis:', bs, 'k:', k, 'method:', method, '\n')
      fit <- mgcv::gam(accel ~ s(times, bs = bs, k = k), data = MASS::mcycle, method = method)
      report_gam(fit, data.frame(times = c(5, 20, 40)))
      if (bs == 'cr') {
        cat('actual mgcv cr knots (xp):\n')
        print(fit$smooth[[1]]$xp)
        compare('actual cr knots versus quantiles of unique times', fit$smooth[[1]]$xp,
                quantile(unique(MASS::mcycle$times), seq(0, 1, length.out = 10)), 1e-12)
      }
      print(fitted(fit)[c(1, 50, 100, 133)])
      print(c(adjustedRSquared = summary(fit)$r.sq, devianceExplained = summary(fit)$dev.expl))
    }
  }
}
print(quantile(unique(MASS::mcycle$times), seq(0, 1, length.out = 10)))
section('GAM: residual scale versus profiled Gaussian REML scale')
reml_fit <- mgcv::gam(accel ~ s(times, bs = 'cr', k = 10), data = MASS::mcycle, method = 'REML')
reml_X <- predict(reml_fit, type = 'lpmatrix')
reml_sm <- reml_fit$smooth[[1]]
reml_S <- matrix(0, ncol(reml_X), ncol(reml_X))
reml_indices <- reml_sm$first.para:reml_sm$last.para
reml_S[reml_indices, reml_indices] <- reml_fit$sp[1]*reml_sm$S[[1]]
reml_penalty_rank <- sum(reml_sm$rank)
reml_Mp <- ncol(reml_X)-reml_penalty_rank
reml_Dp <- sum(residuals(reml_fit)^2) +
  as.numeric(crossprod(coef(reml_fit), reml_S %*% coef(reml_fit)))
profile_scale <- reml_Dp/(nrow(reml_X)-reml_Mp)
# Small R reference-only determinant calculation; production must use stable QR as the plan requires.
logdet_penalty <- sum(log(sort(eigen(reml_S, symmetric = TRUE, only.values = TRUE)$values,
                                  decreasing = TRUE)[seq_len(reml_penalty_rank)]))
logdet_system <- as.numeric(determinant(crossprod(reml_X)+reml_S, logarithm = TRUE)$modulus)
reml_score_at_scale <- function(phi) {
  0.5*(reml_Dp/phi + (nrow(reml_X)-reml_Mp)*log(2*pi*phi) + logdet_system-logdet_penalty)
}
profile_score <- reml_score_at_scale(profile_scale)
print(c(residualScale = reml_fit$sig2, mgcvRemlScale = reml_fit$reml.scale,
        Mp = reml_Mp, Dp = reml_Dp, profiledRemlScale = profile_scale,
        mgcvScore = unname(reml_fit$gcv.ubre), profileScore = profile_score,
        scoreAtResidualScale = reml_score_at_scale(reml_fit$sig2)))
compare('residual scale', reml_fit$sig2, 505.84986725107814, 1e-7*505.84986725107814)
compare('mgcv jointly estimated REML scale', reml_fit$reml.scale, 505.84970743186830, 1e-8)
compare('profiled REML scale at mgcv lambda', profile_scale, 505.85061362689521,
        1e-7*505.85061362689521)
stopifnot(reml_Mp == 2, reml_penalty_rank == 8,
          abs(profile_scale-reml_fit$sig2) > 1e-7*profile_scale,
          abs(profile_scale-reml_fit$reml.scale) > 1e-7*profile_scale)
cat('raw fixed lambda = sp / S.scale:', reml_fit$sp[1]/reml_sm$S.scale, '\n')
cat('The score comparison below does not distinguish profiled from residual scale.\n')
compare('profiled score versus reported mgcv score at same lambda', profile_score,
        unname(reml_fit$gcv.ubre), 1e-8*max(1, abs(reml_fit$gcv.ubre)))
section('GAM: raw versus S.scale-normalized penalties')
for (bs in c('cr', 'tp')) {
  unconstrained <- mgcv::smoothCon(mgcv::s(times, bs = bs, k = 10), data = MASS::mcycle,
                                   absorb.cons = FALSE, scale.penalty = FALSE)[[1]]
  expected_scale <- norm(unconstrained$S[[1]], type = 'O') / norm(unconstrained$X, type = 'I')^2
  raw <- mgcv::smoothCon(mgcv::s(times, bs = bs, k = 10), data = MASS::mcycle,
                         absorb.cons = TRUE, scale.penalty = FALSE)[[1]]
  normalized <- mgcv::smoothCon(mgcv::s(times, bs = bs, k = 10), data = MASS::mcycle,
                                absorb.cons = TRUE, scale.penalty = TRUE)[[1]]
  cat('basis:', bs, 'S.scale:', normalized$S.scale, '\n')
  compare('S.scale from unconstrained one/infinity norms', normalized$S.scale, expected_scale, 1e-12)
  stopifnot(max(abs(raw$X-normalized$X)) < 1e-12)
  compare('S_raw / S.scale = S_normalized', raw$S[[1]]/normalized$S.scale,
          normalized$S[[1]], 1e-9)
  # Structural rank comes from basis construction, never a threshold on the lambda-scaled penalty.
  structural_rank <- sum(raw$rank)
  structural_Mp <- 1+ncol(raw$X)-structural_rank # Includes the model intercept.
  stopifnot(structural_rank == 8, structural_Mp == 2)
  raw_eigenvalues <- sort(eigen(raw$S[[1]], symmetric = TRUE, only.values = TRUE)$values,
                          decreasing = TRUE)[seq_len(structural_rank)]
  stopifnot(all(raw_eigenvalues > 0))
  raw_logdet <- sum(log(raw_eigenvalues))
  for (rho in c(-20, 0, 30)) {
    scaled_eigenvalues <- sort(eigen(exp(rho)*raw$S[[1]], symmetric = TRUE,
                                    only.values = TRUE)$values,
                              decreasing = TRUE)[seq_len(structural_rank)]
    stopifnot(all(scaled_eigenvalues > 0))
    scaled_logdet <- sum(log(scaled_eigenvalues))
    cat('basis:', bs, 'rho:', rho, 'structural rank:', structural_rank,
        'Mp:', structural_Mp, 'logdet:', scaled_logdet,
        'smallest retained eigenvalue:', min(scaled_eigenvalues), '\n')
    compare('structural-support logdet scaling identity', scaled_logdet,
            raw_logdet+structural_rank*rho, 1e-9)
  }
}
section('GAM: P2 near-linear and P3 wiggly')
for (bs in c('cr', 'tp')) {
  set.seed(5); x <- runif(200); y <- 1 + 2*x + rnorm(200, sd = 0.5)
  cat('P2 basis:', bs, '\n'); report_gam(mgcv::gam(y ~ s(x, bs = bs, k = 10), method = 'REML'))
}
set.seed(6); x <- sort(runif(300)); y <- sin(40*x) + rnorm(300, sd = 0.1)
cat('P3\n'); report_gam(mgcv::gam(y ~ s(x, bs = 'cr', k = 40), method = 'REML'))
section('GAM: P4/P5 four smooths')
set.seed(2); dat <- mgcv::gamSim(1, n = 400, dist = 'normal', scale = 2)
for (method in c('REML', 'GCV.Cp')) {
  cat('method:', method, '\n')
  fit <- mgcv::gam(y ~ s(x0, bs = 'cr', k = 10) + s(x1, bs = 'cr', k = 10) +
                    s(x2, bs = 'cr', k = 10) + s(x3, bs = 'cr', k = 10), data = dat, method = method)
  report_gam(fit); print(fitted(fit)[1:3])
}
section('GAM: >2000 thin-plate knots deliberate exclusion')
set.seed(9); x <- runif(3000); y <- sin(6*x) + rnorm(3000, sd = 0.2)
a <- mgcv::gam(y ~ s(x), method = 'REML')
b <- mgcv::gam(y ~ s(x, xt = list(max.knots = 3000)), method = 'REML')
print(c(maxFittedDifference = max(abs(fitted(a)-fitted(b))), edfDefault = sum(a$edf)-1,
        edfAllKnots = sum(b$edf)-1))
section('Installed R function bodies for source-level follow-up')
for (name in c('loess.control', 'simpleLoess', 'predLoess')) {
  cat('\n', name, '\n')
  lines <- deparse(get(name, envir = asNamespace('stats')))
  for (i in grep('cell|nvmax|ranges|inside|C_loess', lines)) {
    cat(paste(lines[max(1, i-1):min(length(lines), i+2)], collapse = '\n'), '\n')
  }
}
cat('\n', 'mgcv smoothCon penalty scaling excerpts', '\n')
body_lines <- deparse(mgcv::smoothCon)
for (i in grep('S.scale|maXX|maS', body_lines)) {
  cat(paste(body_lines[max(1, i-2):min(length(body_lines), i+2)], collapse = '\n'), '\n')
}
