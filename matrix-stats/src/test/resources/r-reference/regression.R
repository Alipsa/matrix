suppressPackageStartupMessages(library(MASS))
print(packageVersion('MASS'))
print(R.version.string)
x <- 2000:2030
u <- x - 2015
y <- 3 + 0.5*u - 0.02*u^2 + 0.001*u^3 + sin(x)
f <- lm(y ~ poly(x,3))
print(summary(f)$r.squared, digits=17)
print(predict(f, data.frame(x=2031)), digits=17)
x <- 1:6; x2 <- 2*x; z <- c(1,0,1,0,1,1); y <- c(3.1,4.9,7.2,8.8,11.1,13)
print(summary(lm(y ~ x + x2 + z)), digits=17)
x <- 1:12; y <- c(2.1,3.9,6.2,7.8,10.1,12.2,13.8,16.1,18.2,19.9,22.1,24)
for (s in c(0.5,0.75)) print(predict(loess(y ~ x, span=s, degree=2, surface='direct'))[1:4], digits=17)
print(t.test(c(1e-7,2e-7,3e-7,4e-7),c(2e-7,3e-7,5e-7,6e-7)), digits=17)

x <- rep(1:6, each=2); y <- c(2.1,1.9,4.1,3.8,6.2,5.9,8.1,7.8,10.2,9.9,12.1,11.8)
print(loess(y~x,span=.61,degree=2,control=loess.control(surface='direct'))$fitted,digits=17)
print(packageVersion('MASS'))
print(MASS::cov.trob(cbind(mtcars$wt,mtcars$mpg)),digits=17)
set.seed(42); km <- kmeans(iris[,1:4],3,nstart=50,iter.max=300)
print(km$tot.withinss,digits=17); print(sort(km$size))

# 3.0.0 smooth-basis fixtures. Run from the repository root.
write.csv(MASS::mcycle, 'matrix-stats/src/test/resources/r-reference/mcycle.csv', row.names = FALSE)

# Seeded BR inputs and references, including a separately fitted 2000-row subset.
RNGkind('Mersenne-Twister', 'Inversion', 'Rejection')
write_numeric_fixture <- function(values, filename) {
  formatted <- lapply(values, function(column) formatC(column, digits = 17, format = 'g'))
  writeLines(c(paste(names(values), collapse = ','), do.call(paste, c(formatted, sep = ','))),
             file.path('matrix-stats/src/test/resources/r-reference', filename))
}
set.seed(11); n <- 20000; x <- runif(n, 0, 10); y <- 2+3*x+rt(n, 3)
write_numeric_fixture(data.frame(x = x, y = y), 'quantile-20000.csv')
write_numeric_fixture(data.frame(x = x[1:2000], y = y[1:2000]), 'quantile-2000.csv')
write_numeric_fixture(data.frame(x = mtcars$wt, y = mtcars$mpg), 'quantile-mtcars.csv')
if (!requireNamespace('quantreg', quietly = TRUE)) stop('quantreg is required for 3.0.0 rq references')
print(packageVersion('quantreg'))
write_numeric_fixture(stackloss, 'quantile-stackloss.csv')
write_numeric_fixture(data.frame(wt = mtcars$wt, cyl = mtcars$cyl, mpg = mtcars$mpg), 'quantile-mtcars-factor.csv')
for (case in c('mtcars', 'stackloss', 'factor')) {
  coefficients <- t(sapply(c(0.25, 0.5, 0.75), function(tau) {
    if (case == 'mtcars') return(coef(quantreg::rq(mpg ~ wt, data = mtcars, tau = tau, method = 'br')))
    if (case == 'stackloss') return(coef(quantreg::rq(stack.loss ~ ., data = stackloss, tau = tau, method = 'br')))
    coef(quantreg::rq(mpg ~ wt + factor(cyl), data = mtcars, tau = tau, method = 'br'))
  }))
  values <- data.frame(tau = c(0.25, 0.5, 0.75), coefficients)
  names(values) <- c('tau', paste0('beta', seq_len(ncol(coefficients)) - 1))
  write_numeric_fixture(values, paste0('quantile-', case, '-reference.csv'))
}

# 3.0.0 direct/interpolated loess parity and performance fixtures.
set.seed(3); n <- 2000; x <- sort(runif(n, 0, 10)); y <- sin(x)+rnorm(n, sd = 0.3)
write_numeric_fixture(data.frame(x = x, y = y), 'loess-2000.csv')
interpolated <- loess(y ~ x, span = 0.3, degree = 2)
direct <- loess(y ~ x, span = 0.3, degree = 2, control = loess.control(surface = 'direct'))
write_numeric_fixture(data.frame(interpolate = fitted(interpolated), direct = fitted(direct)), 'loess-2000-reference.csv')
coordinates <- c(interpolated$kd$vert, interpolated$kd$xi[interpolated$kd$a > 0])
vertex_values <- matrix(interpolated$kd$vval, nrow = 2)
grid <- data.frame(x = coordinates, value = vertex_values[1, ], slope = vertex_values[2, ])
write_numeric_fixture(grid[order(grid$x), ], 'loess-2000-vertices.csv')
set.seed(3); n <- 20000; x <- sort(runif(n, 0, 10)); y <- sin(x)+rnorm(n, sd = 0.3)
write_numeric_fixture(data.frame(x = x, y = y), 'loess-20000.csv')
x <- 1:500; y <- sin(x/20)+0.1*cos(x)
limited <- loess(y ~ x, span = 0.75, degree = 2, control = loess.control(cell = 1e-6))
write_numeric_fixture(data.frame(x = x, y = y, fitted = fitted(limited)), 'loess-vertex-cap.csv')

# Gaussian GAM fixtures: mgcv 1.9-5, deterministic inputs and 17-digit values.
if (!requireNamespace('mgcv', quietly = TRUE)) stop('mgcv is required')
print(packageVersion('mgcv'))
set.seed(5); x <- runif(200); p2 <- data.frame(x=x, y=1+2*x+rnorm(200, sd=.5))
set.seed(6); x <- sort(runif(300)); p3 <- data.frame(x=x, y=sin(40*x)+rnorm(300, sd=.1))
set.seed(2); p4 <- mgcv::gamSim(1, n=400, dist='normal', scale=2)
p4 <- p4[c('y','x0','x1','x2','x3')]
cases <- list(P1=list(MASS::mcycle, accel~s(times,bs='cr',k=10), 'REML'),
 P2=list(p2, y~s(x,bs='cr',k=10), 'REML'),
 P3=list(p3, y~s(x,bs='cr',k=40), 'REML'),
 P4=list(p4, y~s(x0,bs='cr',k=10)+s(x1,bs='cr',k=10)+s(x2,bs='cr',k=10)+s(x3,bs='cr',k=10), 'REML'),
 P5=list(p4, y~s(x0,bs='cr',k=10)+s(x1,bs='cr',k=10)+s(x2,bs='cr',k=10)+s(x3,bs='cr',k=10), 'GCV.Cp'),
 P6=list(MASS::mcycle, accel~s(times,k=10), 'REML'),
 TP5=list(MASS::mcycle, accel~s(times,k=5), 'REML'),
 TP20=list(MASS::mcycle, accel~s(times,k=20), 'REML'),
 TPGCV=list(MASS::mcycle, accel~s(times,k=10), 'GCV.Cp'))
for (name in names(cases)) {
 case <- cases[[name]]; dat <- case[[1]]
 fit <- mgcv::gam(case[[2]], data=dat, method=case[[3]])
 write_numeric_fixture(dat, paste0('gam-', name, '.csv'))
 write_numeric_fixture(data.frame(fitted=fitted(fit)), paste0('gam-',name,'-fitted.csv'))
 write_numeric_fixture(data.frame(edf=summary(fit)$s.table[,1],sp=fit$sp,
  Sscale=sapply(fit$smooth,function(sm)sm$S.scale)), paste0('gam-',name,'-smooth.csv'))
 Mp <- length(coef(fit))-sum(sapply(fit$smooth,function(sm)sm$rank))
 Dp <- sum(resid(fit)^2)
 for (j in seq_along(fit$smooth)) {
  sm <- fit$smooth[[j]]; beta <- coef(fit)[sm$first.para:sm$last.para]
  Dp <- Dp + fit$sp[j]*drop(t(beta)%*%sm$S[[1]]%*%beta)
 }
 write_numeric_fixture(data.frame(score=unname(fit$gcv.ubre),scale=fit$sig2,
  totalEdf=sum(fit$edf),Mp=Mp,profiledScale=Dp/(nrow(dat)-Mp)), paste0('gam-',name,'-summary.csv'))
 if ('times' %in% names(dat)) {
  write_numeric_fixture(data.frame(times=c(5,20,40),predicted=as.numeric(predict(fit,data.frame(times=c(5,20,40))))),
    paste0('gam-',name,'-predictions.csv'))
 }
}

# Fixed raw lambda=1 compatibility cases; cr S.scale is before constraints.
cr_scale <- mgcv::smoothCon(mgcv::s(times, k=10, bs='cr'), MASS::mcycle, absorb.cons=TRUE)[[1]]$S.scale
for (name in c('linear-smooth','smooth-linear','no-intercept')) {
 formula <- switch(name, 'linear-smooth'=accel~times+s(times,bs='cr',k=10),
  'smooth-linear'=accel~s(times,bs='cr',k=10)+times,
  'no-intercept'=accel~0+s(times,bs='cr',k=10))
 fit <- mgcv::gam(formula,data=MASS::mcycle,sp=cr_scale,method='REML')
 write_numeric_fixture(data.frame(fitted=fitted(fit)),paste0('gam-',name,'-fitted.csv'))
 write_numeric_fixture(data.frame(times=c(5,20,40),predicted=as.numeric(predict(fit,data.frame(times=c(5,20,40))))),
  paste0('gam-',name,'-predictions.csv'))
}
