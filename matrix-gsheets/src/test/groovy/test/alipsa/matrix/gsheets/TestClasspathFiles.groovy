package test.alipsa.matrix.gsheets

import groovy.json.JsonSlurper

/** Shared reader for Gradle-generated classpath data files. */
class TestClasspathFiles {
  static List<String> read(String path) {
    if (!path || !new File(path).isFile()) {
      throw new IOException('Missing test classpath data file; run the Gradle test task')
    }
    def entries = new JsonSlurper().parse(new File(path), 'UTF-8')
    if (!(entries instanceof List) || !entries.every { it instanceof String }) {
      throw new IOException('Invalid test classpath data file')
    }
    entries
  }
}
