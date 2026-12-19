package se.alipsa.matrix.core

import static org.junit.jupiter.api.Assertions.*

import org.junit.jupiter.api.Test

/** Verifies clipboard defaults without requiring a system clipboard. */
class ClipboardOptionsTest {

  @Test
  void testDefaultsDoNotMutateCallerOptions() {
    Map options = [delimiter: '\t']
    Map copy = Matrix.clipboardOptions(options)
    assertEquals([delimiter: '\t'], options)
    assertEquals([delimiter: '\t', includeTypes: true, includeHeader: true], copy)
    assertEquals(false, Matrix.clipboardOptions([includeTypes: false]).includeTypes)
  }
}
