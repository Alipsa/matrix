package se.alipsa.matrix.datasets

import groovy.transform.PackageScope

import se.alipsa.matrix.core.Matrix

/** Checks the CSV preservation contract using only APIs present in matrix-core 3.9.0. */
@PackageScope
class CoreCsvCapability {

  private static final String HEADER = ' header '

  // Test-only probe override; not supported runtime configuration.
  @PackageScope
  static volatile Closure<Matrix> probe = { ->
    Matrix.builder().csvString('" header "\r\n" value "\r\n', [trim: false]).build()
  }

  @PackageScope
  static volatile boolean verified = false

  private CoreCsvCapability() { }

  static void requireSupport() {
    if (verified) {
      return
    }
    synchronized (CoreCsvCapability) {
      if (!verified) {
        Matrix result = probe.call()
        if (result.columnNames() != [HEADER] || result.column(HEADER)[0] != ' value ') {
          throw new IllegalStateException('matrix-datasets 3.0.0 requires matrix-core 4.0.0 or later with CSV whitespace preservation support')
        }
        verified = true
      }
    }
  }
}
