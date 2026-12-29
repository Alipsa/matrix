package se.alipsa.matrix.smile.stats

import groovy.transform.PackageScope

import java.nio.charset.StandardCharsets

/**
 * Internal validated statsmodels 0.14.6 calibration data and interpolation.
 * See META-INF/statsmodels-LICENSE.txt for retained BSD-3-Clause notices.
 */
@PackageScope
@SuppressWarnings('DuplicateNumberLiteral') // CSV line offsets and fixed quadratic coefficient indices.
class LillieforsTable {

  private static final String CSV_SEPARATOR = ','
  private static final String TABLE_NAME = 'normal-table.csv'
  private static final String ASYMPTOTIC_NAME = 'normal-asymptotic.csv'
  private static final int COEFFICIENT_COUNT = 3
  private static final int MIN_HEADER_COLUMNS = 3

  private final double[] probabilities
  private final List<double[]> table
  private final List<double[]> asymptotic

  private LillieforsTable(double[] probabilities, List<double[]> table, List<double[]> asymptotic) {
    this.probabilities = probabilities
    this.table = table
    this.asymptotic = asymptotic
  }

  /** @return packaged calibration data, validated when a table-based probability is first requested */
  static LillieforsTable load() {
    resource(TABLE_NAME).withCloseable { BufferedReader tableReader ->
      resource(ASYMPTOTIC_NAME).withCloseable { BufferedReader asymptoticReader ->
        read(tableReader, asymptoticReader)
      }
    }
  }

  /**
   * Parse calibration text from the supplied readers.
   * @param tableReader probability header followed by sample size and critical values
   * @param asymptoticReader one row of three coefficients per probability
   * @return validated calibration data
   * @throws IllegalStateException if resource shape, ordering or numeric values are invalid
   */
  static LillieforsTable read(Reader tableReader, Reader asymptoticReader) {
    List<String> lines = tableReader.readLines()
    if (lines.isEmpty()) { throw new IllegalStateException("$TABLE_NAME: missing probability header") }
    String[] header = lines[0].split(CSV_SEPARATOR, -1)
    if (header.length < MIN_HEADER_COLUMNS || header[0].trim() != 'n') {
      throw new IllegalStateException("$TABLE_NAME: expected n and at least two probability columns")
    }
    String grid = lines[0].substring(lines[0].indexOf(CSV_SEPARATOR) + 1)
    double[] probabilities = numericRow(grid, header.length - 1, "$TABLE_NAME header")
    for (int i = 0; i < probabilities.length; i++) {
      if (probabilities[i] <= 0 || probabilities[i] >= 1 || (i > 0 && probabilities[i] <= probabilities[i - 1])) {
        throw new IllegalStateException("$TABLE_NAME: probabilities must increase strictly between 0 and 1")
      }
    }
    List<double[]> table = numericRows(lines.drop(1), probabilities.length + 1, TABLE_NAME)
    if (table.size() < 2) { throw new IllegalStateException("$TABLE_NAME: need at least two sample-size rows") }
    validateCriticalValues(table)
    List<double[]> asymptotic = numericRows(asymptoticReader.readLines(), COEFFICIENT_COUNT, ASYMPTOTIC_NAME)
    if (asymptotic.size() != probabilities.length) {
      throw new IllegalStateException("$ASYMPTOTIC_NAME: expected ${probabilities.length} coefficient rows, found ${asymptotic.size()}")
    }
    new LillieforsTable(probabilities, table, asymptotic)
  }

  /**
   * @param distance fitted-normal KS distance
   * @param size observed sample size
   * @return interpolated probability bounded by the resource's probability grid
   */
  double probability(double distance, int size) {
    double[] critical = criticalValues(size)
    if (distance >= critical[0]) { return probabilities[0] }
    int last = critical.length - 1
    if (distance <= critical[last]) { return probabilities[last] }
    for (int i = 1; i < critical.length; i++) {
      if (distance >= critical[i]) {
        double weight = (distance - critical[i]) / (critical[i - 1] - critical[i])
        return probabilities[i] + weight * (probabilities[i - 1] - probabilities[i])
      }
    }
    throw new IllegalStateException('Unable to interpolate Lilliefors probability')
  }

  private double[] criticalValues(int size) {
    double[] result = new double[probabilities.length]
    if (size > table.last()[0]) {
      double logSize = Math.log(size)
      for (int i = 0; i < result.length; i++) {
        double[] coefficients = asymptotic[i]
        result[i] = Math.exp(coefficients[0] + coefficients[1] * logSize + coefficients[2] * logSize * logSize)
      }
      return result
    }
    int upper = 1
    while (upper < table.size() - 1 && table[upper][0] < size) { upper++ }
    double[] low = table[upper - 1]
    double[] high = table[upper]
    double weight = (size - low[0]) / (high[0] - low[0])
    for (int i = 0; i < result.length; i++) {
      result[i] = low[i + 1] + weight * (high[i + 1] - low[i + 1])
    }
    result
  }

  private static void validateCriticalValues(List<double[]> table) {
    for (int row = 0; row < table.size(); row++) {
      double[] values = table[row]
      if (values[0] <= 0 || values[0] != Math.rint(values[0]) || (row > 0 && values[0] <= table[row - 1][0])) {
        throw new IllegalStateException("$TABLE_NAME: sample sizes must be positive, strictly increasing integers")
      }
      for (int i = 1; i < values.length; i++) {
        if (values[i] <= 0 || (i > 1 && values[i] >= values[i - 1])) {
          throw new IllegalStateException("$TABLE_NAME row ${row + 2}: critical values must be positive and strictly decreasing")
        }
      }
    }
  }

  private static List<double[]> numericRows(List<String> lines, int columns, String name) {
    lines.withIndex().collect { String line, int index -> numericRow(line, columns, "$name row ${index + 1}") }
  }

  private static double[] numericRow(String line, int columns, String context) {
    String[] cells = line.split(CSV_SEPARATOR, -1)
    if (cells.length != columns) {
      throw new IllegalStateException("$context: expected $columns columns, found ${cells.length}")
    }
    double[] result = new double[columns]
    for (int i = 0; i < columns; i++) {
      try {
        result[i] = Double.parseDouble(cells[i])
      } catch (NumberFormatException cause) {
        throw new IllegalStateException("$context: invalid number in column ${i + 1}", cause)
      }
      if (!Double.isFinite(result[i])) {
        throw new IllegalStateException("$context: non-finite number in column ${i + 1}")
      }
    }
    result
  }

  private static BufferedReader resource(String name) {
    InputStream stream = LillieforsTable.getResourceAsStream("/se/alipsa/matrix/smile/stats/lilliefors/$name")
    if (stream == null) { throw new IllegalStateException("Missing Lilliefors calibration resource: $name") }
    new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
  }

}
