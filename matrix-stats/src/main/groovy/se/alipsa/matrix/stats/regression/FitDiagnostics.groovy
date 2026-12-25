package se.alipsa.matrix.stats.regression

/** Marker contract for immutable method-specific fit diagnostics. */
interface FitDiagnostics {

  /** @return the fit method that produced these diagnostics */
  String getMethod()
}
